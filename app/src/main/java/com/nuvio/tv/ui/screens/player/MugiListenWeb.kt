package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.util.Base64
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.nuvio.tv.fenrir.assistant.MugiAssistant.t
import com.nuvio.tv.ui.screens.player.audiosync.PcmTimestampTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Personal Audio for phones without the app, iPhones above all (owner, Dec 22; plain timing test). A QR code opens a page
 * this TV serves on the home Wi-Fi (`assets/mugi_listen.html`). The TV opens the same video a second time, takes only the
 * sound of the chosen language and sends it, a few seconds ahead; the page plays each piece exactly on the picture.
 * Works with torrents too, since the TV itself reads them. One phone at a time. The page's messages are in [Client].
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal object MugiListenWeb {
    /** What the QR code opens; null = off. */
    val address = MutableStateFlow<String?>(null)
    val listening = MutableStateFlow(false)

    private var job: Job? = null
    private var server: ServerSocket? = null
    private var key = ""
    private var page: ByteArray = ByteArray(0)
    @Volatile private var client: Client? = null

    fun start(c: PlayerRuntimeController, host: String?) {
        stop()
        if (host == null) return
        key = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        job = c.scope.launch {
            val socket = withContext(Dispatchers.IO) {
                page = runCatching { c.context.assets.open("mugi_listen.html").use { it.readBytes() } }.getOrDefault(ByteArray(0))
                runCatching { ServerSocket(0, 8) }.getOrNull()
            } ?: return@launch
            server = socket
            address.value = "http://$host:${socket.localPort}/$key"
            launch(Dispatchers.IO) { accept(this, socket) }
            follow(c)
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        address.value = null
        listening.value = false
        val s = server
        val old = client
        server = null
        client = null
        Thread {
            old?.goodbye()
            runCatching { s?.close() }
        }.start()
    }

    /** Tells the page where the picture is, and keeps the sound a few seconds ahead of it. */
    private suspend fun follow(c: PlayerRuntimeController) {
        var reader: Reader? = null
        var serving: Client? = null
        var url: String? = null
        try {
            while (true) {
                val me = client
                if (me !== serving || (me != null && c.currentStreamUrl != url)) {
                    reader?.close()
                    reader = null
                    serving = me
                    url = c.currentStreamUrl
                    if (me != null) {
                        me.text(JSONObject().put("t", "title").put("title", c._uiState.value.title))
                        reader = if (c.currentClearKeys != null) {
                            me.problem(t("This video is protected. Try another source on the TV.", "Este video está protegido. Prueba otra fuente en la TV."))
                            null
                        } else Reader(c.context, me, c.currentStreamUrl, c.currentHeaders, c.currentStreamMimeType)
                    }
                }
                val at = c.currentPlaybackPositionMs()
                if (me != null && at != null) {
                    val ui = c._uiState.value
                    me.text(JSONObject().put("t", "s").put("p", at).put("at", SystemClock.elapsedRealtime()).put("on", c.isPlaybackCurrentlyPlaying() && !ui.isBuffering).put("v", ui.playbackSpeed.toDouble()))
                    reader?.follow(at)
                }
                delay(250)
            }
        } finally {
            reader?.close()
        }
    }

    // ---------------------------------------------------------------- the sound

    /** Reads the video a second time, only for its sound, as fast as [Client] takes it. Main thread. */
    private class Reader(context: Context, private val client: Client, url: String, headers: Map<String, String>, mime: String?) {
        private val sink = SendingSink(DefaultAudioSink.Builder(context).build(), client)
        private val player: ExoPlayer
        private var ready = false

        init {
            val sources = PlayerPlaybackNetworking.createDataSourceFactory(context, headers)
            val renderers = object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink = sink
                override fun buildVideoRenderers(
                    context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean,
                    eventHandler: Handler, eventListener: VideoRendererEventListener, allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>,
                ) = Unit
            }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER).setEnableDecoderFallback(true)
            player = ExoPlayer.Builder(context, renderers).setMediaSourceFactory(DefaultMediaSourceFactory(sources)).build().apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setPreferredAudioLanguage(client.language).build()
                addListener(object : Player.Listener {
                    override fun onTracksChanged(tracks: Tracks) = tell(tracks)
                    override fun onPlayerError(error: PlaybackException) = client.problem(t("The TV couldn't read the sound of this source. Try another one.", "La TV no pudo leer el sonido de esta fuente. Prueba otra."))
                })
                setMediaItem(MediaItem.Builder().setUri(url).setMimeType(mime).build())
                prepare()
                playWhenReady = true
            }
        }

        fun follow(at: Long) {
            client.takePick()?.let { choose(it) }
            val from = sink.fromMs
            val to = sink.toMs
            // started, jumped on the TV, or the phone chose another language: read from the picture's place
            if (!ready || (from >= 0 && at < from - 200) || (to >= 0 && at > to + 1_500)) {
                ready = true
                client.fresh()
                sink.restart()
                player.seekTo(at.coerceAtLeast(0L))
            }
            sink.untilMs = at + AHEAD_MS
        }

        private fun voices(tracks: Tracks) = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g to it } }

        private fun tell(tracks: Tracks) {
            val list = JSONArray()
            voices(tracks).forEachIndexed { i, (g, n) ->
                val f = g.getTrackFormat(n)
                val language = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.forLanguageTag(t("en", "es"))).replaceFirstChar { c -> c.uppercase() } }
                val name = listOfNotNull(language, f.label?.takeIf { it.isNotBlank() && it != language }).joinToString(", ")
                list.put(JSONObject().put("i", i).put("name", name.ifBlank { t("Language ", "Idioma ") + (i + 1) }).put("on", g.isTrackSelected(n)))
            }
            if (list.length() > 0) client.text(JSONObject().put("t", "tracks").put("list", list))
        }

        private fun choose(index: Int) {
            val (g, n) = voices(player.currentTracks).getOrNull(index) ?: return
            client.language = g.getTrackFormat(n).language
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, n)).build()
            ready = false
        }

        fun close() {
            sink.closed = true
            player.release()
        }
    }

    /**
     * Where the sound goes instead of the TV's speakers: decoded pieces of 100 ms, two channels, each with its place in the
     * video. "Plays" as fast as it's allowed to, up to [untilMs]. All but the @Volatile fields: the reading player's thread.
     */
    private class SendingSink(nothing: AudioSink, private val client: Client) : ForwardingAudioSink(nothing) {
        @Volatile var untilMs = 0L
        @Volatile var fromMs = -1L
        @Volatile var toMs = -1L
        @Volatile var closed = false
        private var format: Format? = null
        private var offsetUs = 0L
        private var positionUs = C.TIME_UNSET
        private val clock = PcmTimestampTracker()
        private val piece = ByteBuffer.allocate(16 + 9_600 * 4).order(ByteOrder.LITTLE_ENDIAN)
        private var pieceUs = 0L
        private var ended = false

        /** The places sent before don't count any more. */
        fun restart() { fromMs = -1L; toMs = -1L }

        private fun plain(f: Format) = f.sampleMimeType == MimeTypes.AUDIO_RAW && (f.pcmEncoding == C.ENCODING_PCM_16BIT || f.pcmEncoding == C.ENCODING_PCM_FLOAT)
        // only decoded sound: everything else is decoded by the player first
        override fun supportsFormat(format: Format) = plain(format)
        override fun getFormatSupport(format: Format) = if (plain(format)) AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY else AudioSink.SINK_FORMAT_UNSUPPORTED

        override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
            format = inputFormat
            start()
        }

        override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) { offsetUs = outputStreamOffsetUs; clock.reset() }

        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
            val f = format ?: return true
            if (closed) { buffer.position(buffer.limit()); return true }
            val float = f.pcmEncoding == C.ENCODING_PCM_FLOAT
            val size = (if (float) 4 else 2) * f.channelCount
            val frames = buffer.remaining() / size
            if (frames <= 0) { buffer.position(buffer.limit()); return true }
            val mediaUs = presentationTimeUs - offsetUs
            if (mediaUs / 1_000 > untilMs || !client.hasRoom()) return false
            val at = clock.resolve(mediaUs, frames, f.sampleRate)
            val data = buffer.duplicate().order(ByteOrder.nativeOrder())
            for (i in 0 until frames) {
                if (piece.position() == 0) {
                    pieceUs = at + i * 1_000_000L / f.sampleRate
                    piece.putDouble(pieceUs / 1_000.0).putInt(f.sampleRate).putInt(0)
                }
                val from = data.position() + i * size
                fun ch(n: Int): Float = if (float) data.getFloat(from + n * 4) else data.getShort(from + n * 2) / 32_768f
                // surround into two: the voices sit in the middle channel
                val n = f.channelCount
                val l = when { n == 1 || n == 2 -> ch(0); n in 6..8 -> (ch(0) + 0.8f * ch(2) + 0.5f * ch(4)) * 0.6f; else -> (ch(0) + 0.8f * ch(2)) * 0.6f }
                val r = when { n == 1 -> l; n == 2 -> ch(1); n in 6..8 -> (ch(1) + 0.8f * ch(2) + 0.5f * ch(5)) * 0.6f; else -> (ch(1) + 0.8f * ch(2)) * 0.6f }
                piece.putShort((l * 32_767f).coerceIn(-32_768f, 32_767f).toInt().toShort()).putShort((r * 32_767f).coerceIn(-32_768f, 32_767f).toInt().toShort())
                if (piece.position() >= 16 + f.sampleRate / 10 * 4 || !piece.hasRemaining()) send(f)
            }
            buffer.position(buffer.limit())
            positionUs = presentationTimeUs + frames * 1_000_000L / f.sampleRate
            return true
        }

        private fun send(f: Format) {
            val bytes = piece.array().copyOf(piece.position())
            val startMs = pieceUs / 1_000
            if (fromMs < 0) fromMs = startMs
            toMs = startMs + (piece.position() - 16) / 4 * 1_000L / f.sampleRate
            piece.clear()
            client.sound(bytes)
        }

        private fun start() {
            piece.clear()
            clock.reset()
            ended = false
        }

        override fun getCurrentPositionUs(sourceEnded: Boolean): Long = if (positionUs == C.TIME_UNSET) AudioSink.CURRENT_POSITION_NOT_SET else positionUs
        override fun handleDiscontinuity() { clock.reset() }
        override fun flush() { start(); positionUs = C.TIME_UNSET; restart() }
        override fun reset() { flush(); format = null }
        override fun release() = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun hasPendingData() = !ended && positionUs != C.TIME_UNSET
        override fun playToEndOfStream() { format?.let { if (piece.position() > 16) send(it) }; ended = true }
        override fun isEnded() = ended
        override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit
        override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT
        override fun setVolume(volume: Float) = Unit
    }

    // ---------------------------------------------------------------- the page

    /** One open page. [text] and [sound] line up; a slow phone makes the reading wait, never the TV's own player. */
    private class Client(private val socket: Socket) {
        private class Out(val bytes: ByteArray, val binary: Boolean, val fresh: Int)
        private val out = ArrayBlockingQueue<Out>(200)
        private val stream = socket.getOutputStream()
        @Volatile private var pick: Int? = null
        /** Counts the jumps: sound from before the last one isn't sent any more. */
        @Volatile private var turn = 0
        @Volatile var language: String? = Locale.getDefault().language

        fun hasRoom() = out.size < 120
        fun text(o: JSONObject) { out.offer(Out(o.toString().toByteArray(), false, -1)) }
        fun sound(bytes: ByteArray) { out.offer(Out(bytes, true, turn)) }
        fun problem(text: String) = text(JSONObject().put("t", "problem").put("text", text))
        fun fresh() { turn++; text(JSONObject().put("t", "reset")) }
        fun takePick(): Int? = pick.also { pick = null }

        fun write(scope: CoroutineScope) {
            while (scope.isActive && !socket.isClosed) {
                val o = out.poll(1, TimeUnit.SECONDS) ?: continue
                if (o.fresh >= 0 && o.fresh != turn) continue
                frame(o.bytes, if (o.binary) 2 else 1)
            }
        }

        private fun frame(bytes: ByteArray, kind: Int) = synchronized(stream) {
            val n = bytes.size
            val head = when {
                n < 126 -> byteArrayOf((0x80 or kind).toByte(), n.toByte())
                n < 65_536 -> byteArrayOf((0x80 or kind).toByte(), 126, (n shr 8).toByte(), n.toByte())
                else -> ByteBuffer.allocate(10).put((0x80 or kind).toByte()).put(127).putLong(n.toLong()).array()
            }
            stream.write(head)
            stream.write(bytes)
            stream.flush()
        }

        fun read(input: InputStream) {
            while (true) {
                val kind = input.read()
                val second = input.read()
                if (kind < 0 || second < 0) return
                var n = second and 127
                if (n == 126) n = (input.read() shl 8) or input.read()
                // the page only sends short notes, always masked
                if (n > 4_096 || second and 128 == 0) return
                val mask = take(input, 4) ?: return
                val data = take(input, n) ?: return
                for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
                when (kind and 15) {
                    8 -> return
                    9 -> frame(data, 10)
                    1 -> {
                        val at = SystemClock.elapsedRealtime()
                        val o = runCatching { JSONObject(String(data)) }.getOrNull() ?: continue
                        when (o.optString("t")) {
                            // answered right here, not in the line: the clocks are compared with this
                            "ping" -> frame(JSONObject().put("t", "pong").put("sent", o.optDouble("sent")).put("at", at).toString().toByteArray(), 1)
                            "pick" -> pick = o.optInt("i", -1)
                        }
                    }
                }
            }
        }

        private fun take(input: InputStream, n: Int): ByteArray? {
            val b = ByteArray(n)
            var got = 0
            while (got < n) {
                val r = input.read(b, got, n - got)
                if (r < 0) return null
                got += r
            }
            return b
        }

        fun goodbye() {
            runCatching { frame("{\"t\":\"off\"}".toByteArray(), 1) }
            close()
        }

        fun close() { runCatching { socket.close() } }
    }

    private suspend fun accept(scope: CoroutineScope, socket: ServerSocket) {
        while (scope.isActive) {
            val s = runCatching { socket.accept() }.getOrNull() ?: return
            // the home network only
            if (!s.inetAddress.isSiteLocalAddress && !s.inetAddress.isLinkLocalAddress) { runCatching { s.close() }; continue }
            scope.launch(Dispatchers.IO) {
                try { serve(scope, s) } catch (_: Exception) { /* the phone left; the page connects again by itself */ } finally { runCatching { s.close() } }
            }
        }
    }

    private fun serve(scope: CoroutineScope, s: Socket) {
        s.tcpNoDelay = true
        s.soTimeout = 10_000
        val input = BufferedInputStream(s.getInputStream())
        val asked = (line(input) ?: return).split(' ').getOrNull(1).orEmpty()
        val path = asked.substringBefore('?')
        val headers = mutableMapOf<String, String>()
        while (true) {
            val l = line(input) ?: return
            if (l.isEmpty()) break
            if (headers.size > 60) return
            headers[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim()
        }
        val out = s.getOutputStream()
        fun answer(status: String, body: ByteArray, type: String = "text/plain") {
            out.write("HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(body)
            out.flush()
        }
        // the long random address is the key: only someone who sees the TV has it
        val parts = path.trim('/').split('/')
        if (!MessageDigest.isEqual(parts[0].toByteArray(), key.toByteArray())) return answer("404 Not Found", ByteArray(0))
        val hello = headers["sec-websocket-key"]
        if (parts.getOrNull(1) != "ws" || hello == null) return answer("200 OK", page, "text/html")
        val accept = Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((hello + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()), Base64.NO_WRAP)
        out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
        out.flush()
        val me = Client(s)
        // starts in the phone's own language, when the video has it
        asked.substringAfter("?l=", "").take(2).takeIf { l -> l.length == 2 && l.all { it in 'a'..'z' } }?.let { me.language = it }
        client?.goodbye()
        client = me
        listening.value = true
        scope.launch(Dispatchers.IO) { try { me.write(scope) } catch (_: Exception) { me.close() } }
        try {
            me.read(input)
        } finally {
            me.close()
            if (client === me) {
                client = null
                listening.value = false
            }
        }
    }

    private fun line(input: InputStream): String? {
        val b = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            b.append(c.toChar())
            if (b.length > 8_192) return null
        }
    }

    private const val AHEAD_MS = 8_000L
}
