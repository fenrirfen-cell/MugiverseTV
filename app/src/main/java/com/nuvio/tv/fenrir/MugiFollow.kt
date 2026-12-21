package com.nuvio.tv.fenrir

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.ui.screens.anidrama.AniDramaTmdb
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * MugiVerse (from the phone app's Following, TV version): a Follow button on the title page, and
 * a "Coming up" row on Home instead of the phone's notifications.
 *
 * Coming up lists, for the shows and movies you follow: episodes out in the last 14 days ("New"),
 * then upcoming episodes and movie releases, soonest first. Dates are TMDB release dates, not
 * streaming dates. Follows are per profile; TMDB answers are cached 6 hours.
 */
object MugiFollow {
    private const val TAG = "MugiFollow"
    private const val PREFS = "mugiverse_follow"
    const val CATALOG_ID = "mugiverse_coming_up"
    private const val MAX_AGE_MS = 6 * 60 * 60 * 1000L
    private const val NEW_DAYS = 14L

    data class Followed(val id: String, val type: String, val name: String, val poster: String?, val imdbId: String?)

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun profiles(): ProfileManager
    }

    private val followedState = MutableStateFlow<Map<Int, List<Followed>>>(emptyMap())
    private val comingUp = ConcurrentHashMap<Int, Pair<Long, List<MetaPreview>>>()
    @Volatile private var loadingFor: Int? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun profileId(context: Context): Int =
        EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).profiles().activeProfileId.value

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun followed(context: Context, profileId: Int = profileId(context)): List<Followed> {
        followedState.value[profileId]?.let { return it }
        val list = runCatching {
            val a = JSONArray(prefs(context).getString("profile_$profileId", "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Followed(o.getString("id"), o.getString("type"), o.getString("name"),
                    o.optString("poster").takeIf { it.isNotBlank() && it != "null" },
                    o.optString("imdbId").takeIf { it.isNotBlank() && it != "null" })
            }
        }.getOrDefault(emptyList())
        followedState.value = followedState.value + (profileId to list)
        return list
    }

    fun isFollowed(context: Context, id: String): Boolean = followed(context).any { it.id == id }

    fun toggle(context: Context, meta: Meta) {
        val pid = profileId(context)
        val current = followed(context, pid)
        val next = if (current.any { it.id == meta.id }) current.filterNot { it.id == meta.id }
        else current + Followed(meta.id, meta.rawType, meta.name, meta.poster, meta.imdbId)
        val a = JSONArray()
        next.forEach { f ->
            a.put(JSONObject().put("id", f.id).put("type", f.type).put("name", f.name).put("poster", f.poster).put("imdbId", f.imdbId))
        }
        prefs(context).edit().putString("profile_$pid", a.toString()).apply()
        followedState.value = followedState.value + (pid to next)
        comingUp.remove(pid) // rebuild the row with the change
    }

    /** The Coming up row for Home, or null when nothing you follow has a date. Refreshes in the background. */
    fun row(context: Context, profileId: Int, onLoaded: () -> Unit): CatalogRow? {
        val follows = followed(context, profileId)
        // MugiVerse: release reminders set in Ani-Drama also show here.
        val reminders = runCatching { com.nuvio.tv.ui.screens.anidrama.MugiReminders.comingUp(context) }.getOrDefault(emptyList())
        if (follows.isEmpty() && reminders.isEmpty()) return null
        val cached = comingUp[profileId]
        if (follows.isNotEmpty() && (cached == null || System.currentTimeMillis() - cached.first > MAX_AGE_MS)) refresh(profileId, follows, onLoaded)
        val followedItems = cached?.second.orEmpty()
        val items = followedItems + reminders.filter { r -> followedItems.none { it.id == r.id } }
        if (items.isEmpty()) return null
        return CatalogRow(
            addonId = MugiTop10.ADDON_ID,
            addonName = "MugiVerse",
            addonBaseUrl = "",
            catalogId = CATALOG_ID,
            catalogName = if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) "Próximamente" else "Coming up",
            type = ContentType.SERIES,
            rawType = "series",
            items = items,
            hasMore = false,
        )
    }

    private fun refresh(profileId: Int, follows: List<Followed>, onLoaded: () -> Unit) {
        if (BuildConfig.TMDB_API_KEY.isBlank() || loadingFor == profileId) return
        loadingFor = profileId
        scope.launch {
            try {
                val today = LocalDate.now()
                val language = AniDramaTmdb.language()
                val dated = follows.map { f ->
                    async { withTimeoutOrNull(20_000) { runCatching { entry(f, today, language) }.getOrNull() } }
                }.awaitAll().filterNotNull()
                // New first (most recent), then upcoming (soonest).
                val items = dated.sortedWith(compareBy({ !it.first.isNew }, { if (it.first.isNew) -it.first.days else it.first.days }))
                    .map { it.second }
                comingUp[profileId] = System.currentTimeMillis() to items
                onLoaded()
            } catch (e: Exception) {
                Log.w(TAG, "Coming up refresh failed: ${e.message}")
            } finally {
                loadingFor = null
            }
        }
    }

    private data class When(val isNew: Boolean, val days: Long)

    private suspend fun entry(f: Followed, today: LocalDate, language: String): Pair<When, MetaPreview>? {
        val isMovie = f.type == "movie"
        val tmdbId = MugiTmdb.id(f.id, f.imdbId, isMovie) ?: return null
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        val json = JSONObject(MugiTmdb.get("${if (isMovie) "movie" else "tv"}/$tmdbId", mapOf("language" to language)))
        val (date, label) = if (isMovie) {
            val d = parse(json.optString("release_date")) ?: return null
            d to (if (spanish) "Película" else "Movie")
        } else {
            val last = json.optJSONObject("last_episode_to_air")
            val next = json.optJSONObject("next_episode_to_air")
            val lastDate = last?.let { parse(it.optString("air_date")) }
            when {
                lastDate != null && ChronoUnit.DAYS.between(lastDate, today) in 0..NEW_DAYS ->
                    lastDate to ((if (spanish) "Nuevo · " else "New · ") + "S${last.optInt("season_number")} E${last.optInt("episode_number")}")
                next != null -> (parse(next.optString("air_date")) ?: return null) to
                    "S${next.optInt("season_number")} E${next.optInt("episode_number")}"
                else -> return null
            }
        }
        val days = ChronoUnit.DAYS.between(today, date)
        val isNew = days <= 0
        if (isNew && -days > NEW_DAYS) return null // old content is never called new
        val locale = if (spanish) Locale.forLanguageTag("es") else Locale.getDefault()
        val whenText = when {
            days == 0L -> if (spanish) "Hoy" else "Today"
            isNew -> if (spanish) "Hace ${-days} días" else "Out ${-days} days ago"
            else -> date.format(DateTimeFormatter.ofPattern("EEE, MMM d", locale))
        }
        val meta = MetaPreview(
            id = f.id,
            type = if (isMovie) ContentType.MOVIE else ContentType.SERIES,
            rawType = f.type,
            name = f.name,
            poster = f.poster ?: json.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w500$it" },
            posterShape = PosterShape.POSTER,
            background = json.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w1280$it" },
            logo = null,
            description = json.optString("overview").ifBlank { null },
            releaseInfo = "$label · $whenText",
            imdbRating = null,
            genres = emptyList(),
            rawPosterUrl = f.poster,
        )
        return When(isNew, kotlin.math.abs(days)) to meta
    }

    private fun parse(s: String?): LocalDate? = s?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

    /** Follow / Following button for the title page action row. */
    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Button(meta: Meta, onFocused: () -> Unit = {}) {
        val context = LocalContext.current
        val all by followedState.collectAsState()
        val following = remember(all, meta.id) { isFollowed(context, meta.id) }
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        Surface(
            onClick = { toggle(context, meta) },
            modifier = Modifier.onFocusChanged { if (it.isFocused) onFocused() },
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (following) MugiDesign.SurfaceHigh else MugiDesign.Surface.copy(alpha = 0.85f),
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
                if (following) (if (spanish) "✓ Siguiendo" else "✓ Following") else (if (spanish) "＋ Seguir" else "＋ Follow"),
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
    }
}
