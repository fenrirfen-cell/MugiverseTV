package com.nuvio.tv.fenrir

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.debrid.DebridProvider
import com.nuvio.tv.core.debrid.DebridProviders
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Plain rules, the same as the phone's `DebridTurnRules` (same test values): change both apps together. */
object MugiDebridTurnRules {
    private val glyph = "[+⚡✅☁⬇]"
    private val services = listOf(
        Triple(DebridProviders.REAL_DEBRID_ID, "RD", "real-?debrid"),
        Triple(DebridProviders.TORBOX_ID, "TB", "torbox"),
        Triple(DebridProviders.PREMIUMIZE_ID, "PM", "premiumize"),
    ).map { (id, short, full) ->
        id to Regex("(?i)\\[\\s*$short(?![a-z0-9])[^\\]]{0,14}\\]|(?:^|[\\s|(])$short\\s?$glyph|$glyph\\uFE0F?\\s?$short(?![a-z0-9])|(?<![a-z0-9])$full(?![a-z0-9])")
    }
    private val addresses = listOf(
        DebridProviders.REAL_DEBRID_ID to Regex("(?i)[/.=]real-?debrid(?:[/.=]|$)"),
        DebridProviders.TORBOX_ID to Regex("(?i)[/.=]torbox(?:[/.=]|$)|\\.tb-cdn\\."),
        DebridProviders.PREMIUMIZE_ID to Regex("(?i)[/.=]premiumize(?:[/.=]|$)|\\.energycdn\\."),
    )

    fun fromText(text: String?): String? {
        val t = text?.takeIf { it.isNotBlank() } ?: return null
        return services.filter { it.second.containsMatchIn(t) }.singleOrNull()?.first
    }

    fun fromUrl(url: String?): String? {
        val u = url?.takeIf { it.startsWith("http", true) }?.substringBefore('?') ?: return null
        val from = "." + u.substringAfter("://")
        return addresses.filter { it.second.containsMatchIn(from) }.singleOrNull()?.first
    }

    fun addonKey(manifestUrl: String): String =
        manifestUrl.trim().replaceFirst(Regex("^(?i)stremio://"), "https://").substringBefore("/manifest.json").trimEnd('/')

    fun addonPrint(provider: String, manifestUrl: String): String = print("addon", provider, addonKey(manifestUrl))
    fun accountPrint(provider: String, account: String): String = print("account", provider, account.trim().lowercase())
    private fun print(kind: String, provider: String, what: String): String = sha256("mugi-debrid|1|$kind|$provider|$what")
    fun sha256(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

/**
 * Debrid at home (owner-approved mockup, Dec 22): your own TV and phones tell each other which debrid service is playing,
 * so a second one doesn't start the same service from another internet connection. Links of a service in use are greyed
 * out and auto-play skips them. Off until switched on; only fingerprints and this TV's name are sent.
 */
object MugiDebridTurns {
    data class InUse(val away: String? = null, val here: String? = null)
    data class Choice(val on: Boolean = false, val guarded: Set<String> = setOf(DebridProviders.REAL_DEBRID_ID))

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun addons(): AddonRepository
        fun debrid(): DebridSettingsDataStore
    }

    private const val FRESH_MS = 8_000L
    private const val RENEW_MS = 60_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http by lazy { OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build() }
    @Volatile private var app: Context? = null
    val inUse = MutableStateFlow<Map<String, InUse>>(emptyMap())
    val choice = MutableStateFlow(Choice())
    private val prints = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    @Volatile private var addonUrls: Map<String, String> = emptyMap()
    @Volatile private var activeResolver: String? = null
    @Volatile private var asked = 0L
    @Volatile private var accountsAsked = 0L

    val available: Boolean get() = app != null && BuildConfig.MUGI_FRIENDS_SERVER_URL.isNotBlank()

    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        runCatching {
            val p = prefs() ?: return
            choice.value = Choice(p.getBoolean("on", false), p.getStringSet("guarded", null)?.toSet() ?: Choice().guarded)
            prints.value = DebridProviders.all().mapNotNull { s -> p.getStringSet("prints_${s.id}", null)?.toSet()?.let { s.id to it } }.toMap()
        }
    }

    private fun prefs() = app?.getSharedPreferences("mugi_debrid_turns", Context.MODE_PRIVATE)
    private fun deps(): Deps? = app?.let { runCatching { EntryPointAccessors.fromApplication(it, Deps::class.java) }.getOrNull() }
    private val device: String by lazy {
        val p = prefs()
        p?.getString("device", null) ?: UUID.randomUUID().toString().replace("-", "").also { p?.edit()?.putString("device", it)?.apply() }
    }
    private fun deviceName(): String =
        app?.let { runCatching { Settings.Global.getString(it.contentResolver, "device_name") }.getOrNull() }?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "TV"

    fun setChoice(next: Choice) {
        choice.value = next
        prefs()?.edit()?.putBoolean("on", next.on)?.putStringSet("guarded", next.guarded)?.apply()
        refresh(force = true)
    }

    fun known(connected: List<String>): List<DebridProvider> = DebridProviders.all().filter { it.id in connected || it.id in prints.value }

    fun serviceOf(stream: Stream): String? =
        DebridProviders.byId(stream.clientResolve?.service)?.id
            ?: activeResolver?.takeIf { stream.needsLocalDebridResolve() }
            ?: MugiDebridTurnRules.fromText(stream.name) ?: MugiDebridTurnRules.fromText(stream.title) ?: MugiDebridTurnRules.fromUrl(stream.url)

    fun takenBy(service: String?, now: Map<String, InUse> = inUse.value, c: Choice = choice.value): String? =
        service?.takeIf { available && c.on && it in c.guarded }?.let { now[it]?.away }

    fun takenBy(stream: Stream): String? {
        if (!available) return null
        val service = serviceOf(stream) ?: return null
        learn(service, stream.addonName)
        return takenBy(service)
    }

    /** A remembered link: only its name and address are known. */
    fun takenBy(name: String?, url: String?): String? = takenBy(MugiDebridTurnRules.fromText(name) ?: MugiDebridTurnRules.fromUrl(url))

    fun learn(service: String, addonName: String?) {
        if (addonName == null) return
        if (addonUrls.isEmpty()) { scope.launch { runCatching { readApp() }; if (addonUrls.isNotEmpty()) learn(service, addonName) }; return }
        val url = addonUrls[addonName] ?: return
        val print = seen[service + url] ?: MugiDebridTurnRules.addonPrint(service, url).also { p -> seen = seen + (service + url to p) }
        addPrint(service, print)
    }

    @Volatile private var seen: Map<String, String> = emptyMap()

    private fun addPrint(service: String, print: String) {
        if (print in prints.value[service].orEmpty()) return
        prints.update { it + (service to (it[service].orEmpty() + print).toList().takeLast(4).toSet()) }
        prefs()?.edit()?.putStringSet("prints_$service", prints.value[service])?.apply()
        refresh(force = true)
    }

    fun refresh(force: Boolean = false) {
        if (!available) return
        val now = System.currentTimeMillis()
        if (!force && now - asked in 0 until FRESH_MS) return
        asked = now
        scope.launch {
            runCatching { readApp() }
            if (!choice.value.on) { inUse.value = emptyMap(); return@launch }
            runCatching { learnAccounts() }
            runCatching { askAll() }
        }
    }

    suspend fun watch() {
        while (true) { refresh(); delay(FRESH_MS + 2_000) }
    }

    suspend fun freshen() {
        if (!available || !choice.value.on || prints.value.isEmpty()) return
        withTimeoutOrNull(1_500) { withContext(Dispatchers.IO) { runCatching { askAll() } } }
    }

    private suspend fun readApp() {
        val d = deps() ?: return
        addonUrls = d.addons().getInstalledAddons().first().flatMap { a -> listOf(a.displayName to a.baseUrl, a.name to a.baseUrl) }.toMap()
        activeResolver = d.debrid().settings.first().takeIf { it.enabled }?.activeResolverProviderId
    }

    private fun post(path: String, body: JSONObject): JSONObject {
        val request = Request.Builder().url("${BuildConfig.MUGI_FRIENDS_SERVER_URL}/v1/debrid/$path")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(request).execute().use { r ->
            check(r.isSuccessful) { "http ${r.code}" }
            return JSONObject(r.body?.string().orEmpty())
        }
    }

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private fun askAll() {
        val all = prints.value.flatMap { (service, ps) -> ps.map { it to service } }
        if (all.isEmpty()) return
        val answers = mutableMapOf<String, InUse>()
        all.chunked(4).forEach { some ->
            val got = post("check", JSONObject().put("device", device).put("ids", JSONArray(some.map { it.first }))).optJSONObject("services") ?: return
            some.forEach { (print, service) ->
                val v = got.optJSONObject(print) ?: return@forEach
                val before = answers[service] ?: InUse()
                answers[service] = InUse(before.away ?: v.text("away"), before.here ?: v.text("here"))
            }
        }
        inUse.value = answers
    }

    /** TorBox and Premiumize connected in the app: the account is the same on every device. */
    private suspend fun learnAccounts() {
        val now = System.currentTimeMillis()
        if (now - accountsAsked in 0 until 30 * 60_000L) return
        accountsAsked = now
        val s = deps()?.debrid()?.settings?.first() ?: return
        s.torboxApiKey.trim().takeIf { it.isNotEmpty() }?.let { key ->
            account("https://api.torbox.app/v1/api/user/me", key)?.optJSONObject("data")?.let { d -> listOfNotNull(d.text("id"), d.text("email")).takeIf { it.size == 2 }?.joinToString("|") }
                ?.let { addPrint(DebridProviders.TORBOX_ID, MugiDebridTurnRules.accountPrint(DebridProviders.TORBOX_ID, it)) }
        }
        s.premiumizeApiKey.trim().takeIf { it.isNotEmpty() }?.let { key ->
            account("https://www.premiumize.me/api/account/info", key)?.text("customer_id")
                ?.let { addPrint(DebridProviders.PREMIUMIZE_ID, MugiDebridTurnRules.accountPrint(DebridProviders.PREMIUMIZE_ID, it)) }
        }
    }

    private fun account(url: String, key: String): JSONObject? = runCatching {
        http.newCall(Request.Builder().url(url).header("Authorization", "Bearer $key").header("Accept", "application/json").build()).execute()
            .use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null }
    }.getOrNull()

    /** Runs as long as the player is open. [now] = the service and add-on playing at this moment. */
    suspend fun hold(now: () -> Pair<String, String?>?) {
        if (!available) return
        var holding: String? = null
        var renewed = 0L
        var told = false
        try {
            while (true) {
                val playing = if (choice.value.on) now() else null
                val service = playing?.first
                if (service != holding) {
                    holding?.let { old -> withContext(Dispatchers.IO) { runCatching { tell("stopped", old) } } }
                    holding = service
                    renewed = 0
                    told = false
                }
                if (service != null && System.currentTimeMillis() - renewed >= RENEW_MS) {
                    renewed = System.currentTimeMillis()
                    val away = withContext(Dispatchers.IO) {
                        if (addonUrls.isEmpty()) runCatching { readApp() }
                        learn(service, playing.second)
                        runCatching { tell("playing", service) }.getOrElse { if (it is CancellationException) throw it else null }
                    }
                    if (away != null && !told && service in choice.value.guarded) {
                        told = true
                        say(t("${DebridProviders.displayName(service)} is also playing on $away. That can get an account blocked.",
                            "${DebridProviders.displayName(service)} también se está usando en $away. Podrían bloquear la cuenta."))
                    }
                }
                delay(5_000)
            }
        } finally {
            holding?.let { old -> scope.launch { runCatching { tell("stopped", old) } } }
        }
    }

    private fun tell(what: String, service: String): String? {
        var away: String? = null
        prints.value[service].orEmpty().forEach { print ->
            val body = JSONObject().put("device", device).put("id", print)
            if (what == "playing") body.put("name", deviceName())
            away = away ?: post(what, body).text("away")
        }
        return away
    }

    // ------------------------------------------------------------------ on screen

    internal fun t(en: String, es: String) = if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) es else en
    private fun say(text: String) { app?.let { c -> scope.launch(Dispatchers.Main) { Toast.makeText(c, text, Toast.LENGTH_LONG).show() } } }

    @Volatile private var pressed: Pair<Stream, Long>? = null

    /** OK on a greyed-out link: says why; pressing again within a few seconds plays it anyway. */
    fun press(stream: Stream, takenBy: String?, play: () -> Unit) {
        val before = pressed
        if (takenBy == null || (before?.first == stream && System.currentTimeMillis() - before.second < 6_000)) { pressed = null; play(); return }
        pressed = stream to System.currentTimeMillis()
        val name = DebridProviders.displayName(serviceOf(stream))
        say(t("$name is in use on $takenBy. Pick another link, or press again to play anyway.", "$name se está usando en $takenBy. Elige otro enlace o pulsa otra vez para verlo igual."))
    }
}

/** The device that already plays with this link's service, or null when it's free. */
@Composable
fun rememberDebridTakenBy(stream: Stream): String? {
    if (!MugiDebridTurns.available) return null
    val now by MugiDebridTurns.inUse.collectAsState()
    val choice by MugiDebridTurns.choice.collectAsState()
    val service = remember(stream, now) { MugiDebridTurns.serviceOf(stream) }
    LaunchedEffect(service, stream.addonName) { if (service != null) MugiDebridTurns.learn(service, stream.addonName) }
    return MugiDebridTurns.takenBy(service, now, choice)
}

private val InUseColor = Color(0xFFFFC774)

/** "In use on Fenrir's phone", under a greyed-out link. */
@Composable
fun DebridInUseLine(takenBy: String?) {
    if (takenBy == null) return
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(InUseColor))
        Text(MugiDebridTurns.t("In use on $takenBy", "En uso en $takenBy"), color = InUseColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
