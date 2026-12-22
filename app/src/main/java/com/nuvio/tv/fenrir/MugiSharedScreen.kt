package com.nuvio.tv.fenrir

import android.content.Context
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Weekend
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * MugiVerse Shared screen (owner-approved mockup, Dec 21): for when guests are watching. Hides personal things on this
 * TV and, unless switched off, saves nothing of what's watched. Kept on this TV only; for every profile on it.
 * Turning it off asks for the owner PIN when there is one.
 */
object MugiSharedScreen {
    private const val PREFS = "mugiverse_shared_screen"

    data class State(
        val on: Boolean = false,
        /** When it ends by itself (epoch ms); 0 = until it's turned off. */
        val until: Long = 0L,
        val watched: Boolean = true,
        val social: Boolean = true,
        val library: Boolean = false,
        val dontSave: Boolean = true,
    ) {
        /** Continue Watching, For you, Rediscover, Captain's Log. */
        val hideWatched get() = on && watched
        val hideSocial get() = on && social
        /** Library, calendar, Coming up and the alerts bell. */
        val hideLibrary get() = on && library
    }

    enum class Keep(val en: String, val es: String) {
        UNTIL_OFF("Until I turn it off", "Hasta que lo apague"),
        THREE_HOURS("3 hours", "3 horas"),
        TOMORROW("Until tomorrow", "Hasta mañana");

        fun until(now: Long): Long = when (this) {
            UNTIL_OFF -> 0L
            THREE_HOURS -> now + 3 * 60 * 60 * 1000L
            // 5 in the morning, so a film that runs past midnight stays private
            TOMORROW -> Calendar.getInstance().apply {
                timeInMillis = now
                if (get(Calendar.HOUR_OF_DAY) >= 5) add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 5); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    @Volatile private var app: Context? = null
    /** What's playing was started in Shared screen: it stays unsaved even when the time runs out in the middle. */
    @Volatile private var privatePlayback = false

    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _state.value = State(
            on = p.getBoolean("on", false), until = p.getLong("until", 0L),
            watched = p.getBoolean("watched", true), social = p.getBoolean("social", true),
            library = p.getBoolean("library", false), dontSave = p.getBoolean("dontSave", true),
        )
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            // the clock, not a timer: a TV that slept still ends on time
            while (true) {
                val s = _state.value
                if (s.on && s.until in 1..System.currentTimeMillis()) turnOff()
                delay(15_000)
            }
        }
    }

    private fun save(s: State) {
        _state.value = s
        app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putBoolean("on", s.on)?.putLong("until", s.until)?.putBoolean("watched", s.watched)
            ?.putBoolean("social", s.social)?.putBoolean("library", s.library)?.putBoolean("dontSave", s.dontSave)?.apply()
    }

    fun turnOn(choice: State, keep: Keep) = save(choice.copy(on = true, until = keep.until(System.currentTimeMillis())))
    fun turnOff() = save(_state.value.copy(on = false, until = 0L))

    // ------------------------------------------------------------------ don't save

    /** A player opened (ours or another app's). */
    fun onPlaybackStarting() { privatePlayback = _state.value.let { it.on && it.dontSave } }

    /** Nothing about this playback goes to history, Continue Watching, trackers, add-ons or a media server. */
    fun noSave(): Boolean = privatePlayback || _state.value.let { it.on && it.dontSave }

    // ------------------------------------------------------------------ Home

    internal fun home(ui: HomeUiState, s: State): HomeUiState {
        if (!s.hideWatched && !s.hideLibrary) return ui
        val gone = buildSet {
            if (s.hideWatched) { add(MugiForYou.CATALOG_ID); add(MugiRediscover.CATALOG_ID) }
            if (s.hideLibrary) add(MugiFollow.CATALOG_ID)
        }
        return ui.copy(
            catalogRows = ui.catalogRows.filterNot { it.catalogId in gone },
            continueWatchingItems = if (s.hideWatched) emptyList() else ui.continueWatchingItems,
            upcomingItems = if (s.hideWatched || s.hideLibrary) emptyList() else ui.upcomingItems,
        )
    }

    private fun t(en: String, es: String) = if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) es else en

    // ------------------------------------------------------------------ header button

    /** Home header: a sofa to turn it on; while it's on, the "Shared screen" chip that turns it off. */
    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Button() {
        val s by state.collectAsState()
        var open by remember { mutableStateOf(false) }
        Surface(
            onClick = { open = true },
            modifier = Modifier.height(38.dp),
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (s.on) MugiDesign.SurfaceHigh else MugiDesign.Surface.copy(alpha = 0.85f),
                focusedContainerColor = Color.White, contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Ink,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, if (s.on) Brush.verticalGradient(MugiDesign.AccentGradient) else MugiDesign.Rim), shape = CircleShape),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        ) {
            Row(Modifier.height(38.dp).padding(horizontal = if (s.on) 14.dp else 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Weekend, contentDescription = if (s.on) null else t("Shared screen", "Pantalla compartida"), modifier = Modifier.size(20.dp))
                if (s.on) {
                    Spacer(Modifier.width(8.dp))
                    Text(t("Shared screen", "Pantalla compartida"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (open) {
            // which question it is stays the same while the box is open
            val wasOn = remember { s.on }
            if (wasOn) TurnOffDialog { open = false } else TurnOnDialog { open = false }
        }
    }

    // ------------------------------------------------------------------ turn on

    @Composable
    private fun TurnOnDialog(onClose: () -> Unit) {
        var choice by remember { mutableStateOf(_state.value) }
        var keep by remember { mutableStateOf(Keep.UNTIL_OFF) }
        val first = remember { FocusRequester() }
        Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            Row(
                Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xB30F0A1A), 0.55f to Color(0xF20F0A1A)))
                    .padding(start = 48.dp, end = 36.dp, top = 28.dp, bottom = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 40.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Sofa()
                    Text(t("Watching with guests?", "¿Ves la tele con visitas?"), fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                    Text(
                        t("Shared screen hides your personal things on this TV until you turn it off. Your phone doesn't change.",
                            "La pantalla compartida oculta tus cosas personales en esta TV hasta que la apagues. Tu teléfono no cambia."),
                        fontSize = 15.sp, lineHeight = 22.sp, color = Color(0xFFD5D0E2),
                    )
                }
                Column(
                    Modifier.width(456.dp).fillMaxHeight().mugiGlass(RoundedCornerShape(24.dp), island = true).padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Label(t("Hide while it's on", "Ocultar mientras está activa"))
                        Switch_(t("What you've watched", "Lo que has visto"), t("Continue Watching, For you, Rediscover, Captain's Log", "Seguir viendo, Para ti, Redescubre, Bitácora"),
                            choice.watched, Modifier.focusRequester(first)) { choice = choice.copy(watched = !choice.watched) }
                        Switch_(t("Social", "Social"), t("Friends, chats, invites and pop-ups", "Amigos, chats, invitaciones y avisos"), choice.social) { choice = choice.copy(social = !choice.social) }
                        Switch_(t("Your Library and alerts", "Tu biblioteca y alertas"), t("Saved titles, reminders, Coming up", "Títulos guardados, avisos, Próximamente"), choice.library) { choice = choice.copy(library = !choice.library) }
                        Spacer(Modifier.height(2.dp))
                        Switch_(t("Don't save what we watch", "No guardar lo que veamos"), t("Nothing is added to your history or trackers", "No se añade nada a tu historial ni a tus trackers"), choice.dontSave) { choice = choice.copy(dontSave = !choice.dontSave) }
                        Spacer(Modifier.height(2.dp))
                        Label(t("Keep it on", "Mantener activa"))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Keep.entries.forEach { k -> Pill(t(k.en, k.es), selected = k == keep) { keep = k } }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Pill(t("Turn on", "Activar"), primary = true, modifier = Modifier.weight(1f)) { turnOn(choice, keep); onClose() }
                        Pill(t("Cancel", "Cancelar"), onClick = onClose)
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ turn off

    @Composable
    private fun TurnOffDialog(onClose: () -> Unit) {
        val hasPin = remember { MugiOwner.hasPin() }
        var pin by remember { mutableStateOf("") }
        var wrong by remember { mutableStateOf(false) }
        val first = remember { FocusRequester() }
        fun press(digit: String) {
            if (pin.length >= 4) return
            wrong = false
            pin += digit
            if (pin.length == 4) {
                // only answers this question: it doesn't open the owner's areas for the guests
                if (MugiOwner.isPin(pin)) { turnOff(); onClose() } else { wrong = true; pin = "" }
            }
        }
        Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            BackHandler { onClose() }
            Box(Modifier.fillMaxSize().background(Color(0xA605030A)), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.width(610.dp).mugiGlass(RoundedCornerShape(24.dp), island = true).padding(30.dp)
                        // the remote's own number keys work too
                        .onPreviewKeyEvent { e ->
                            val k = e.nativeKeyEvent
                            val d = k.keyCode - KeyEvent.KEYCODE_0
                            if (hasPin && d in 0..9) { if (k.action == KeyEvent.ACTION_DOWN && k.repeatCount == 0) press("$d"); true } else false
                        },
                    horizontalArrangement = Arrangement.spacedBy(30.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Weekend, contentDescription = null, tint = MugiDesign.Accent, modifier = Modifier.size(32.dp))
                        Text(t("Turn off Shared screen", "Apagar la pantalla compartida"), fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                        Text(
                            (if (hasPin) t("Enter your TV PIN. ", "Escribe el PIN de tu TV. ") else "") +
                                t("Your history, chats and invites come back right away.", "Tu historial, chats e invitaciones vuelven enseguida."),
                            fontSize = 14.sp, lineHeight = 20.sp, color = Color(0xFFD5D0E2),
                        )
                        if (hasPin) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(4) { i -> Box(Modifier.size(12.dp).then(if (i < pin.length) Modifier.background(MugiDesign.Accent, CircleShape) else Modifier.border(1.5.dp, MugiDesign.Muted, CircleShape))) }
                            }
                            Text(if (wrong) t("Wrong PIN. Try again.", "PIN incorrecto. Inténtalo otra vez.") else " ", fontSize = 13.sp, color = MugiDesign.Danger)
                        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill(t("Turn off", "Apagar"), primary = true, modifier = Modifier.focusRequester(first)) { turnOff(); onClose() }
                            Pill(t("Keep it on", "Dejarla activa"), onClick = onClose)
                        }
                    }
                    if (hasPin) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("123", "456", "789").forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { d -> Key("$d", 18, if (d == '5') Modifier.focusRequester(first) else Modifier) { press("$d") } }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Key(t("Clear", "Limpiar"), 13) { pin = ""; wrong = false }
                            Key("0", 18) { press("0") }
                            Key(t("Delete", "Borrar"), 13) { pin = pin.dropLast(1); wrong = false }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ pieces

    @Composable
    private fun Sofa() {
        Box(Modifier.size(48.dp).mugiGlass(RoundedCornerShape(15.dp), island = true), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Weekend, contentDescription = null, tint = MugiDesign.Accent, modifier = Modifier.size(26.dp))
        }
    }

    @Composable
    private fun Label(text: String) = Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Accent)

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Switch_(title: String, subtitle: String, on: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
        val shape = RoundedCornerShape(14.dp)
        Surface(
            onClick = onToggle,
            modifier = modifier.fillMaxWidth(),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color(0x730F0A1A), focusedContainerColor = MugiDesign.SurfaceHigh,
                contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Text,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, MugiDesign.Border), shape = shape),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = shape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, fontSize = 12.sp, color = MugiDesign.Muted, maxLines = 1)
                }
                Box(
                    Modifier.padding(start = 12.dp).width(40.dp).height(23.dp).background(if (on) MugiDesign.AccentFill else MugiDesign.Border, CircleShape).padding(3.dp),
                    contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
                ) { Box(Modifier.size(17.dp).background(if (on) Color.White else Color(0xFFD5D0E2), CircleShape)) }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Pill(text: String, primary: Boolean = false, selected: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
        val h = if (primary) 42.dp else 38.dp
        Surface(
            onClick = onClick,
            modifier = modifier.height(h),
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = when { primary -> MugiDesign.Text; selected -> MugiDesign.AccentFill; else -> Color(0x12FFFFFF) },
                focusedContainerColor = Color.White,
                contentColor = if (primary) MugiDesign.Ink else MugiDesign.Text, focusedContentColor = MugiDesign.Ink,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        ) {
            Box(Modifier.height(h).then(if (primary) Modifier.fillMaxWidth() else Modifier).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Text(text, fontSize = if (primary) 15.sp else 13.sp, fontWeight = if (primary || selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Key(label: String, size: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
        val shape = RoundedCornerShape(13.dp)
        Surface(
            onClick = onClick,
            modifier = modifier.width(72.dp).height(44.dp),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color(0x12FFFFFF), focusedContainerColor = Color.White,
                contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Ink,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, MugiDesign.Rim), shape = shape),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = shape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(label, fontSize = size.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) } }
    }
}
