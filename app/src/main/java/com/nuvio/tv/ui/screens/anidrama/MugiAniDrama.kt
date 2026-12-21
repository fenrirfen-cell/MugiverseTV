package com.nuvio.tv.ui.screens.anidrama

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/*
 * MugiVerse Ani-Drama update (from the phone app): Movies & TV calendar, release reminders,
 * a Continue row, search, and faster loading (answers kept on the TV for 20 minutes).
 */

// ------------------------------------------------------------------ faster loading

/** Keeps Ani-Drama's web answers for 20 minutes on the TV; an older copy is used when the network fails. */
internal object MugiAniDramaCache {
    private const val FRESH_MS = 20 * 60 * 1000L
    private val memory = ConcurrentHashMap<String, Pair<Long, String>>()
    @Volatile private var dir: File? = null

    fun init(context: Context) {
        if (dir == null) dir = File(context.applicationContext.cacheDir, "mugi_anidrama").apply { mkdirs() }
    }

    private fun keyOf(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    suspend fun cached(request: String, fetch: suspend () -> String): String {
        val key = keyOf(request)
        val now = System.currentTimeMillis()
        memory[key]?.let { (at, text) -> if (now - at < FRESH_MS) return text }
        val file = dir?.let { File(it, key) }
        if (file != null && file.exists() && now - file.lastModified() < FRESH_MS) {
            val text = runCatching { file.readText() }.getOrNull()
            if (text != null) { memory[key] = file.lastModified() to text; return text }
        }
        return try {
            val text = fetch()
            memory[key] = now to text
            if (file != null && text.length < 2_000_000) runCatching { file.writeText(text) }
            text
        } catch (e: Exception) {
            // Offline or the site failed: an older answer is better than nothing.
            memory[key]?.second ?: file?.takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() } ?: throw e
        }
    }
}

// ------------------------------------------------------------------ Movies & TV calendar

/** TMDB's popular movie releases and TV episodes for a range of days (release dates, not streaming). */
internal object MugiCinemaCalendar {
    private const val IMG = "https://image.tmdb.org/t/p/"

    suspend fun schedule(startIso: String, days: Int): List<AniDramaScheduleEntry> = coroutineScope {
        if (BuildConfig.TMDB_API_KEY.isBlank()) return@coroutineScope emptyList()
        val key = AniDramaTmdb.apiKey()
        val lang = AniDramaTmdb.language()
        val endIso = AniDramaTime.addDays(startIso, days - 1)
        val region = java.util.Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"

        val movies = async {
            (1..2).flatMap { page ->
                runCatching {
                    val j = JSONObject(httpGetText(buildTmdbUrl("discover/movie", key, mapOf(
                        "language" to lang, "region" to region, "sort_by" to "popularity.desc", "page" to "$page",
                        "primary_release_date.gte" to startIso, "primary_release_date.lte" to endIso,
                        "with_release_type" to "2|3",
                    ))))
                    j.optJSONArray("results").objects().mapNotNull { o ->
                        val date = o.optString("release_date").take(10).takeIf { it.length == 10 } ?: return@mapNotNull null
                        entry(o, date, isMovie = true, label = if (lang.startsWith("es")) "Estreno en cines" else "In theaters", premiere = true, network = null)
                    }
                }.getOrDefault(emptyList())
            }
        }
        // TV: popular shows with an episode in the range; each show's next / last episode places it on a day.
        val shows = async {
            val ids = (1..2).flatMap { page ->
                runCatching {
                    JSONObject(httpGetText(buildTmdbUrl("discover/tv", key, mapOf(
                        "language" to lang, "sort_by" to "popularity.desc", "page" to "$page",
                        "air_date.gte" to startIso, "air_date.lte" to endIso, "with_original_language" to "en",
                    )))).optJSONArray("results").objects().map { it.optInt("id") }
                }.getOrDefault(emptyList())
            }.distinct().take(30)
            ids.map { id ->
                async {
                    withTimeoutOrNull(15_000) {
                        runCatching {
                            val d = JSONObject(httpGetText(buildTmdbUrl("tv/$id", key, mapOf("language" to lang))))
                            listOfNotNull(d.optJSONObject("next_episode_to_air"), d.optJSONObject("last_episode_to_air")).mapNotNull { ep ->
                                val date = ep.optString("air_date").take(10).takeIf { it.length == 10 && it in startIso..endIso } ?: return@mapNotNull null
                                val s = ep.optInt("season_number"); val e = ep.optInt("episode_number")
                                val network = d.optJSONArray("networks")?.optJSONObject(0)?.optString("name")
                                entry(d, date, isMovie = false, label = "S$s E$e" + (network?.let { " · $it" } ?: ""),
                                    premiere = e == 1, network = network, episode = e)
                            }
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                }
            }.awaitAll().flatten()
        }
        (movies.await() + shows.await()).distinctBy { it.item.key + it.dateIso }.sortedBy { it.sortKey }
    }

    private fun entry(o: JSONObject, dateIso: String, isMovie: Boolean, label: String, premiere: Boolean, network: String?, episode: Int = 0): AniDramaScheduleEntry? {
        val id = o.optInt("id").takeIf { it > 0 } ?: return null
        val title = (if (isMovie) o.optString("title") else o.optString("name")).ifBlank { return null }
        val poster = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { "${IMG}w342$it" }
        val backdrop = o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }?.let { "${IMG}w780$it" }
        val item = AniDramaItem(
            key = "tmdb-${if (isMovie) "movie" else "tv"}-$id",
            title = title, poster = poster, backdrop = backdrop,
            source = AniDramaSource.Tmdb(id, isMovie = isMovie),
            caption = label,
            matchIds = setOf("tmdb:$id"),
            groupDate = dateIso,
        )
        val weekday = AniDramaTime.weekdayOfIso(dateIso) ?: 0
        val noon = AniDramaTime.localStartOfDayMs(dateIso) + 12 * 60 * 60 * 1000L
        return AniDramaScheduleEntry(
            item = item, weekday = weekday, dateIso = dateIso, episode = episode, isPremiere = premiere,
            airEpochMs = noon, network = network, timeLabel = null, episodeLabel = label, sortKey = noon,
        )
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}

// ------------------------------------------------------------------ reminders

/**
 * Release reminders on the TV: pick the bell on a calendar entry. A TV can't buzz you like a phone,
 * so the day it airs you get a "New today" notice when you open the app.
 */
internal object MugiReminders {
    private const val PREFS = "mugiverse_reminders"
    data class Reminder(
        val key: String, val title: String, val dateIso: String, val label: String,
        /** Title page to open (empty on reminders saved before this). */
        val id: String = "", val type: String = "series", val poster: String? = null,
    )

    val state = MutableStateFlow<Map<String, Reminder>>(emptyMap())
    @Volatile private var loaded = false

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun id(e: AniDramaScheduleEntry) = e.item.key + "@" + e.dateIso + "#" + e.episode

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val today = AniDramaTime.todayIso()
        state.value = runCatching {
            val a = JSONArray(prefs(c).getString("list", "[]"))
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Reminder(it.getString("key"), it.getString("title"), it.getString("date"), it.optString("label"),
                    it.optString("id"), it.optString("type", "series"), it.optString("poster").takeIf { p -> p.isNotBlank() })
            }.filter { it.dateIso >= AniDramaTime.addDays(today, -1) } // old ones drop off
                .associateBy { it.key }
        }.getOrDefault(emptyMap())
    }

    private fun save(c: Context) {
        val a = JSONArray()
        state.value.values.forEach {
            a.put(JSONObject().put("key", it.key).put("title", it.title).put("date", it.dateIso).put("label", it.label)
                .put("id", it.id).put("type", it.type).put("poster", it.poster ?: ""))
        }
        prefs(c).edit().putString("list", a.toString()).apply()
    }

    fun isOn(e: AniDramaScheduleEntry) = id(e) in state.value

    fun toggle(c: Context, e: AniDramaScheduleEntry) {
        load(c)
        val k = id(e)
        state.value = if (k in state.value) state.value - k
        else {
            val target = e.item.target(emptyList())
            state.value + (k to Reminder(k, e.item.title, e.dateIso, e.episodeLabel, target.id, target.type, e.item.poster))
        }
        save(c)
    }

    /** Reminders from today on, for the Home "Coming up" row (soonest first). */
    fun comingUp(c: Context): List<com.nuvio.tv.domain.model.MetaPreview> {
        load(c)
        val today = AniDramaTime.todayIso()
        val es = com.nuvio.tv.fenrir.SpanishApp.enabled || com.nuvio.tv.fenrir.FenrirSpanishMode.enabled.value
        return state.value.values.filter { it.id.isNotBlank() && it.dateIso >= today }
            .sortedBy { it.dateIso }.distinctBy { it.id }
            .map { r ->
                val whenText = if (r.dateIso == today) (if (es) "Hoy" else "Today") else AniDramaTime.shortDayLabel(r.dateIso)
                com.nuvio.tv.domain.model.MetaPreview(
                    id = r.id,
                    type = com.nuvio.tv.domain.model.ContentType.fromString(r.type),
                    rawType = r.type,
                    name = r.title,
                    poster = r.poster,
                    posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
                    background = null,
                    logo = null,
                    description = null,
                    releaseInfo = "🔔 " + listOf(r.label, whenText).filter { it.isNotBlank() }.joinToString(" · "),
                    imdbRating = null,
                    genres = emptyList(),
                    rawPosterUrl = r.poster,
                )
            }
    }

    /** Once a day, the reminders for today, as one line ("New today: X, Y"). */
    fun todayNotice(c: Context): String? {
        load(c)
        val today = AniDramaTime.todayIso()
        if (prefs(c).getString("shownDay", null) == today) return null
        val due = state.value.values.filter { it.dateIso == today }
        if (due.isEmpty()) return null
        prefs(c).edit().putString("shownDay", today).apply()
        val names = due.joinToString(", ") { it.title }
        val es = com.nuvio.tv.fenrir.SpanishApp.enabled || com.nuvio.tv.fenrir.FenrirSpanishMode.enabled.value
        return (if (es) "Hoy se estrena: " else "New today: ") + names
    }

    fun showTodayNotice(c: Context) {
        todayNotice(c)?.let { Toast.makeText(c, it, Toast.LENGTH_LONG).show() }
    }
}

/** The bell on a calendar row. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun MugiReminderBell(entry: AniDramaScheduleEntry) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MugiReminders.load(context) }
    val all by MugiReminders.state.collectAsState()
    val on = remember(all) { MugiReminders.isOn(entry) }
    // Only for today and later.
    if (entry.dateIso.isNotBlank() && entry.dateIso < AniDramaTime.todayIso()) return
    Surface(
        onClick = { MugiReminders.toggle(context, entry) },
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (on) com.nuvio.tv.fenrir.MugiDesign.AccentFill else Color.White.copy(alpha = 0.10f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (on) Icons.Default.NotificationsActive else Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            val es = com.nuvio.tv.fenrir.SpanishApp.enabled || com.nuvio.tv.fenrir.FenrirSpanishMode.enabled.value
            Text(if (on) (if (es) "Activo" else "On") else (if (es) "Avisar" else "Remind"), fontSize = 12.sp)
        }
    }
}

// ------------------------------------------------------------------ Continue row

/** One Continue entry for Ani-Drama. */
data class MugiAniDramaContinueItem(
    val id: String,
    val type: String,
    val title: String,
    val image: String?,
    val label: String,
    val progress: Float?,
)

/**
 * Which Continue watching titles are anime or Asian drama: anime ids (Kitsu, MAL, AniList),
 * titles played from a CloudStream source, and titles you opened from this tab.
 */
internal object MugiAniDramaOpened {
    private const val PREFS = "mugiverse_anidrama_opened"
    private val ids = MutableStateFlow<Set<String>?>(null)

    fun all(c: Context): Set<String> = ids.value ?: c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getStringSet("ids", emptySet()).orEmpty().toSet().also { ids.value = it }

    fun remember(c: Context, id: String) {
        val next = (all(c) + id).toList().takeLast(400).toSet()
        ids.value = next
        c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("ids", next).apply()
    }

    fun belongs(c: Context, id: String): Boolean {
        val lower = id.lowercase()
        return lower.startsWith("kitsu:") || lower.startsWith("mal:") || lower.startsWith("anilist:") ||
            com.nuvio.tv.fenrir.FenrirSourceHomePick.isCloudStreamId(id) || id in all(c)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun MugiAniDramaContinueRow(items: List<MugiAniDramaContinueItem>, onOpen: (MugiAniDramaContinueItem) -> Unit) {
    if (items.isEmpty()) return
    val es = com.nuvio.tv.fenrir.SpanishApp.enabled || com.nuvio.tv.fenrir.FenrirSpanishMode.enabled.value
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(if (es) "Continuar" else "Continue", fontSize = 16.sp, color = Color.White,
            modifier = Modifier.padding(start = AniDramaEdge, bottom = 8.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = AniDramaEdge),
        ) {
            items(items, key = { it.id }) { item ->
                Column(Modifier.width(220.dp)) {
                    Surface(
                        onClick = { onOpen(item) },
                        modifier = Modifier.fillMaxWidth().height(124.dp),
                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
                        colors = ClickableSurfaceDefaults.colors(containerColor = com.nuvio.tv.fenrir.MugiDesign.Surface, focusedContainerColor = com.nuvio.tv.fenrir.MugiDesign.Surface),
                        border = ClickableSurfaceDefaults.border(
                            focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = RoundedCornerShape(10.dp)),
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            item.image?.let { AsyncImage(model = it, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                            Box(Modifier.fillMaxWidth().height(44.dp).align(Alignment.BottomStart).background(Color(0x990B0B0F)))
                            Text(item.title, fontSize = 13.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 8.dp))
                        }
                    }
                    item.progress?.let { p ->
                        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2A2A33))) {
                            Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp).background(com.nuvio.tv.fenrir.MugiDesign.AccentFill))
                        }
                    }
                    Text(item.label, fontSize = 11.sp, color = com.nuvio.tv.fenrir.MugiDesign.Muted, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ search

/** Searches AniList (anime) and TMDB (dramas from the region, or movies and TV) by title. */
internal object MugiAniDramaSearch {
    private const val IMG = "https://image.tmdb.org/t/p/"

    suspend fun search(query: String, mode: String): List<AniDramaItem> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return runCatching {
            when (mode) {
                "anime" -> aniList(q)
                "kr" -> tmdb(q, "tv", "KR")
                "cn" -> tmdb(q, "tv", "CN")
                "jp" -> tmdb(q, "tv", "JP")
                else -> tmdb(q, "multi", null)
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun aniList(q: String): List<AniDramaItem> {
        val gql = "query(\$s:String){Page(perPage:30){media(search:\$s,type:ANIME,isAdult:false,sort:POPULARITY_DESC){id idMal format seasonYear title{romaji english} coverImage{large} bannerImage}}}"
        val body = JSONObject().put("query", gql).put("variables", JSONObject().put("s", q)).toString()
        val media = JSONObject(httpPostJson("https://graphql.anilist.co", body)).getJSONObject("data").getJSONObject("Page").getJSONArray("media")
        return (0 until media.length()).map { media.getJSONObject(it) }.map { m ->
            val t = m.getJSONObject("title")
            AniDramaItem(
                key = "anilist-${m.getInt("id")}",
                title = t.optString("english").takeIf { it.isNotBlank() && it != "null" } ?: t.optString("romaji"),
                poster = m.optJSONObject("coverImage")?.optString("large"),
                backdrop = m.optString("bannerImage").takeIf { it.isNotBlank() && it != "null" },
                source = AniDramaSource.AniList(m.getInt("id"), m.optInt("idMal").takeIf { it > 0 }, isMovie = m.optString("format") == "MOVIE"),
                year = m.optInt("seasonYear").takeIf { it > 0 }?.toString(),
            )
        }
    }

    private suspend fun tmdb(q: String, kind: String, country: String?): List<AniDramaItem> {
        val j = JSONObject(httpGetText(buildTmdbUrl("search/$kind", AniDramaTmdb.apiKey(), mapOf("query" to q, "language" to AniDramaTmdb.language()))))
        val results = j.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).map { results.getJSONObject(it) }.mapNotNull { o ->
            val type = if (kind == "multi") o.optString("media_type") else kind
            if (type != "tv" && type != "movie") return@mapNotNull null
            if (country != null) {
                val origins = o.optJSONArray("origin_country")
                if (origins == null || (0 until origins.length()).none { origins.getString(it) == country }) return@mapNotNull null
            }
            val isMovie = type == "movie"
            val id = o.optInt("id")
            AniDramaItem(
                key = "tmdb-$type-$id",
                title = (if (isMovie) o.optString("title") else o.optString("name")).ifBlank { return@mapNotNull null },
                poster = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { "${IMG}w342$it" },
                backdrop = o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }?.let { "${IMG}w780$it" },
                source = AniDramaSource.Tmdb(id, isMovie = isMovie),
                year = (if (isMovie) o.optString("release_date") else o.optString("first_air_date")).take(4).ifBlank { null },
                matchIds = setOf("tmdb:$id"),
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun MugiAniDramaSearchButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = com.nuvio.tv.fenrir.MugiDesign.Surface.copy(alpha = 0.85f), focusedContainerColor = Color.White,
            contentColor = Color.White, focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            val es = com.nuvio.tv.fenrir.SpanishApp.enabled || com.nuvio.tv.fenrir.FenrirSpanishMode.enabled.value
            Text(if (es) "Buscar" else "Search", fontSize = 13.sp)
        }
    }
}

/** Full search panel: type with the remote's keyboard, results as posters. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun MugiAniDramaSearchPanel(mode: String, onOpen: (AniDramaItem) -> Unit, onClose: () -> Unit) {
    val es = com.nuvio.tv.fenrir.SpanishApp.enabled || com.nuvio.tv.fenrir.FenrirSpanishMode.enabled.value
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AniDramaItem>?>(emptyList()) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    LaunchedEffect(query, mode) {
        if (query.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(450) // wait for typing to pause
        results = null
        results = MugiAniDramaSearch.search(query, mode)
    }
    androidx.activity.compose.BackHandler { onClose() }
    Column(Modifier.fillMaxSize().background(com.nuvio.tv.fenrir.MugiDesign.Background).padding(horizontal = AniDramaEdge, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, contentDescription = null, tint = com.nuvio.tv.fenrir.MugiDesign.Accent, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(com.nuvio.tv.fenrir.MugiDesign.Surface).padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                if (query.isEmpty()) {
                    Text(
                        when (mode) {
                            "anime" -> if (es) "Buscar anime" else "Search anime"
                            "kr", "cn", "jp" -> if (es) "Buscar doramas" else "Search dramas"
                            else -> if (es) "Buscar películas y series" else "Search movies and TV"
                        },
                        fontSize = 18.sp, color = com.nuvio.tv.fenrir.MugiDesign.Muted,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                    cursorBrush = SolidColor(com.nuvio.tv.fenrir.MugiDesign.AccentFill),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { }),
                    modifier = Modifier.fillMaxWidth().focusRequester(field),
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        when (val list = results) {
            null -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            else -> if (list.isEmpty() && query.trim().length >= 2) {
                Text(if (es) "Sin resultados." else "No results.", fontSize = 15.sp, color = com.nuvio.tv.fenrir.MugiDesign.Muted)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(130.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(list, key = { it.key }) { item ->
                        Column {
                            Surface(
                                onClick = { onOpen(item) },
                                modifier = Modifier.fillMaxWidth().height(190.dp),
                                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
                                colors = ClickableSurfaceDefaults.colors(containerColor = com.nuvio.tv.fenrir.MugiDesign.Surface, focusedContainerColor = com.nuvio.tv.fenrir.MugiDesign.Surface),
                                border = ClickableSurfaceDefaults.border(
                                    focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = RoundedCornerShape(10.dp)),
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                            ) {
                                item.poster?.let { AsyncImage(model = it, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                            }
                            Text(item.title, fontSize = 12.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            item.year?.let { Text(it, fontSize = 11.sp, color = com.nuvio.tv.fenrir.MugiDesign.Muted) }
                        }
                    }
                }
            }
        }
    }
}
