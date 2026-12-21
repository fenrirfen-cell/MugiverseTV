package com.nuvio.tv.fenrir

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.anidrama.AniDramaTmdb
import com.nuvio.tv.ui.screens.anidrama.buildTmdbUrl
import com.nuvio.tv.ui.screens.anidrama.httpGetText
import com.nuvio.tv.ui.theme.NuvioTheme
import org.json.JSONObject
import java.util.Locale

/**
 * MugiVerse (from the phone app): a rating badge on the title page ("★ 8.6 · Great"). Selecting it
 * shows where the score comes from (IMDb, TMDB and your MDBList sources) and TMDB reviews.
 * Hook: one call in Nuvio's HeroSection action row.
 */
object MugiRatingBadge {

    data class Score(val source: String, val text: String, val outOf10: Double)
    data class Review(val author: String, val rating: Double?, val text: String)

    /** Every score we have, each also as a 0–10 value. MDBList adds IMDb/TMDB only when the meta lacks them. */
    fun scores(meta: Meta, tmdbRating: Float?, mdb: MDBListRatings?): List<Score> = buildList {
        val imdb = meta.imdbRating?.toDouble() ?: mdb?.imdb
        imdb?.let { add(Score("IMDb", one(it), it)) }
        val tmdb = tmdbRating?.toDouble() ?: mdb?.tmdb
        tmdb?.let { add(Score("TMDB", one(it), it)) }
        mdb?.trakt?.let { add(Score("Trakt", "${it.toInt()}%", it / 10)) }
        mdb?.letterboxd?.let { add(Score("Letterboxd", one(it) + " / 5", it * 2)) }
        mdb?.tomatoes?.let { add(Score("Rotten Tomatoes", "${it.toInt()}%", it / 10)) }
        mdb?.audience?.let { add(Score("RT audience", "${it.toInt()}%", it / 10)) }
        mdb?.metacritic?.let { add(Score("Metacritic", "${it.toInt()}", it / 10)) }
        mdb?.mal?.let { add(Score("MyAnimeList", one(it), it)) }
    }

    /** The badge's number: IMDb when there is one (what most people know), else the average. */
    fun headline(scores: List<Score>): Double? =
        scores.firstOrNull { it.source == "IMDb" }?.outOf10 ?: scores.map { it.outOf10 }.average().takeIf { scores.isNotEmpty() }

    fun word(value: Double, spanish: Boolean): String = when {
        value >= 8.0 -> if (spanish) "Excelente" else "Great"
        value >= 7.0 -> if (spanish) "Buena" else "Good"
        value >= 6.0 -> if (spanish) "Regular" else "Mixed"
        else -> if (spanish) "Floja" else "Weak"
    }

    private fun one(v: Double) = String.format(Locale.US, "%.1f", v)

    /** TMDB reviews for the title (IMDb ids are looked up on TMDB first). Empty when none or offline. */
    suspend fun reviews(meta: Meta): List<Review> = runCatching {
        if (BuildConfig.TMDB_API_KEY.isBlank()) return emptyList()
        val key = AniDramaTmdb.apiKey()
        val isMovie = meta.rawType == "movie"
        val id = meta.id
        val imdb = meta.imdbId ?: id.takeIf { it.startsWith("tt") }?.substringBefore(':')
        val tmdbId = when {
            id.startsWith("tmdb:") -> id.removePrefix("tmdb:").substringBefore(':').toIntOrNull()
            imdb != null -> JSONObject(httpGetText(buildTmdbUrl("find/$imdb", key, mapOf("external_source" to "imdb_id"))))
                .optJSONArray(if (isMovie) "movie_results" else "tv_results")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }
            else -> null
        } ?: return emptyList()
        val kind = if (isMovie) "movie" else "tv"
        val results = JSONObject(httpGetText(buildTmdbUrl("$kind/$tmdbId/reviews", key, emptyMap())))
            .optJSONArray("results") ?: return emptyList()
        (0 until results.length()).map { i ->
            val o = results.getJSONObject(i)
            val details = o.optJSONObject("author_details")
            Review(
                author = o.optString("author").ifBlank { "TMDB user" },
                rating = details?.optDouble("rating")?.takeIf { !it.isNaN() },
                text = o.optString("content").replace(Regex("\\s+"), " ").trim(),
            )
        }.filter { it.text.isNotBlank() }.take(10)
    }.getOrDefault(emptyList())

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Badge(
        meta: Meta,
        tmdbRating: Float?,
        mdbListRatings: MDBListRatings?,
        onFocused: () -> Unit = {},
    ) {
        val scores = remember(meta.id, meta.imdbRating, tmdbRating, mdbListRatings) { scores(meta, tmdbRating, mdbListRatings) }
        val value = headline(scores) ?: return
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
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("★ ${one(value)}", fontSize = 15.sp)
                Text("  ·  ${word(value, spanish)}", fontSize = 13.sp)
            }
        }
        if (open) Sheet(meta, scores, value, spanish, onDismiss = { open = false })
    }

    @Composable
    private fun Sheet(meta: Meta, scores: List<Score>, value: Double, spanish: Boolean, onDismiss: () -> Unit) {
        var reviews by remember(meta.id) { mutableStateOf<List<Review>?>(null) }
        LaunchedEffect(meta.id) { reviews = reviews(meta) }
        NuvioDialog(
            onDismiss = onDismiss,
            title = (if (spanish) "Por qué " else "Why ") + one(value),
            subtitle = scores.joinToString("  ·  ") { "${it.source} ${it.text}" },
            width = 640.dp,
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "how") {
                    Text(
                        text = if (spanish) {
                            "La insignia usa IMDb cuando existe; si no, la media de las demás fuentes (todas en una escala de 10)."
                        } else {
                            "The badge uses IMDb when there is one; otherwise the average of the other sources (all on a 10-point scale)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary,
                    )
                }
                item(key = "reviews_title") {
                    Text(
                        text = if (spanish) "Reseñas · TMDB" else "Reviews · TMDB",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                when (val list = reviews) {
                    null -> item(key = "loading") {
                        Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                    else -> if (list.isEmpty()) {
                        item(key = "none") {
                            Text(
                                if (spanish) "Aún no hay reseñas." else "No reviews yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NuvioTheme.colors.TextSecondary,
                            )
                        }
                    } else {
                        items(list, key = { it.author + it.text.hashCode() }) { review -> ReviewCard(review) }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun ReviewCard(review: Review) {
        var expanded by remember { mutableStateOf(false) }
        // Focusable so the remote can scroll through reviews; select to read the whole review.
        Surface(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth(),
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.White.copy(alpha = 0.06f),
                focusedContainerColor = Color.White.copy(alpha = 0.16f),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(review.author, style = MaterialTheme.typography.labelLarge)
                    review.rating?.let {
                        Spacer(Modifier.width(8.dp))
                        Text("★ ${one(it)}", style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = review.text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = if (expanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
