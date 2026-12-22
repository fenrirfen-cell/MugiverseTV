package com.nuvio.tv.fenrir.social

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mugiverse.community.api.CommunityException
import com.mugiverse.community.model.Friend
import com.mugiverse.community.model.Me
import com.mugiverse.community.model.PrivacySettings
import com.mugiverse.community.model.PrivacyWho
import com.mugiverse.community.state.CommunityController
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.fenrir.SpanishApp
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

private fun t(en: String, es: String) = if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) es else en

/** Social → Privacy (owner-approved mockup, Dec 21): who can see or do what. Same settings for every device you linked. */
@Composable
internal fun MugiPrivacyTab(controller: CommunityController, me: Me) {
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf<PrivacySettings?>(null) }
    var friends by remember { mutableStateOf<List<Friend>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        runCatching { controller.call { it.privacy() } }.onSuccess { settings = it; error = null }
            .onFailure { error = (it as? CommunityException)?.message ?: t("Couldn't load your privacy settings.", "No se pudieron cargar tus ajustes de privacidad.") }
        runCatching { controller.call { it.friends() } }.onSuccess { friends = it.friends }
    }
    fun save(block: suspend () -> PrivacySettings) {
        scope.launch {
            runCatching { block() }.onSuccess { settings = it; error = null }
                .onFailure { error = (it as? CommunityException)?.message ?: t("That didn't save. Try again.", "No se guardó. Inténtalo otra vez.") }
        }
    }
    fun pick(what: String, who: String) {
        if (who == "chosen") choosing = what else save { controller.call { it.setPrivacy(what, who) } }
    }

    val s = settings
    if (s == null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(error ?: t("Loading…", "Cargando…"), fontSize = 15.sp, color = MugiDesign.Muted)
            if (error != null) Choice(t("Try again", "Otra vez"), false) { error = null; reload++ }
        }
        return
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(t("Who can see or do this", "Quién puede ver o hacer esto"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
            error?.let { Text(it, fontSize = 13.sp, color = MugiDesign.Danger) }
            Setting(
                t("When you're active", "Cuándo estás activo"), t("Only \"active recently\", never a time", "Solo \"activo hace poco\", nunca la hora"),
                listOf("nobody", "friends"), if (s.active) "friends" else "nobody", 0,
            ) { who -> save { val on = controller.call { it.setPresence(who == "friends") }; s.copy(active = on) } }
            Setting(t("What you're watching now", "Lo que estás viendo"), t("The title only, never the source", "Solo el título, nunca la fuente"), ALL, s.watching.who, s.watching.chosen.size) { pick("watching", it) }
            Setting(t("What you watched lately", "Lo que viste últimamente"), t("Your last few titles", "Tus últimos títulos"), ALL, s.lately.who, s.lately.chosen.size) { pick("lately", it) }
            Setting(t("Invites to watch together", "Invitaciones a ver juntos"), t("Who can send you a party invite", "Quién puede invitarte"), ALL, s.invites.who, s.invites.chosen.size) { pick("invites", it) }
            Text(
                t("Adult titles, Safe Browse profiles and anything watched in Shared screen are never shown to anyone.",
                    "Los títulos para adultos, los perfiles con navegación segura y lo que veas en pantalla compartida nunca se muestran a nadie."),
                fontSize = 13.sp, lineHeight = 18.sp, color = MugiDesign.Muted, modifier = Modifier.padding(top = 4.dp),
            )
        }
        Column(Modifier.width(236.dp).mugiGlass(RoundedCornerShape(20.dp), island = true).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(t("What a friend sees", "Lo que ve un amigo"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Accent)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                SocialAvatar(me.handle, me.avatar, 46)
                Column {
                    Text(me.handle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (s.active) Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).background(MugiDesign.Success, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(t("Active recently", "Activo hace poco"), fontSize = 12.sp, color = MugiDesign.Muted)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(MugiDesign.Border))
            Seen(t("Watching now", "Viendo ahora"), s.watching)
            Seen(t("Watched lately", "Visto últimamente"), s.lately)
        }
    }

    choosing?.let { what ->
        val now = when (what) { "watching" -> s.watching; "lately" -> s.lately; else -> s.invites }
        ChooseFriends(friends, now.chosen, onDismiss = { choosing = null }) { ids ->
            choosing = null
            save { controller.call { it.setPrivacy(what, "chosen", ids) } }
        }
    }
}

private val ALL = listOf("nobody", "chosen", "friends")

@Composable
private fun Seen(label: String, who: PrivacyWho) = Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Text(label, fontSize = 12.sp, color = MugiDesign.Muted)
    Text(
        when {
            who.who == "friends" -> t("Every friend sees it", "Todos tus amigos lo ven")
            who.who == "chosen" && who.chosen.isNotEmpty() -> t("Only ${who.chosen.size} you chose", "Solo ${who.chosen.size} que elegiste")
            else -> t("Not shared", "No se comparte")
        },
        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text,
    )
}

@Composable
private fun Setting(title: String, text: String, options: List<String>, selected: String, chosen: Int, onPick: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }.background(if (focused) MugiDesign.SurfaceHigh else Color(0xB81C1430), shape)
            .border(if (focused) 2.dp else 1.dp, if (focused) MugiDesign.Glow else MugiDesign.Border, shape).padding(start = 17.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
            Text(text, fontSize = 12.sp, color = MugiDesign.Muted)
        }
        Row(Modifier.background(Color(0x8C0F0A1A), CircleShape).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { o ->
                Choice(
                    when (o) { "nobody" -> t("Nobody", "Nadie"); "friends" -> t("Friends", "Amigos"); else -> t("Chosen", "Elegidos") + if (selected == o && chosen > 0) " · $chosen" else "" },
                    on = o == selected,
                ) { onPick(o) }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Choice(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (on) MugiDesign.AccentFill else Color.Transparent, focusedContainerColor = Color.White,
            contentColor = if (on) Color.White else Color(0xFFC6C0D4), focusedContentColor = MugiDesign.Ink,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) { Box(Modifier.height(34.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(text, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1) } }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChooseFriends(friends: List<Friend>, before: List<String>, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    var picked by remember { mutableStateOf(before.toSet()) }
    NuvioDialog(onDismiss = onDismiss, title = t("Choose friends", "Elige amigos"), subtitle = t("Only they can see or do this.", "Solo ellos podrán verlo o hacerlo."), width = 460.dp) {
        if (friends.isEmpty()) Text(t("No friends yet.", "Aún no hay amigos."), fontSize = 14.sp, color = MugiDesign.Muted)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(friends, key = { it.id }) { f ->
                val on = f.id in picked
                val shape = RoundedCornerShape(14.dp)
                Surface(
                    onClick = { picked = if (on) picked - f.id else picked + f.id },
                    modifier = Modifier.fillMaxWidth(),
                    shape = ClickableSurfaceDefaults.shape(shape = shape),
                    colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x14FFFFFF), focusedContainerColor = MugiDesign.SurfaceHigh, contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Text),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(BorderStroke(1.dp, if (on) MugiDesign.Accent else MugiDesign.Border), shape = shape),
                        focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = shape),
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SocialAvatar(f.handle, f.avatar, 32)
                        Text(f.handle, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 11.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (on) "✓" else "", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Accent)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(t("Done", "Listo"), true) { if (picked.isEmpty()) onDismiss() else onDone(friends.map { it.id }.filter { it in picked }) }
            Choice(t("Cancel", "Cancelar"), false, onClick = onDismiss)
        }
    }
}
