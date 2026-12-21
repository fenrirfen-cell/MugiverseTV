package com.nuvio.tv.fenrir

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.anidrama.AniDramaTmdb
import com.nuvio.tv.ui.screens.anidrama.buildTmdbUrl
import com.nuvio.tv.ui.screens.anidrama.httpGetText
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URLEncoder

/**
 * MugiVerse (from the phone app's Story Memory): "Previously…" and "Characters" for a TV show,
 * only up to where you are. Nothing after the furthest episode you watched can appear.
 *
 * - Previously: TMDB episode summaries of the last episode, last 3, or this season so far.
 * - Characters: series regulars of seasons you finished, plus the guest roles of episodes you
 *   watched; first meeting only. Actors appear only as "Played by", never as the portrait.
 *   Portraits come from Wikidata (fictional characters' own free images, never actor photos);
 *   others keep a letter.
 *
 * Not yet on TV: anime and movie collections, the Knowledge Base's canon/filler marks, and
 * "show all characters". Hook: one button in Nuvio's HeroSection action row (series you've started).
 */
object MugiStoryMemory {

    data class Episode(val season: Int, val episode: Int, val name: String, val overview: String?)
    data class Character(val name: String, val actor: String?, val metAt: String, val portrait: String?)
    data class Memory(val boundary: Pair<Int, Int>, val episodes: List<Episode>, val characters: List<Character>)

    enum class Scope(val en: String, val es: String) {
        LAST("Last episode", "Último episodio"),
        LAST3("Last 3", "Últimos 3"),
        SEASON("This season so far", "Esta temporada"),
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun watchProgress(): WatchProgressRepository
    }

    /** Episodes your history confirms you watched (marked watched, or played to the end). */
    suspend fun watchedEpisodes(context: Context, contentId: String): Set<Pair<Int, Int>> {
        val repo = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).watchProgress()
        val played = withTimeoutOrNull(2_000) { repo.getAllEpisodeProgress(contentId).first() }.orEmpty()
            .filterValues { it.isCompleted() }.keys
        val marked = withTimeoutOrNull(2_000) { repo.watchedItems.first() }.orEmpty()
            .filter { it.contentId == contentId && it.season != null && it.episode != null }
            .map { it.season!! to it.episode!! }
        return (played + marked).filter { it.first > 0 }.toSet()
    }

    /** The furthest regular episode you've watched (specials don't move it). */
    fun boundary(watched: Set<Pair<Int, Int>>): Pair<Int, Int>? =
        watched.filter { it.first > 0 }.maxWithOrNull(compareBy({ it.first }, { it.second }))

    fun recap(episodes: List<Episode>, scope: Scope, b: Pair<Int, Int>): List<Episode> = when (scope) {
        Scope.LAST -> episodes.takeLast(1)
        Scope.LAST3 -> episodes.takeLast(3)
        Scope.SEASON -> episodes.filter { it.season == b.first }
    }

    suspend fun load(context: Context, meta: Meta): Memory? = coroutineScope {
        if (BuildConfig.TMDB_API_KEY.isBlank()) return@coroutineScope null
        val watched = watchedEpisodes(context, meta.id)
        val b = boundary(watched) ?: return@coroutineScope null
        val key = AniDramaTmdb.apiKey()
        val language = AniDramaTmdb.language()
        val tmdbId = tmdbTvId(meta) ?: return@coroutineScope null

        // Seasons 1..boundary season, fetched together; only episodes up to the boundary are kept.
        val seasons = (1..b.first).map { s ->
            async {
                runCatching {
                    JSONObject(httpGetText(buildTmdbUrl("tv/$tmdbId/season/$s", key, mapOf("language" to language, "append_to_response" to "credits"))))
                }.getOrNull()
            }
        }.awaitAll()

        val episodes = mutableListOf<Episode>()
        val met = LinkedHashMap<String, Character>() // name key → first meeting
        fun meet(name: String, actor: String?, at: String) {
            val k = nameKey(name)
            if (k.isBlank() || k in met) return
            met[k] = Character(name, actor, at, null)
        }

        seasons.forEachIndexed { index, json ->
            val season = index + 1
            json ?: return@forEachIndexed
            val eps = json.optJSONArray("episodes") ?: return@forEachIndexed
            for (i in 0 until eps.length()) {
                val e = eps.getJSONObject(i)
                val n = e.optInt("episode_number")
                val inside = season < b.first || (season == b.first && n <= b.second)
                if (!inside) continue
                episodes += Episode(season, n, e.optString("name"), e.optString("overview").ifBlank { null })
                // Guest roles only for episodes you watched (gaps stay gaps).
                if ((season to n) in watched) {
                    val guests = e.optJSONArray("guest_stars")
                    for (g in 0 until (guests?.length() ?: 0)) {
                        val o = guests!!.getJSONObject(g)
                        roles(o.optString("character")).forEach { meet(it, o.optString("name").ifBlank { null }, "S$season E$n") }
                    }
                }
            }
            // Series regulars: only of seasons you finished (the current season could introduce someone later).
            if (season < b.first) {
                val cast = json.optJSONObject("credits")?.optJSONArray("cast")
                for (c in 0 until (cast?.length() ?: 0)) {
                    val o = cast!!.getJSONObject(c)
                    roles(o.optString("character")).forEach { meet(it, o.optString("name").ifBlank { null }, "Season $season") }
                }
            }
        }
        if (episodes.isEmpty()) return@coroutineScope null

        val portraits = portraits(tmdbId)
        val characters = met.values.map { c -> c.copy(portrait = match(portraits, c.name)) }
        Memory(b, episodes.sortedWith(compareBy({ it.season }, { it.episode })), characters)
    }

    private suspend fun tmdbTvId(meta: Meta): Int? {
        val id = meta.id
        if (id.startsWith("tmdb:")) return id.removePrefix("tmdb:").substringBefore(':').toIntOrNull()
        val imdb = meta.imdbId ?: id.takeIf { it.startsWith("tt") }?.substringBefore(':') ?: return null
        return runCatching {
            JSONObject(httpGetText(buildTmdbUrl("find/$imdb", AniDramaTmdb.apiKey(), mapOf("external_source" to "imdb_id"))))
                .optJSONArray("tv_results")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }
        }.getOrNull()
    }

    /** "Walter White / Heisenberg (voice)" → the role names, without "(voice)", "Self" or "Himself". */
    private fun roles(character: String): List<String> =
        character.split('/').map { it.replace(Regex("\\(.*?\\)"), "").trim() }
            .filter { it.isNotBlank() && it.lowercase() !in setOf("self", "himself", "herself", "themselves") }

    fun nameKey(s: String): String = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    // ---- Wikidata portraits (same query as the phone)

    private suspend fun portraits(tmdbId: Int): Map<String, String> = runCatching {
        val q = """
            SELECT ?char ?charLabel ?image WHERE {
              ?work wdt:P4983 "$tmdbId" .
              { ?work wdt:P674 ?char } UNION { ?char wdt:P1441 ?work }
              ?char wdt:P18 ?image .
              ?char wdt:P31/wdt:P279* wd:Q95074 .
              FILTER NOT EXISTS { ?char wdt:P31 wd:Q5 }
              FILTER NOT EXISTS { ?person wdt:P18 ?image ; wdt:P31 wd:Q5 }
              SERVICE wikibase:label { bd:serviceParam wikibase:language "en". }
            } LIMIT 300
        """.trimIndent()
        val text = withTimeoutOrNull(10_000) {
            httpGetText("https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(q, "UTF-8"))
        } ?: return emptyMap()
        val rows = JSONObject(text).getJSONObject("results").getJSONArray("bindings")
        val out = LinkedHashMap<String, String>()
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            val name = o.optJSONObject("charLabel")?.optString("value") ?: continue
            val image = o.optJSONObject("image")?.optString("value") ?: continue
            if (Regex("Q\\d+").matches(name)) continue // unlabelled item: no name to match
            val url = image.replace("http://", "https://") + (if ('?' in image) "&" else "?") + "width=300"
            out.putIfAbsent(nameKey(name), url)
        }
        out
    }.getOrDefault(emptyMap())

    /** Same name, or the credit's full name containing the Wikidata name as whole words (only within this show). */
    private fun match(portraits: Map<String, String>, character: String): String? {
        val k = nameKey(character)
        portraits[k]?.let { return it }
        val words = k.split(' ').toSet()
        return portraits.entries.filter { (pk, _) -> pk.split(' ').let { it.size >= 2 && words.containsAll(it) } }
            .singleOrNull()?.value
    }

    // ---- UI

    /** "Previously…" button in the title page's action row (TV shows only; it hides itself when there's no history). */
    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Button(meta: Meta, onFocused: () -> Unit = {}) {
        if (meta.rawType != "series" && meta.rawType != "tv") return
        val context = LocalContext.current
        var hasHistory by remember(meta.id) { mutableStateOf(false) }
        LaunchedEffect(meta.id) { hasHistory = boundary(watchedEpisodes(context, meta.id)) != null }
        if (!hasHistory) return
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        var open by remember { mutableStateOf(false) }
        Surface(
            onClick = { open = true },
            modifier = Modifier.onFocusChanged { if (it.isFocused) onFocused() },
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = com.nuvio.tv.fenrir.MugiDesign.Surface.copy(alpha = 0.85f),
                focusedContainerColor = Color.White,
                contentColor = Color.White,
                focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, com.nuvio.tv.fenrir.MugiDesign.Rim), shape = CircleShape),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Text(
                if (spanish) "Anteriormente…" else "Previously…",
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
        if (open) Sheet(meta, spanish, onDismiss = { open = false })
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Sheet(meta: Meta, spanish: Boolean, onDismiss: () -> Unit) {
        val context = LocalContext.current
        var memory by remember(meta.id) { mutableStateOf<Memory?>(null) }
        var loaded by remember(meta.id) { mutableStateOf(false) }
        LaunchedEffect(meta.id) { memory = load(context, meta); loaded = true }
        var scope by remember { mutableStateOf(Scope.LAST3) }
        val b = memory?.boundary
        NuvioDialog(
            onDismiss = onDismiss,
            title = if (spanish) "Anteriormente…" else "Previously…",
            subtitle = b?.let {
                if (spanish) "Hasta T${it.first} E${it.second} · sin spoilers más allá de tu progreso"
                else "Up to S${it.first} E${it.second} · spoiler-free past your progress"
            },
            width = 760.dp,
        ) {
            val m = memory
            when {
                !loaded -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                m == null -> Text(
                    if (spanish) "No hay resumen para esta serie todavía." else "No recap for this show yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary,
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "scopes") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Scope.entries.forEach { s -> Chip(if (spanish) s.es else s.en, s == scope) { scope = s } }
                        }
                    }
                    items(recap(m.episodes, scope, m.boundary), key = { "ep_${it.season}_${it.episode}" }) { ep ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.06f)).padding(12.dp)
                        ) {
                            Text("S${ep.season} E${ep.episode} · ${ep.name}", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                ep.overview ?: if (spanish) "Sin resumen." else "No summary.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NuvioTheme.colors.TextSecondary,
                            )
                        }
                    }
                    if (m.characters.isNotEmpty()) {
                        item(key = "chars_title") {
                            Text(
                                if (spanish) "Personajes" else "Characters",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        item(key = "chars") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                items(m.characters, key = { nameKey(it.name) }) { c -> CharacterCard(c, spanish) }
                            }
                        }
                        item(key = "chars_note") {
                            Text(
                                if (spanish) "Los personajes que aún no conoces quedan ocultos." else "Characters you haven't met yet stay hidden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NuvioTheme.colors.TextSecondary,
                            )
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                focusedContainerColor = Color.White,
                contentColor = Color.White,
                focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        ) {
            Text(label, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun CharacterCard(c: Character, spanish: Boolean) {
        // Focusable so the remote can move along the row.
        Surface(
            onClick = {},
            modifier = Modifier.width(96.dp),
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                focusedContainerColor = Color.White.copy(alpha = 0.12f),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(Color(0xFF2B2B38)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(c.name.take(1).uppercase(), fontSize = 24.sp)
                    if (c.portrait != null) {
                        AsyncImage(
                            model = c.portrait,
                            contentDescription = c.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp).clip(CircleShape),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(c.name, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                c.actor?.let {
                    Text(
                        (if (spanish) "Interpretado por " else "Played by ") + it,
                        fontSize = 10.sp,
                        color = NuvioTheme.colors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
                Text(c.metAt, fontSize = 10.sp, color = NuvioTheme.colors.TextSecondary)
            }
        }
    }
}
