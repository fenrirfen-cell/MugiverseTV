package com.nuvio.tv.fenrir.social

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mugiverse.community.model.PartyEpisode
import com.mugiverse.community.model.PartyInfo
import com.mugiverse.community.model.Post
import com.mugiverse.community.model.PublicProfile
import com.mugiverse.community.party.SyncStatus
import com.mugiverse.community.party.WatchPartySession
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.fenrir.MugiOwner
import com.nuvio.tv.fenrir.SpanishApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * MugiVerse TV Watch Together, full party screens (owner-approved mockup "MugiVerse TV: Watch Together", Dec 21):
 *  - in the player: the status pill (In sync · 4, Behind 12 s, Different version…), friends' reactions bottom left,
 *    a ready-check card, and the party panel (Up while the controls are hidden): people, timing ±1/±5 s (±60 s),
 *    Resync / Rejoin, 8 reactions, the latest party chat (reply from the phone), host controls, Leave;
 *  - on a title page: "Watch together" opens the start sheet (when, friends to invite, mature party).
 * Same rules as the phone: each person plays with their own source; only play / pause / position / chat are shared.
 */
object MugiParty {
    /** The party panel in the player (opened with Up while the player's controls are hidden). */
    val panelOpen = MutableStateFlow(false)

    val REACTIONS = listOf("like", "love", "laugh", "wow", "sad", "fire", "clap", "think")
    val EMOJI = mapOf("like" to "👍", "love" to "❤️", "laugh" to "😂", "wow" to "😮", "sad" to "😢", "fire" to "🔥", "clap" to "👏", "think" to "🤔")

    /** Up in the player: true when it opened the party panel (so the player doesn't show its controls). */
    fun onPlayerUp(): Boolean {
        if (MugiWatchTogether.attachedSession.value == null) return false
        panelOpen.value = true
        return true
    }
}

private fun es() = SpanishApp.enabled || FenrirSpanishMode.enabled.value
private fun t(en: String, sp: String) = if (es()) sp else en

private val avatarColors = listOf(0xFF903BDD, 0xFF2B5A7A, 0xFF7A4E2B, 0xFF2B7A5A, 0xFF7A2B5A, 0xFF5A2B7A, 0xFF2B4E7A, 0xFF7A6B2B)

@Composable
private fun Avatar(handle: String, seed: String, size: Int = 30) {
    val color = Color(avatarColors[(seed.hashCode() and 0x7fffffff) % avatarColors.size])
    Box(Modifier.size(size.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Text(handle.take(1).uppercase(), fontSize = (size * 0.43f).sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

private fun statusText(v: WatchPartySession.View): Pair<String, Color> = when {
    v.ended -> t("Party ended", "La fiesta terminó") to MugiDesign.Muted
    !v.connected -> t("Reconnecting…", "Reconectando…") to MugiDesign.Gold
    v.waitingForHost -> t("Waiting for the host's video", "Esperando el video del anfitrión") to MugiDesign.Gold
    (v.behindMs ?: 0L) > 1500 -> t("Behind ${(v.behindMs ?: 0L) / 1000} s", "Atrasado ${(v.behindMs ?: 0L) / 1000} s") to MugiDesign.Gold
    v.state?.hostAway == true -> t("Host disconnected", "El anfitrión se desconectó") to MugiDesign.Gold
    else -> when (v.syncStatus) {
        SyncStatus.InSync -> t("In sync", "Sincronizado") to MugiDesign.Success
        SyncStatus.Buffering -> t("Buffering", "Cargando") to MugiDesign.Gold
        SyncStatus.DifferentVersion -> t("Different version · Resync", "Otra versión · Resincronizar") to Color(0xFFFF9A52)
        SyncStatus.TimingUncertain -> t("Timing uncertain · Resync", "Tiempo incierto · Resincronizar") to Color(0xFFFF9A52)
        SyncStatus.UnsupportedSource -> t("This source can't be synced", "Esta fuente no se puede sincronizar") to MugiDesign.Danger
        else -> t("Synchronizing…", "Sincronizando…") to MugiDesign.Accent
    }
}

/**
 * Everything Watch Together shows over the player. Fills the player; the pill sits top right at [pillTop], reactions
 * bottom left. Nothing here takes focus except the panel and the ready-check card (their own dialogs).
 */
@Composable
fun MugiPartyLayer(controlsVisible: Boolean, pillTop: Dp, modifier: Modifier = Modifier) {
    val session by MugiWatchTogether.attachedSession.collectAsState()
    val s = session
    if (s == null) {
        LaunchedEffect(Unit) { MugiParty.panelOpen.value = false }
        return
    }
    val view by s.view.collectAsState()
    val context = LocalContext.current
    var info by remember(s.partyId) { mutableStateOf<PartyInfo?>(null) }
    LaunchedEffect(s.partyId, view.presence.size, view.state?.host) {
        if (MugiSocial.configured) info = runCatching { MugiSocial.controller(context).call { it.party(s.partyId) } }.getOrNull() ?: info
    }
    val names = remember(info) { info?.profiles.orEmpty().associateBy { it.id } }
    Box(modifier.fillMaxSize()) {
        // Pill: always while something needs attention, else while the controls show.
        val (text, dot) = statusText(view)
        val attention = view.syncStatus != SyncStatus.InSync || !view.connected || view.waitingForHost || (view.behindMs ?: 0L) > 1500
        if (controlsVisible || attention) {
            Column(Modifier.align(Alignment.TopEnd).padding(end = 28.dp, top = pillTop), horizontalAlignment = Alignment.End) {
                Row(
                    Modifier.mugiGlass(CircleShape, island = true).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Box(Modifier.size(9.dp).background(dot, CircleShape))
                    Text(if (view.syncStatus == SyncStatus.InSync && view.connected && !attention) "$text · ${view.presence.size.coerceAtLeast(1)}" else text,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text, maxLines = 1)
                }
                if (attention) Text(t("Press Up for the party panel", "Pulsa Arriba para el panel de la fiesta"), fontSize = 12.sp, color = Color(0xFFE4E0EC), modifier = Modifier.padding(top = 6.dp, end = 8.dp))
            }
        }
        // Friends' reactions, bottom left, a few seconds each.
        Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            view.reactions.takeLast(3).forEach { r ->
                var visible by remember(r.id) { mutableStateOf(true) }
                LaunchedEffect(r.id) { delay(4_000); visible = false }
                if (visible) {
                    val who = names[r.from]
                    Row(
                        Modifier.background(Color(0xC71C1430), CircleShape).border(1.dp, Color(0x2EFFFFFF), CircleShape).padding(start = 5.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Avatar(who?.handle ?: "?", who?.avatar ?: r.from, 28)
                        Text(MugiParty.EMOJI[r.emoji] ?: "", fontSize = 20.sp)
                    }
                }
            }
        }
    }

    // Ready check: a card at the bottom with I'm ready / Not yet.
    val check = view.state?.readyCheck
    var answered by remember(s.partyId) { mutableStateOf(-1) }
    if (check != null && view.you != null && view.you !in check.ready && answered != check.id) {
        Dialog(onDismissRequest = { answered = check.id }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            NoDim()
            val first = remember { FocusRequester() }
            LaunchedEffect(check.id) { runCatching { first.requestFocus() } }
            Box(Modifier.fillMaxSize().padding(bottom = 92.dp), contentAlignment = Alignment.BottomCenter) {
                Row(
                    Modifier.width(640.dp).mugiGlass(RoundedCornerShape(24.dp), island = true).padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    val host = names[view.state?.host ?: ""]
                    Avatar(host?.handle ?: "?", host?.avatar ?: "", 44)
                    Column(Modifier.weight(1f)) {
                        Text(t("${host?.let { "@${it.handle}" } ?: "The host"} started a ready check", "${host?.let { "@${it.handle}" } ?: "El anfitrión"} inició una comprobación"),
                            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val total = view.presence.size.coerceAtLeast(1)
                        Text(t("${check.ready.size} of $total ready · plays when everyone is", "${check.ready.size} de $total listos · empieza cuando todos lo estén"),
                            fontSize = 13.sp, color = MugiDesign.Muted)
                    }
                    PartyButton(t("I'm ready", "Estoy listo"), primary = true, modifier = Modifier.focusRequester(first)) { s.answerReady(true); answered = check.id }
                    PartyButton(t("Not yet", "Todavía no")) { s.answerReady(false); answered = check.id }
                }
            }
        }
    }

    val open by MugiParty.panelOpen.collectAsState()
    if (open) {
        Dialog(onDismissRequest = { MugiParty.panelOpen.value = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            NoDim()
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.CenterEnd) {
                PartyPanel(s, view, info, names, onClose = { MugiParty.panelOpen.value = false })
            }
        }
    }
}

/** Dialogs over the video keep the picture undimmed. */
@Composable
private fun NoDim() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    LaunchedEffect(window) { window?.setDimAmount(0f) }
}

@Composable
private fun PartyPanel(
    s: WatchPartySession,
    view: WatchPartySession.View,
    info: PartyInfo?,
    names: Map<String, PublicProfile>,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hostPage by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(hostPage) { runCatching { first.requestFocus() } }
    Column(
        Modifier.width(420.dp).fillMaxHeight().mugiGlass(RoundedCornerShape(26.dp), island = true).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (hostPage) t("Host controls", "Controles del anfitrión") else t("Watch together", "Ver juntos"), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
                val ep = view.state?.episode?.let { t("Season ${it.season} · Episode ${it.episode}", "Temporada ${it.season} · Episodio ${it.episode}") }
                val role = if (view.isHost) t("you're the host", "eres el anfitrión") else names[view.state?.host ?: ""]?.let { t("host @${it.handle}", "anfitrión @${it.handle}") }
                Text(listOfNotNull(info?.title, ep, role).joinToString(" · "), fontSize = 13.sp, color = MugiDesign.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val (text, dot) = statusText(view)
            Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = dot, maxLines = 1,
                modifier = Modifier.padding(start = 8.dp).background(dot.copy(alpha = 0.14f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp))
        }
        if (hostPage) {
            HostPage(s, view, info, names, first, onBack = { hostPage = false }, onEnded = onClose)
            return@Column
        }

        if ((view.behindMs ?: 0L) > 1500) {
            PartyButton(t("Rejoin · ${(view.behindMs ?: 0L) / 1000} s behind", "Volver a sincronizar · ${(view.behindMs ?: 0L) / 1000} s"), primary = true, wide = true, modifier = Modifier.focusRequester(first)) { s.rejoin() }
        }

        Label(t("${view.presence.size} WATCHING", "${view.presence.size} VIENDO"))
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxWidth().height(if (view.presence.size > 2) 104.dp else 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(view.presence, key = { it.id }) { p ->
                val who = names[p.id]
                val you = p.id == view.you
                val (st, color) = when {
                    p.status == "unsupported" -> t("Chat only", "Solo chat") to MugiDesign.Muted
                    p.version == "different" -> t("Other version", "Otra versión") to Color(0xFFFF9A52)
                    p.behindS > 0 -> t("${p.behindS} s behind", "${p.behindS} s atrás") to MugiDesign.Gold
                    p.status == "buffering" -> t("Buffering", "Cargando") to MugiDesign.Gold
                    else -> (if (p.id == view.state?.host) t("Host · in sync", "Anfitrión · sincronizado") else t("In sync", "Sincronizado")) to MugiDesign.Success
                }
                Row(Modifier.background(Color(0x800F0A1A), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Avatar(who?.handle ?: "?", who?.avatar ?: p.id, 28)
                    Column {
                        Text(if (you) t("You", "Tú") else "@${who?.handle ?: "…"}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(st, fontSize = 11.sp, color = color, maxLines = 1)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Label(t("TIMING", "TIEMPO"))
            val off = view.offsetMs / 1000
            Text(if (off == 0L) t("Automatic · ±60 s", "Automático · ±60 s") else "${if (off > 0) "+" else ""}$off s · ±60 s", fontSize = 12.sp, color = MugiDesign.Muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(-5_000L to "−5 s", -1_000L to "−1 s", 1_000L to "+1 s", 5_000L to "+5 s").forEachIndexed { i, (d, label) ->
                PartyButton(label, compact = true, modifier = if (i == 0 && (view.behindMs ?: 0L) <= 1500) Modifier.focusRequester(first) else Modifier) {
                    s.adjustTiming((view.offsetMs + d).coerceIn(-WatchPartySession.MAX_OFFSET_MS, WatchPartySession.MAX_OFFSET_MS))
                }
            }
            PartyButton(t("Resync", "Resincronizar"), primary = true, compact = true) { s.resync() }
        }
        if (view.offsetMs != 0L) PartyButton(t("Reset timing", "Restablecer tiempo"), compact = true) { s.adjustTiming(0) }

        Label(t("REACT", "REACCIONAR"))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            MugiParty.REACTIONS.forEach { r -> PartyButton(MugiParty.EMOJI[r] ?: r, compact = true, emoji = true) { s.react(r) } }
        }

        // Latest party chat (read-only on the TV; reply from the phone).
        var posts by remember { mutableStateOf<Pair<List<Post>, Map<String, PublicProfile>>>(emptyList<Post>() to emptyMap()) }
        LaunchedEffect(info?.roomId, view.chatVersion) {
            val room = info?.roomId ?: return@LaunchedEffect
            runCatching { MugiSocial.controller(context).call { it.posts(room, limit = 3) } }.getOrNull()?.let { page ->
                posts = page.posts.filter { !it.body.isNullOrBlank() }.sortedBy { it.seq }.takeLast(3) to page.authors.associateBy { it.id }
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).background(Color(0x8C0F0A1A), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(t("PARTY CHAT", "CHAT DE LA FIESTA"))
            if (posts.first.isEmpty()) Text(t("No messages yet.", "Aún no hay mensajes."), fontSize = 13.sp, color = MugiDesign.Muted)
            posts.first.forEach { p ->
                val who = posts.second[p.author]
                Text("@${who?.handle ?: "…"}  ${p.body}", fontSize = 13.sp, color = MugiDesign.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            Text(t("Reply from your phone: Friends → this party", "Responde desde tu teléfono: Amigos → esta fiesta"), fontSize = 11.sp, color = MugiDesign.Muted)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (view.isHost) PartyButton(t("Host controls", "Anfitrión"), modifier = Modifier.weight(1f), wide = true) { hostPage = true }
            PartyButton(t("Leave party", "Salir"), danger = true, modifier = Modifier.weight(1f), wide = true) {
                scope.launch {
                    runCatching { MugiSocial.controller(context).call { it.leaveParty(s.partyId) } }
                    MugiWatchTogether.leave(context)
                    onClose()
                }
            }
        }
    }
}

@Composable
private fun HostPage(
    s: WatchPartySession,
    view: WatchPartySession.View,
    info: PartyInfo?,
    names: Map<String, PublicProfile>,
    first: FocusRequester,
    onBack: () -> Unit,
    onEnded: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var locked by remember(info) { mutableStateOf(info?.locked == true) }
    var confirmEnd by remember { mutableStateOf(false) }
    fun host(action: String, who: String? = null) = scope.launch {
        runCatching { MugiSocial.controller(context).call { it.partyHost(s.partyId, action, who) } }
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PartyButton(t("‹ Back to the party", "‹ Volver a la fiesta"), wide = true, modifier = Modifier.focusRequester(first)) { onBack() }
        val everyone = view.state?.everyoneControls == true
        PartyButton(if (everyone) t("Everyone can play, pause and seek: on", "Todos controlan: sí") else t("Only you control playback", "Solo tú controlas"), wide = true) { s.setEveryoneControls(!everyone) }
        PartyButton(if (locked) t("Unlock party", "Desbloquear fiesta") else t("Lock party (no new people)", "Bloquear fiesta"), wide = true) { host(if (locked) "unlock" else "lock"); locked = !locked }
        PartyButton(t("Start a ready check", "Iniciar comprobación"), wide = true) { s.startReadyCheck() }
        view.state?.episode?.let { e -> PartyButton(t("Next episode (S${e.season} E${e.episode + 1})", "Siguiente episodio (T${e.season} E${e.episode + 1})"), wide = true) { s.setEpisode(e.season, e.episode + 1) } }
        Label(t("PEOPLE", "PERSONAS"))
        view.presence.filter { it.id != view.you }.forEach { p ->
            val who = names[p.id]
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Avatar(who?.handle ?: "?", who?.avatar ?: p.id, 28)
                Text("@${who?.handle ?: "…"}", fontSize = 14.sp, color = MugiDesign.Text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                PartyButton(t("Make host", "Hacer anfitrión"), compact = true) { host("transfer", p.id); onBack() }
                PartyButton(t("Remove", "Quitar"), compact = true, danger = true) { host("kick", p.id) }
            }
        }
        if (!confirmEnd) {
            PartyButton(t("End party for everyone", "Terminar la fiesta para todos"), danger = true, wide = true) { confirmEnd = true }
        } else {
            Text(t("Everyone is disconnected. Party chat is deleted a day later.", "Todos se desconectan. El chat se borra un día después."), fontSize = 13.sp, color = MugiDesign.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PartyButton(t("Cancel", "Cancelar"), modifier = Modifier.weight(1f), wide = true) { confirmEnd = false }
                PartyButton(t("End party", "Terminar"), danger = true, modifier = Modifier.weight(1f), wide = true) {
                    scope.launch {
                        runCatching { MugiSocial.controller(context).call { it.partyHost(s.partyId, "end") } }
                        MugiWatchTogether.leave(context)
                        onEnded()
                    }
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Accent, letterSpacing = 1.sp)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PartyButton(
    text: String,
    primary: Boolean = false,
    danger: Boolean = false,
    compact: Boolean = false,
    wide: Boolean = false,
    emoji: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = if (emoji) RoundedCornerShape(12.dp) else CircleShape
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.then(if (wide) Modifier.fillMaxWidth() else Modifier).height(if (compact) 40.dp else 46.dp),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when { primary -> MugiDesign.Text; danger -> MugiDesign.Danger.copy(alpha = 0.12f); else -> Color(0x12FFFFFF) },
            focusedContainerColor = Color.White,
            contentColor = when { primary -> MugiDesign.Ink; danger -> Color(0xFFFF8FA0); else -> MugiDesign.Text },
            focusedContentColor = MugiDesign.Ink,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, if (danger) MugiDesign.Danger.copy(alpha = 0.45f) else Color(0x38FFFFFF)), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, MugiDesign.Glow), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Box(Modifier.fillMaxHeight().padding(horizontal = if (emoji) 9.dp else 14.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = if (emoji) 18.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

// ------------------------------------------------------------------ start a party from a title page

/** "Watch together" on a title page (only when Social is linked and not on a Kids profile). */
object MugiPartyStart {
    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Button(meta: Meta, onFocused: () -> Unit = {}) {
        if (!MugiSocial.configured || MugiOwner.safe() == MugiOwner.Safe.KIDS) return
        val context = LocalContext.current
        val controller = remember { MugiSocial.controller(context) }
        val state by controller.state.collectAsState()
        if (state !is com.mugiverse.community.state.CommunityState.Ready) return
        var open by remember { mutableStateOf(false) }
        Surface(
            onClick = { open = true },
            modifier = Modifier.onFocusChangedCompat(onFocused),
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = MugiDesign.Surface.copy(alpha = 0.85f), focusedContainerColor = Color.White,
                contentColor = Color.White, focusedContentColor = MugiDesign.Ink,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
                focusedBorder = Border(BorderStroke(2.dp, MugiDesign.Glow), shape = CircleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Text(t("Watch together", "Ver juntos"), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
        }
        if (open) {
            Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                StartSheet(meta, onClose = { open = false })
            }
        }
    }

    private fun Modifier.onFocusChangedCompat(onFocused: () -> Unit): Modifier =
        this.onFocusChanged { if (it.isFocused) onFocused() }

    @Composable
    private fun StartSheet(meta: Meta, onClose: () -> Unit) {
        val context = LocalContext.current
        val controller = remember { MugiSocial.controller(context) }
        val scope = rememberCoroutineScope()
        val state by controller.state.collectAsState()
        val me = (state as? com.mugiverse.community.state.CommunityState.Ready)?.me
        var friends by remember { mutableStateOf<List<com.mugiverse.community.model.Friend>>(emptyList()) }
        var chosen by remember { mutableStateOf(setOf<String>()) }
        var laterHours by remember { mutableStateOf(0) }
        var mature by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) { friends = runCatching { controller.call { it.friends() }.friends }.getOrDefault(emptyList()) }
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        val isMovie = meta.type == com.nuvio.tv.domain.model.ContentType.MOVIE
        Box(Modifier.fillMaxSize().background(Color(0xB30F0A1A)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(780.dp).mugiGlass(RoundedCornerShape(28.dp), island = true).padding(horizontal = 32.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(t("Watch together", "Ver juntos"), fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
                    Text(meta.name + t(" · everyone plays it with their own source", " · cada uno lo ve con su propia fuente"), fontSize = 15.sp, color = MugiDesign.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Label(t("WHEN", "CUÁNDO"))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(0 to t("Now", "Ahora"), 1 to t("In 1 h", "En 1 h"), 3 to t("In 3 h", "En 3 h"), 24 to t("Tomorrow", "Mañana"), 72 to t("In 3 days", "En 3 días"))
                        .forEachIndexed { i, (h, label) ->
                            Chip(label, selected = laterHours == h, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { laterHours = h }
                        }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Label(t("INVITE FRIENDS", "INVITAR AMIGOS"))
                    Text(t("${chosen.size} chosen · up to 7", "${chosen.size} elegidos · hasta 7"), fontSize = 13.sp, color = MugiDesign.Muted)
                }
                if (friends.isEmpty()) Text(t("Add friends on your phone first: Friends → Add a friend.", "Primero agrega amigos en tu teléfono: Amigos → Agregar."), fontSize = 14.sp, color = MugiDesign.Muted)
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().height(if (friends.size > 3) 116.dp else 54.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(friends, key = { it.id }) { f ->
                        val on = f.id in chosen
                        FriendChip(f.handle, f.avatar, on) {
                            chosen = if (on) chosen - f.id else if (chosen.size < 7) chosen + f.id else chosen
                        }
                    }
                }
                if (me?.matureEligible == true && !controller.privateOnly()) {
                    Chip(if (mature) t("Mature party: on (18+ only)", "Fiesta para adultos: sí (solo 18+)") else t("Mature party: off", "Fiesta para adultos: no"), selected = mature) { mature = !mature }
                }
                error?.let { Text(it, fontSize = 14.sp, color = MugiDesign.Danger) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(t("Only play, pause and position are shared. Never your links, files or accounts.", "Solo se comparte reproducir, pausar y la posición. Nunca tus enlaces, archivos o cuentas."),
                        fontSize = 13.sp, color = MugiDesign.Muted, modifier = Modifier.weight(1f))
                    PartyButton(t("Cancel", "Cancelar")) { onClose() }
                    PartyButton(if (busy) t("Starting…", "Iniciando…") else if (laterHours == 0) t("Start party", "Iniciar fiesta") else t("Schedule party", "Programar fiesta"), primary = true, enabled = !busy) {
                        busy = true
                        scope.launch {
                            try {
                                val (mediaKey, _) = MugiWatchTogether.catalogFor(meta.id, if (isMovie) "movie" else "series")
                                if (mediaKey == null) { error = t("This title can't be used for Watch together.", "Este título no se puede usar para Ver juntos."); return@launch }
                                val at = if (laterHours == 0) null else System.currentTimeMillis() + laterHours * 3_600_000L
                                val created = controller.call {
                                    it.createParty(mediaKey, if (isMovie) "movie" else "tv", meta.name, if (mature) "mature" else "general", null as PartyEpisode?, chosen.toList(), at)
                                }
                                at?.let { controller.remindParty(created.party.id, it) }
                                if (at == null) {
                                    // Join right away: the title page is already open, so play it with your own source.
                                    val session = controller.watchParty(created.party.id)
                                    MugiWatchTogether.partyMedia.value = created.party.mediaKey to session.view.value.state?.episode
                                    MugiWatchTogether.partyTitle.value = created.party.title
                                }
                                onClose()
                            } catch (e: Exception) {
                                error = e.message ?: t("Couldn't start the party.", "No se pudo iniciar la fiesta.")
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
        Surface(
            onClick = onClick,
            modifier = modifier.height(44.dp),
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (selected) MugiDesign.AccentFill else Color(0x12FFFFFF), focusedContainerColor = Color.White,
                contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Ink,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, Color(0x38FFFFFF)), shape = CircleShape),
                focusedBorder = Border(BorderStroke(2.dp, MugiDesign.Glow), shape = CircleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Box(Modifier.fillMaxHeight().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                Text(text, fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun FriendChip(handle: String, avatar: String, on: Boolean, onClick: () -> Unit) {
        val shape = RoundedCornerShape(16.dp)
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color(0xB31C1430), focusedContainerColor = MugiDesign.SurfaceHigh,
                contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Text,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, MugiDesign.Border), shape = shape),
                focusedBorder = Border(BorderStroke(2.dp, MugiDesign.Glow), shape = shape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatar(handle, avatar, 32)
                Text("@$handle", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(
                    Modifier.size(24.dp).background(if (on) MugiDesign.AccentFill else Color.Transparent, RoundedCornerShape(7.dp))
                        .border(if (on) 0.dp else 2.dp, MugiDesign.Muted, RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center,
                ) { if (on) Text("✓", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            }
        }
    }
}
