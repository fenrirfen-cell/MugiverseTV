package com.nuvio.tv.fenrir

import com.nuvio.tv.ui.screens.anidrama.AniDramaTmdb
import com.nuvio.tv.ui.screens.anidrama.buildTmdbUrl
import com.nuvio.tv.ui.screens.anidrama.httpGetText
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Small shared TMDB helpers for MugiVerse features (ids, cached JSON). */
internal object MugiTmdb {
    private val idCache = ConcurrentHashMap<String, Int>()

    /** TMDB id for a Nuvio id ("tmdb:123", "tt…", or an IMDb id given separately). Null when not on TMDB. */
    suspend fun id(nuvioId: String, imdbId: String?, isMovie: Boolean): Int? {
        if (nuvioId.startsWith("tmdb:")) return nuvioId.removePrefix("tmdb:").substringBefore(':').toIntOrNull()
        val imdb = imdbId ?: nuvioId.takeIf { it.startsWith("tt") }?.substringBefore(':') ?: return null
        val cacheKey = "$imdb|$isMovie"
        idCache[cacheKey]?.let { return it }
        return runCatching {
            JSONObject(get("find/$imdb", mapOf("external_source" to "imdb_id")))
                .optJSONArray(if (isMovie) "movie_results" else "tv_results")
                ?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }
        }.getOrNull()?.also { idCache[cacheKey] = it }
    }

    suspend fun get(endpoint: String, query: Map<String, String> = emptyMap()): String =
        httpGetText(buildTmdbUrl(endpoint, AniDramaTmdb.apiKey(), query))
}
