package com.nuvio.tv.fenrir.social

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mugiverse.community.api.CommunityException
import com.mugiverse.community.model.ConversationSummary
import com.mugiverse.community.model.Friend
import com.mugiverse.community.model.FriendLookup
import com.mugiverse.community.model.FriendsOverview
import com.mugiverse.community.model.Me
import com.mugiverse.community.model.NewPost
import com.mugiverse.community.model.PartyInvitation
import com.mugiverse.community.model.Post
import com.mugiverse.community.model.PublicProfile
import com.mugiverse.community.qr.qrModules
import com.mugiverse.community.state.CommunityController
import com.mugiverse.community.state.CommunityState
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.MugiDesign.mugiAmethystPage
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.fenrir.MugiOwner
import com.nuvio.tv.fenrir.SpanishApp
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun es() = SpanishApp.enabled || FenrirSpanishMode.enabled.value
private fun t(en: String, sp: String) = if (es()) sp else en

/** The Social screen (sidebar → Social). */
@Composable
fun MugiSocialScreen(onOpenRoute: (String) -> Unit = {}, onOpenTitle: (id: String, type: String) -> Unit) {
    val context = LocalContext.current
    MugiOwner.init(context)
    LaunchedEffect(Unit) { MugiSocial.openTitleHandler = onOpenTitle; MugiSocial.openRouteHandler = onOpenRoute }
    Box(Modifier.fillMaxSize().background(MugiDesign.Background).mugiAmethystPage()) {
        when {
            !MugiSocial.configured -> Message(t("Social isn't set up in this build.", "Social no está disponible en esta versión."))
            MugiOwner.safe() == MugiOwner.Safe.KIDS -> Message(t("Social isn't available on Kids profiles.", "Social no está disponible en perfiles de niños."))
            else -> {
                val controller = remember { MugiSocial.controller(context) }
                val state by controller.state.collectAsState()
                when (val s = state) {
                    is CommunityState.Ready -> SocialHome(controller, s.me, s.config.reactions)
                    is CommunityState.SignedOut -> LinkTv(controller)
                    is CommunityState.Paused -> Message(t("Friends is paused right now.", "Amigos está en pausa."))
                    is CommunityState.Resting -> Message(s.message)
                    else -> Message(t("Loading…", "Cargando…"))
                }
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 20.sp, color = MugiDesign.Muted, textAlign = TextAlign.Center)
    }
}

// ------------------------------------------------------------------ shared pieces

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Pill(text: String, primary: Boolean = false, selected: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(42.dp),
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when { primary -> MugiDesign.Text; selected -> MugiDesign.Accent; else -> MugiDesign.SurfaceHigh },
            focusedContainerColor = Color.White,
            contentColor = if (primary || selected) MugiDesign.Ink else MugiDesign.Text,
            focusedContentColor = MugiDesign.Ink,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
            focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Box(Modifier.padding(horizontal = 20.dp).height(42.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 15.sp, fontWeight = if (primary || selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        }
    }
}

private val avatarColors = listOf(0xFF903BDD, 0xFF2B5A7A, 0xFF7A4E2B, 0xFF2B7A5A, 0xFF7A2B5A, 0xFF5A2B7A, 0xFF2B4E7A, 0xFF7A6B2B)

@Composable
internal fun SocialAvatar(name: String, avatar: String, size: Int = 40) = Avatar(name, avatar, size)

@Composable
private fun Avatar(name: String, avatar: String, size: Int = 40) {
    val color = Color(avatarColors[(avatar.hashCode() and 0x7fffffff) % avatarColors.size])
    Box(Modifier.size(size.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), fontSize = (size * 0.42f).sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
private fun Qr(text: String, size: Int = 180) {
    val modules = remember(text) { qrModules(text) } ?: return
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(14.dp)).background(Color.White).padding(12.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val n = modules.size
            val cell = this.size.width / n
            modules.forEachIndexed { y, row -> row.forEachIndexed { x, on -> if (on) drawRect(MugiDesign.Ink, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f)) } }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RowCard(modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MugiDesign.Surface.copy(alpha = 0.85f), focusedContainerColor = MugiDesign.SurfaceHigh,
            contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Text,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, MugiDesign.Rim), shape = shape),
            focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) { content() }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(21.dp)).background(MugiDesign.SurfaceHigh).padding(horizontal = 18.dp, vertical = 11.dp)) {
        if (value.isEmpty()) Text(placeholder, fontSize = 16.sp, color = MugiDesign.Muted)
        BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = MugiDesign.Text, fontSize = 16.sp), cursorBrush = SolidColor(MugiDesign.Glow), modifier = Modifier.fillMaxWidth())
    }
}

private fun errorText(e: Throwable) = (e as? CommunityException)?.message ?: t("Something went wrong. Try again.", "Algo falló. Inténtalo otra vez.")

// ------------------------------------------------------------------ 1 · Link this TV

@Composable
private fun LinkTv(controller: CommunityController) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf(t("Living room TV", "TV de la sala")) }
    var code by remember { mutableStateOf<String?>(null) }
    var linkId by remember { mutableStateOf<String?>(null) }
    var expiresAt by remember { mutableStateOf(0L) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        error = null
        code = null
        runCatching { controller.startLink(label.ifBlank { "TV" }) }
            .onSuccess { code = it.code; linkId = it.linkId; expiresAt = it.expiresAt }
            .onFailure { error = errorText(it) }
    }
    // Waits for the phone, then signs in.
    LaunchedEffect(linkId) {
        val id = linkId ?: return@LaunchedEffect
        while (true) {
            delay(3000)
            now = System.currentTimeMillis()
            when (runCatching { controller.linkStatus(id) }.getOrNull()) {
                "approved" -> { controller.refresh(); return@LaunchedEffect }
                "expired" -> { attempt++; return@LaunchedEffect }
                else -> Unit
            }
        }
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 80.dp, vertical = 50.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.weight(1f)) {
            Text(t("Link this TV to your phone", "Vincula esta TV a tu teléfono"), fontSize = 32.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
            Text(t("Your friends, chats and Watch Together come with you. No passwords.", "Tus amigos, chats y Ver juntos vienen contigo. Sin contraseñas."), fontSize = 16.sp, color = MugiDesign.Muted)
            Spacer(Modifier.height(24.dp))
            Column(Modifier.fillMaxWidth().mugiGlass(RoundedCornerShape(26.dp), island = true).padding(26.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                listOf(
                    t("Open MugiVerse on your phone", "Abre MugiVerse en tu teléfono"),
                    t("Friends → Your TVs", "Amigos → Tus TVs"),
                    t("Scan the code, or type it in", "Escanea el código o escríbelo"),
                ).forEachIndexed { i, step ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(32.dp).background(MugiDesign.Accent, CircleShape), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", fontWeight = FontWeight.Bold, color = MugiDesign.Ink)
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(step, fontSize = 18.sp, color = MugiDesign.Text)
                    }
                }
                Text(t("This TV will be called", "Esta TV se llamará"), fontSize = 14.sp, color = MugiDesign.Muted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(label, { label = it.take(40) }, "TV", Modifier.width(260.dp))
                    Pill(t("New code", "Nuevo código")) { attempt++ }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(t("You need a Friends account on your phone first. Unlink any time from your phone, or here.",
                "Primero necesitas una cuenta de Amigos en tu teléfono. Desvincula cuando quieras desde el teléfono o aquí."), fontSize = 14.sp, color = MugiDesign.Muted)
        }
        Column(
            Modifier.width(320.dp).mugiGlass(RoundedCornerShape(26.dp), island = true).padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val c = code
            when {
                error != null -> {
                    Text(error!!, fontSize = 16.sp, color = MugiDesign.Danger, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    Pill(t("Try again", "Otra vez"), primary = true) { attempt++ }
                }
                c == null -> Text(t("Getting a code…", "Pidiendo un código…"), color = MugiDesign.Muted)
                else -> {
                    Qr("MUGILINK:$c", 200)
                    Spacer(Modifier.height(18.dp))
                    Text(c, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, letterSpacing = 3.sp)
                    val left = ((expiresAt - now) / 1000).coerceAtLeast(0)
                    Text(t("New code in", "Nuevo código en") + " %d:%02d".format(left / 60, left % 60), fontSize = 13.sp, color = MugiDesign.Muted)
                    Spacer(Modifier.height(8.dp))
                    Text(t("Waiting for your phone…", "Esperando a tu teléfono…"), fontSize = 13.sp, color = MugiDesign.Accent)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 2 · Social home

private enum class Tab { HOME, CHATS, FRIENDS, PRIVACY, SETTINGS }

@Composable
private fun SocialHome(controller: CommunityController, me: Me, reactions: List<String>) {
    var tab by remember { mutableStateOf(Tab.HOME) }
    var openChat by remember { mutableStateOf<ConversationSummary?>(null) }
    openChat?.let { chat ->
        ChatScreen(controller, chat, me, reactions) { openChat = null }
        return
    }
    Column(Modifier.fillMaxSize().padding(start = 60.dp, end = 50.dp, top = 30.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(t("Social", "Social"), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, modifier = Modifier.padding(end = 20.dp))
            Tab.entries.forEach { tb ->
                Pill(
                    when (tb) { Tab.HOME -> t("Home", "Inicio"); Tab.CHATS -> t("Chats", "Chats"); Tab.FRIENDS -> t("Friends", "Amigos"); Tab.PRIVACY -> t("Privacy", "Privacidad"); Tab.SETTINGS -> t("Settings", "Ajustes") },
                    selected = tab == tb,
                ) { tab = tb }
            }
        }
        Spacer(Modifier.height(18.dp))
        when (tab) {
            Tab.HOME -> HomeTab(controller) { openChat = it }
            Tab.CHATS -> ChatsList(controller, Modifier.fillMaxSize()) { openChat = it }
            Tab.FRIENDS -> FriendsTab(controller)
            Tab.PRIVACY -> MugiPrivacyTab(controller, me)
            Tab.SETTINGS -> SettingsTab(controller, me)
        }
    }
}

@Composable
private fun HomeTab(controller: CommunityController, onChat: (ConversationSummary) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activeParty by controller.activeParty.collectAsState()
    val partyTitle by MugiWatchTogether.partyTitle.collectAsState()
    var invites by remember { mutableStateOf<List<PartyInvitation>>(emptyList()) }
    var friends by remember { mutableStateOf<FriendsOverview?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        invites = runCatching { controller.call { it.partyInvitations() } }.getOrDefault(emptyList())
        friends = runCatching { controller.call { it.friends() } }.getOrNull()
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
        Column(Modifier.weight(1f)) {
            notice?.let { Text(it, fontSize = 14.sp, color = MugiDesign.Accent, modifier = Modifier.padding(bottom = 10.dp)) }
            // In a Watch Together party: what it is, and leave.
            activeParty?.let { party ->
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp).mugiGlass(RoundedCornerShape(22.dp), island = true).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("WATCHING TOGETHER", "VIENDO JUNTOS"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Glow)
                        Text(partyTitle ?: t("Party", "Fiesta"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                        Text(t("Your best link starts by itself when you join. Any other link of the title syncs too.", "Tu mejor enlace empieza solo al unirte. Cualquier otro enlace del título también se sincroniza."), fontSize = 13.sp, color = MugiDesign.Muted)
                    }
                    Pill(t("Leave", "Salir")) { MugiWatchTogether.leave(context) }
                }
            }
            invites.take(2).forEach { inv ->
                InviteCard(inv,
                    onJoin = {
                        scope.launch {
                            // Accept, connect, and open the title: pick your own link; play / pause / seek then sync.
                            runCatching { MugiWatchTogether.join(context, inv.partyId, accept = true) }
                                .onFailure { notice = errorText(it) }
                            reload++
                        }
                    },
                    onNo = { scope.launch { runCatching { controller.call { it.declinePartyInvite(inv.partyId) } }; reload++ } },
                )
                Spacer(Modifier.height(14.dp))
            }
            Text(t("Chats", "Chats"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, modifier = Modifier.padding(vertical = 8.dp))
            ChatsList(controller, Modifier.weight(1f), onChat)
        }
        Column(Modifier.width(300.dp).mugiGlass(RoundedCornerShape(22.dp), island = true).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("Friends", "Amigos"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
            val list = friends?.friends.orEmpty()
            if (friends != null && list.isEmpty()) Text(t("No friends yet. Add them on the Friends tab.", "Aún no hay amigos. Agrégalos en Amigos."), fontSize = 14.sp, color = MugiDesign.Muted)
            list.sortedByDescending { it.activeRecently }.take(6).forEach { FriendLine(it) }
        }
    }
}

@Composable
private fun FriendLine(f: Friend) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Avatar(f.handle, f.avatar, 36)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(f.handle, fontSize = 16.sp, color = MugiDesign.Text)
            val now = f.watching
            if (now != null || f.activeRecently) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(MugiDesign.Success, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(if (now != null) t("Watching ", "Viendo ") + now.title else t("Active recently", "Activo hace poco"), fontSize = 12.sp, color = MugiDesign.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (f.lately.isNotEmpty()) Text(t("Lately: ", "Últimamente: ") + f.lately.joinToString(", ") { it.title }, fontSize = 12.sp, color = MugiDesign.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun InviteCard(inv: PartyInvitation, onJoin: () -> Unit, onNo: () -> Unit) {
    var later by remember { mutableStateOf(false) }
    if (later) return
    val focus = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().mugiGlass(RoundedCornerShape(22.dp), island = true).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t("WATCH TOGETHER INVITE", "INVITACIÓN A VER JUNTOS"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Glow)
            Text(inv.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val whenText = inv.scheduledAt?.let { at ->
                java.text.SimpleDateFormat("EEE h:mm a", java.util.Locale.getDefault()).format(java.util.Date(at))
            } ?: t("Now", "Ahora")
            Text(listOfNotNull(inv.host?.handle?.let { t("From ", "De ") + it }, whenText).joinToString(" · "), fontSize = 14.sp, color = MugiDesign.Muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(t("Join", "Unirme"), primary = true, modifier = Modifier.focusRequester(focus), onClick = onJoin)
            Pill(t("Later", "Luego")) { later = true }
            Pill(t("No", "No"), onClick = onNo)
        }
    }
}

private fun chatName(c: ConversationSummary, es: Boolean): String = when {
    c.kind == "dm" -> c.with.firstOrNull()?.handle ?: (if (es) "Chat" else "Chat")
    c.kind == "story" -> (if (es) "Sala · " else "Story Room · ") + (c.story?.title ?: c.title.orEmpty())
    c.kind == "reading" -> (if (es) "Leer juntos · " else "Reading Together · ") + (c.story?.title ?: c.title.orEmpty())
    else -> c.title ?: c.with.joinToString(", ") { it.handle }
}

@Composable
private fun ChatsList(controller: CommunityController, modifier: Modifier, onChat: (ConversationSummary) -> Unit) {
    var chats by remember { mutableStateOf<List<ConversationSummary>?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            chats = runCatching { controller.call { it.conversations() } }.getOrNull() ?: chats
            delay(20_000)
        }
    }
    val list = chats
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (list != null && list.isEmpty()) item { Text(t("No chats yet. Start one from your phone.", "Aún no hay chats. Empieza uno desde tu teléfono."), fontSize = 15.sp, color = MugiDesign.Muted) }
        items(list.orEmpty().sortedByDescending { it.lastActivity }, key = { it.id }) { c ->
            RowCard(onClick = { onChat(c) }) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val who = c.with.firstOrNull()
                    Avatar(chatName(c, es()), who?.avatar ?: c.id, 38)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(chatName(c, es()), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // No message previews (Friends rule): only whether there's something new.
                        Text(
                            when {
                                c.paused -> t("Paused for now", "En pausa")
                                c.unread -> t("New messages", "Mensajes nuevos")
                                c.kind == "group" -> t("Group", "Grupo") + " · ${c.with.size + 1}"
                                else -> " "
                            },
                            fontSize = 12.sp, color = if (c.unread) MugiDesign.Accent else MugiDesign.Muted,
                        )
                    }
                    if (c.unread) Box(Modifier.size(12.dp).background(MugiDesign.Danger, CircleShape))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 3 · Reading a chat

@Composable
private fun ChatScreen(controller: CommunityController, chat: ConversationSummary, me: Me, reactions: List<String>, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val posts = remember { mutableStateListOf<Post>() }
    val authors = remember { mutableStateOf<Map<String, PublicProfile>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var revealed by remember { mutableStateOf(setOf<String>()) }
    val listState = rememberLazyListState()
    androidx.activity.compose.BackHandler { back() }

    suspend fun load() {
        runCatching { controller.call { it.posts(chat.id) } }
            .onSuccess { page ->
                posts.clear(); posts.addAll(page.posts.sortedBy { it.seq })
                authors.value = authors.value + page.authors.associateBy { it.id }
                runCatching { controller.call { it.markRead(chat.id) } }
                error = null
            }
            .onFailure { error = errorText(it) }
    }
    LaunchedEffect(chat.id) {
        load()
        runCatching { controller.roomUpdates(chat.id).collect { load() } }
    }
    // party invitations and shared screens: where they stand right now
    var parties by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var liveShare by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(posts.toList()) {
        while (true) {
            val ids = posts.mapNotNull { p -> p.card?.takeIf { it.kind == "party" && p.removed == null }?.partyId }.distinct().takeLast(20)
            if (ids.isNotEmpty()) runCatching { controller.call { it.partyStatuses(ids) } }.onSuccess { parties = it }
            if (posts.any { it.card?.kind == "screen" && it.card.minutes == null && it.removed == null }) runCatching { controller.call { it.shareNow(chat.id) } }.onSuccess { liveShare = it?.id }
            else liveShare = null
            delay(20_000)
        }
    }
    LaunchedEffect(posts.size) { if (posts.isNotEmpty()) listState.scrollToItem(posts.size - 1) }

    fun send(text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        scope.launch {
            runCatching { controller.call { it.post(chat.id, NewPost(body = body)) } }
                .onSuccess { load() }
                .onFailure { error = errorText(it) }
        }
    }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
    }
    val lastTheirs = posts.lastOrNull { it.author != me.id && it.removed == null }

    Column(Modifier.fillMaxSize().padding(start = 60.dp, end = 50.dp, top = 30.dp, bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(chatName(chat, es()), chat.with.firstOrNull()?.avatar ?: chat.id, 44)
            Spacer(Modifier.width(14.dp))
            Text(chatName(chat, es()), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
        }
        error?.let { Text(it, fontSize = 14.sp, color = MugiDesign.Danger, modifier = Modifier.padding(top = 8.dp)) }
        LazyColumn(Modifier.weight(1f).padding(vertical = 14.dp), state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(posts, key = { it.id }) { p ->
                val mine = p.author == me.id
                val hidden = p.spoiler.kind != "none" && p.id !in revealed
                val card = p.card
                if (p.removed == null && !hidden && card != null && (card.kind == "party" || card.kind == "screen")) {
                    val name = authors.value[p.author]?.handle ?: chat.with.firstOrNull { it.id == p.author }?.handle ?: t("Your friend", "Tu amigo")
                    val newest = p.id == posts.lastOrNull()?.id
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                        if (card.kind == "party") MugiPartyChatCard(controller, card, name, mine, parties[card.partyId], focus = newest) { error = errorText(it) }
                        else MugiScreenChatCard(chat.id, card, name, mine, live = card.shareId != null && card.shareId == liveShare, focus = newest)
                    }
                    return@items
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier.widthIn(max = 640.dp).clip(RoundedCornerShape(20.dp))
                            .background(if (mine) MugiDesign.AccentFill else MugiDesign.SurfaceHigh)
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        if (!mine && chat.kind != "dm") Text(authors.value[p.author]?.handle.orEmpty(), fontSize = 12.sp, color = MugiDesign.Accent)
                        when {
                            p.removed != null -> Text(t("Message removed", "Mensaje eliminado"), fontSize = 15.sp, color = MugiDesign.Muted)
                            hidden -> Text(t("Spoiler hidden — open the chat on your phone to see it.", "Spoiler oculto: ábrelo en tu teléfono."), fontSize = 15.sp, color = MugiDesign.Muted)
                            p.card != null -> Text(
                                (if (p.card.kind == "extensions") t("Shared extensions", "Extensiones compartidas") else t("Recommends: ", "Recomienda: ") +
                                    p.card.titles.joinToString(", ") { it.title }),
                                fontSize = 17.sp, color = Color.White,
                            )
                            p.sticker != null -> Text(p.sticker, fontSize = 30.sp)
                            else -> Text(p.body.orEmpty(), fontSize = 18.sp, color = Color.White)
                        }
                        if (p.reactions.isNotEmpty()) Text(p.reactions.entries.joinToString("  ") { "${it.key} ${it.value}" }, fontSize = 13.sp, color = MugiDesign.Muted, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        // Reactions to their last message, quick replies, voice. Long typing stays on the phone.
        Row(
            Modifier.fillMaxWidth().mugiGlass(RoundedCornerShape(28.dp), island = true).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lastTheirs != null) items(reactions.take(5)) { r ->
                    Pill(r, selected = r in lastTheirs.mine) {
                        scope.launch {
                            val on = r !in lastTheirs.mine
                            runCatching { controller.call { it.react(chat.id, lastTheirs.id, r, on) } }.onSuccess { load() }.onFailure { error = errorText(it) }
                        }
                    }
                }
                items(listOf(t("Sounds good!", "¡Me parece bien!"), t("On my way", "Ya voy"), t("Watching now", "Viendo ahora"))) { q -> Pill("\"$q\"") { send(q) } }
                item {
                    Pill(t("🎤 Say a reply", "🎤 Dicta una respuesta")) {
                        runCatching {
                            voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                if (SpanishApp.enabled) putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
                            })
                        }.onFailure { error = t("Voice isn't available on this TV.", "La voz no está disponible en esta TV.") }
                    }
                }
            }
            Text(t("Type on phone", "Escribe en el teléfono"), fontSize = 12.sp, color = MugiDesign.Muted, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

// ------------------------------------------------------------------ Friends and Settings

@Composable
private fun FriendsTab(controller: CommunityController) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<FriendsOverview?>(null) }
    var code by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<Pair<String, FriendLookup>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { data = runCatching { controller.call { it.friends() } }.getOrNull() }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { notice?.let { Text(it, fontSize = 14.sp, color = MugiDesign.Accent) } }
            val d = data
            if (d != null && d.incoming.isNotEmpty()) {
                item { Text(t("Requests", "Solicitudes"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text) }
                items(d.incoming, key = { "in" + it.id }) { r ->
                    Row(Modifier.fillMaxWidth().mugiGlass(RoundedCornerShape(16.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(r.from?.handle ?: "?", r.from?.avatar ?: "a", 36)
                        Spacer(Modifier.width(12.dp))
                        Text(r.from?.handle ?: t("member", "miembro"), fontSize = 16.sp, color = MugiDesign.Text, modifier = Modifier.weight(1f))
                        Pill(t("Accept", "Aceptar"), primary = true) { scope.launch { runCatching { controller.call { it.answerFriendRequest(r.id, true) } }; reload++ } }
                        Spacer(Modifier.width(8.dp))
                        Pill(t("Decline", "Rechazar")) { scope.launch { runCatching { controller.call { it.answerFriendRequest(r.id, false) } }; reload++ } }
                    }
                }
            }
            item { Text(t("Friends", "Amigos"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, modifier = Modifier.padding(top = 6.dp)) }
            items(d?.friends.orEmpty(), key = { it.id }) { f -> Box(Modifier.padding(vertical = 4.dp)) { FriendLine(f) } }
            item {
                Spacer(Modifier.height(10.dp))
                Text(t("Add a friend", "Agregar un amigo"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(code, { code = it.take(40) }, "XXXXX-XXXXX-XXXXX", Modifier.width(320.dp))
                    Pill(t("Find", "Buscar"), primary = true) {
                        val normalized = com.mugiverse.community.qr.friendCodeFrom(code)
                        if (normalized == null) notice = t("That doesn't look like a friend code.", "Eso no parece un código de amigo.")
                        else scope.launch {
                            runCatching { controller.call { it.lookupFriend(normalized) } }
                                .onSuccess { found = normalized to it; notice = null }.onFailure { notice = errorText(it) }
                        }
                    }
                }
                found?.let { (normalized, f) ->
                    Row(Modifier.padding(top = 10.dp).mugiGlass(RoundedCornerShape(16.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(f.profile.handle, f.profile.avatar, 36)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            when { f.alreadyFriends -> t("You're already friends with ", "Ya eres amigo de ") + f.profile.handle; f.pending -> t("Request already sent to ", "Ya enviaste solicitud a ") + f.profile.handle; else -> f.profile.handle },
                            fontSize = 16.sp, color = MugiDesign.Text, modifier = Modifier.padding(end = 12.dp),
                        )
                        if (!f.alreadyFriends && !f.pending) Pill(t("Send request", "Enviar solicitud"), primary = true) {
                            scope.launch {
                                runCatching { controller.call { it.sendFriendRequest(normalized) } }
                                    .onSuccess { notice = t("Request sent.", "Solicitud enviada."); found = null; code = ""; reload++ }
                                    .onFailure { notice = errorText(it) }
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.width(300.dp).mugiGlass(RoundedCornerShape(22.dp), island = true).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(t("Your friend code", "Tu código de amigo"), fontSize = 14.sp, color = MugiDesign.Muted)
            data?.code?.let { c ->
                Spacer(Modifier.height(12.dp))
                Qr("MUGIFRIEND:$c", 180)
                Spacer(Modifier.height(12.dp))
                Text(c, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                Text(t("Friends scan it with their phone.", "Tus amigos lo escanean con su teléfono."), fontSize = 13.sp, color = MugiDesign.Muted, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun SettingsTab(controller: CommunityController, me: Me) {
    val scope = rememberCoroutineScope()
    var thisDevice by remember { mutableStateOf<String?>(null) }
    var label by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching { controller.call { it.devices() } }.getOrNull()?.let { d ->
            thisDevice = d.thisDevice
            label = d.devices.firstOrNull { it.current }?.label
        }
    }
    Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().mugiGlass(RoundedCornerShape(18.dp)).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(me.handle, me.avatar, 44)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(me.handle, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                Text(t("This TV: ", "Esta TV: ") + (label ?: "—"), fontSize = 13.sp, color = MugiDesign.Muted)
            }
        }
        Text(t("Reporting, groups, Story Rooms and your recovery phrase are on your phone.", "Reportes, grupos, salas y tu frase de recuperación están en tu teléfono."), fontSize = 13.sp, color = MugiDesign.Muted)
        thisDevice?.let { id ->
            Pill(t("Unlink this TV", "Desvincular esta TV")) {
                scope.launch {
                    runCatching { controller.call { it.unlinkDevice(id) } }
                    controller.refresh()
                }
            }
        }
    }
}
