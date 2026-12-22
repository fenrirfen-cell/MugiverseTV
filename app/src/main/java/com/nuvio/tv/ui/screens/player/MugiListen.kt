package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.fenrir.assistant.MugiAssistant.t
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Personal Audio, timing test (owner's go-ahead, Dec 22): tells one phone on the same Wi-Fi which video is on and where
 * it is, several times a second; the phone plays the sound in another language. Runs only while it's switched on in the
 * player, and only for a phone that proves it knows the code on the screen. The phone's side is `ListenLink.kt`.
 */
internal object MugiListenHost {
    sealed interface State {
        data object Off : State
        data class Waiting(val code: String, val address: String) : State
        data class Listening(val phone: String) : State
    }

    val state = MutableStateFlow<State>(State.Off)
    private var job: Job? = null
    private var server: ServerSocket? = null
    @Volatile private var phone: Phone? = null
    private var nsd: Pair<NsdManager, NsdManager.RegistrationListener>? = null
    @Volatile private var code = ""
    private var wrong = 0

    private class Phone(val socket: Socket) {
        val out = Channel<String>(64)
        fun send(o: JSONObject) { out.trySend(o.toString()) }
    }

    fun toggle(c: PlayerRuntimeController) = if (state.value == State.Off) start(c) else stop()

    private fun newCode() = "%06d".format(SecureRandom().nextInt(1_000_000))

    private fun start(c: PlayerRuntimeController) {
        code = newCode()
        wrong = 0
        job = c.scope.launch {
            val socket = withContext(Dispatchers.IO) { runCatching { ServerSocket(0, 4) }.getOrNull() } ?: return@launch
            server = socket
            state.value = State.Waiting(code, "${address() ?: "?"}:${socket.localPort}")
            announce(c.context, socket.localPort)
            MugiListenWeb.start(c, address())
            launch(Dispatchers.IO) { accept(this, socket) }
            var told: String? = null
            var toldTo: Phone? = null
            while (isActive) {
                phone?.let { p ->
                    val url = c.currentStreamUrl
                    if (p !== toldTo || url != told) {
                        toldTo = p
                        told = url
                        p.send(media(c))
                    }
                    c.currentPlaybackPositionMs()?.let { at ->
                        val ui = c._uiState.value
                        p.send(JSONObject().put("t", "s").put("p", at).put("at", SystemClock.elapsedRealtime()).put("on", c.isPlaybackCurrentlyPlaying() && !ui.isBuffering).put("v", ui.playbackSpeed.toDouble()))
                    }
                }
                delay(250)
            }
        }
    }

    fun stop() {
        if (state.value == State.Off && job == null) return
        state.value = State.Off
        MugiListenWeb.stop()
        job?.cancel()
        job = null
        nsd?.let { (m, l) -> runCatching { m.unregisterService(l) } }
        nsd = null
        val s = server
        val p = phone
        server = null
        phone = null
        Thread {
            // on its way out; the phone also notices the closed connection
            runCatching { p?.socket?.getOutputStream()?.write("{\"t\":\"off\"}\n".toByteArray()) }
            runCatching { p?.socket?.close() }
            runCatching { s?.close() }
        }.start()
    }

    private fun media(c: PlayerRuntimeController): JSONObject {
        val url = c.currentStreamUrl
        val host = url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
        // a torrent or a file is served inside this TV only
        val local = !url.startsWith("http", ignoreCase = true) || host == "localhost" || host.startsWith("127.") || host == "[" || c.currentClearKeys != null
        val o = JSONObject().put("t", "media").put("title", c._uiState.value.title).put("local", local)
        if (!local) o.put("url", url).put("mime", c.currentStreamMimeType ?: "").put("headers", JSONObject(c.currentHeaders as Map<*, *>))
        return o
    }

    // ---------------------------------------------------------------- the phone

    private suspend fun accept(scope: CoroutineScope, socket: ServerSocket) {
        while (scope.isActive) {
            val s = runCatching { socket.accept() }.getOrNull() ?: return
            // the home network only
            if (!s.inetAddress.isSiteLocalAddress && !s.inetAddress.isLinkLocalAddress) { runCatching { s.close() }; continue }
            scope.launch(Dispatchers.IO) {
                try {
                    serve(scope, s)
                } catch (_: Exception) {
                    // the phone left: it connects again by itself
                } finally {
                    if (phone?.socket === s) {
                        phone = null
                        if (state.value is State.Listening) state.value = State.Waiting(code, "${address() ?: "?"}:${socket.localPort}")
                    }
                    runCatching { s.close() }
                }
            }
        }
    }

    private fun serve(scope: CoroutineScope, s: Socket) {
        s.tcpNoDelay = true
        s.soTimeout = 8_000
        val input = BufferedInputStream(s.getInputStream())
        val out = s.getOutputStream()
        fun write(text: String) = synchronized(out) { out.write((text + "\n").toByteArray()); out.flush() }
        val nonce = java.util.UUID.randomUUID().toString()
        write(JSONObject().put("t", "hello").put("nonce", nonce).toString())
        val auth = JSONObject(readLine(input) ?: return)
        val right = synchronized(this) {
            val ok = MessageDigest.isEqual(proof(code, nonce, auth.optString("nonce")).toByteArray(), auth.optString("proof").toByteArray())
            // five wrong tries: a new code
            if (!ok && ++wrong >= 5) {
                wrong = 0
                code = newCode()
                (state.value as? State.Waiting)?.let { state.value = it.copy(code = code) }
            }
            ok
        }
        if (!right) return write("{\"t\":\"no\"}")
        phone?.let { old -> runCatching { old.socket.close() } }
        val me = Phone(s)
        write("{\"t\":\"ok\"}")
        phone = me
        state.value = State.Listening(auth.optString("name").take(40).ifBlank { "Phone" })
        val writer = scope.launch(Dispatchers.IO) { runCatching { for (line in me.out) write(line) } }
        try {
            while (scope.isActive) {
                val o = JSONObject(readLine(input) ?: return)
                // answered right here, not in the line: the clocks are compared with this
                if (o.optString("t") == "ping") write(JSONObject().put("t", "pong").put("sent", o.getLong("sent")).put("at", SystemClock.elapsedRealtime()).toString())
            }
        } finally {
            writer.cancel()
        }
    }

    /** The same on the phone (`ListenLink.proof`). */
    private fun proof(code: String, tvNonce: String, phoneNonce: String): String =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(code.toByteArray(), "HmacSHA256")) }
            .doFinal("$tvNonce|$phoneNonce".toByteArray()).joinToString("") { "%02x".format(it) }

    private fun readLine(input: InputStream): String? {
        val line = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) return line.toString("UTF-8")
            line.write(b)
            if (line.size() > 4_096) return null
        }
    }

    private fun address(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.asSequence() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun announce(context: Context, port: Int) {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply { serviceName = "MugiVerse TV ${Build.MODEL}".take(60); serviceType = "_mugilisten._tcp."; this.port = port }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo?) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo?, error: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo?) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo?, error: Int) = Unit
        }
        // the address under the code still works when this doesn't
        runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onSuccess { nsd = manager to listener }
    }
}

/** The code to type on the phone, or that a phone is listening (that one goes away by itself). */
@Composable
internal fun MugiListenCard(modifier: Modifier = Modifier) {
    val state by MugiListenHost.state.collectAsState()
    val page by MugiListenWeb.address.collectAsState()
    val pageOpen by MugiListenWeb.listening.collectAsState()
    var quiet by remember { mutableStateOf(false) }
    LaunchedEffect(state, pageOpen) {
        quiet = false
        if (state is MugiListenHost.State.Listening || pageOpen) { delay(6_000); quiet = true }
    }
    val s = state
    if (s == MugiListenHost.State.Off || quiet) return
    Box(modifier.fillMaxSize().padding(36.dp), contentAlignment = Alignment.TopStart) {
        Column(Modifier.mugiGlass(RoundedCornerShape(22.dp), island = true).padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            when (s) {
                is MugiListenHost.State.Waiting -> if (pageOpen) {
                    Text(t("A phone is listening", "Un teléfono está escuchando"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
                } else {
                    page?.let { address ->
                        Text(t("iPhone, or no app: scan this", "iPhone, o sin la app: escanea esto"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Glow)
                        Code(address)
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(t("Android with MugiVerse: this code", "Android con MugiVerse: este código"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Glow)
                    Text("${s.code.take(3)} ${s.code.drop(3)}", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                    Text(t("Phone: Settings, Advanced, Personal Audio test", "Teléfono: Ajustes, Avanzado, Personal Audio test"), fontSize = 14.sp, color = MugiDesign.Muted)
                    Text(s.address, fontSize = 13.sp, color = MugiDesign.Muted)
                }
                is MugiListenHost.State.Listening -> Text(t("${s.phone} is listening", "${s.phone} está escuchando"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
                MugiListenHost.State.Off -> Unit
            }
        }
    }
}

@Composable
private fun Code(text: String) {
    val modules = remember(text) { com.mugiverse.community.qr.qrModules(text) } ?: return
    Box(Modifier.size(170.dp).background(Color.White, RoundedCornerShape(14.dp)).padding(12.dp)) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val cell = size.width / modules.size
            modules.forEachIndexed { y, row -> row.forEachIndexed { x, on -> if (on) drawRect(Color.Black, androidx.compose.ui.geometry.Offset(x * cell, y * cell), androidx.compose.ui.geometry.Size(cell + 0.5f, cell + 0.5f)) } }
        }
    }
}

/** "Listen on phone" beside "Ask", in test builds only: plain until the timing is proven and the real screens have a mockup. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun MugiListenButton(viewModel: PlayerViewModel, upTarget: FocusRequester, onDownKey: () -> Unit, onFocused: () -> Unit) {
    if (!BuildConfig.MUGIVERSE_TEST) return
    val state by MugiListenHost.state.collectAsState()
    Surface(
        onClick = { MugiListenHost.toggle(viewModel.controller) },
        modifier = Modifier.height(40.dp).focusProperties { up = upTarget }
            .onPreviewKeyEvent { e ->
                val k = e.nativeKeyEvent
                if (k.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (k.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> { runCatching { upTarget.requestFocus() }; true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { onDownKey(); true }
                    else -> false
                }
            }
            .onFocusChanged { if (it.isFocused) onFocused() },
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x12FFFFFF), focusedContainerColor = Color.White, contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Ink),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
            focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) {
        Row(Modifier.height(40.dp).padding(start = 13.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(7.dp))
            Text(if (state == MugiListenHost.State.Off) t("Listen on phone", "Oír en el teléfono") else t("Stop phone sound", "Quitar del teléfono"), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}
