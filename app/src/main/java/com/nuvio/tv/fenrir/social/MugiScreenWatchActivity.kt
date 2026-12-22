package com.nuvio.tv.fenrir.social

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mugiverse.community.share.WatchSession
import com.mugiverse.community.share.WatchState
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.MugiDesign.mugiAmethystPage
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.fenrir.SpanishApp
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

private fun t(en: String, es: String) = if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) es else en

/** A friend's phone on the TV (owner-approved mockup, Dec 22). A tall picture stands beside the buttons; a wide one fills the TV. */
class MugiScreenWatchActivity : ComponentActivity() {
    private var session: WatchSession? = null
    private var shape by mutableStateOf(9 to 19)
    /** Counts the remote's presses: each one shows the buttons again. */
    private var pressed by mutableIntStateOf(0)
    private var shown by mutableStateOf(true)
    private var focusRequest: AudioFocusRequest? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        val room = intent.getStringExtra(ROOM)
        val share = intent.getStringExtra(SHARE)
        // after Android restarted the app there is nothing to go back to
        if (savedInstanceState != null || room == null || share == null || !MugiSocial.configured) return finish()
        val name = intent.getStringExtra(NAME) ?: t("Your friend", "Tu amigo")
        val s = try {
            WatchSession(this, MugiSocial.controller(this), room, share, name, onSize = { w, h -> if (w > 0 && h > 0) shape = w to h }) {}
        } catch (e: LinkageError) {
            // this TV's processor isn't supported
            android.widget.Toast.makeText(this, t("This TV can't show shared screens.", "Esta TV no puede mostrar pantallas compartidas."), android.widget.Toast.LENGTH_LONG).show()
            return finish()
        }
        session = s
        s.start()
        takeSound()
        setContent {
            NuvioTheme { Screen(s) }
        }
    }

    @Composable
    private fun Screen(s: WatchSession) {
        val ui by s.ui.collectAsState()
        val live = ui.state == WatchState.Live
        val wide = shape.first > shape.second
        LaunchedEffect(pressed, live, wide) {
            shown = true
            if (live && wide) {
                delay(5_000)
                shown = false
            }
        }
        Box(Modifier.fillMaxSize().background(if (wide && live) Color.Black else MugiDesign.Background).then(if (wide && live) Modifier else Modifier.mugiAmethystPage())) {
            // always there: the picture needs somewhere to arrive
            AndroidView(
                factory = { s.view(it) },
                modifier = Modifier.align(Alignment.Center).padding(vertical = if (wide) 0.dp else 12.dp)
                    .aspectRatio(shape.first.toFloat() / shape.second, matchHeightConstraintsFirst = !wide || shape.first * 9 < shape.second * 16),
            )
            if (!live) Box(Modifier.align(Alignment.Center).fillMaxSize().background(MugiDesign.Background).mugiAmethystPage())
            if (shown || !live) Controls(s, ui, live, wide, Modifier.align(Alignment.BottomStart))
        }
    }

    @Composable
    private fun Controls(s: WatchSession, ui: WatchSession.Ui, live: Boolean, wide: Boolean, modifier: Modifier) {
        val panel = RoundedCornerShape(24.dp)
        Column(
            modifier.padding(start = 42.dp, bottom = 42.dp).width(if (live) 250.dp else 460.dp)
                .then(if (live && wide) Modifier.mugiGlass(panel, island = true).padding(18.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val (title, text) = when (ui.state) {
                WatchState.Live -> t("${s.name}'s phone", "Teléfono de ${s.name}") to null
                WatchState.Connecting -> t("Connecting to ${s.name}'s phone", "Conectando con el teléfono de ${s.name}") to null
                WatchState.Waiting -> t("Waiting for ${s.name}", "Esperando a ${s.name}") to t("Their phone lost its connection for a moment.", "Su teléfono perdió la conexión un momento.")
                WatchState.CantConnect -> t("Couldn't connect directly", "No se pudo conectar") to t("Some networks block it. Try again with ${s.name}'s phone on Wi-Fi.", "Algunas redes lo bloquean. Prueba con el teléfono de ${s.name} en Wi-Fi.")
                WatchState.Full -> t("This share is full", "Ya no hay lugar") to t("Up to 3 people can watch at once.", "Hasta 3 personas pueden ver a la vez.")
                WatchState.OtherPhone -> t("You're watching on another device", "Lo estás viendo en otro dispositivo") to null
                WatchState.Ended -> t("${s.name} stopped sharing", "${s.name} dejó de compartir") to null
            }
            Text(title, fontSize = 25.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (live) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(8.dp).background(MugiDesign.Danger, CircleShape))
                Text(t("Live", "En vivo"), fontSize = 14.sp, color = MugiDesign.Muted)
            }
            if (text != null) Text(text, fontSize = 16.sp, lineHeight = 22.sp, color = MugiDesign.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (ui.state == WatchState.CantConnect || ui.state == WatchState.Full) Choice(t("Try again", "Reintentar"), first = true) { s.retry() }
                Choice(if (live) t("Stop", "Salir") else t("Back to the chat", "Volver al chat"), first = ui.state != WatchState.CantConnect && ui.state != WatchState.Full) { finish() }
                if (live && ui.hasSound) Choice(if (ui.soundOn) t("Sound on", "Con sonido") else t("Sound off", "Sin sonido"), first = false) { s.toggleSound() }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Choice(text: String, first: Boolean, onClick: () -> Unit) {
        val requester = remember { FocusRequester() }
        LaunchedEffect(first) { if (first) runCatching { requester.requestFocus() } }
        Surface(
            onClick = onClick, modifier = Modifier.height(44.dp).focusRequester(requester),
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = MugiDesign.SurfaceHigh, focusedContainerColor = Color.White, contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Ink),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        ) { Box(Modifier.fillMaxHeight().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) } }
    }

    /** With the buttons hidden, the first press only brings them back (Back and the volume keys keep their job). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val own = event.keyCode in setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)
        if (!own && event.action == KeyEvent.ACTION_DOWN) {
            val hidden = !shown
            pressed++
            if (hidden) {
                shown = true
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun takeSound() {
        if (Build.VERSION.SDK_INT < 26) return
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(media).build()
            .also { getSystemService(AudioManager::class.java)?.requestAudioFocus(it) }
    }

    override fun onStop() {
        super.onStop()
        // Home or the TV going to sleep: done watching
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        session?.close()
        session = null
        if (Build.VERSION.SDK_INT >= 26) focusRequest?.let { getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) }
        super.onDestroy()
    }

    companion object {
        private const val ROOM = "room"
        private const val SHARE = "share"
        private const val NAME = "name"

        fun open(context: Context, roomId: String, shareId: String, name: String) {
            context.startActivity(Intent(context, MugiScreenWatchActivity::class.java).putExtra(ROOM, roomId).putExtra(SHARE, shareId).putExtra(NAME, name))
        }
    }
}
