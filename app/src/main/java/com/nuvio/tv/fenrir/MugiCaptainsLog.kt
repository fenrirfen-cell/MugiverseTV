package com.nuvio.tv.fenrir

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.components.LoadingIndicator
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * MugiVerse (from the phone app): Captain's Log, your viewing in numbers for this profile, with
 * Media DNA (genre shares, when you watch). Uses only history already on this TV; nothing is sent.
 *
 * Watched time is added up from saved playback progress (a finished title counts its full length),
 * so it is "about": the TV has no separate player log like the phone.
 */
object MugiCaptainsLog {

    enum class Period(val en: String, val es: String, val days: Int?) {
        WEEK("Week", "Semana", 7), MONTH("Month", "Mes", 30), YEAR("Year", "Año", 365), ALL("All", "Todo", null)
    }

    data class Share(val label: String, val percent: Int, val color: Color)
    data class Stats(
        val watchedMinutes: Long,
        val episodes: Int,
        val shows: Int,
        val moviesFinished: Int,
        val moviesUnfinished: Int,
        val streak: Int,
        val bestStreak: Int,
        val trendPercent: Int?,
        val genres: List<Share>,
        val genreCoverage: Pair<Int, Int>,
        val dayparts: List<Pair<String, Int>>, // label → percent
        val weekendPercent: Int?,
        val events: Int,
    )

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun watchProgress(): WatchProgressRepository
        fun library(): LibraryRepository
    }

    private val RING = listOf(com.nuvio.tv.fenrir.MugiDesign.AccentFill, Color(0xFF7F77DD), Color(0xFF1D9E75), Color(0xFFEF9F27))
    private val OTHER = Color(0xFF55555F)

    private data class Event(val id: String, val at: Long)

    fun compute(
        progress: List<WatchProgress>,
        watched: List<WatchedItem>,
        library: List<LibraryEntry>,
        period: Period,
        spanish: Boolean,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Stats {
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        val from = period.days?.let { today.minusDays(it - 1L) }
        fun inRange(ms: Long) = ms > 0 && (from == null || !day(ms).isBefore(from))

        val p = progress.filter { inRange(it.lastWatched) }
        val w = watched.filter { inRange(it.watchedAt) }
        val events = p.map { Event(it.contentId, it.lastWatched) } + w.map { Event(it.contentId, it.watchedAt) }

        val minutes = p.sumOf { (if (it.isCompleted() && it.duration > 0) it.duration else it.position).coerceAtLeast(0) } / 60_000

        val episodeKeys = (p.filter { it.season != null && it.isCompleted() }.map { "${it.contentId}:${it.season}:${it.episode}" } +
            w.filter { it.season != null }.map { "${it.contentId}:${it.season}:${it.episode}" }).toSet()
        val shows = (p.filter { it.season != null }.map { it.contentId } + w.filter { it.season != null }.map { it.contentId }).toSet().size
        val moviesDone = (p.filter { it.contentType == "movie" && it.isCompleted() }.map { it.contentId } +
            w.filter { it.contentType == "movie" }.map { it.contentId }).toSet()
        val moviesUnfinished = p.filter { it.contentType == "movie" && !it.isCompleted() && it.contentId !in moviesDone }
            .map { it.contentId }.toSet().size

        // Streaks: consecutive days with anything watched (all history, not just the period).
        val allDays = (progress.map { it.lastWatched } + watched.map { it.watchedAt }).filter { it > 0 }.map(::day).toSortedSet()
        var streak = 0
        var d = if (today in allDays) today else today.minusDays(1)
        while (d in allDays) { streak++; d = d.minusDays(1) }
        var best = 0; var run = 0; var prev: LocalDate? = null
        allDays.forEach { x -> run = if (prev?.plusDays(1) == x) run + 1 else 1; best = maxOf(best, run); prev = x }

        // Trend: events in this period vs the same length just before.
        val trend = period.days?.let { n ->
            val prevFrom = from!!.minusDays(n.toLong())
            val before = (progress.map { it.lastWatched } + watched.map { it.watchedAt })
                .count { it > 0 && day(it).let { x -> !x.isBefore(prevFrom) && x.isBefore(from) } }
            if (before == 0) null else ((events.size - before) * 100) / before
        }

        // Media DNA: genres from My list entries of the titles you watched (titles without genre data aren't guessed).
        val genresById = library.associate { it.id to it.genres }
        val titles = events.map { it.id }.toSet()
        val known = titles.filter { !genresById[it].isNullOrEmpty() }
        val counts = known.flatMap { genresById[it].orEmpty().take(2) }.groupingBy { it }.eachCount()
        val total = counts.values.sum().coerceAtLeast(1)
        val sorted = counts.entries.sortedByDescending { it.value }
        val head = sorted.take(3).mapIndexed { i, e -> Share(e.key, e.value * 100 / total, RING[i]) }
        val rest = sorted.drop(3).sumOf { it.value }
        val genres = if (rest > 0) head + Share(if (spanish) "Otros" else "Other", rest * 100 / total, OTHER) else head

        // When you watch.
        val hours = events.map { Instant.ofEpochMilli(it.at).atZone(zone).hour }
        val labels = if (spanish) listOf("Mañana", "Tarde", "Noche", "Madrugada") else listOf("Morning", "Afternoon", "Evening", "Night")
        val buckets = IntArray(4)
        hours.forEach { h -> buckets[when (h) { in 5..11 -> 0; in 12..16 -> 1; in 17..22 -> 2; else -> 3 }]++ }
        val n = hours.size.coerceAtLeast(1)
        val dayparts = labels.mapIndexed { i, l -> l to buckets[i] * 100 / n }
        val weekend = if (events.isEmpty()) null else events.count {
            day(it.at).dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        } * 100 / events.size

        return Stats(minutes, episodeKeys.size, shows, moviesDone.size, moviesUnfinished, streak, best, trend,
            genres, known.size to titles.size, dayparts, weekend, events.size)
    }

    suspend fun load(context: Context, period: Period, spanish: Boolean): Stats {
        val deps = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java)
        val progress = withTimeoutOrNull(3_000) { deps.watchProgress().allProgress.first() }.orEmpty()
        val watched = withTimeoutOrNull(3_000) { deps.watchProgress().watchedItems.first() }.orEmpty()
        val library = withTimeoutOrNull(3_000) { deps.library().libraryItems.first() }.orEmpty()
        return compute(progress, watched, library, period, spanish)
    }

    // ---- UI

    private val Bg = com.nuvio.tv.fenrir.MugiDesign.Background
    private val CardBg = com.nuvio.tv.fenrir.MugiDesign.Background
    private val CardLine = com.nuvio.tv.fenrir.MugiDesign.Surface
    private val Muted = Color(0xFFA7A7B2)
    private val Accent = com.nuvio.tv.fenrir.MugiDesign.Accent

    @Composable
    fun Screen() {
        val context = LocalContext.current
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        var period by remember { mutableStateOf(Period.WEEK) }
        var stats by remember { mutableStateOf<Stats?>(null) }
        LaunchedEffect(period) { stats = null; stats = load(context, period, spanish) }

        LazyColumn(
            modifier = Modifier.fillMaxSize().background(Bg),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 56.dp, vertical = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Explore, contentDescription = null, tint = Accent, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (spanish) "Bitácora del capitán" else "Captain's Log", fontSize = 28.sp, color = Color.White)
                        Text(
                            when (period) {
                                Period.WEEK -> if (spanish) "Últimos 7 días" else "Last 7 days"
                                Period.MONTH -> if (spanish) "Últimos 30 días" else "Last 30 days"
                                Period.YEAR -> if (spanish) "Último año" else "Last 12 months"
                                Period.ALL -> if (spanish) "Desde el principio" else "All time"
                            },
                            fontSize = 14.sp, color = Muted,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Period.entries.forEach { p -> Tab(if (spanish) p.es else p.en, p == period) { period = p } }
                    }
                }
            }
            val s = stats
            if (s == null) {
                item(key = "loading") { Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
            } else if (s.events == 0) {
                item(key = "empty") {
                    Text(
                        if (spanish) "Nada visto en este periodo todavía." else "Nothing watched in this period yet.",
                        fontSize = 16.sp, color = Muted,
                    )
                }
            } else {
                item(key = "tiles") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        val h = s.watchedMinutes / 60; val m = s.watchedMinutes % 60
                        StatCard(Icons.Default.AccessTime, if (spanish) "Visto" else "Watched", "≈ ${h}h ${m}m",
                            s.trendPercent?.let { t -> (if (t >= 0) "▲ " else "▼ ") + "${kotlin.math.abs(t)}% " + (if (spanish) "vs periodo anterior" else "vs the period before") }
                                ?: (if (spanish) "según tu progreso guardado" else "from your saved progress"),
                            highlight = s.trendPercent?.let { it >= 0 }, modifier = Modifier.weight(1f))
                        StatCard(Icons.Default.Tv, if (spanish) "Episodios" else "Episodes", "${s.episodes}",
                            if (spanish) "en ${s.shows} series" else "across ${s.shows} shows", modifier = Modifier.weight(1f))
                        StatCard(Icons.Default.Movie, if (spanish) "Películas terminadas" else "Movies finished", "${s.moviesFinished}",
                            if (s.moviesUnfinished > 0) (if (spanish) "${s.moviesUnfinished} a medias" else "${s.moviesUnfinished} left half-way") else " ",
                            modifier = Modifier.weight(1f))
                        StatCard(Icons.Default.LocalFireDepartment, if (spanish) "Racha" else "Streak",
                            if (spanish) "${s.streak} días" else "${s.streak} days",
                            (if (spanish) "mejor: " else "best: ") + s.bestStreak, modifier = Modifier.weight(1f))
                    }
                }
                item(key = "dna") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Card(Modifier.weight(1f)) {
                            Text("Media DNA", fontSize = 16.sp, color = Color.White)
                            Spacer(Modifier.height(10.dp))
                            if (s.genres.isEmpty()) {
                                Text(
                                    if (spanish) "Aún no hay géneros: añade a Mi lista lo que ves." else "No genres yet: titles on My list bring their genres.",
                                    fontSize = 13.sp, color = Muted,
                                )
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    GenreRing(s.genres, Modifier.size(120.dp))
                                    Spacer(Modifier.width(20.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        s.genres.forEach { g ->
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.size(10.dp).clip(CircleShape).background(g.color))
                                                Spacer(Modifier.width(8.dp))
                                                Text(g.label, fontSize = 14.sp, color = Color.White)
                                                Spacer(Modifier.width(6.dp))
                                                Text("${g.percent}%", fontSize = 13.sp, color = Muted)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    if (spanish) "Géneros conocidos de ${s.genreCoverage.first} de ${s.genreCoverage.second} títulos"
                                    else "Genres known for ${s.genreCoverage.first} of ${s.genreCoverage.second} titles",
                                    fontSize = 12.sp, color = Muted,
                                )
                            }
                        }
                        Card(Modifier.weight(1f)) {
                            Text(if (spanish) "Cuándo ves" else "When you watch", fontSize = 16.sp, color = Color.White)
                            Spacer(Modifier.height(12.dp))
                            val top = s.dayparts.maxOfOrNull { it.second } ?: 0
                            Row(
                                Modifier.fillMaxWidth().height(110.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                s.dayparts.forEach { (label, pct) ->
                                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Bottom) {
                                        Text("$pct%", fontSize = 11.sp, color = Muted)
                                        Box(
                                            Modifier.fillMaxWidth().height((70 * pct / 100f).coerceAtLeast(4f).dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (pct == top && pct > 0) Accent else Color(0xFF3A3A46))
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(label, fontSize = 12.sp, color = if (pct == top && pct > 0) Color.White else Muted)
                                    }
                                }
                            }
                            s.weekendPercent?.let {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    if (spanish) "$it% en fin de semana" else "$it% on weekends",
                                    fontSize = 12.sp, color = Muted,
                                )
                            }
                        }
                    }
                }
                item(key = "privacy") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = Muted, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (spanish) "Solo el historial de este perfil en esta TV · no se envía nada"
                            else "Only this profile's history on this TV · nothing is sent anywhere",
                            fontSize = 12.sp, color = Muted,
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
        Column(
            modifier.clip(RoundedCornerShape(14.dp)).background(CardBg)
                .border(1.dp, CardLine, RoundedCornerShape(14.dp)).padding(18.dp)
        ) { content() }
    }

    @Composable
    private fun StatCard(icon: ImageVector, label: String, value: String, sub: String, highlight: Boolean? = null, modifier: Modifier) {
        Card(modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = Muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, fontSize = 13.sp, color = Muted)
            }
            Spacer(Modifier.height(6.dp))
            Text(value, fontSize = 30.sp, color = Color.White)
            Text(
                sub, fontSize = 12.sp,
                color = when (highlight) { true -> Color(0xFF5DCAA5); false -> Color(0xFFF09595); null -> Muted },
            )
        }
    }

    @Composable
    private fun GenreRing(genres: List<Share>, modifier: Modifier) {
        Canvas(modifier) {
            val stroke = size.minDimension * 0.14f
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(CardLine, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            var start = -90f
            val sum = genres.sumOf { it.percent }.coerceAtLeast(1)
            genres.forEach { g ->
                val sweep = 360f * g.percent / sum
                drawArc(g.color, start, (sweep - 2f).coerceAtLeast(1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                start += sweep
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Tab(label: String, selected: Boolean, onClick: () -> Unit) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (selected) Color.White else Color(0xFF1C1C24),
                focusedContainerColor = if (selected) Color.White else Color(0xFF3A3A46),
                contentColor = if (selected) Bg else Color(0xFFCFCFD6),
                focusedContentColor = if (selected) Bg else Color.White,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        ) {
            Text(label, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp))
        }
    }
}
