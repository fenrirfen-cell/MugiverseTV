package com.mugiverse.community.state

import com.mugiverse.community.CommunityHost
import com.mugiverse.community.ConfirmedProgress
import com.mugiverse.community.api.CommunityApi
import com.mugiverse.community.api.CommunityException
import com.mugiverse.community.keys.CommunityKeys
import com.mugiverse.community.keys.CommunityKeysFactory
import com.mugiverse.community.model.CommunityConfig
import com.mugiverse.community.model.Me
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.isActive
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

sealed interface CommunityState {
    /** Switched off, not configured, or private content is open: Community shows nothing. */
    data class Hidden(val privateContext: Boolean) : CommunityState
    data object Loading : CommunityState
    /** No Community account on this profile yet (or signed out). */
    data class SignedOut(val config: CommunityConfig) : CommunityState
    data class Ready(val me: Me, val config: CommunityConfig) : CommunityState
    /** The owner paused Community. */
    data object Paused : CommunityState
    /** Free daily limit reached or offline: try again later. Nothing else in MugiVerse is affected. */
    data class Resting(val message: String) : CommunityState
}

/**
 * Community's state for the active local profile. Everything is per profile: switching profiles
 * drops the session, caches and key; nothing about one profile reaches another.
 * The session token is kept in memory only; signing in again uses the device key silently.
 */
class CommunityController(
    private val host: CommunityHost,
    private val keysFactory: CommunityKeysFactory,
    private val http: HttpClient,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<CommunityState>(CommunityState.Hidden(false))
    val state: StateFlow<CommunityState> = _state.asStateFlow()

    private var profileKey: String = ""
    private var api: CommunityApi? = null
    private var keys: CommunityKeys? = null
    private var config: CommunityConfig? = null
    private val authLock = Mutex()
    private var watcher: Job? = null

    /** The recovery phrase from sign-up or recovery, shown once and then cleared. */
    private val _pendingPhrase = MutableStateFlow<String?>(null)
    val pendingRecoveryPhrase: StateFlow<String?> = _pendingPhrase.asStateFlow()

    fun start() {
        if (watcher != null) return
        watcher = scope.launch {
            combine(host.enabled, host.localProfileKey, host.privateContextActive) { enabled, profile, hidden -> Triple(enabled, profile, hidden) }
                .distinctUntilChanged()
                .collect { (enabled, profile, hidden) ->
                    if (profile != profileKey) switchProfile(profile)
                    when {
                        hidden -> _state.value = CommunityState.Hidden(privateContext = true)
                        !enabled || host.serverUrl == null -> _state.value = CommunityState.Hidden(privateContext = false)
                        _state.value is CommunityState.Hidden -> refresh()
                    }
                }
        }
    }

    private fun switchProfile(profile: String) {
        profileKey = profile
        api = host.serverUrl?.let { CommunityApi(it, http) }
        keys = keysFactory.forProfile(profile)
        config = null
        _pendingPhrase.value = null
        _state.value = CommunityState.Hidden(false)
    }

    /** (Re)loads config and signs in silently with this profile's device key if it has an account. */
    fun refresh() {
        scope.launch {
            _state.value = CommunityState.Loading
            _state.value = try {
                val api = api ?: return@launch
                if (api.status().paused) {
                    CommunityState.Paused
                } else {
                    val cfg = api.config().also { config = it }
                    if (silentSignIn()) CommunityState.Ready(api.me(), cfg) else CommunityState.SignedOut(cfg)
                }
            } catch (e: CommunityException) {
                failureState(e)
            }
        }
    }

    private fun failureState(e: CommunityException): CommunityState = when {
        e.paused -> CommunityState.Paused
        else -> CommunityState.Resting(if (e.code == "offline") e.message else "Community is resting right now. Please try again later.")
    }

    private suspend fun silentSignIn(): Boolean = authLock.withLock {
        val api = api ?: return false
        val keys = keys ?: return false
        try {
            val challenge = api.challenge("login")
            val result = api.login(challenge.id, keys.publicKey(), keys.sign(challenge.message))
            api.token = result.token
            true
        } catch (e: CommunityException) {
            if (e.code == "no_account") false else throw e
        }
    }

    // ---------------------------------------------------------------- TV copy: linking this TV

    /** Shows a code on the TV (server /v1/link/start). The phone confirms it; then [refresh] signs in. */
    suspend fun startLink(label: String): com.mugiverse.community.api.LinkStart {
        val api = api ?: throw CommunityException(0, "offline", "Friends isn't set up.")
        val keys = keys ?: throw CommunityException(0, "offline", "Friends isn't set up.")
        val challenge = api.challenge("link")
        return api.startLink(challenge.id, keys.publicKey(), keys.sign(challenge.message), label)
    }

    /** "pending", "approved" or "expired". */
    suspend fun linkStatus(linkId: String): String =
        (api ?: throw CommunityException(0, "offline", "Friends isn't set up.")).linkStatus(linkId).status

    /**
     * Runs a Community call, signing in again once if the 12-hour session expired. Paused and
     * resting states are reflected in [state]; other refusals are rethrown for the screen to show.
     */
    suspend fun <T> call(block: suspend (CommunityApi) -> T): T {
        val api = api ?: throw CommunityException(0, "offline", "Community isn't set up.")
        return try {
            block(api)
        } catch (e: CommunityException) {
            when {
                e.signedOut && silentSignIn() -> block(api)
                e.paused || e.resting -> {
                    _state.value = failureState(e)
                    throw e
                }
                else -> throw e
            }
        }
    }

    suspend fun handleAvailable(handle: String) = call { it.handleAvailable(handle) }

    /** The Turnstile bot check (free). Without a configured site key, the server decides (local dev only). */
    private suspend fun turnstile(cfg: CommunityConfig): String {
        val siteKey = cfg.turnstileSiteKey ?: return "not-configured"
        return host.turnstileToken(siteKey) ?: throw CommunityException(403, "turnstile", "Please complete the check.")
    }

    /** Sign-up. Birth year and month are sent once for the age check and not kept by the app or the server. */
    suspend fun register(handle: String, avatar: String, birthYear: Int, birthMonth: Int, invite: String?) {
        val cfg = config ?: throw CommunityException(0, "offline", "Community isn't ready.")
        val api = api ?: return
        val keys = keys ?: return
        val turnstile = turnstile(cfg)
        val challenge = api.challenge("register")
        val result = api.register(challenge.id, keys.publicKey(), keys.sign(challenge.message), handle, avatar, birthYear, birthMonth, cfg.versions, turnstile, invite?.trim()?.takeIf { it.isNotEmpty() })
        api.token = result.token
        _pendingPhrase.value = result.recoveryPhrase
        _state.value = CommunityState.Ready(result.me, cfg)
    }

    /** Moves an existing account to this profile's key using its recovery phrase. */
    suspend fun recover(phrase: String) {
        val cfg = config ?: throw CommunityException(0, "offline", "Community isn't ready.")
        val api = api ?: return
        val keys = keys ?: return
        val turnstile = turnstile(cfg)
        val challenge = api.challenge("recover")
        val result = api.recover(challenge.id, keys.publicKey(), keys.sign(challenge.message), phrase, turnstile)
        api.token = result.token
        _pendingPhrase.value = result.recoveryPhrase
        _state.value = CommunityState.Ready(result.me, cfg)
    }

    fun recoveryPhraseSaved() {
        _pendingPhrase.value = null
    }

    fun updateMe(me: Me) {
        val cfg = config ?: return
        _state.value = CommunityState.Ready(me, cfg)
    }

    suspend fun signOut(everywhere: Boolean) {
        runCatching { call { if (everywhere) it.revokeAll() else it.logout() } }
        api?.token = null
        config?.let { _state.value = CommunityState.SignedOut(it) }
    }

    suspend fun deleteAccount() {
        call { it.deleteAccount() }
        api?.token = null
        keys?.reset()
        config?.let { _state.value = CommunityState.SignedOut(it) }
    }

    // ------------------------------------------------------------ Spoiler Shield progress (device only)

    /** Cinema progress from the app first; otherwise the reader's own local picker value. Never uploaded. */
    suspend fun progressFor(mediaKey: String): ConfirmedProgress? =
        host.confirmedProgress(mediaKey) ?: localProgress(mediaKey)

    fun localProgress(mediaKey: String): ConfirmedProgress? {
        val raw = host.localStore(profileKey).get("progress:$mediaKey") ?: return null
        return runCatching { localJson.decodeFromString(StoredProgress.serializer(), raw).toProgress() }.getOrNull()
    }

    fun setLocalProgress(mediaKey: String, progress: ConfirmedProgress?) {
        host.localStore(profileKey).put("progress:$mediaKey", progress?.let { localJson.encodeToString(StoredProgress.serializer(), StoredProgress.of(it)) })
    }

    // ------------------------------------------------------------ Mature Community and data export

    /** The member's own 18+ confirmation for Mature (the server also checks account age and restrictions). */
    suspend fun confirmMature() = updateMe(call { it.confirmMature() })

    suspend fun leaveMature() = updateMe(call { it.leaveMature() })

    /** Downloads the member's data and hands it to the app to save where they choose. */
    suspend fun exportData() {
        val json = call { it.exportData() }
        host.saveExport("mugiverse-community-export.json", json)
    }

    // ------------------------------------------------------------ staff passkeys (server-verified)

    /** Owner recovery code from the claim or recovery, shown once and then cleared. */
    private val _pendingOwnerCode = MutableStateFlow<String?>(null)
    val pendingOwnerRecoveryCode: StateFlow<String?> = _pendingOwnerCode.asStateFlow()
    fun ownerCodeSaved() {
        _pendingOwnerCode.value = null
    }

    val passkeysAvailable: Boolean get() = keys?.passkeys != null

    private suspend fun createPasskey(api: com.mugiverse.community.api.CommunityApi, purpose: String, code: String? = null): Pair<String, String>? {
        val passkeys = keys?.passkeys ?: return null
        val options = api.passkeyOptions(purpose, code)
        val response = passkeys.create(options.publicKey.toString()) ?: return null
        return options.challengeId to response
    }

    /** Confirms with a passkey: opens the Moderation Center for 10 minutes and allows sensitive actions for 5. */
    suspend fun stepUp(): Boolean {
        val passkeys = keys?.passkeys ?: return false
        return call { api ->
            val options = api.passkeyOptions("assert")
            val response = passkeys.get(options.publicKey.toString()) ?: return@call false
            api.stepUp(options.challengeId, response)
            true
        }
    }

    suspend fun claimOwner(code: String): Boolean = call { api ->
        val (challengeId, response) = createPasskey(api, "owner_claim", code) ?: return@call false
        val result = api.claimOwner(code, challengeId, response)
        _pendingOwnerCode.value = result.ownerRecoveryCode
        updateMe(result.me)
        true
    }

    suspend fun enrollModerator(code: String): Boolean = call { api ->
        val (challengeId, response) = createPasskey(api, "moderator_enroll", code) ?: return@call false
        api.enrollModerator(code, challengeId, response)
        updateMe(api.me())
        true
    }

    /** Adds a backup passkey (needs a passkey confirmation in the last 5 minutes). */
    suspend fun addBackupPasskey(label: String): Boolean = call { api ->
        val (challengeId, response) = createPasskey(api, "add_backup") ?: return@call false
        api.addPasskey(challengeId, response, label)
        true
    }

    suspend fun completeOwnerRecovery(): Boolean = call { api ->
        val (challengeId, response) = createPasskey(api, "owner_recover") ?: return@call false
        val result = api.completeOwnerRecovery(challengeId, response)
        _pendingOwnerCode.value = result.ownerRecoveryCode
        updateMe(result.me)
        true
    }

    suspend fun newOwnerRecoveryCode() {
        _pendingOwnerCode.value = call { it.newOwnerRecoveryCode() }
    }

    // ------------------------------------------------------------ live updates (WebSocket with reconnection)

    private val liveClient by lazy { http.config { install(WebSockets) } }

    /**
     * Emits whenever the server says something changed (and once on every connect or reconnect, so
     * the screen can catch up). Pings carry no content: the screen re-reads through the API with
     * its own filters. Reconnects with growing, randomized delays; stops when collection stops.
     */
    fun live(path: String): Flow<Unit> = channelFlow {
        val out = this
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            val api = api ?: return@channelFlow
            val url = (host.serverUrl ?: return@channelFlow).trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + path
            try {
                liveClient.webSocket(urlString = url, request = { api.token?.let { header("Authorization", "Bearer $it") } }) {
                    val ws = this
                    attempt = 0
                    out.send(Unit)
                    var heard = kotlin.time.TimeSource.Monotonic.markNow()
                    val pinger = ws.launch {
                        while (isActive) {
                            delay(25_000)
                            // The server answers every ping. Silence means the connection died without a word (the
                            // phone slept or changed networks): drop it and connect again, or nothing new ever shows.
                            if (heard.elapsedNow().inWholeMilliseconds > 60_000) {
                                ws.cancel()
                                break
                            }
                            ws.send(Frame.Text("ping"))
                        }
                    }
                    try {
                        for (frame in ws.incoming) {
                            heard = kotlin.time.TimeSource.Monotonic.markNow()
                            if (frame is Frame.Text && frame.readText() != "pong") out.send(Unit)
                        }
                    } finally {
                        pinger.cancel()
                    }
                }
            } catch (e: CancellationException) {
                // only our own stop ends this; a connection dropped above just reconnects
                if (!currentCoroutineContext().isActive) throw e
            } catch (_: Exception) {
                // Dropped or refused: fall through to the reconnect delay.
            }
            attempt++
            // The session may have expired: sign in again silently every few failures.
            if (attempt % 3 == 0) runCatching { silentSignIn() }
            val base = minOf(30_000L, 1_000L shl minOf(attempt, 5))
            delay(base + Random.nextLong(0, 1_000))
        }
    }.conflate()

    // ------------------------------------------------------------ Watch Party

    private val partyOpener = com.mugiverse.community.party.PartySocketOpener { path, block ->
        val api = api ?: throw CommunityException(401, "signed_out", "Sign in to Community.")
        val url = (host.serverUrl ?: throw CommunityException(0, "offline", "Community isn't ready.")).trimEnd('/')
            .replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + path
        liveClient.webSocket(urlString = url, request = { api.token?.let { header("Authorization", "Bearer $it") } }) { block() }
    }

    /** A share's connection: signs in like every other call. */
    fun shareLink(
        roomId: String, shareId: String, host: Boolean,
        onMessage: (com.mugiverse.community.share.ShareMessage) -> Unit,
        onGone: (com.mugiverse.community.share.ShareLink.Gone) -> Unit,
    ) = com.mugiverse.community.share.ShareLink(
        roomId, shareId, host, partyOpener,
        // also signs in again when the session ran out
        stillOn = {
            try {
                call { it.shareNow(roomId) }?.id == shareId
            } catch (e: CommunityException) {
                if (e.status == 404 || e.status == 403) false else null
            }
        },
        scope, onMessage, onGone,
    )

    private val parties = mutableMapOf<String, com.mugiverse.community.party.WatchPartySession>()
    private val _activeParty = MutableStateFlow<com.mugiverse.community.party.WatchPartySession?>(null)

    /** The party whose screen is open; the app's player attaches to it with attachPlayer(). */
    val activeParty: StateFlow<com.mugiverse.community.party.WatchPartySession?> = _activeParty.asStateFlow()

    fun watchParty(partyId: String): com.mugiverse.community.party.WatchPartySession =
        parties.getOrPut(partyId) { com.mugiverse.community.party.WatchPartySession(partyId, partyOpener, scope) }.also {
            it.start()
            _activeParty.value = it
        }

    /** Asks the app to open its own player for the party's title, with the viewer's own source. */
    fun watchTogether(party: com.mugiverse.community.model.PartyInfo, episode: com.mugiverse.community.model.PartyEpisode?) {
        host.watchTogether(party.mediaKey, party.mediaType, party.title, episode)
    }

    fun closeParty(partyId: String) {
        parties.remove(partyId)?.stop()
        if (_activeParty.value?.partyId == partyId) _activeParty.value = null
    }

    fun roomUpdates(roomId: String): Flow<Unit> = live("/v1/rooms/${roomId.encodePath()}/live")

    // ------------------------------------------------------------ MugiVerse Friends

    /** Private social only (public Community switched off on the server). */
    fun privateOnly(): Boolean = config?.privateOnly ?: true

    fun currentConfig(): CommunityConfig? = config

    private val _unread = MutableStateFlow(com.mugiverse.community.model.SocialUnread())

    /** Badge counts only (no names, titles or text), refreshed when Friends opens and while it's open. */
    val unread: StateFlow<com.mugiverse.community.model.SocialUnread> = _unread.asStateFlow()

    suspend fun refreshUnread() {
        runCatching { call { it.unread() } }.onSuccess { _unread.value = it }
    }

    /** Recommendations accepted or dismissed: stored on this device only. */
    fun recommendationState(postId: String): String? = host.localStore(profileKey).get("rec:$postId")

    fun setRecommendationState(postId: String, state: String?) = host.localStore(profileKey).put("rec:$postId", state)

    /** Local reminder for a scheduled party: fixed text, no title, names or spoilers. */
    fun remindParty(partyId: String, atMs: Long) = host.scheduleReminder("party:$partyId", atMs - 5 * 60_000, "A Watch Party with your friends starts soon.")

    fun saveTitle(story: com.mugiverse.community.model.StoryIdentity) = host.saveTitle(story)
    fun findInMySources(story: com.mugiverse.community.model.StoryIdentity) = host.findInMySources(story)
    fun readTogether(story: com.mugiverse.community.model.StoryIdentity) = host.readTogether(story)
    suspend fun extensionsPack(): String? = host.extensionsPack()
    fun describeExtensions(pack: String): String? = host.describeExtensions(pack)
    fun importExtensions(pack: String, from: String) = host.importExtensions(pack, from)
    fun shareExtensionsLink(pack: String) = host.shareExtensionsLink(pack)
    fun shareText(text: String, title: String) = host.shareText(text, title)
    fun copyText(text: String) = host.copyText(text)
    fun extensionsLink(pack: String): String? = host.extensionsLink(pack)
    fun openTitle(mediaKey: String) = host.openTitle(mediaKey)
    suspend fun publicTitle(mediaKey: String) = host.publicTitle(mediaKey)

    /** Staff inbox pings (no content). */
    fun staffUpdates(): Flow<Unit> = live("/v1/staff/live")

    private fun String.encodePath(): String = this.encodeURLPathPart()

    private val localJson = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class StoredProgress(
        val version: String? = null, val season: Int? = null, val episode: Int? = null,
        val volume: Int? = null, val chapter: Double? = null, val finished: Boolean = false,
    ) {
        fun toProgress() = ConfirmedProgress(version, season, episode, volume, chapter, finished)
        companion object {
            fun of(p: ConfirmedProgress) = StoredProgress(p.version, p.season, p.episode, p.volume, p.chapter, p.finished)
        }
    }
}
