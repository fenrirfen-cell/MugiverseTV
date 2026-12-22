package com.mugiverse.community.share

import com.mugiverse.community.party.PartySocketOpener
import io.ktor.http.encodeURLPathPart
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Screen sharing in a private chat (owner-approved, Dec 21). The picture and sound go from phone to phone, encrypted;
// the server only introduces the phones to each other. Sound is what the phone plays, never the microphone.

/** What the person picked before sharing. */
data class ShareChoice(val smooth: Boolean = true, val sound: Boolean = true)

/** Picture size and data limit for a choice (unit-tested): the longer side at most [longSide], even numbers only. */
data class ShareQuality(val longSide: Int, val fps: Int, val maxBitsPerSecond: Int) {
    fun fit(width: Int, height: Int): Pair<Int, Int> {
        val long = maxOf(width, height).coerceAtLeast(1)
        val scale = if (long > longSide) longSide.toDouble() / long else 1.0
        fun even(v: Int) = ((v * scale).toInt() / 2 * 2).coerceAtLeast(2)
        return even(width) to even(height)
    }

    companion object {
        /** About 1 GB an hour. */
        val Smooth = ShareQuality(1280, 30, 2_200_000)
        /** About 400 MB an hour. */
        val DataSaver = ShareQuality(854, 24, 800_000)
        fun of(choice: ShareChoice) = if (choice.smooth) Smooth else DataSaver
    }
}

/** Your own share, while it runs. */
data class MyShare(
    val roomId: String,
    val shareId: String,
    val startedAtMs: Long,
    val sound: Boolean,
    /** Members watching right now (public ids). */
    val watching: List<String> = emptyList(),
    /** The newest reaction: who and which. */
    val reaction: Pair<String, String>? = null,
)

/** The phone's side of screen sharing; the Android app plugs it in (null = not on this device). */
interface ScreenShareDevice {
    val mine: StateFlow<MyShare?>
    /** Android 10 and newer can share what the phone plays. */
    val canShareSound: Boolean
    /** Asks Android for permission, then shares in [roomId]. [title] is the chat's name, shown in the notification. */
    fun start(roomId: String, title: String, choice: ShareChoice)
    fun stop()
    /** Opens the watching screen for a friend's share (or brings its small window back). */
    fun watch(roomId: String, shareId: String, name: String)
}

@Serializable
data class IceServer(val urls: List<String>, val username: String? = null, val credential: String? = null)

@Serializable
data class ShareViewer(val conn: String, val id: String)

/** Everything the server sends on a share connection (one shape, told apart by [t]). */
@Serializable
data class ShareMessage(
    val t: String,
    val ice: List<IceServer> = emptyList(),
    val viewers: List<ShareViewer> = emptyList(),
    val host: Boolean = false,
    val on: Boolean = false,
    val conn: String? = null,
    val id: String? = null,
    val from: String? = null,
    val data: JsonObject? = null,
)

/**
 * One phone's connection to a share: passes connection messages, pings, and connects again by itself after a drop.
 * [onMessage] gets every message; [onGone] is called once when the share is over or can't be joined.
 */
class ShareLink(
    private val roomId: String,
    private val shareId: String,
    private val host: Boolean,
    private val opener: PartySocketOpener,
    /** Is the share still on? null when the server can't be reached. */
    private val stillOn: suspend () -> Boolean?,
    private val scope: CoroutineScope,
    private val onMessage: (ShareMessage) -> Unit,
    private val onGone: (Gone) -> Unit,
) {
    enum class Gone { Ended, Refused, OtherDevice }

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val out = Channel<String>(256)
    private var job: Job? = null

    fun start() {
        if (job == null) job = scope.launch { loop() }
    }

    fun stop() {
        job?.cancel()
    }

    /** To the person sharing, or from them to the viewer [to]. */
    fun send(to: String?, data: JsonObject) {
        out.trySend(buildJsonObject { put("t", "rtc"); if (to != null) put("to", to); put("data", data) }.toString())
    }

    private suspend fun loop() {
        val path = "/v1/rooms/${roomId.encodeURLPathPart()}/share/live?id=$shareId&host=${if (host) 1 else 0}"
        var failures = 0
        while (currentCoroutineContext().isActive) {
            var ended = false
            var code: Short? = null
            try {
                opener.open(path) {
                    val ws = this
                    // meant for the connection before this one
                    while (out.tryReceive().isSuccess) Unit
                    var heard = kotlin.time.TimeSource.Monotonic.markNow()
                    val sender = ws.launch { for (text in out) ws.send(text) }
                    val pinger = ws.launch {
                        while (isActive) {
                            ws.send("ping")
                            delay(20_000)
                            if (heard.elapsedNow().inWholeMilliseconds > 50_000) ws.cancel()
                        }
                    }
                    try {
                        for (frame in ws.incoming) {
                            heard = kotlin.time.TimeSource.Monotonic.markNow()
                            val text = (frame as? Frame.Text)?.readText() ?: continue
                            if (text == "pong") continue
                            val message = runCatching { json.decodeFromString(ShareMessage.serializer(), text) }.getOrNull() ?: continue
                            failures = 0
                            if (message.t == "ended") ended = true else onMessage(message)
                        }
                        code = withTimeoutOrNull(500) { ws.closeReason.await() }?.code
                    } finally {
                        sender.cancel()
                        pinger.cancel()
                    }
                }
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
            } catch (_: Exception) {
                // dropped or refused: see below
            }
            if (ended) return onGone(Gone.Ended)
            // the same account opened it on another phone: that one keeps it
            if (code == 4002.toShort()) return onGone(Gone.OtherDevice)
            failures++
            val on = stillOn()
            if (on == false) return onGone(Gone.Ended)
            // the server answers but keeps saying no: the share is full
            if (on == true && failures >= 4) return onGone(Gone.Refused)
            delay(minOf(10_000L, 500L shl minOf(failures, 5)))
        }
    }
}

/**
 * What the phone plays, on its way to the friends watching (unit-tested): sound arrives in uneven pieces and leaves in
 * even ones. Runs silent until a little is saved up, so it doesn't crackle, and never falls far behind.
 */
class SoundBuffer(private val piece: Int, private val startAt: Int = 3, private val most: Int = 12) {
    private var data = ByteArray(piece * (most + 1))
    private var size = 0
    private var flowing = false

    fun add(from: ByteArray, count: Int) {
        if (count <= 0) return
        if (size + count > data.size) data = data.copyOf(size + count)
        from.copyInto(data, size, 0, count)
        size += count
        val over = size - piece * most
        // drop whole pieces, so left and right never swap
        if (over > 0) drop((over + piece - 1) / piece * piece)
    }

    /** Fills [into] with the next piece; false (and silence) when there isn't enough. */
    fun next(into: ByteArray): Boolean {
        if (!flowing && size >= piece * startAt) flowing = true
        if (size < piece) flowing = false
        if (!flowing) {
            into.fill(0)
            return false
        }
        data.copyInto(into, 0, 0, piece)
        drop(piece)
        return true
    }

    private fun drop(count: Int) {
        data.copyInto(data, 0, count, size)
        size -= count
    }
}
