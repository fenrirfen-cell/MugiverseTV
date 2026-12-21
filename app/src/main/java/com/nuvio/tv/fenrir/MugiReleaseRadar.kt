package com.nuvio.tv.fenrir

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Radar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.nuvio.tv.ui.screens.anidrama.AniDramaTmdb
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * MugiVerse (from the phone app): Release Radar, for the shows and movies you follow.
 * - Available now: released in the last 21 days, with the official service in your country if TMDB knows one.
 * - Coming up: next episodes and movie releases with a date, soonest first.
 * - Announced: in production with no date yet.
 * Dates are TMDB release dates, not streaming dates. Same follows as Home's Coming up row.
 */
object MugiReleaseRadar {
    private const val NEW_DAYS = 21L

    enum class Kind { NOW, UPCOMING, ANNOUNCED }

    data class Entry(
        val id: String,
        val type: String,
        val title: String,
        val detail: String,
        val kind: Kind,
        val date: LocalDate?,
        val service: String?,
        val poster: String?,
        val backdrop: String?,
    )

    suspend fun load(context: Context): List<Entry> = coroutineScope {
        if (BuildConfig.TMDB_API_KEY.isBlank()) return@coroutineScope emptyList()
        val follows = MugiFollow.followed(context)
        val today = LocalDate.now()
        val language = AniDramaTmdb.language()
        follows.map { f ->
            async { withTimeoutOrNull(20_000) { runCatching { entry(f, today, language) }.getOrNull() } }
        }.awaitAll().filterNotNull()
    }

    private suspend fun entry(f: MugiFollow.Followed, today: LocalDate, language: String): Entry? {
        val isMovie = f.type == "movie"
        val id = MugiTmdb.id(f.id, f.imdbId, isMovie) ?: return null
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        val j = JSONObject(MugiTmdb.get("${if (isMovie) "movie" else "tv"}/$id", mapOf("language" to language)))
        val poster = f.poster ?: j.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w342$it" }
        val backdrop = j.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w780$it" }
        fun make(detail: String, kind: Kind, date: LocalDate?, service: String? = null) =
            Entry(f.id, f.type, f.name, detail, kind, date, service, poster, backdrop)

        val status = j.optString("status")
        if (isMovie) {
            val d = parse(j.optString("release_date"))
            val movie = if (spanish) "Película" else "Movie"
            return when {
                d == null -> if (status != "Released" && status != "Canceled") make(movie, Kind.ANNOUNCED, null) else null
                d.isAfter(today) -> make(movie, Kind.UPCOMING, d)
                ChronoUnit.DAYS.between(d, today) <= NEW_DAYS -> make(movie, Kind.NOW, d, service(id, true))
                else -> null
            }
        }
        val last = j.optJSONObject("last_episode_to_air")
        val next = j.optJSONObject("next_episode_to_air")
        val lastDate = last?.let { parse(it.optString("air_date")) }
        val nextDate = next?.let { parse(it.optString("air_date")) }
        fun label(o: JSONObject): String {
            val s = o.optInt("season_number"); val e = o.optInt("episode_number")
            return if (e == 1) (if (spanish) "Estreno de la temporada $s" else "Season $s premiere") else "S$s E$e"
        }
        return when {
            lastDate != null && ChronoUnit.DAYS.between(lastDate, today) in 0..NEW_DAYS ->
                make(label(last), Kind.NOW, lastDate, service(id, false))
            nextDate != null -> make(label(next), Kind.UPCOMING, nextDate)
            status == "In Production" || status == "Planned" ->
                make(if (spanish) "Nueva temporada" else "New season", Kind.ANNOUNCED, null)
            else -> null
        }
    }

    /** The first official streaming service in your country (TMDB / JustWatch), if any. */
    private suspend fun service(tmdbId: Int, isMovie: Boolean): String? = runCatching {
        val r = JSONObject(MugiTmdb.get("${if (isMovie) "movie" else "tv"}/$tmdbId/watch/providers"))
            .optJSONObject("results")?.optJSONObject(MugiWhereToWatch.region()) ?: return null
        (r.optJSONArray("flatrate") ?: r.optJSONArray("free") ?: r.optJSONArray("ads"))
            ?.optJSONObject(0)?.optString("provider_name")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun parse(s: String?): LocalDate? =
        s?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

    // ---- UI

    private val Bg = com.nuvio.tv.fenrir.MugiDesign.Background
    private val CardBg = com.nuvio.tv.fenrir.MugiDesign.Background
    private val Muted = Color(0xFFA7A7B2)
    private val Accent = com.nuvio.tv.fenrir.MugiDesign.Accent

    @Composable
    fun Screen(onOpen: (id: String, type: String) -> Unit) {
        val context = LocalContext.current
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        var entries by remember { mutableStateOf<List<Entry>?>(null) }
        LaunchedEffect(Unit) { entries = load(context) }
        val today = LocalDate.now()
        val locale = if (spanish) Locale.forLanguageTag("es") else Locale.getDefault()

        LazyColumn(
            modifier = Modifier.fillMaxSize().background(Bg),
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Radar, contentDescription = null, tint = Accent, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(if (spanish) "Radar de estrenos" else "Release Radar", fontSize = 28.sp, color = Color.White, modifier = Modifier.weight(1f))
                    val n = MugiFollow.followed(context).size
                    Text(if (spanish) "$n títulos que sigues" else "$n titles you follow", fontSize = 14.sp, color = Muted)
                }
            }
            val list = entries
            when {
                list == null -> item(key = "loading") { Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                list.isEmpty() -> item(key = "empty") {
                    Text(
                        if (spanish) "Sigue series y películas (botón Seguir en su página) para verlas aquí."
                        else "Follow shows and movies (the Follow button on their page) to see them here.",
                        fontSize = 16.sp, color = Muted,
                    )
                }
                else -> {
                    val now = list.filter { it.kind == Kind.NOW }.sortedByDescending { it.date }
                    val upcoming = list.filter { it.kind == Kind.UPCOMING }.sortedBy { it.date }
                    val announced = list.filter { it.kind == Kind.ANNOUNCED }.sortedBy { it.title }
                    if (now.isNotEmpty()) {
                        item(key = "now_title") { Section(if (spanish) "Ya disponible" else "Available now") }
                        item(key = "now") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                items(now, key = { "now_" + it.id }) { e ->
                                    val ago = e.date?.let { ChronoUnit.DAYS.between(it, today) } ?: 0
                                    val agoText = when (ago) {
                                        0L -> if (spanish) "hoy" else "today"
                                        1L -> if (spanish) "ayer" else "yesterday"
                                        else -> if (spanish) "hace $ago días" else "$ago days ago"
                                    }
                                    WideCard(e, listOfNotNull(e.detail, e.service).joinToString(" · "), agoText) { onOpen(e.id, e.type) }
                                }
                            }
                        }
                    }
                    if (upcoming.isNotEmpty()) {
                        item(key = "up_title") { Section(if (spanish) "Próximamente" else "Coming up") }
                        items(upcoming, key = { "up_" + it.id }) { e ->
                            val days = e.date?.let { ChronoUnit.DAYS.between(today, it) } ?: 0
                            EntryRow(e, e.date?.format(DateTimeFormatter.ofPattern("MMM d", locale)) ?: "",
                                if (spanish) "en $days días" else "in $days days", Color.White) { onOpen(e.id, e.type) }
                        }
                    }
                    if (announced.isNotEmpty()) {
                        item(key = "ann_title") { Section(if (spanish) "Anunciado" else "Announced") }
                        items(announced, key = { "ann_" + it.id }) { e ->
                            EntryRow(e, if (spanish) "Anunciado" else "Announced", if (spanish) "sin fecha" else "no date yet",
                                Color(0xFFEF9F27)) { onOpen(e.id, e.type) }
                        }
                    }
                    item(key = "credit") {
                        Text(
                            if (spanish) "Fechas de estreno de TMDB, no de streaming · Datos de streaming de JustWatch"
                            else "Release dates from TMDB, not streaming dates · Streaming data from JustWatch",
                            fontSize = 12.sp, color = Muted,
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun Section(title: String) {
        Text(title, fontSize = 18.sp, color = Color.White, modifier = Modifier.padding(top = 8.dp))
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun WideCard(e: Entry, line: String, ago: String, onClick: () -> Unit) {
        Surface(
            onClick = onClick,
            modifier = Modifier.width(300.dp),
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = CardBg, focusedContainerColor = CardBg),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = RoundedCornerShape(12.dp)),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        ) {
            Column {
                Box(Modifier.fillMaxWidth().height(169.dp).background(com.nuvio.tv.fenrir.MugiDesign.Surface)) {
                    AsyncImage(
                        model = e.backdrop ?: e.poster,
                        contentDescription = e.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Text(
                        if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) "NUEVO" else "NEW",
                        fontSize = 11.sp, color = com.nuvio.tv.fenrir.MugiDesign.Ink,
                        modifier = Modifier.padding(8.dp).clip(RoundedCornerShape(4.dp)).background(Accent)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Column(Modifier.padding(12.dp)) {
                    Text(e.title, fontSize = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(line, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ago, fontSize = 12.sp, color = Muted)
                }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun EntryRow(e: Entry, whenText: String, sub: String, whenColor: Color, onClick: () -> Unit) {
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = CardBg, focusedContainerColor = Color(0xFF22222B)),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = RoundedCornerShape(12.dp)),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        ) {
            androidx.compose.foundation.layout.Row(
                Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = e.poster,
                    contentDescription = e.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 48.dp, height = 72.dp).clip(RoundedCornerShape(6.dp)).background(com.nuvio.tv.fenrir.MugiDesign.Surface),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.title, fontSize = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(e.detail, fontSize = 13.sp, color = Muted)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(whenText, fontSize = 16.sp, color = whenColor)
                    Text(sub, fontSize = 12.sp, color = Muted)
                }
            }
        }
    }
}
