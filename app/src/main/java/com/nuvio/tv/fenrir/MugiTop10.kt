package com.nuvio.tv.fenrir

import android.util.Log
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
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
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * MugiVerse (from the phone app): "Top 10 TV Shows" on Home, TMDB's weekly trending ranking,
 * with big rank numbers beside the posters. Posters open Nuvio's own show page (tmdb: ids).
 *
 * Hooks into Nuvio: [withRow] in the Home catalog pipeline (adds the row after Continue
 * watching) and [Rank] around the Modern Home card (draws the number).
 */
object MugiTop10 {
    private const val TAG = "MugiTop10"
    const val ADDON_ID = "mugiverse"
    const val CATALOG_ID = "mugiverse_top10_tv"
    private const val REFRESH_MS = 6 * 60 * 60 * 1000L // TMDB cached 6 hours, like the phone
    private const val IMAGE = "https://image.tmdb.org/t/p/"

    @Volatile private var items: List<MetaPreview> = emptyList()
    @Volatile private var loadedAt = 0L
    @Volatile private var loadedLanguage: String? = null
    @Volatile private var loading = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * [rows] with the Top 10 row first. Starts a TMDB load when needed and calls [onLoaded]
     * once it arrives, so Home rebuilds with it. Rows stay as they are until then, or when
     * TMDB isn't available (no key, offline).
     */
    fun withRow(rows: List<CatalogRow>, onLoaded: () -> Unit): List<CatalogRow> {
        refreshIfNeeded(onLoaded)
        val top = items
        if (top.size < 5 || rows.any { it.catalogId == CATALOG_ID }) return rows
        val row = CatalogRow(
            addonId = ADDON_ID,
            addonName = "MugiVerse",
            // Blank: the show page then looks the title up in all your add-ons.
            addonBaseUrl = "",
            catalogId = CATALOG_ID,
            catalogName = if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) "Top 10 series" else "Top 10 TV Shows",
            type = ContentType.SERIES,
            rawType = "series",
            items = top,
            hasMore = false,
        )
        return listOf(row) + rows
    }

    private fun refreshIfNeeded(onLoaded: () -> Unit) {
        if (BuildConfig.TMDB_API_KEY.isBlank() || loading) return
        val language = AniDramaTmdb.language()
        val fresh = System.currentTimeMillis() - loadedAt < REFRESH_MS && loadedLanguage == language
        if (fresh) return
        loading = true
        scope.launch {
            try {
                val url = buildTmdbUrl("trending/tv/week", AniDramaTmdb.apiKey(), mapOf("language" to language))
                val results = JSONObject(httpGetText(url)).optJSONArray("results")
                val parsed = buildList {
                    for (i in 0 until (results?.length() ?: 0)) {
                        val o = results!!.getJSONObject(i)
                        val poster = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" } ?: continue
                        val backdrop = o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }
                        add(
                            MetaPreview(
                                id = "tmdb:${o.getInt("id")}",
                                type = ContentType.SERIES,
                                rawType = "series",
                                name = o.optString("name").ifBlank { o.optString("original_name") },
                                poster = "${IMAGE}w500$poster",
                                posterShape = PosterShape.POSTER,
                                background = backdrop?.let { "${IMAGE}w1280$it" },
                                logo = null,
                                description = o.optString("overview").ifBlank { null },
                                releaseInfo = o.optString("first_air_date").take(4).ifBlank { null },
                                imdbRating = null,
                                genres = emptyList(),
                                rawPosterUrl = "${IMAGE}w500$poster",
                            )
                        )
                        if (size == 10) break
                    }
                }
                items = parsed
                loadedAt = System.currentTimeMillis()
                loadedLanguage = language
                if (parsed.size >= 5) onLoaded()
            } catch (e: Exception) {
                Log.w(TAG, "TMDB trending failed: ${e.message}")
                loadedAt = System.currentTimeMillis() - REFRESH_MS + 10 * 60 * 1000L // retry in 10 min
            } finally {
                loading = false
            }
        }
    }

    /** 1-based rank for a card in the Top 10 row, or null for every other row. */
    fun rankFor(rowKey: String, index: Int): Int? =
        if (rowKey.startsWith("${ADDON_ID}_") && rowKey.endsWith("_$CATALOG_ID") && index in 0..9) index + 1 else null

    /** Draws the big rank number beside [content] in the Top 10 row; otherwise just [content]. */
    @Composable
    fun Rank(rowKey: String, index: Int, content: @Composable () -> Unit) {
        val rank = rankFor(rowKey, index)
        if (rank == null) {
            content()
            return
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = rank.toString(),
                style = TextStyle(
                    fontSize = 96.sp,
                    lineHeight = 96.sp,
                    fontWeight = FontWeight.Black,
                    color = com.nuvio.tv.fenrir.MugiDesign.Accent.copy(alpha = 0.6f),
                    // Amethyst: an outlined lavender number.
                    drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f),
                ),
                modifier = Modifier
                    .padding(end = 2.dp)
                    .offset(x = 12.dp, y = 14.dp),
            )
            content()
        }
    }
}
