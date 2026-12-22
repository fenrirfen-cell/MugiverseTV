package com.nuvio.tv.fenrir.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Mic button for the Home header. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun MugiAssistantMicButton() {
    Surface(
        onClick = { MugiAssistant.requestOpen() },
        modifier = Modifier.size(38.dp),
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MugiDesign.Surface.copy(alpha = 0.85f),
            focusedContainerColor = Color.White,
            contentColor = MugiDesign.Accent,
            focusedContentColor = MugiDesign.Ink,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
            focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Mic, contentDescription = MugiAssistant.t("Ask MugiVerse", "Pregúntale a MugiVerse"), modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * The assistant overlay. Put once near the app root; it opens from the mic button or the remote's
 * search / voice key. [onNavigate] opens a route.
 */
@Composable
fun MugiAssistantHost(onNavigate: (String) -> Unit) {
    val opens by MugiAssistant.openRequests.collectAsState()
    var open by remember { mutableStateOf(false) }
    var session by remember { mutableIntStateOf(0) }
    LaunchedEffect(opens) { if (opens > 0) { open = true; session++ } }
    if (!open) return
    val close = { open = false; MugiAssistant.state.value = MugiAssistant.State.Idle }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.runtime.key(session) { Panel(onNavigate = { close(); onNavigate(it) }, onClose = close) }
    }
}

@Composable
private fun Panel(onNavigate: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by MugiAssistant.state.collectAsState()
    var listenTick by remember { mutableIntStateOf(0) }
    // over a video: a small bar, and commands for the video itself first
    val player = remember { MugiAssistant.player.value }

    // ---- speech
    val available = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    val recognizer = remember { if (available) runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull() else null }
    fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        if (com.nuvio.tv.fenrir.SpanishApp.enabled) putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
    }
    fun handleHeard(heard: String) {
        if (heard.isBlank()) {
            MugiAssistant.state.value = MugiAssistant.State.Failed("", MugiAssistant.t("I didn't hear anything. Try again.", "No escuché nada. Inténtalo otra vez."))
            return
        }
        if (player != null) PlayerCommandParser.parse(heard)?.let { command ->
            MugiAssistant.state.value = MugiAssistant.State.Done(runCatching { player(command) }.getOrElse { MugiAssistant.t("Something went wrong. Try again.", "Algo falló. Inténtalo otra vez.") })
            return
        }
        MugiAssistant.state.value = MugiAssistant.State.Working(heard)
        scope.launch { MugiAssistant.state.value = runCatching { MugiAssistant.resolve(context, heard) }
            .getOrElse { MugiAssistant.State.Failed(heard, MugiAssistant.t("Something went wrong. Try again.", "Algo falló. Inténtalo otra vez.")) } }
    }
    // Fallback: Google's own listening screen when the in-app recognizer isn't there.
    val systemVoice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        handleHeard(r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty())
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) listenTick++ else MugiAssistant.state.value = MugiAssistant.State.Failed("", MugiAssistant.t("MugiVerse needs the microphone to listen.", "MugiVerse necesita el micrófono para escuchar."))
    }
    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) {
                (MugiAssistant.state.value as? MugiAssistant.State.Listening)?.let {
                    MugiAssistant.state.value = it.copy(level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                }
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onError(error: Int) {
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { micPermission.launch(Manifest.permission.RECORD_AUDIO); return }
                val words = (MugiAssistant.state.value as? MugiAssistant.State.Listening)?.words.orEmpty()
                if (words.isNotBlank()) handleHeard(words)
                else MugiAssistant.state.value = MugiAssistant.State.Failed("", MugiAssistant.t("I didn't hear anything. Try again.", "No escuché nada. Inténtalo otra vez."))
            }
            override fun onResults(results: Bundle?) {
                handleHeard(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    .replace("\u200E", "").replace("\u200F", "").trim())
            }
            override fun onPartialResults(partial: Bundle?) {
                val words = partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (words.isNotBlank()) MugiAssistant.state.value = MugiAssistant.State.Listening(words,
                    (MugiAssistant.state.value as? MugiAssistant.State.Listening)?.level ?: 0f)
            }
        })
        onDispose { runCatching { recognizer?.cancel(); recognizer?.destroy() } }
    }
    LaunchedEffect(listenTick) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        when {
            recognizer != null && !granted -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
            recognizer != null -> {
                MugiAssistant.state.value = MugiAssistant.State.Listening("")
                runCatching { recognizer.cancel(); recognizer.startListening(intent()) }
                    .onFailure { runCatching { systemVoice.launch(intent()) } }
            }
            else -> runCatching { systemVoice.launch(intent()) }.onFailure {
                MugiAssistant.state.value = MugiAssistant.State.Failed("", MugiAssistant.t("Voice isn't available on this TV.", "La voz no está disponible en esta TV."))
            }
        }
    }

    // ---- layout
    Box(
        // the video stays bright while it listens; cards still need the darker page
        if (player != null && (state is MugiAssistant.State.Listening || state is MugiAssistant.State.Done || state is MugiAssistant.State.Idle)) Modifier.fillMaxSize()
        else Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x5905030A), Color(0xE605030A)))),
        contentAlignment = Alignment.Center,
    ) {
        when (val s = state) {
            is MugiAssistant.State.Listening, MugiAssistant.State.Idle -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                if (player != null) PlayerBar(MugiAssistant.t("Listening…", "Escuchando…"), (s as? MugiAssistant.State.Listening)?.words.orEmpty().ifBlank {
                    MugiAssistant.t("\"Go back 30 seconds\" · \"Spanish subtitles\" · \"Next episode\"", "\"Atrás 30 segundos\" · \"Subtítulos en inglés\" · \"Siguiente episodio\"")
                }) else ListeningBar((s as? MugiAssistant.State.Listening)?.words.orEmpty(), (s as? MugiAssistant.State.Listening)?.level ?: 0f)
            }
            is MugiAssistant.State.Done -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                LaunchedEffect(s) { delay(1_600); onClose() }
                PlayerBar(s.message, null)
            }
            is MugiAssistant.State.Working -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                ListeningBar(s.heard, 0f, working = true)
            }
            is MugiAssistant.State.Ready -> ReadyCard(s, onPlay = { onNavigate(MugiAssistant.routeFor(s.target, s.command)) }, onOther = {
                // The link list with nothing chosen for you.
                onNavigate(com.nuvio.tv.ui.navigation.Screen.Stream.createRoute(
                    videoId = s.target.videoId, contentType = s.target.type, title = s.target.title, poster = s.target.poster,
                    backdrop = s.target.backdrop, season = s.target.season, episode = s.target.episode, episodeName = s.target.episodeName,
                    year = s.target.year, contentId = s.target.contentId, contentName = s.target.title, manualSelection = true))
            }, onCancel = onClose)
            is MugiAssistant.State.Choose -> ChooseCard(s, onPick = { c ->
                MugiAssistant.state.value = MugiAssistant.State.Working(s.heard)
                scope.launch { MugiAssistant.state.value = MugiAssistant.resolve(context, s.heard, picked = c) }
            }, onAgain = { listenTick++ }, onSearch = { onNavigate(com.nuvio.tv.ui.navigation.Screen.Search.route) })
            is MugiAssistant.State.Failed -> FailedCard(s, onAgain = { listenTick++ }, onSearch = { onNavigate(com.nuvio.tv.ui.navigation.Screen.Search.route) }, onClose = onClose)
        }
    }
}

@Composable
private fun Orb(level: Float, pulsing: Boolean) {
    val pulse = rememberInfiniteTransition(label = "orb").animateFloat(1f, 1.12f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "s")
    val s = if (pulsing) pulse.value else 1f + level * 0.25f
    Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(84.dp).scale(s).background(Brush.radialGradient(listOf(MugiDesign.Violet.copy(alpha = 0.55f), Color.Transparent)), CircleShape))
        Box(
            Modifier.size(60.dp).background(Brush.radialGradient(listOf(Color(0xFFF3E6FF), MugiDesign.Accent, MugiDesign.AccentFill)), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.Mic, contentDescription = null, tint = MugiDesign.Ink, modifier = Modifier.size(28.dp)) }
    }
}

/** The small bar over a video, above the player's buttons. */
@Composable
private fun PlayerBar(title: String, text: String?) {
    Row(
        Modifier.padding(bottom = 176.dp).widthIn(max = 720.dp).then(with(MugiDesign) { Modifier.mugiGlass(CircleShape, island = true) })
            .padding(start = 13.dp, end = 20.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).background(Brush.linearGradient(MugiDesign.AccentGradient), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Mic, contentDescription = null, tint = MugiDesign.Ink, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(13.dp))
        Column {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
            if (text != null) Text(text, fontSize = 12.sp, color = Color(0xFFC6C0D4), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ListeningBar(words: String, level: Float, working: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 36.dp)) {
        Row(
            Modifier.widthIn(max = 820.dp).fillMaxWidth(0.8f).clip(RoundedCornerShape(30.dp))
                .then(with(MugiDesign) { Modifier.mugiGlass(RoundedCornerShape(30.dp), island = true) })
                .padding(horizontal = 26.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Orb(level, pulsing = working)
            Spacer(Modifier.width(22.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (working) MugiAssistant.t("Looking it up…", "Buscando…") else MugiAssistant.t("Listening…", "Escuchando…"),
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Accent,
                )
                Text(
                    words.ifBlank { MugiAssistant.t("Say what to play", "Di qué quieres ver") },
                    fontSize = 24.sp, fontWeight = FontWeight.SemiBold,
                    color = if (words.isBlank()) MugiDesign.Muted else MugiDesign.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            MugiAssistant.t("Try: \"Resume …\" · \"Next episode of …\" · \"… in Spanish\" · \"… in 1080p\"",
                "Prueba: \"Continuar …\" · \"Siguiente episodio de …\" · \"… en español\" · \"… en 1080p\""),
            fontSize = 13.sp, color = MugiDesign.Muted,
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Pill(text: String, primary: Boolean = false, focus: FocusRequester? = null, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.height(46.dp).let { if (focus != null) it.focusRequester(focus) else it },
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) MugiDesign.Text else MugiDesign.SurfaceHigh,
            focusedContainerColor = Color.White,
            contentColor = if (primary) MugiDesign.Ink else MugiDesign.Text,
            focusedContentColor = MugiDesign.Ink,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
            focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Box(Modifier.padding(horizontal = 22.dp).height(46.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 16.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.widthIn(max = 760.dp).fillMaxWidth(0.78f)
            .then(with(MugiDesign) { Modifier.mugiGlass(RoundedCornerShape(30.dp), island = true) })
            .padding(horizontal = 36.dp, vertical = 28.dp),
    ) { content() }
}

@Composable
private fun Heard(heard: String) {
    if (heard.isBlank()) return
    Text(MugiAssistant.t("You said", "Dijiste"), fontSize = 14.sp, color = MugiDesign.Muted)
    Text("\"$heard\"", fontSize = 20.sp, color = MugiDesign.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(18.dp))
}

@Composable
private fun Chip(text: String) {
    Box(
        Modifier.clip(CircleShape).background(MugiDesign.SurfaceHigh)
            .then(Modifier.padding(horizontal = 14.dp, vertical = 7.dp)),
    ) { Text(text, fontSize = 14.sp, color = MugiDesign.Text) }
}

@Composable
private fun ReadyCard(s: MugiAssistant.State.Ready, onPlay: () -> Unit, onOther: () -> Unit, onCancel: () -> Unit) {
    val focus = remember { FocusRequester() }
    var left by remember { mutableIntStateOf(3) }
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
        while (left > 0) { delay(1000); left-- }
        onPlay()
    }
    Card {
        Heard(s.heard)
        Row {
            Box(Modifier.width(120.dp).height(180.dp).clip(RoundedCornerShape(12.dp)).background(MugiDesign.SurfaceHigh)) {
                s.target.poster?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(22.dp))
            Column(Modifier.weight(1f)) {
                Text(s.target.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(s.target.note, fontSize = 17.sp, color = MugiDesign.Glow, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(14.dp))
                val c = s.command
                val chips = listOfNotNull(
                    c.language?.takeIf { it != "any" }?.let { MugiAssistant.t("Audio: ", "Audio: ") + java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale.getDefault()).replaceFirstChar { ch -> ch.uppercase() } },
                    when (c.audio) { AssistantAudio.DUB -> MugiAssistant.t("Dubbed", "Doblado"); AssistantAudio.SUB -> MugiAssistant.t("Subtitled", "Subtitulado"); else -> null },
                    c.qualityFirst,
                    c.maxSizeGb?.let { MugiAssistant.t("Under ", "Menos de ") + "%.1f GB".format(it) },
                    c.addonHint?.let { MugiAssistant.t("From: ", "Desde: ") + it.replaceFirstChar { ch -> ch.uppercase() } },
                    if (c.fromStart) MugiAssistant.t("From the start", "Desde el principio") else null,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips.forEach { Chip(it) } }
                Spacer(Modifier.height(10.dp))
                Text(MugiAssistant.t("Then the best matching link starts on its own.", "Luego empieza solo el mejor enlace."), fontSize = 13.sp, color = MugiDesign.Muted)
            }
        }
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill(if (left > 0) MugiAssistant.t("▶  Playing in $left…", "▶  Empieza en $left…") else MugiAssistant.t("▶  Play", "▶  Ver"), primary = true, focus = focus, onClick = onPlay)
            Pill(MugiAssistant.t("Pick a link", "Elegir enlace"), onClick = onOther)
            Pill(MugiAssistant.t("Cancel", "Cancelar"), onClick = onCancel)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChooseCard(s: MugiAssistant.State.Choose, onPick: (MugiAssistant.Candidate) -> Unit, onAgain: () -> Unit, onSearch: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Card {
        Heard(s.heard)
        Text(MugiAssistant.t("Which one do you mean?", "¿Cuál quieres?"), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Top) {
            s.options.forEachIndexed { i, c ->
                Column(Modifier.width(150.dp)) {
                    val shape = RoundedCornerShape(14.dp)
                    Surface(
                        onClick = { onPick(c) },
                        modifier = Modifier.width(150.dp).height(222.dp).let { if (i == 0) it.focusRequester(focus) else it },
                        shape = ClickableSurfaceDefaults.shape(shape = shape),
                        colors = ClickableSurfaceDefaults.colors(containerColor = MugiDesign.SurfaceHigh, focusedContainerColor = MugiDesign.SurfaceHigh),
                        border = ClickableSurfaceDefaults.border(focusedBorder = Border(border = NuvioTheme.focusRing.border(3.dp), shape = shape)),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                    ) {
                        c.poster?.let { AsyncImage(model = it, contentDescription = c.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(c.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(if (c.isMovie) MugiAssistant.t("Movie", "Película") else MugiAssistant.t("Series", "Serie"), c.year).joinToString(" · "),
                        fontSize = 13.sp, color = MugiDesign.Muted)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill(MugiAssistant.t("🎤  Say it again", "🎤  Dilo otra vez"), onClick = onAgain)
            Pill(MugiAssistant.t("Search instead", "Buscar"), onClick = onSearch)
        }
    }
}

@Composable
private fun FailedCard(s: MugiAssistant.State.Failed, onAgain: () -> Unit, onSearch: () -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Card {
        Heard(s.heard)
        Text(s.message, fontSize = 20.sp, color = MugiDesign.Text)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill(MugiAssistant.t("🎤  Try again", "🎤  Otra vez"), primary = true, focus = focus, onClick = onAgain)
            Pill(MugiAssistant.t("Search instead", "Buscar"), onClick = onSearch)
            Pill(MugiAssistant.t("Close", "Cerrar"), onClick = onClose)
        }
    }
}
