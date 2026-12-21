package com.nuvio.tv.ui.screens.anidrama

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.SpanishApp
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/*
 * MugiVerse Discover: "Browse ▾" (Add-ons / Movies / TV / Anime / Asian Drama), illustrated genre
 * cards, and AniList's top of the season for anime. "Add-ons" is Nuvio's own Discover.
 */

enum class MugiBrowse(val en: String, val es: String) {
    ADDONS("Add-ons", "Add-ons"), MOVIES("Movies", "Películas"), TV("TV", "Series"),
    ANIME("Anime", "Anime"), ASIAN_DRAMA("Asian Drama", "Doramas");

    fun label(spanish: Boolean) = if (spanish) es else en
}

object MugiDiscoverPrefs {
    private const val PREFS = "mugiverse_discover"
    fun get(c: Context): MugiBrowse = runCatching {
        MugiBrowse.valueOf(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("browse", MugiBrowse.MOVIES.name)!!)
    }.getOrDefault(MugiBrowse.MOVIES)
    fun set(c: Context, b: MugiBrowse) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("browse", b.name).apply()
}

private data class MugiGenre(val key: String, val name: String, val tmdbId: Int? = null, val aniList: String? = null, val seasonTop: Boolean = false)

private object MugiDiscoverData {
    private const val IMG = "https://image.tmdb.org/t/p/"

    fun genres(kind: MugiBrowse, es: Boolean): List<MugiGenre> = when (kind) {
        MugiBrowse.MOVIES -> listOf(
            MugiGenre("pop", if (es) "Populares" else "Popular"),
            MugiGenre("28", if (es) "Acción" else "Action", 28), MugiGenre("35", if (es) "Comedia" else "Comedy", 35),
            MugiGenre("27", if (es) "Terror" else "Horror", 27), MugiGenre("10749", if (es) "Romance" else "Romance", 10749),
            MugiGenre("878", if (es) "Ciencia ficción" else "Sci-Fi", 878), MugiGenre("53", if (es) "Suspenso" else "Thriller", 53),
            MugiGenre("16", if (es) "Animación" else "Animation", 16), MugiGenre("10751", if (es) "Familia" else "Family", 10751),
            MugiGenre("18", if (es) "Drama" else "Drama", 18), MugiGenre("99", if (es) "Documental" else "Documentary", 99),
        )
        MugiBrowse.TV, MugiBrowse.ASIAN_DRAMA -> listOf(
            MugiGenre("pop", if (es) "Populares" else "Popular"),
            MugiGenre("18", "Drama", 18), MugiGenre("35", if (es) "Comedia" else "Comedy", 35),
            MugiGenre("10759", if (es) "Acción y aventura" else "Action & Adventure", 10759),
            MugiGenre("80", if (es) "Crimen" else "Crime", 80), MugiGenre("9648", if (es) "Misterio" else "Mystery", 9648),
            MugiGenre("10765", if (es) "Fantasía y ciencia ficción" else "Sci-Fi & Fantasy", 10765),
            MugiGenre("10751", if (es) "Familia" else "Family", 10751), MugiGenre("16", if (es) "Animación" else "Animation", 16),
        )
        MugiBrowse.ANIME -> listOf(
            MugiGenre("season", if (es) "Lo mejor de la temporada" else "Top this season", seasonTop = true),
            MugiGenre("Action", if (es) "Acción" else "Action", aniList = "Action"),
            MugiGenre("Romance", "Romance", aniList = "Romance"),
            MugiGenre("Comedy", if (es) "Comedia" else "Comedy", aniList = "Comedy"),
            MugiGenre("Fantasy", if (es) "Fantasía" else "Fantasy", aniList = "Fantasy"),
            MugiGenre("Slice of Life", if (es) "Vida cotidiana" else "Slice of Life", aniList = "Slice of Life"),
            MugiGenre("Sports", if (es) "Deportes" else "Sports", aniList = "Sports"),
            MugiGenre("Mystery", if (es) "Misterio" else "Mystery", aniList = "Mystery"),
            MugiGenre("Sci-Fi", if (es) "Ciencia ficción" else "Sci-Fi", aniList = "Sci-Fi"),
            MugiGenre("Horror", if (es) "Terror" else "Horror", aniList = "Horror"),
        )
        MugiBrowse.ADDONS -> emptyList()
    }

    suspend fun titles(kind: MugiBrowse, g: MugiGenre): List<AniDramaItem> = when (kind) {
        MugiBrowse.ANIME -> {
            val (season, year) = AniDramaTime.currentAnimeSeason()
            val q = if (g.seasonTop) AniListClient.MediaQuery(sort = "POPULARITY_DESC", season = season, seasonYear = year, ranked = true)
            else AniListClient.MediaQuery(sort = "POPULARITY_DESC", genre = g.aniList)
            (1..2).flatMap { p -> AnimeRepository.page(q, p)?.items.orEmpty() }.distinctBy { it.key }
        }
        MugiBrowse.ADDONS -> emptyList()
        else -> coroutineScope {
            val isMovie = kind == MugiBrowse.MOVIES
            (1..2).map { p ->
                async {
                    runCatching {
                        val params = buildMap {
                            put("language", AniDramaTmdb.language()); put("sort_by", "popularity.desc"); put("page", "$p")
                            put("include_adult", "false"); put("vote_count.gte", if (kind == MugiBrowse.ASIAN_DRAMA) "20" else "100")
                            g.tmdbId?.let { put("with_genres", "$it") }
                            if (kind == MugiBrowse.ASIAN_DRAMA) { put("with_origin_country", "KR|CN|JP|TW|TH"); put("without_genres", "16") }
                        }
                        val j = JSONObject(httpGetText(buildTmdbUrl(if (isMovie) "discover/movie" else "discover/tv", AniDramaTmdb.apiKey(), params)))
                        val a = j.optJSONArray("results") ?: return@runCatching emptyList()
                        (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { o ->
                            val id = o.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
                            AniDramaItem(
                                key = "tmdb-${if (isMovie) "movie" else "tv"}-$id",
                                title = (if (isMovie) o.optString("title") else o.optString("name")).ifBlank { return@mapNotNull null },
                                poster = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { "${IMG}w342$it" },
                                backdrop = o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }?.let { "${IMG}w780$it" },
                                source = AniDramaSource.Tmdb(id, isMovie = isMovie),
                                year = (if (isMovie) o.optString("release_date") else o.optString("first_air_date")).take(4).ifBlank { null },
                                badge = o.optDouble("vote_average").takeIf { it > 0 }?.let { "★ %.1f".format(it) },
                                matchIds = setOf("tmdb:$id"),
                            )
                        }
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().distinctBy { it.key }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MugiDiscoverDeps {
    fun addons(): AddonRepository
}

/** The "Browse ▾" bar. Shown above both Nuvio's Discover and MugiVerse's. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun MugiBrowseBar(selected: MugiBrowse, onSelect: (MugiBrowse) -> Unit, modifier: Modifier = Modifier) {
    val es = SpanishApp.enabled || FenrirSpanishMode.enabled.value
    val kinds = if (SpanishApp.enabled) MugiBrowse.entries else MugiBrowse.entries
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = AniDramaEdge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "label") {
            Text(if (es) "Explorar ▾" else "Browse ▾", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                modifier = Modifier.padding(end = 6.dp))
        }
        items(kinds, key = { it.name }) { k ->
            val on = k == selected
            Surface(
                onClick = { onSelect(k) },
                shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (on) com.nuvio.tv.fenrir.MugiDesign.AccentFill else Color.White.copy(alpha = 0.08f),
                    focusedContainerColor = Color.White,
                    contentColor = Color.White,
                    focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
            ) {
                Text(k.label(es), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}

/** MugiVerse Discover content for Movies / TV / Anime / Asian Drama. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun MugiDiscoverContent(kind: MugiBrowse, onOpenDetail: (id: String, type: String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val es = SpanishApp.enabled || FenrirSpanishMode.enabled.value
    val genres = remember(kind, es) { MugiDiscoverData.genres(kind, es) }
    var genre by remember(kind) { mutableStateOf(genres.firstOrNull()) }
    var titles by remember(kind) { mutableStateOf<List<AniDramaItem>?>(null) }
    val art = remember(kind) { mutableStateMapOf<String, String?>() }
    var addons by remember { mutableStateOf<List<Addon>>(emptyList()) }

    LaunchedEffect(Unit) {
        MugiAniDramaCache.init(context)
        addons = runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, MugiDiscoverDeps::class.java).addons().getInstalledAddons().first()
        }.getOrDefault(emptyList())
    }
    // Card art: the top title's picture for each genre.
    LaunchedEffect(kind) {
        coroutineScope {
            genres.map { g -> async { art[g.key] = runCatching { MugiDiscoverData.titles(kind, g).firstOrNull { it.backdrop != null || it.poster != null }?.let { it.backdrop ?: it.poster } }.getOrNull() } }.awaitAll()
        }
    }
    LaunchedEffect(kind, genre) {
        titles = null
        titles = genre?.let { runCatching { MugiDiscoverData.titles(kind, it) }.getOrDefault(emptyList()) } ?: emptyList()
    }

    val open: (AniDramaItem) -> Unit = { item ->
        val t = item.target(addons)
        MugiAniDramaOpened.remember(context, t.id)
        onOpenDetail(t.id, t.type)
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(140.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = AniDramaEdge, end = AniDramaEdge, bottom = 40.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "genres", span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                items(genres, key = { it.key }) { g -> GenreCard(g, art[g.key], g == genre) { genre = g } }
            }
        }
        item(key = "heading", span = { GridItemSpan(maxLineSpan) }) {
            Text(genre?.name.orEmpty(), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(top = 4.dp))
        }
        when (val list = titles) {
            null -> item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            }
            else -> items(list, key = { it.key }) { item -> Poster(item) { open(item) } }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun GenreCard(g: MugiGenre, image: String?, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = onClick,
        modifier = Modifier.width(230.dp).height(120.dp),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = com.nuvio.tv.fenrir.MugiDesign.Surface, focusedContainerColor = com.nuvio.tv.fenrir.MugiDesign.Surface),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) Border(border = androidx.compose.foundation.BorderStroke(2.dp, com.nuvio.tv.fenrir.MugiDesign.Accent), shape = shape) else Border.None,
            focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Box(Modifier.fillMaxSize()) {
            image?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xEE0B0B0F), Color(0x660B0B0F), Color.Transparent))))
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                if (g.seasonTop) Text("★", fontSize = 14.sp, color = com.nuvio.tv.fenrir.MugiDesign.Gold)
                Text(g.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Poster(item: AniDramaItem, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column {
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().height(205.dp),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(containerColor = com.nuvio.tv.fenrir.MugiDesign.Surface, focusedContainerColor = com.nuvio.tv.fenrir.MugiDesign.Surface),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = shape)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Box(Modifier.fillMaxSize()) {
                item.poster?.let { AsyncImage(model = it, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                (item.badge ?: item.rank?.let { "#$it" })?.let {
                    Text(it, fontSize = 11.sp, color = Color.White, modifier = Modifier.padding(6.dp)
                        .background(Color(0xCC0B0B0F), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp))
                }
            }
        }
        Row(Modifier.padding(top = 6.dp)) {
            Text(item.title, fontSize = 12.sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
