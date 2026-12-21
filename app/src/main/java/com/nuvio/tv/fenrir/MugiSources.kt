package com.nuvio.tv.fenrir

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * MugiVerse (from the phone app): your CloudStream sources, managed like on the phone.
 *
 * Where each source is used (per site, e.g. "Anichi"):
 * - home: listed in the MUGIVERSE TV ▾ menu, so its categories can be shown on Home
 * - pinned: at the top of that menu, in your order
 * - links: used when finding links to play a title
 * (TV Search doesn't use CloudStream sources yet, so there's no Search switch.)
 *
 * Health: each source is checked at start-up and every 6 hours: Works / Slow / Down / Needs login.
 * A source whose server keeps failing for 2 days is turned off automatically (home and links), and
 * turned back on, in its old pinned place, as soon as it works again. "Answered but found nothing"
 * never turns one off. Changing a source yourself ends the automatic handling of it. A source that
 * needs a login is held back from automatic link searches until it works without one.
 *
 * Backup: a copy of the whole setup (repositories, plugins on/off, these per-source settings),
 * saved on this TV and restored with one select.
 */
object MugiSources {
    private const val TAG = "MugiSources"
    private const val PREFS = "mugiverse_sources"
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
    private const val AUTO_OFF_AFTER_MS = 2 * 24 * 60 * 60 * 1000L
    private const val SLOW_MS = 5_000L

    enum class Health { WORKS, SLOW, DOWN, NEEDS_LOGIN, UNKNOWN }
    data class Check(val health: Health, val millis: Long)

    data class Flags(val home: Boolean = true, val links: Boolean = true)

    /** Sections of the source menu; guessed from what a source has, movable with the gear. */
    enum class Section(private val en: String, private val es: String) {
        CINEMA("Cinema", "Cine"), ANIME("Anime", "Anime"), ASIAN_DRAMA("Asian Drama", "Doramas");
        fun label(spanish: Boolean) = if (spanish) es else en
    }

    data class Status(
        val health: Health = Health.UNKNOWN,
        val millis: Long = 0,
        val checkedAt: Long = 0,
        /** When the server first failed in the current run of failures; 0 when it works. */
        val failingSince: Long = 0,
        /** Turned off by the checker; holds the settings it had before. */
        val autoOff: Flags? = null,
        val autoOffPinnedAt: Int? = null,
    )

    data class State(
        val flags: Map<String, Flags> = emptyMap(),
        val pinned: List<String> = emptyList(),
        val status: Map<String, Status> = emptyMap(),
        val lastCheck: Long = 0,
        val checking: Boolean = false,
        val updates: List<String> = emptyList(),
        val updating: Boolean = false,
        val backupAt: Long = 0,
        /** Sections you moved sources to (others are guessed). */
        val sections: Map<String, Section> = emptyMap(),
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    @Volatile private var loaded = false
    @Volatile private var appContext: Context? = null

    // ---------------------------------------------------------------- settings

    fun init(context: Context) {
        if (loaded) return
        appContext = context.applicationContext
        val p = prefs(context)
        val flags = runCatching {
            val o = JSONObject(p.getString("flags", "{}")!!)
            o.keys().asSequence().associateWith { k ->
                val f = o.getJSONObject(k); Flags(f.optBoolean("home", true), f.optBoolean("links", true))
            }
        }.getOrDefault(emptyMap())
        val pinned = runCatching { JSONArray(p.getString("pinned", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }
            .getOrDefault(emptyList())
        val status = runCatching {
            val o = JSONObject(p.getString("status", "{}")!!)
            o.keys().asSequence().associateWith { k ->
                val s = o.getJSONObject(k)
                Status(
                    health = runCatching { Health.valueOf(s.optString("health")) }.getOrDefault(Health.UNKNOWN),
                    millis = s.optLong("ms"), checkedAt = s.optLong("at"), failingSince = s.optLong("failingSince"),
                    autoOff = s.optJSONObject("autoOff")?.let { Flags(it.optBoolean("home", true), it.optBoolean("links", true)) },
                    autoOffPinnedAt = if (s.has("autoOffPinnedAt")) s.optInt("autoOffPinnedAt") else null,
                )
            }
        }.getOrDefault(emptyMap())
        val sections = runCatching {
            val o = JSONObject(p.getString("sections", "{}")!!)
            o.keys().asSequence().mapNotNull { k -> runCatching { k to Section.valueOf(o.getString(k)) }.getOrNull() }.toMap()
        }.getOrDefault(emptyMap())
        _state.value = State(flags, pinned, status, p.getLong("lastCheck", 0), backupAt = backupFile(context).takeIf { it.exists() }?.lastModified() ?: 0, sections = sections)
        loaded = true
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save() {
        val ctx = appContext ?: return
        val s = _state.value
        val flags = JSONObject().apply { s.flags.forEach { (k, f) -> put(k, JSONObject().put("home", f.home).put("links", f.links)) } }
        val status = JSONObject().apply {
            s.status.forEach { (k, st) ->
                put(k, JSONObject().put("health", st.health.name).put("ms", st.millis).put("at", st.checkedAt)
                    .put("failingSince", st.failingSince).apply {
                        st.autoOff?.let { put("autoOff", JSONObject().put("home", it.home).put("links", it.links)) }
                        st.autoOffPinnedAt?.let { put("autoOffPinnedAt", it) }
                    })
            }
        }
        prefs(ctx).edit().putString("flags", flags.toString()).putString("pinned", JSONArray(s.pinned).toString())
            .putString("status", status.toString()).putLong("lastCheck", s.lastCheck)
            .putString("sections", JSONObject(s.sections.mapValues { it.value.name }).toString()).apply()
    }

    fun flags(id: String): Flags = _state.value.flags[id] ?: Flags()
    fun isPinned(id: String) = id in _state.value.pinned

    /** Used when finding links (false also while it needs a login). */
    fun linksOn(id: String): Boolean {
        val st = _state.value
        return (st.flags[id] ?: Flags()).links && st.status[id]?.health != Health.NEEDS_LOGIN
    }

    /** A change you make yourself: ends the automatic handling of that source. */
    fun setFlags(id: String, flags: Flags) {
        _state.value = _state.value.let { s ->
            s.copy(flags = s.flags + (id to flags), status = s.status[id]?.let { s.status + (id to it.copy(autoOff = null, autoOffPinnedAt = null)) } ?: s.status)
        }
        save()
    }

    fun setPinned(id: String, pinned: Boolean) {
        _state.value = _state.value.let { s ->
            val list = if (pinned) (s.pinned - id) + id else s.pinned - id
            s.copy(pinned = list, status = s.status[id]?.let { s.status + (id to it.copy(autoOff = null, autoOffPinnedAt = null)) } ?: s.status)
        }
        save()
    }

    fun movePinned(id: String, up: Boolean) {
        val list = _state.value.pinned.toMutableList()
        val i = list.indexOf(id); if (i < 0) return
        val j = if (up) i - 1 else i + 1; if (j !in list.indices) return
        list[i] = list[j].also { list[j] = list[i] }
        _state.value = _state.value.copy(pinned = list); save()
    }

    fun sectionOf(src: FenrirHomeSource): Section = _state.value.sections[src.id] ?: guessSection(src)

    fun setSection(id: String, section: Section) {
        _state.value = _state.value.let { it.copy(sections = it.sections + (id to section)) }
        save()
    }

    private fun guessSection(src: FenrirHomeSource): Section {
        val k = src.kinds
        val anime = k.count { it in setOf("Anime", "AnimeMovie", "OVA") }
        val drama = if ("AsianDrama" in k) 1 else 0
        val other = k.count { it in setOf("Movie", "TvSeries", "Cartoon", "Documentary") }
        val n = src.name.lowercase()
        return when {
            anime > 0 && anime >= other -> Section.ANIME
            drama > 0 && other <= 1 -> Section.ASIAN_DRAMA
            k.isEmpty() && "anime" in n -> Section.ANIME
            k.isEmpty() && listOf("drama", "kiss", "viki", "asian").any { it in n } -> Section.ASIAN_DRAMA
            else -> Section.CINEMA
        }
    }

    /** Home menu: sources with Home on, pinned first in your order, then by name. */
    fun forHomeMenu(sources: List<FenrirHomeSource>): List<FenrirHomeSource> {
        val s = _state.value
        val adultOk = MugiOwner.adultAllowed() // Safe Browse
        val visible = sources.filter { (s.flags[it.id] ?: Flags()).home && (adultOk || !MugiOwner.isAdultSource(it.kinds)) }
        val pinned = s.pinned.mapNotNull { id -> visible.firstOrNull { it.id == id } }
        return pinned + visible.filter { it.id !in s.pinned }.sortedBy { it.name.lowercase() }
    }

    // ---------------------------------------------------------------- health

    /** Runs the check when it's due (start-up, then every 6 hours). */
    fun checkIfDue(browser: FenrirCloudStreamBrowser) {
        if (System.currentTimeMillis() - _state.value.lastCheck < CHECK_EVERY_MS) return
        checkNow(browser)
    }

    fun checkNow(browser: FenrirCloudStreamBrowser, only: String? = null) {
        if (_state.value.checking) return
        _state.value = _state.value.copy(checking = true)
        scope.launch {
            try {
                lock.withLock {
                    val sources = runCatching { browser.allSources() }.getOrDefault(emptyList())
                        .filter { only == null || it.id == only }
                    sources.forEach { src ->
                        val c = runCatching { browser.checkSource(src.id) }.getOrDefault(Check(Health.DOWN, 0))
                        apply(src.id, c, System.currentTimeMillis())
                    }
                    if (only == null) {
                        _state.value = _state.value.copy(
                            lastCheck = System.currentTimeMillis(),
                            updates = runCatching { browser.pendingPluginUpdates() }.getOrDefault(_state.value.updates),
                        )
                    }
                    save()
                }
            } catch (e: Exception) {
                Log.w(TAG, "check failed: ${e.message}")
            } finally {
                _state.value = _state.value.copy(checking = false)
            }
        }
    }

    /** One check result: track how long the server has been failing; turn off after 2 days, back on when it works. */
    internal fun apply(id: String, c: Check, now: Long) {
        val s = _state.value
        val old = s.status[id] ?: Status()
        val serverFailing = c.health == Health.DOWN
        var st = old.copy(
            health = c.health, millis = c.millis, checkedAt = now,
            failingSince = if (serverFailing) (old.failingSince.takeIf { it > 0 } ?: now) else 0,
        )
        var flags = s.flags
        var pinned = s.pinned
        if (serverFailing && st.autoOff == null && now - st.failingSince >= AUTO_OFF_AFTER_MS) {
            val before = flags[id] ?: Flags()
            if (before.home || before.links || id in pinned) {
                st = st.copy(autoOff = before, autoOffPinnedAt = pinned.indexOf(id).takeIf { it >= 0 })
                flags = flags + (id to Flags(home = false, links = false))
                pinned = pinned - id
                Log.i(TAG, "$id down for 2 days: turned off")
            }
        } else if (!serverFailing && c.health != Health.UNKNOWN && st.autoOff != null) {
            flags = flags + (id to st.autoOff!!)
            st.autoOffPinnedAt?.let { at -> pinned = (pinned - id).toMutableList().apply { add(at.coerceIn(0, size), id) } }
            st = st.copy(autoOff = null, autoOffPinnedAt = null)
            Log.i(TAG, "$id works again: turned back on")
        }
        _state.value = s.copy(flags = flags, pinned = pinned, status = s.status + (id to st))
    }

    /** Classifies a check: how long it took and how it failed. */
    fun classify(millis: Long, error: Throwable?, answered: Boolean): Check {
        if (error != null) {
            val text = (error.message.orEmpty() + " " + error.javaClass.simpleName).lowercase()
            val login = listOf("login", "log in", "sign in", "captcha", "cloudflare", "verify", "403", "unauthor").any { it in text }
            return Check(if (login) Health.NEEDS_LOGIN else Health.DOWN, millis)
        }
        if (!answered) return Check(Health.DOWN, millis)
        return Check(if (millis >= SLOW_MS) Health.SLOW else Health.WORKS, millis)
    }

    // ---------------------------------------------------------------- updates

    fun updateAll(browser: FenrirCloudStreamBrowser, onDone: (Boolean) -> Unit = {}) {
        if (_state.value.updating) return
        _state.value = _state.value.copy(updating = true)
        scope.launch {
            val ok = runCatching { browser.updatePlugins() }.getOrDefault(false)
            val left = runCatching { browser.pendingPluginUpdates() }.getOrDefault(_state.value.updates)
            _state.value = _state.value.copy(updating = false, updates = left)
            onDone(ok)
        }
    }

    // ---------------------------------------------------------------- backup

    private fun backupFile(context: Context) = File(context.applicationContext.filesDir, "mugiverse_sources_backup.json")

    fun backup(context: Context, browser: FenrirCloudStreamBrowser, onDone: (Boolean) -> Unit) {
        scope.launch {
            val ok = runCatching {
                val s = _state.value
                val json = JSONObject()
                    .put("savedAt", System.currentTimeMillis())
                    .put("plugins", browser.pluginSetup())
                    .put("flags", JSONObject().apply { s.flags.forEach { (k, f) -> put(k, JSONObject().put("home", f.home).put("links", f.links)) } })
                    .put("pinned", JSONArray(s.pinned))
                backupFile(context).writeText(json.toString())
                _state.value = _state.value.copy(backupAt = System.currentTimeMillis())
            }.isSuccess
            onDone(ok)
        }
    }

    fun restore(context: Context, browser: FenrirCloudStreamBrowser, onDone: (Boolean) -> Unit) {
        scope.launch {
            val ok = runCatching {
                val json = JSONObject(backupFile(context).readText())
                browser.restorePluginSetup(json.getJSONObject("plugins"))
                val f = json.getJSONObject("flags")
                val flags = f.keys().asSequence().associateWith { k ->
                    val o = f.getJSONObject(k); Flags(o.optBoolean("home", true), o.optBoolean("links", true))
                }
                val pinned = json.getJSONArray("pinned").let { a -> (0 until a.length()).map { a.getString(it) } }
                // A restore is your own choice: automatic turn-offs are cleared.
                _state.value = _state.value.copy(flags = flags, pinned = pinned,
                    status = _state.value.status.mapValues { it.value.copy(autoOff = null, autoOffPinnedAt = null) })
                save()
            }.isSuccess
            onDone(ok)
        }
    }
}
