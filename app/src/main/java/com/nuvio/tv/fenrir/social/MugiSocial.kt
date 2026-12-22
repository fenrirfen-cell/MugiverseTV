package com.nuvio.tv.fenrir.social

import android.content.Context
import com.mugiverse.community.CommunityHost
import com.mugiverse.community.ConfirmedProgress
import com.mugiverse.community.LocalStore
import com.mugiverse.community.PublicTitle
import com.mugiverse.community.keys.AndroidCommunityKeysFactory
import com.mugiverse.community.state.CommunityController
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.fenrir.MugiOwner
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch

/**
 * MugiVerse Social on TV (Phase 3): the phone's Friends core (com.mugiverse.community, copied as is) with a TV host.
 * The TV never creates an account: it's linked to the phone's account with a code (see MugiSocialUi).
 * Each TV profile has its own key, so only the profiles that were linked show the owner's friends.
 */
object MugiSocial {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile private var controllerRef: CommunityController? = null

    /** Opens a title page; set by the Social screen. */
    /** Opens an app route (the link list, when a party picks your link by itself). */
    @Volatile var openRouteHandler: ((route: String) -> Unit)? = null
    @Volatile var openTitleHandler: ((id: String, type: String) -> Unit)? = null

    val configured: Boolean get() = BuildConfig.MUGI_FRIENDS_SERVER_URL.isNotBlank()

    fun controller(context: Context): CommunityController {
        controllerRef?.let { return it }
        synchronized(this) {
            controllerRef?.let { return it }
            val app = context.applicationContext
            MugiOwner.init(app)
            val http = HttpClient(OkHttp) { install(WebSockets) }
            val c = CommunityController(TvHost(app, scope), AndroidCommunityKeysFactory { null }, http, scope)
            c.start()
            controllerRef = c
            return c
        }
    }

    /** The player closed: friends stop seeing the title right away (it would also end by itself in ten minutes). */
    fun stoppedWatching() {
        val c = controllerRef ?: return
        scope.launch { runCatching { c.call { it.stopWatching() } } }
    }

    /** "tmdb:movie:603" / "tmdb:tv:1399" / "anilist:21" → a Nuvio title page id and type. */
    fun titleFor(mediaKey: String, mediaType: String? = null): Pair<String, String>? {
        val parts = mediaKey.split(":")
        return when {
            parts.size == 3 && parts[0] == "tmdb" -> "tmdb:${parts[2]}" to (if (parts[1] == "movie") "movie" else "series")
            parts.size == 2 && parts[0] in setOf("kitsu", "mal", "anilist", "tmdb", "imdb") ->
                (if (parts[0] == "imdb") parts[1] else mediaKey) to (if (mediaType == "movie") "movie" else "series")
            mediaKey.startsWith("tt") -> mediaKey to (if (mediaType == "movie") "movie" else "series")
            else -> null
        }
    }

    private class TvHost(private val app: Context, scope: CoroutineScope) : CommunityHost {
        override val enabled: StateFlow<Boolean> = MutableStateFlow(BuildConfig.MUGI_FRIENDS_SERVER_URL.isNotBlank())
        override val serverUrl: String? = BuildConfig.MUGI_FRIENDS_SERVER_URL.ifBlank { null }

        private val profiles = runCatching {
            dagger.hilt.android.EntryPointAccessors.fromApplication(app, MugiOwner.Deps::class.java).profiles()
        }.getOrNull()

        override val localProfileKey: StateFlow<String> =
            profiles?.activeProfileId?.map { "tv-profile-$it" }?.stateIn(scope, SharingStarted.Eagerly, "tv-profile-${profiles.activeProfileId.value}")
                ?: MutableStateFlow("tv-profile-1")

        /** Shared screen: no friends, chats, invites or pop-ups while guests are watching. */
        override val privateContextActive: StateFlow<Boolean> = com.nuvio.tv.fenrir.MugiSharedScreen.state.map { it.hideSocial }
            .stateIn(scope, SharingStarted.Eagerly, com.nuvio.tv.fenrir.MugiSharedScreen.state.value.hideSocial)

        override suspend fun confirmedProgress(mediaKey: String): ConfirmedProgress? = null
        override suspend fun publicTitle(mediaKey: String): PublicTitle? = null

        override fun localStore(profileKey: String): LocalStore {
            val prefs = app.getSharedPreferences("mugiverse_friends_$profileKey".replace(Regex("[^A-Za-z0-9_]"), "_"), Context.MODE_PRIVATE)
            return object : LocalStore {
                override fun get(key: String): String? = prefs.getString(key, null)
                override fun put(key: String, value: String?) {
                    prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
                }
            }
        }

        override fun watchTogether(mediaKey: String, mediaType: String, title: String, episode: com.mugiverse.community.model.PartyEpisode?) {
            MugiWatchTogether.partyMedia.value = mediaKey to episode
            MugiWatchTogether.partyTitle.value = title
            titleFor(mediaKey, mediaType)?.let { (id, type) -> openTitleHandler?.invoke(id, type) }
        }

        override fun openTitle(mediaKey: String) {
            titleFor(mediaKey)?.let { (id, type) -> openTitleHandler?.invoke(id, type) }
        }

        // The TV never signs up or recovers an account (that happens on the phone), and never exports.
        override suspend fun turnstileToken(siteKey: String): String? = null
        override fun saveExport(fileName: String, json: String) {}
    }
}
