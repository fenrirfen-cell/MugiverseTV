package com.mugiverse.community.share

import android.content.Context
import android.media.AudioAttributes
import com.mugiverse.community.state.CommunityController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.webrtc.AudioTrack
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

// TV copy of the phone's watching side (ScreenWatchActivity.kt there), without reactions. Keep the two in step.

enum class WatchState { Connecting, Live, Waiting, CantConnect, Full, OtherPhone, Ended }

/** One friend's share being watched. Main thread only. */
internal class WatchSession(
    private val context: Context,
    private val controller: CommunityController,
    private val roomId: String,
    val shareId: String,
    val name: String,
    private val onSize: (Int, Int) -> Unit,
    private val onLive: (Boolean) -> Unit,
) {
    data class Ui(
        val state: WatchState = WatchState.Connecting,
        val hasSound: Boolean = false,
        val soundOn: Boolean = true,
    )

    val ui = MutableStateFlow(Ui())
    val over: Boolean get() = ui.value.state.let { it == WatchState.Ended || it == WatchState.OtherPhone }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val egl = run { Rtc.init(context); EglBase.create() }
    private val audioModule = JavaAudioDeviceModule.builder(context.applicationContext)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        .createAudioDeviceModule()
    private val factory: PeerConnectionFactory
    private var renderer: SurfaceViewRenderer? = null
    private var link: ShareLink? = null
    private var ice: List<IceServer> = emptyList()
    private var peer: Peer? = null
    private var video: VideoTrack? = null
    private var audio: AudioTrack? = null
    private var connected = false
    private var seenPicture = false
    private var paused = false
    private var again = 0
    private var timer: Job? = null
    private var closed = false

    init {
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
    }

    fun view(context: Context): SurfaceViewRenderer = SurfaceViewRenderer(context).also { r ->
        r.init(egl.eglBaseContext, object : RendererCommon.RendererEvents {
            override fun onFirstFrameRendered() { scope.launch { seenPicture = true; settle() } }
            override fun onFrameResolutionChanged(width: Int, height: Int, rotation: Int) {
                scope.launch { if (rotation % 180 == 0) onSize(width, height) else onSize(height, width) }
            }
        })
        r.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        r.setEnableHardwareScaler(true)
        renderer = r
        video?.addSink(r)
    }

    fun start() {
        link?.stop()
        dropPeer()
        set(WatchState.Connecting)
        link = controller.shareLink(roomId, shareId, host = false, onMessage = ::onMessage) { gone ->
            // a picture that still arrives directly is only over when the share is
            dropPeer()
            timer?.cancel()
            set(when (gone) { ShareLink.Gone.Ended -> WatchState.Ended; ShareLink.Gone.Refused -> WatchState.Full; ShareLink.Gone.OtherDevice -> WatchState.OtherPhone })
        }.also { it.start() }
        giveUpAfter(30_000)
    }

    fun retry() {
        again = 0
        start()
    }

    /** Not connected in time: say so instead of waiting forever. */
    private fun giveUpAfter(ms: Long) {
        timer?.cancel()
        timer = scope.launch {
            delay(ms)
            if (!connected) fail()
        }
    }

    private fun fail() {
        timer?.cancel()
        link?.stop()
        dropPeer()
        set(WatchState.CantConnect)
    }

    private fun onMessage(m: ShareMessage) {
        if (closed) return
        when (m.t) {
            "welcome" -> {
                ice = m.ice
                if (!m.host && !connected) waitForHost()
            }
            // while their connection to the server blinks, the picture can keep coming
            "host" -> if (m.on) { if (!connected) { set(WatchState.Connecting); giveUpAfter(30_000) } } else if (!connected) waitForHost()
            "rtc" -> {
                val data = m.data ?: return
                when (data.text("kind")) {
                    "react" -> Unit
                    "offer" -> {
                        dropPeer()
                        if (ui.value.state != WatchState.Live) set(WatchState.Connecting)
                        giveUpAfter(25_000)
                        peer = Peer(
                            factory, ice, scope, send = { link?.send(null, it) }, onState = ::onState,
                            onVideo = { track -> video = track; renderer?.let { track.addSink(it) } },
                            onAudio = { track -> audio = track; ui.update { it.copy(hasSound = true) }; applySound() },
                        ).also { it.receive(data) }
                    }
                    else -> peer?.receive(data)
                }
            }
        }
    }

    private fun waitForHost() {
        timer?.cancel()
        set(WatchState.Waiting)
    }

    private fun onState(state: PeerConnection.PeerConnectionState) {
        when (state) {
            PeerConnection.PeerConnectionState.CONNECTED -> {
                connected = true
                again = 0
                timer?.cancel()
                settle()
            }
            PeerConnection.PeerConnectionState.FAILED -> {
                val was = connected
                connected = false
                // it worked before (a phone changed networks): try once more by itself
                if (was && again++ < 2) start() else fail()
            }
            else -> {}
        }
    }

    private fun settle() {
        if (connected && seenPicture) set(WatchState.Live)
    }

    private fun set(state: WatchState) {
        if (closed) return
        ui.update { it.copy(state = state) }
        onLive(state == WatchState.Live)
    }

    private fun dropPeer() {
        connected = false
        video?.let { v -> renderer?.let { r -> runCatching { v.removeSink(r) } } }
        video = null
        audio = null
        peer?.close()
        peer = null
    }

    fun toggleSound() {
        ui.update { it.copy(soundOn = !it.soundOn) }
        applySound()
    }

    fun pause(on: Boolean) {
        paused = on
        applySound()
    }

    private fun applySound() {
        audio?.setEnabled(ui.value.soundOn && !paused)
    }

    fun close() {
        if (closed) return
        dropPeer()
        closed = true
        timer?.cancel()
        link?.stop()
        renderer?.release()
        renderer = null
        factory.dispose()
        audioModule.release()
        egl.release()
        scope.cancel()
    }
}
