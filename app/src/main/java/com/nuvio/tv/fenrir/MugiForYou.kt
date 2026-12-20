package com.nuvio.tv.fenrir

import android.content.Context
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.ui.screens.anidrama.AniDramaTmdb
import com.nuvio.tv.ui.screens.anidrama.buildTmdbUrl
import com.nuvio.tv.ui.screens.anidrama.httpGetText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * MugiVerse (from the phone app): "For you" on Home, titles like the ones you watched most
 * recently (TMDB recommendations). One Home row: "Top picks for you" when several things you
 * watched point to the same titles, otherwise "Because you watched …".
 *
 * Saved per profile so Home shows it at once; refreshed in the background when older than 6 hours.
 * A failed refresh (offline) keeps the saved row.
 */
object MugiForYou {
    private const val TAG = "MugiForYou"
    const val CATALOG_ID = "mugiverse_foryou"
    private const val PREFS = "mugiverse_foryou"
    private const val MAX_AGE_MS = 6 * 60 * 60 * 1000L
    private const val IMAGE = "https://image.tmdb.org/t/p/"

    /** What you watched or saved: id (tt… / tmdb:…), type, title and when. */
    data class Seed(val id: String, val type: String, val title: String, val at: Long)

    private data class Saved(val title: String, val items: List<MetaPreview>, val at: Long, val language: String)

    private val cache = java.util.concurrent.ConcurrentHashMap<Int, Saved>()
    @Volatile private var loadingFor: Int? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The For you row for this profile, or null while there's nothing yet. Starts a refresh when due. */
    fun row(context: Context, profileId: Int, seeds: List<Seed>, onLoaded: () -> Unit): CatalogRow? {
        val language = AniDramaTmdb.language()
        val saved = cache[profileId] ?: restore(context, profileId)?.also { cache[profileId] = it }
        val due = saved == null || saved.language != language || System.currentTimeMillis() - saved.at > MAX_AGE_MS
        if (due && seeds.isNotEmpty()) refresh(context, profileId, seeds, language, onLoaded)
        val shown = saved ?: return null
        if (shown.items.size < 3) return null
        return CatalogRow(
            addonId = MugiTop10.ADDON_ID,
            addonName = "MugiVerse",
            addonBaseUrl = "",
            catalogId = CATALOG_ID,
            catalogName = shown.title,
            type = ContentType.SERIES,
            rawType = "series",
            items = shown.items,
            hasMore = false,
        )
    }

    private fun refresh(context: Context, profileId: Int, seeds: List<Seed>, language: String, onLoaded: () -> Unit) {
        if (BuildConfig.TMDB_API_KEY.isBlank() || loadingFor == profileId) return
        loadingFor = profileId
        val app = context.applicationContext
        scope.launch {
            try {
                val seen = seeds.map { it.id }.toSet()
                val seenTitles = seeds.map { titleKey(it.title) }.toSet()
                val recent = seeds.sortedByDescending { it.at }.distinctBy { titleKey(it.title) }.take(8)
                val rows = recent.map { seed ->
                    async {
                        withTimeoutOrNull(25_000) {
                            val related = recommendations(seed, language)
                                .filterNot { it.id in seen || titleKey(it.name) in seenTitles }
                                .take(15)
                            if (related.isEmpty()) null else seed.title to related
                        }
                    }
                }.awaitAll().filterNotNull()
                if (rows.isEmpty()) return@launch

                // Top picks: titles that come up for several things you watched.
                val counts = rows.flatMap { (_, items) -> items.distinctBy { it.id } }.groupingBy { it.id }.eachCount()
                val byId = rows.flatMap { it.second }.associateBy { it.id }
                val top = counts.entries.filter { it.value >= 2 }.sortedByDescending { it.value }
                    .mapNotNull { byId[it.key] }.take(15)
                val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
                val result = if (top.size >= 3) {
                    Saved(if (spanish) "Lo mejor para ti" else "Top picks for you", top, System.currentTimeMillis(), language)
                } else {
                    val (because, items) = rows.first()
                    Saved(if (spanish) "Porque viste $because" else "Because you watched $because", items, System.currentTimeMillis(), language)
                }
                cache[profileId] = result
                save(app, profileId, result)
                onLoaded()
            } catch (e: Exception) {
                Log.w(TAG, "For you refresh failed: ${e.message}")
            } finally {
                loadingFor = null
            }
        }
    }

    /** TMDB recommendations for one title (IMDb ids are looked up on TMDB first). */
    private suspend fun recommendations(seed: Seed, language: String): List<MetaPreview> {
        val key = AniDramaTmdb.apiKey()
        val isMovie = seed.type == "movie"
        val tmdbId: Int = when {
            seed.id.startsWith("tmdb:") -> seed.id.removePrefix("tmdb:").substringBefore(':').toIntOrNull()
            seed.id.startsWith("tt") -> {
                val found = JSONObject(httpGetText(buildTmdbUrl("find/${seed.id.substringBefore(':')}", key, mapOf("external_source" to "imdb_id"))))
                val list = found.optJSONArray(if (isMovie) "movie_results" else "tv_results")
                list?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }
            }
            else -> null // CloudStream / anime ids: not on TMDB
        } ?: return emptyList()
        val kind = if (isMovie) "movie" else "tv"
        val results = JSONObject(httpGetText(buildTmdbUrl("$kind/$tmdbId/recommendations", key, mapOf("language" to language))))
            .optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i -> results.getJSONObject(i).toMeta(isMovie) }
    }

    private fun JSONObject.toMeta(isMovie: Boolean): MetaPreview? {
        val poster = optString("poster_path").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val backdrop = optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }
        val name = (if (isMovie) optString("title") else optString("name")).ifBlank { return null }
        val type = if (isMovie) ContentType.MOVIE else ContentType.SERIES
        return MetaPreview(
            id = "tmdb:${getInt("id")}",
            type = type,
            rawType = if (isMovie) "movie" else "series",
            name = name,
            poster = "${IMAGE}w500$poster",
            posterShape = PosterShape.POSTER,
            background = backdrop?.let { "${IMAGE}w1280$it" },
            logo = null,
            description = optString("overview").ifBlank { null },
            releaseInfo = optString(if (isMovie) "release_date" else "first_air_date").take(4).ifBlank { null },
            imdbRating = null,
            genres = emptyList(),
            rawPosterUrl = "${IMAGE}w500$poster",
        )
    }

    private fun titleKey(title: String) = title.lowercase().filter { it.isLetterOrDigit() }

    // ---- saved per profile (SharedPreferences, JSON)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save(context: Context, profileId: Int, saved: Saved) {
        val items = JSONArray()
        saved.items.forEach { m ->
            items.put(
                JSONObject()
                    .put("id", m.id).put("type", m.rawType).put("name", m.name).put("poster", m.poster)
                    .put("background", m.background).put("description", m.description).put("year", m.releaseInfo)
            )
        }
        val json = JSONObject().put("title", saved.title).put("at", saved.at).put("language", saved.language).put("items", items)
        prefs(context).edit().putString("profile_$profileId", json.toString()).apply()
    }

    private fun restore(context: Context, profileId: Int): Saved? = runCatching {
        val json = JSONObject(prefs(context).getString("profile_$profileId", null) ?: return null)
        val items = json.getJSONArray("items")
        Saved(
            title = json.getString("title"),
            at = json.getLong("at"),
            language = json.optString("language"),
            items = (0 until items.length()).map { i ->
                val o = items.getJSONObject(i)
                val isMovie = o.optString("type") == "movie"
                MetaPreview(
                    id = o.getString("id"),
                    type = if (isMovie) ContentType.MOVIE else ContentType.SERIES,
                    rawType = if (isMovie) "movie" else "series",
                    name = o.getString("name"),
                    poster = o.optString("poster").ifBlank { null },
                    posterShape = PosterShape.POSTER,
                    background = o.optString("background").takeIf { it.isNotBlank() && it != "null" },
                    logo = null,
                    description = o.optString("description").takeIf { it.isNotBlank() && it != "null" },
                    releaseInfo = o.optString("year").takeIf { it.isNotBlank() && it != "null" },
                    imdbRating = null,
                    genres = emptyList(),
                    rawPosterUrl = o.optString("poster").ifBlank { null },
                )
            },
        )
    }.getOrNull()
}
