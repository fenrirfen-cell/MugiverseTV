package com.nuvio.tv.fenrir.social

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.mugiverse.community.model.PublicProfile
import com.mugiverse.community.model.TitleCard
import com.mugiverse.community.state.CommunityController
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.fenrir.SpanishApp
import com.nuvio.tv.fenrir.assistant.MugiAssistant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun es() = SpanishApp.enabled || FenrirSpanishMode.enabled.value
private fun t(en: String, sp: String) = if (es()) sp else en

// Cards in a TV chat: a Watch Party invitation and a shared phone screen (owner-approved mockup, Dec 22).

@Composable
private fun ChatCard(label: String, title: String, line: String, art: @Composable () -> Unit, extra: @Composable () -> Unit, button: (@Composable () -> Unit)?) {
    val shape = RoundedCornerShape(21.dp)
    Row(Modifier.width(622.dp).height(188.dp).mugiGlass(shape, island = true).clip(shape)) {
        Box(Modifier.width(218.dp).fillMaxHeight()) { art() }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 21.dp, vertical = 18.dp)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Glow)
            Text(title, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(line, fontSize = 15.sp, color = MugiDesign.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                if (button != null) button() else Spacer(Modifier.width(1.dp))
                extra()
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CardButton(text: String, focus: Boolean, onClick: () -> Unit) {
    val requester = remember { FocusRequester() }
    // the newest message is something to do: the remote is already on it
    LaunchedEffect(focus) { if (focus) runCatching { requester.requestFocus() } }
    Surface(
        onClick = onClick, modifier = Modifier.height(44.dp).focusRequester(requester),
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(containerColor = MugiDesign.AccentFill, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = MugiDesign.Ink),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) { Box(Modifier.fillMaxHeight().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold) } }
}

/** [state]: "invited", "joined", "ended" or "closed"; null while it's looked up. */
@Composable
internal fun MugiPartyChatCard(controller: CommunityController, card: TitleCard, name: String, mine: Boolean, state: String?, focus: Boolean, onError: (Throwable) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = card.titles.firstOrNull()
    val id = card.partyId
    var art by remember(title?.mediaKey) { mutableStateOf<String?>(null) }
    var people by remember(id) { mutableStateOf<List<PublicProfile>>(emptyList()) }
    var busy by remember(id) { mutableStateOf(false) }
    val open = state == "invited" || state == "joined"
    LaunchedEffect(title?.mediaKey) { art = title?.mediaKey?.let { MugiAssistant.artFor(it) } }
    LaunchedEffect(id, open) {
        if (open && id != null) people = runCatching { controller.call { it.party(id) } }.getOrNull()?.let { p -> p.profiles.filter { it.id in p.members } }.orEmpty()
    }
    val episode = if (card.season != null && card.episode != null) t("Season ${card.season}, episode ${card.episode}", "Temporada ${card.season}, episodio ${card.episode}") else null
    val at = card.scheduledAt
    val time = when {
        state == "ended" -> t("This party has ended", "Esta fiesta terminó")
        state == "closed" -> t("This invitation isn't open for you", "Esta invitación no está abierta para ti")
        state == null -> null
        at != null && at > System.currentTimeMillis() -> t("Starts ", "Empieza ") + java.text.SimpleDateFormat("EEE h:mm a", java.util.Locale.forLanguageTag(if (es()) "es" else "en")).format(java.util.Date(at))
        else -> t("Live now", "En vivo ahora")
    }
    ChatCard(
        label = if (mine) t("Your watch party", "Tu fiesta para ver juntos") else t("$name's watch party", "Ver juntos con $name"),
        title = title?.title ?: t("Watch party", "Ver juntos"),
        line = listOfNotNull(episode, time).joinToString(". "),
        art = {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(MugiDesign.AccentFill, MugiDesign.Surface))))
            AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        },
        extra = {
            if (open && people.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                people.take(3).forEach { SocialAvatar(it.handle, it.avatar, 28) }
                Text(if (people.size == 1) t("1 in the party", "1 en la fiesta") else t("${people.size} in the party", "${people.size} en la fiesta"), fontSize = 13.sp, color = MugiDesign.Muted)
            }
        },
        button = if (!open || id == null) null else ({
            CardButton(if (busy) t("Joining…", "Uniéndote…") else if (state == "invited") t("Join", "Unirme") else t("Open", "Abrir"), focus) {
                if (!busy) {
                    busy = true
                    scope.launch {
                        try {
                            // finds your own best source by itself, like on the phone
                            MugiWatchTogether.join(context, id, accept = state == "invited")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            onError(e)
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        }),
    )
}

/** A friend shares their phone's screen in this chat. The TV only watches. */
@Composable
internal fun MugiScreenChatCard(roomId: String, card: TitleCard, name: String, mine: Boolean, live: Boolean, focus: Boolean) {
    val context = LocalContext.current
    val minutes = card.minutes
    ChatCard(
        label = t("Shared screen", "Pantalla compartida"),
        title = when {
            mine && live -> t("You're sharing your phone", "Compartes tu teléfono")
            mine -> t("You shared your phone", "Compartiste tu teléfono")
            live -> t("$name is sharing their phone", "$name comparte su teléfono")
            else -> t("$name shared their phone", "$name compartió su teléfono")
        },
        line = when {
            live && !mine -> t("Watch it here on the big screen", "Míralo aquí en la pantalla grande")
            live -> t("Your friends can watch it", "Tus amigos pueden verlo")
            minutes == null || minutes < 1 -> t("Ended", "Terminó")
            else -> t("Ended after $minutes min", "Terminó a los $minutes min")
        },
        art = {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF4B357C), Color(0xFF1B1232)))), contentAlignment = Alignment.BottomCenter) {
                val shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                Column(
                    Modifier.width(102.dp).height(160.dp).clip(shape).background(Color(0xFFF4F2F8)).border(3.dp, Color(0xFF0C0716), shape).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(Modifier.width(44.dp).height(7.dp).background(Color(0xFF3E2C60), CircleShape))
                    Box(Modifier.fillMaxWidth().height(52.dp).background(Brush.verticalGradient(listOf(Color(0xFF5B7FC4), Color(0xFFE2A07C))), RoundedCornerShape(8.dp)))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(Color(0xFF3E8C86), Color(0xFF7A5AC0)).forEach { Box(Modifier.weight(1f).height(38.dp).background(it, RoundedCornerShape(8.dp))) }
                    }
                }
            }
        },
        extra = {
            if (live) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(8.dp).background(MugiDesign.Danger, CircleShape))
                Text(if (card.sound) t("Live, with sound", "En vivo, con sonido") else t("Live, no sound", "En vivo, sin sonido"), fontSize = 13.sp, color = MugiDesign.Muted)
            }
        },
        button = if (!live || mine) null else ({
            CardButton(t("Watch", "Ver"), focus) { card.shareId?.let { MugiScreenWatchActivity.open(context, roomId, it, name) } }
        }),
    )
}
