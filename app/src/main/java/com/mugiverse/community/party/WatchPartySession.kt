package com.mugiverse.community.party

import com.mugiverse.community.model.PartyInfo
import com.mugiverse.community.model.PartyPresence
import com.mugiverse.community.model.PartyState
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlin.random.Random
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Opens an authenticated WebSocket to a Community path (provided by CommunityController). */
fun interface PartySocketOpener {
    suspend fun open(path: String, block: suspend DefaultClientWebSocketSession.() -> Unit)
}

/**
 * One Watch Party connection: server clock, playback state, presence, chat pings and the sync
 * loop that drives the app's player. Reconnects automatically with growing, randomized delays.
 *
 * Sent to the server: control actions, ready answers, reactions, a status, the local position and
 * the video's length (the server shares only a rounded "behind by" and "same/different version"
 * with others). Never sources, hosts, URLs, request headers, file names, torrent hashes, plugin
 * or Debrid details, or profile information. Source eligibility is decided on the device; the
 * server only ever sees the status "unsupported".
 */
class WatchPartySession(
    val partyId: String,
    private val opener: PartySocketOpener,
    private val scope: CoroutineScope,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    data class View(
        val state: PartyState? = null,
        val presence: List<PartyPresence> = emptyList(),
        val you: String? = null,
        val connected: Boolean = false,
        val behindMs: Long? = null,
        val notice: String? = null,
        val ended: Boolean = false,
        val removed: Boolean = false,
        /** Increases whenever chat changed (the screen re-reads messages through the API). */
        val chatVersion: Int = 0,
        val syncStatus: SyncStatus = SyncStatus.Synchronizing,
        /** Why this person's source can't be synced (they stay in the party and chat). */
        val unsupported: Eligibility.Reason? = null,
        /** Manual timing adjustment in milliseconds (automatic sync is the default: 0). */
        val offsetMs: Long = 0L,
        /** Recent emoji reactions (newest last), shown briefly over the video. */
        val reactions: List<PartyReaction> = emptyList(),
    ) {
        val isHost: Boolean get() = you != null && state?.host == you
        val canControl: Boolean get() = isHost || state?.everyoneControls == true
    }

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val _view = MutableStateFlow(View())
    val view: StateFlow<View> = _view.asStateFlow()

    private val clock = PartyClock(timeSource)
    private val driver = SyncDriver()
    private val sendQueue = Channel<String>(capacity = 32)
    private val pendingSync = mutableMapOf<Int, TimeMark>()
    private var lastServerMs = 0L
    private var lastServerMark: TimeMark = timeSource.markNow()
    private var connection: Job? = null
    private var driving: Job? = null
    private var player: WatchPartyPlayer? = null
    /** The source that was checked, tied to its local key. Null = nothing checked: nothing syncs. */
    private var checked: CheckedSource? = null
    private val eligibility: Eligibility get() = checked?.eligibility ?: Eligibility.Unsupported(Eligibility.Reason.UnknownSource)

    /**
     * True only while the player is playing exactly the source that was checked and found
     * supported. A newly selected source (different key, or no key) never inherits an old result.
     */
    private fun verified(snapshot: PlayerSnapshot?): Boolean {
        val c = checked ?: return false
        return c.eligibility == Eligibility.Supported && snapshot?.sourceKey != null && snapshot.sourceKey == c.key
    }
    private var lastStatus: String? = null
    private var lastSeekMark: TimeMark? = null
    private var reactionSeq = 0L

    fun start() {
        if (connection?.isActive == true) return
        connection = scope.launch { connectLoop() }
    }

    fun stop() {
        connection?.cancel()
        driving?.cancel()
        player = null
        _view.update { it.copy(connected = false) }
    }

    // -------------------------------------------------------------- actions

    private fun send(message: JsonObject) {
        sendQueue.trySend(message.toString())
    }

    /** Tests: everything queued for the server so far. */
    internal fun drainOutgoing(): List<String> = buildList {
        while (true) add(sendQueue.tryReceive().getOrNull() ?: break)
    }

    private fun control(action: String, positionMs: Long? = null) = send(buildJsonObject {
        put("t", "control"); put("action", action); positionMs?.let { put("positionMs", it) }
    })

    fun play(positionMs: Long? = null) = control("play", positionMs)
    fun pause(positionMs: Long? = null) = control("pause", positionMs)
    fun seek(positionMs: Long) = control("seek", positionMs)
    fun startReadyCheck() = send(buildJsonObject { put("t", "ready_check") })
    fun answerReady(ready: Boolean) = send(buildJsonObject { put("t", "ready"); put("ready", ready) })
    fun setEpisode(season: Int, episode: Int) = send(buildJsonObject { put("t", "episode"); put("season", season); put("episode", episode) })
    fun setEveryoneControls(on: Boolean) = send(buildJsonObject { put("t", "settings"); put("everyoneControls", on) })

    /** Emoji reactions from the fixed set (no text, no images). */
    fun react(emoji: String) {
        if (emoji in REACTIONS) send(buildJsonObject { put("t", "react"); put("emoji", emoji) })
    }

    /** Manual timing adjustment, ±60 s in small steps; 0 = automatic. */
    fun adjustTiming(offsetMs: Long) {
        val clamped = offsetMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
        driver.offsetMs = clamped
        _view.update { it.copy(offsetMs = clamped) }
        driver.rejoin()
    }

    /** Resync: back to the party's position now (keeps any manual adjustment). */
    fun resync() {
        driver.rejoin()
        _view.update { it.copy(behindMs = null, notice = null) }
    }
    /**
     * The app's player reports what the viewer did with its own controls. The host's actions go
     * to the party; a viewer without control simply falls behind and can rejoin.
     */
    fun onLocalPlay(positionMs: Long) {
        val v = _view.value
        if (v.canControl) play(positionMs) else rejoin()
    }

    fun onLocalPause(positionMs: Long) {
        val v = _view.value
        if (v.canControl) pause(positionMs) else driver.goBehind()
    }

    fun onLocalSeek(positionMs: Long) {
        val v = _view.value
        if (v.canControl) seek(positionMs) else driver.goBehind()
    }

    fun rejoin() {
        driver.rejoin()
        _view.update { it.copy(behindMs = null) }
    }

    // -------------------------------------------------------------- player

    /**
     * Starts driving the app's player (call when the player opens; null when it closes) with the
     * source that was checked on the device by [SourceEligibility.checkSource]. Nothing is synced
     * unless that check said "supported" AND the player reports the same source key. An
     * unsupported source isn't synced at all: the player is left alone and the person stays in
     * the party and chat.
     */
    fun attachPlayer(player: WatchPartyPlayer?, source: CheckedSource?) {
        this.player = player
        this.checked = source
        driving?.cancel()
        driver.reset()
        driver.offsetMs = _view.value.offsetMs
        val unsupported = (eligibility as? Eligibility.Unsupported)?.reason
        _view.update { it.copy(unsupported = unsupported, syncStatus = if (unsupported != null) SyncStatus.UnsupportedSource else SyncStatus.Synchronizing, behindMs = null) }
        if (player == null || unsupported != null) {
            lastStatus = null
            reportStatus(force = true)
            return
        }
        driving = scope.launch {
            var lastSeek: TimeMark? = null
            var lastCorrection: TimeMark? = null
            var lastHeartbeat = timeSource.markNow()
            var holding = false
            while (isActive) {
                val state = _view.value.state
                val p = this@WatchPartySession.player ?: break
                if (state != null) {
                    val snapshot = p.snapshot()
                    if (!verified(snapshot)) {
                        // The player switched to a source that hasn't been checked (or the key is
                        // missing): stop syncing at once and wait for updateSource().
                        if (!holding) {
                            holding = true
                            if (driver.correcting) p.apply(PlayerCommand.SetSpeed(state.rate))
                            driver.reset()
                            _view.update { it.copy(syncStatus = SyncStatus.UnsupportedSource, unsupported = Eligibility.Reason.SourceChanged, behindMs = null) }
                            reportStatus(force = true)
                        }
                        delay(TICK_MS)
                        continue
                    }
                    if (holding) {
                        holding = false
                        _view.update { it.copy(unsupported = null) }
                        lastStatus = null
                    }
                    val now = serverNow()
                    val sinceCorrection = lastCorrection?.elapsedNow()?.inWholeMilliseconds
                    val commands = driver.step(state, snapshot, now, lastSeek?.elapsedNow()?.inWholeMilliseconds, sinceCorrection)
                    if (sinceCorrection == null || sinceCorrection >= PartySync.CORRECTION_INTERVAL_MS) lastCorrection = timeSource.markNow()
                    for (c in commands) {
                        p.apply(c)
                        if (c is PlayerCommand.SeekTo) {
                            lastSeek = timeSource.markNow()
                            lastSeekMark = lastSeek
                        }
                    }
                    val status = syncStatusFor(snapshot, state)
                    if (status != _view.value.syncStatus) _view.update { it.copy(syncStatus = status) }
                    val behindMs = if (driver.behind) (PartySync.expectedPositionMs(state, now, snapshot.durationMs) - snapshot.positionMs).coerceAtLeast(0L) else null
                    if (behindMs != _view.value.behindMs) _view.update { it.copy(behindMs = behindMs?.let { ms -> ms / 1000 * 1000 }) }
                    val heartbeat = lastHeartbeat.elapsedNow().inWholeMilliseconds >= HEARTBEAT_MS
                    if (reportStatus(force = heartbeat)) lastHeartbeat = timeSource.markNow()
                }
                delay(TICK_MS)
            }
        }
    }

    /** Sends the viewer's status when it changes (and as a slow heartbeat). Returns true if sent. */
    private fun reportStatus(force: Boolean): Boolean {
        val raw = player?.snapshot()
        // Position and length are only sent for the verified source.
        val snapshot = if (verified(raw)) raw else null
        val status = when {
            player != null && snapshot == null -> "unsupported"
            snapshot == null -> "away"
            snapshot.isLoading && _view.value.state?.playing == true -> "buffering"
            snapshot.isLoading -> "loading"
            snapshot.isPlaying -> "playing"
            else -> "paused"
        }
        if (!force && status == lastStatus) return false
        lastStatus = status
        send(buildJsonObject {
            put("t", "status"); put("status", status)
            snapshot?.let {
                put("positionMs", it.positionMs)
                if (it.durationMs > 0L) put("durationMs", it.durationMs)
            }
        })
        return true
    }

    /**
     * The source changed (another stream, plugin, quality or episode): call with the new check
     * every time. Until it arrives, the loop above already holds sync because the player's source
     * key no longer matches. Switching to an unsupported source stops sync for this person only.
     */
    fun updateSource(source: CheckedSource) {
        if (source == checked) return
        val p = player
        if (p != null && eligibility == Eligibility.Supported && source.eligibility is Eligibility.Unsupported) {
            // Hand the player back in a normal state (no leftover speed nudge).
            p.apply(PlayerCommand.SetSpeed(_view.value.state?.rate ?: 1f))
        }
        attachPlayer(p, source)
    }

    private fun syncStatusFor(snapshot: PlayerSnapshot, state: PartyState): SyncStatus {
        val v = _view.value
        val mine = v.presence.firstOrNull { it.id == v.you }
        return when {
            eligibility is Eligibility.Unsupported -> SyncStatus.UnsupportedSource
            snapshot.isLoading -> SyncStatus.Buffering
            !clock.isSynced -> SyncStatus.TimingUncertain
            mine?.version == "different" -> SyncStatus.DifferentVersion
            driver.behind -> SyncStatus.Synchronizing
            driver.correcting || (lastSeekMark?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE) < PartySync.SEEK_SETTLE_MS -> SyncStatus.Synchronizing
            else -> SyncStatus.InSync
        }
    }

    private fun serverNow(): Long = clock.nowMs(lastServerMs + lastServerMark.elapsedNow().inWholeMilliseconds)

    // -------------------------------------------------------------- connection

    private suspend fun connectLoop() {
        var attempt = 0
        while (scope.isActive) {
            try {
                opener.open("/v1/parties/$partyId/live") {
                    attempt = 0
                    clock.reset()
                    pendingSync.clear()
                    _view.update { it.copy(connected = true, notice = null) }
                    val sender = launch { for (text in this@WatchPartySession.sendQueue) send(Frame.Text(text)) }
                    val keepAlive = launch {
                        // Clock samples: a quick burst, then one every two minutes. Keep-alive pings are
                        // answered by Cloudflare without waking the party (no billed duration).
                        for (n in 1..5) {
                            sample(n)
                            delay(300)
                        }
                        var n = 6
                        while (isActive) {
                            delay(PING_MS)
                            send(Frame.Text("ping")) // answered by the server without waking the party
                            if (n % 4 == 0) sample(n)
                            n++
                        }
                    }
                    lastStatus = null
                    reportStatus(force = true)
                    try {
                        for (frame in incoming) if (frame is Frame.Text) handle(frame.readText())
                    } finally {
                        sender.cancel()
                        keepAlive.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // dropped or refused; retry below
            }
            _view.update { it.copy(connected = false) }
            if (_view.value.ended || _view.value.removed) return
            attempt++
            delay(minOf(30_000L, 1_000L shl minOf(attempt, 5)) + Random.nextLong(0, 1_000))
        }
    }

    private fun sample(n: Int) {
        pendingSync[n] = timeSource.markNow()
        sendQueue.trySend(buildJsonObject { put("t", "sync"); put("n", n) }.toString())
    }

    internal fun handle(text: String) {
        if (text == "pong") return
        val msg = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        msg["serverMs"]?.jsonPrimitive?.long?.let {
            lastServerMs = it
            lastServerMark = timeSource.markNow()
        }
        if (msg["type"]?.jsonPrimitive?.content == "changed") {
            _view.update { it.copy(chatVersion = it.chatVersion + 1) }
            return
        }
        when (msg["t"]?.jsonPrimitive?.content) {
            "sync" -> {
                val n = msg["n"]?.jsonPrimitive?.content?.toIntOrNull() ?: return
                val sentAt = pendingSync.remove(n) ?: return
                msg["serverMs"]?.jsonPrimitive?.long?.let { clock.addSample(it, sentAt) }
            }
            "hello", "snapshot" -> {
                val state = msg["state"]?.let { json.decodeFromJsonElement(PartyState.serializer(), it) }
                val presence = presenceOf(msg)
                driver.reset()
                _view.update { it.copy(state = state, presence = presence ?: it.presence, you = msg["you"]?.jsonPrimitive?.content ?: it.you) }
            }
            "state" -> {
                val state = msg["state"]?.let { json.decodeFromJsonElement(PartyState.serializer(), it) } ?: return
                val current = _view.value.state
                if (current != null && state.seq < current.seq) return
                val notice = when (msg["action"]?.jsonPrimitive?.content) {
                    "host_away" -> "The host disconnected. Playback paused."
                    "host_back" -> "The host is back."
                    "host" -> if (state.host == _view.value.you) "You're the host now." else "The host changed."
                    "ready_check" -> "Ready check: are you ready?"
                    "episode" -> state.episode?.let { "Next: season ${it.season}, episode ${it.episode}" }
                    else -> null
                }
                _view.update { it.copy(state = state, notice = notice ?: it.notice) }
            }
            "presence" -> presenceOf(msg)?.let { p -> _view.update { it.copy(presence = p) } }
            "reaction" -> {
                val emoji = msg["emoji"]?.jsonPrimitive?.content?.takeIf { it in REACTIONS } ?: return
                val from = msg["from"]?.jsonPrimitive?.content ?: return
                val r = PartyReaction(++reactionSeq, from, emoji)
                _view.update { it.copy(reactions = (it.reactions + r).takeLast(12)) }
            }
            "error" -> _view.update { it.copy(notice = msg["message"]?.jsonPrimitive?.content) }
            "ended" -> _view.update { it.copy(ended = true, state = it.state?.copy(ended = true, playing = false)) }
            "kicked" -> _view.update { it.copy(removed = true) }
        }
    }

    private fun presenceOf(msg: JsonObject): List<PartyPresence>? =
        (msg["presence"] ?: msg["members"])?.jsonArray?.mapNotNull {
            runCatching { json.decodeFromJsonElement(PartyPresence.serializer(), it) }.getOrNull()
        }

    companion object {
        val REACTIONS = listOf("like", "love", "laugh", "wow", "sad", "fire", "clap", "think")
        const val MAX_OFFSET_MS = 60_000L
        const val TICK_MS = 500L
        const val HEARTBEAT_MS = 120_000L
        const val PING_MS = 30_000L
    }
}

/** What each person sees about their own sync. */
enum class SyncStatus(val label: String) {
    InSync("In sync"),
    Buffering("Buffering"),
    Synchronizing("Synchronizing"),
    DifferentVersion("Different version"),
    TimingUncertain("Timing uncertain"),
    UnsupportedSource("Unsupported source"),
}

data class PartyReaction(val id: Long, val from: String, val emoji: String)
