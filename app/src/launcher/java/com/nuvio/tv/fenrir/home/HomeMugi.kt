package com.nuvio.tv.fenrir.home

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.Immutable
import com.nuvio.tv.MainActivity
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ContinueWatchingEnrichmentCache
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart

/** One show or movie from MugiVerse, ready to open exactly where the owner left it. */
@Immutable
internal data class MugiItem(
    val contentId: String,
    val contentType: String,
    val name: String,
    val art: String?,
    val poster: String?,
    val backdrop: String?,
    val logo: String?,
    val videoId: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val progress: Float?,
    val minutesLeft: Int?,
    val at: Long,
) {
    val isMovie: Boolean get() = contentType.equals("movie", ignoreCase = true)
    val line: String
        get() = when {
            season != null && episode != null ->
                "Season $season, episode $episode" + (episodeTitle?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
            isMovie -> "Movie"
            else -> "Series"
        }
    val shortLine: String get() = if (season != null && episode != null) "S$season, episode $episode" else line
}

/** Reads the same history and library the app itself shows. The launcher never writes to them. */
internal object HomeMugi {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Access {
        fun progress(): WatchProgressRepository
        fun library(): LibraryRepository
        fun cache(): ContinueWatchingEnrichmentCache
        fun profiles(): ProfileManager
    }

    private fun access(context: Context) = EntryPointAccessors.fromApplication(context.applicationContext, Access::class.java)

    // Pictures load through the app's own image loader, which also handles the home server's private ones.
    private fun picture(vararg urls: String?): String? = urls.firstOrNull { !it.isNullOrBlank() }

    fun profileName(context: Context): Flow<String?> {
        val profiles = access(context).profiles()
        return profiles.activeProfileId.map { runCatching { profiles.activeProfile?.name }.getOrNull() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun keepWatching(context: Context): Flow<List<MugiItem>> {
        val a = access(context)
        val live = a.progress().continueWatching.onStart { emit(emptyList()) }.catch { emit(emptyList()) }
        return combine(live, a.cache().snapshotVersion, a.profiles().activeProfileId) { list, _, profile -> list to profile }
            .mapLatest { (list, profile) ->
                val saved = a.cache().getInProgressSnapshot(profile).associateBy { it.contentId }
                val now = list.map { p ->
                    val s = saved[p.contentId]
                    val percent = p.progressPercent?.div(100f) ?: if (p.duration > 0) p.position.toFloat() / p.duration else null
                    MugiItem(
                        contentId = p.contentId, contentType = p.contentType, name = p.name.ifBlank { s?.name.orEmpty() },
                        art = picture(p.backdrop, s?.backdrop, s?.episodeThumbnail, p.poster, s?.poster),
                        poster = picture(p.poster, s?.poster), backdrop = picture(p.backdrop, s?.backdrop),
                        logo = picture(p.logo, s?.logo), videoId = p.videoId, season = p.season, episode = p.episode,
                        episodeTitle = p.episodeTitle ?: s?.takeIf { it.season == p.season && it.episode == p.episode }?.episodeTitle,
                        progress = percent?.coerceIn(0.02f, 1f),
                        minutesLeft = if (p.duration > p.position && p.position > 0) ((p.duration - p.position) / 60_000L).toInt().coerceAtLeast(1) else null,
                        at = p.lastWatched,
                    )
                }
                val fromSaved = if (now.isNotEmpty()) emptyList() else saved.values.map { s ->
                    MugiItem(
                        s.contentId, s.contentType, s.name, picture(s.backdrop, s.episodeThumbnail, s.poster), picture(s.poster),
                        picture(s.backdrop), picture(s.logo), s.videoId, s.season, s.episode, s.episodeTitle,
                        (s.progressPercent?.div(100f) ?: if (s.duration > 0) s.position.toFloat() / s.duration else null)?.coerceIn(0.02f, 1f),
                        if (s.duration > s.position && s.position > 0) ((s.duration - s.position) / 60_000L).toInt().coerceAtLeast(1) else null,
                        s.lastWatched,
                    )
                }
                val next = a.cache().getNextUpSnapshot(profile).filter { it.hasAired }.map { n ->
                    MugiItem(
                        n.contentId, n.contentType, n.name, picture(n.backdrop, n.thumbnail, n.poster), picture(n.poster),
                        picture(n.backdrop), picture(n.logo), n.videoId, n.season, n.episode, n.episodeTitle, null, null, n.sortTimestamp,
                    )
                }
                (now + fromSaved + next).filter { it.name.isNotBlank() }.distinctBy { it.contentId }.sortedByDescending { it.at }.take(20)
            }
            .catch { Log.w(TAG, "No watch history", it); emit(emptyList()) }
            .flowOn(Dispatchers.IO)
    }

    fun library(context: Context): Flow<List<MugiItem>> =
        access(context).library().libraryItems.map { items ->
            items.sortedByDescending { it.listedAt }.distinctBy { it.type + it.id }.take(20).map { e ->
                MugiItem(
                    e.id, e.type, e.name, picture(e.landscapePoster, e.background, e.poster), picture(e.poster), picture(e.background),
                    picture(e.logo), null, null, null, null, null, null, e.listedAt,
                )
            }
        }.catch { Log.w(TAG, "No library", it); emit(emptyList()) }.flowOn(Dispatchers.IO)

    fun openApp(context: Context) = HomeApps.start(context, Intent(context, MainActivity::class.java))

    /** The same request the app's own Continue Watching channel sends (ProgramBuilder.buildPlayUri). */
    fun open(context: Context, item: MugiItem): Boolean {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra("contentId", item.contentId)
            putExtra("contentType", item.contentType)
            putExtra("name", item.name)
            putExtra("poster", item.poster)
            putExtra("backdrop", item.backdrop)
            putExtra("logo", item.logo)
            // "stream" is what makes an already open app pick this up; without a video it opens the title page.
            putExtra("launchMode", "stream")
            item.videoId?.let { putExtra("videoId", it) }
            item.season?.let { putExtra("season", it) }
            item.episode?.let { putExtra("episode", it) }
            item.episodeTitle?.let { putExtra("episodeTitle", it) }
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return HomeApps.start(context, intent)
    }
}
