package com.nuvio.tv.fenrir.social

import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mugiverse.community.state.CommunityState
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.MugiDesign.mugiAmethystPage
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.fenrir.MugiOwner
import com.nuvio.tv.fenrir.SpanishApp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * MugiVerse TV Phase 3: "Send my extensions" from your own phone (owner-approved mockup, Dec 21).
 * The phone leaves its packed extension list for this TV on the Friends server (/v1/devices/{id}/extensions); the TV
 * checks /v1/devices/inbox while the app is open, shows what came, and adds the CloudStream repositories with the
 * same plugins switched on. Reading (Library) and Aniyomi repositories stay on the phone. The pack never holds
 * accounts, logins, Debrid keys or Stremio add-on links (the phone leaves them out).
 */
object MugiExtensionsInbox {
    /** How often an open app checks for a pack from the phone. */
    const val CHECK_EVERY_MS = 45_000L

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun plugins(): PluginManager }

    /** One plugin the phone uses (CloudStream's internal name and shown name). */
    data class PhonePlugin(val internalName: String, val name: String)

    /** The phone's list, as the TV can use it. */
    data class Pack(
        val watchRepos: List<String>,
        val plugins: List<PhonePlugin>,
        val aniyomiRepos: Int,
        val readingRepos: Int,
        val sentAt: Long,
    )

    /** Reads the phone's pack (FriendsWiring.pack on the phone: deflate + base64url JSON, version 1). */
    fun unpack(pack: String, sentAt: Long): Pack? = runCatching {
        val bytes = android.util.Base64.decode(pack, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        val text = java.util.zip.InflaterInputStream(bytes.inputStream()).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                require(out.size() <= 256 * 1024) { "too big" }
            }
            String(out.toByteArray(), Charsets.UTF_8)
        }
        val o = JSONObject(text)
        require(o.optInt("v") == 1)
        fun JSONObject.urls(key: String): List<String> = optJSONArray(key)?.let { a ->
            (0 until a.length()).mapNotNull { a.optString(it).trim().takeIf { s -> s.startsWith("https://") || s.startsWith("http://") } }
        }.orEmpty()
        val cinema = o.optJSONObject("cinema")
        val cs = cinema?.optJSONObject("cloudstream")
        val installed = cs?.optJSONArray("installed")
        val plugins = (0 until (installed?.length() ?: 0)).mapNotNull { i ->
            val p = installed!!.optJSONObject(i) ?: return@mapNotNull null
            val internal = p.optString("internalName").trim()
            if (internal.isEmpty()) null else PhonePlugin(internal, p.optString("name", internal))
        }
        val lib = o.optJSONObject("library")
        Pack(
            watchRepos = cs?.urls("repos").orEmpty().distinct(),
            plugins = plugins,
            aniyomiRepos = cinema?.optJSONObject("aniyomi")?.urls("repos")?.size ?: 0,
            readingRepos = lib?.let { it.urls("manga").size + it.urls("novel").size + it.urls("js").size } ?: 0,
            sentAt = sentAt,
        )
    }.getOrNull()

    /** "user/repo" for a GitHub address, else the site's name. */
    fun repoLabel(url: String): String {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return url
        val parts = u.path.orEmpty().split('/').filter { it.isNotBlank() }
        return when {
            u.host == "raw.githubusercontent.com" && parts.size >= 2 -> "${parts[0]}/${parts[1]}"
            (u.host == "github.com" || u.host?.endsWith("github.io") == true) && parts.isNotEmpty() ->
                if (u.host == "github.com" && parts.size >= 2) "${parts[0]}/${parts[1]}" else "${u.host!!.substringBefore('.')}/${parts[0]}"
            else -> u.host?.removePrefix("www.") ?: url
        }
    }

    fun sameUrl(a: String, b: String) = a.trim().trimEnd('/').lowercase() == b.trim().trimEnd('/').lowercase()

    /** A plugin on the TV ("repoId:internalName") is one the phone uses. */
    fun isPhonePlugin(scraperId: String, scraperName: String, phone: List<PhonePlugin>): Boolean {
        val internal = scraperId.substringAfter(':', "")
        return phone.any { it.internalName.equals(internal, true) || it.name.equals(scraperName, true) }
    }
}

private fun es() = SpanishApp.enabled || FenrirSpanishMode.enabled.value
private fun t(en: String, sp: String) = if (es()) sp else en

private sealed interface RepoStatus {
    data object Waiting : RepoStatus
    data object Adding : RepoStatus
    data class Done(val plugins: Int) : RepoStatus
    data class Failed(val reason: String) : RepoStatus
}

private class RepoRow(val url: String, val label: String, val alreadyHere: Boolean) {
    var chosen by mutableStateOf(true)
    var status by mutableStateOf<RepoStatus>(RepoStatus.Waiting)
}

/**
 * Checks for a pack from your phone while the app is open and shows it. Placed once beside the nav host.
 * Not on Kids profiles; nothing runs unless this TV is linked to Friends.
 */
@Composable
fun MugiExtensionsInboxHost(onNavigate: (String) -> Unit) {
    if (!MugiSocial.configured) return
    val context = LocalContext.current
    val controller = remember { MugiSocial.controller(context) }
    val state by controller.state.collectAsState()
    var pack by remember { mutableStateOf<MugiExtensionsInbox.Pack?>(null) }
    val ready = state is CommunityState.Ready

    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        while (true) {
            if (pack == null && MugiOwner.safe() != MugiOwner.Safe.KIDS) {
                runCatching { controller.call { it.deviceInbox() } }.getOrNull()?.let { inbox ->
                    val raw = inbox.pack
                    if (raw != null) {
                        val p = MugiExtensionsInbox.unpack(raw, inbox.sentAt ?: System.currentTimeMillis())
                        if (p != null && p.watchRepos.isNotEmpty()) pack = p
                        else runCatching { controller.call { it.clearDeviceInbox() } } // nothing a TV can use
                    }
                }
            }
            delay(MugiExtensionsInbox.CHECK_EVERY_MS)
        }
    }

    val p = pack ?: return
    val scope = rememberCoroutineScope()
    val close: () -> Unit = {
        pack = null
        scope.launch { runCatching { controller.call { it.clearDeviceInbox() } } }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ExtensionsScreen(context, p, onClose = close, onOpenSources = { close(); onNavigate("plugins") })
    }
}

@Composable
private fun ExtensionsScreen(context: Context, pack: MugiExtensionsInbox.Pack, onClose: () -> Unit, onOpenSources: () -> Unit) {
    val plugins = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, MugiExtensionsInbox.Deps::class.java).plugins()
    }
    val rows = remember { mutableStateListOf<RepoRow>() }
    var loaded by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(0) } // 0 review, 1 adding, 2 done
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val have = runCatching { plugins.repositories.first() }.getOrDefault(emptyList())
        rows.clear()
        pack.watchRepos.forEach { url ->
            rows += RepoRow(url, MugiExtensionsInbox.repoLabel(url), have.any { MugiExtensionsInbox.sameUrl(it.url, url) })
        }
        loaded = true
    }

    suspend fun addOne(row: RepoRow) {
        row.status = RepoStatus.Adding
        val repo = runCatching { plugins.addRepository(row.url).getOrThrow() }.getOrElse {
            row.status = RepoStatus.Failed(t("The repository didn't answer.", "El repositorio no respondió."))
            return
        }
        val mine = runCatching { plugins.scrapers.first() }.getOrDefault(emptyList()).filter { it.repositoryId == repo.id }
        val matches = mine.filter { MugiExtensionsInbox.isPhonePlugin(it.id, it.name, pack.plugins) }
        var on = 0
        if (matches.isEmpty()) {
            on = if (row.alreadyHere) 0 else mine.count { it.enabled } // names didn't match: keep the repository's own choice
        } else {
            for (s in mine) {
                val phoneHasIt = s in matches
                when {
                    phoneHasIt && !s.enabled -> { runCatching { plugins.toggleScraper(s.id, true) }; on++ }
                    phoneHasIt && !row.alreadyHere -> on++
                    !phoneHasIt && !row.alreadyHere && s.enabled -> runCatching { plugins.toggleScraper(s.id, false) } // same set as the phone
                }
            }
        }
        row.status = RepoStatus.Done(on)
    }

    fun addChosen() {
        phase = 1
        scope.launch {
            for (row in rows.filter { it.chosen && it.status !is RepoStatus.Done }) addOne(row)
            phase = 2
        }
    }

    Box(Modifier.fillMaxSize().background(MugiDesign.Background).mugiAmethystPage().padding(horizontal = 56.dp, vertical = 40.dp)) {
        if (!loaded) return@Box
        when (phase) {
            0 -> Review(pack, rows, onAdd = { addChosen() }, onClose = onClose)
            else -> Adding(rows, done = phase == 2, onRetry = { row -> scope.launch { addOne(row) } }, onOpenSources = onOpenSources, onClose = onClose)
        }
    }
}

@Composable
private fun Review(pack: MugiExtensionsInbox.Pack, rows: List<RepoRow>, onAdd: () -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val chosen = rows.count { it.chosen }
    val ago = remember(pack.sentAt) {
        val min = ((System.currentTimeMillis() - pack.sentAt) / 60_000).coerceAtLeast(0)
        when {
            min < 1 -> t("just now", "ahora mismo")
            min < 60 -> t("$min min ago", "hace $min min")
            min < 48 * 60 -> t("${min / 60} h ago", "hace ${min / 60} h")
            else -> t("${min / 1440} days ago", "hace ${min / 1440} días")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t("Extensions from your phone", "Extensiones de tu teléfono"), fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
            Text(t("Sent through Linked devices · $ago", "Enviadas por Dispositivos vinculados · $ago"), fontSize = 15.sp, color = MugiDesign.Muted)
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight().mugiGlass(RoundedCornerShape(24.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(t("WATCHING REPOSITORIES", "REPOSITORIOS DE VIDEO"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Accent)
                    Text(t("$chosen of ${rows.size} chosen", "$chosen de ${rows.size} elegidos"), fontSize = 13.sp, color = MugiDesign.Muted)
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(rows) { _, row -> ChoiceRow(row) }
                }
                val stay = pack.readingRepos + pack.aniyomiRepos
                if (stay > 0) {
                    Text(
                        t("$stay reading or Aniyomi ${if (stay == 1) "repository stays" else "repositories stay"} on the phone. The TV can't use them.",
                            "$stay ${if (stay == 1) "repositorio de lectura o Aniyomi se queda" else "repositorios de lectura o Aniyomi se quedan"} en el teléfono. La TV no los usa."),
                        fontSize = 14.sp, color = MugiDesign.Muted,
                        modifier = Modifier.fillMaxWidth().background(Color(0x8C0F0A1A), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            Column(
                Modifier.width(360.dp).fillMaxHeight().mugiGlass(RoundedCornerShape(24.dp), island = true).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(t("Will be added", "Se agregarán"), fontSize = 14.sp, color = MugiDesign.Muted)
                Text(
                    if (pack.plugins.isNotEmpty()) t("${pack.plugins.size} plugins", "${pack.plugins.size} plugins") else t("$chosen repositories", "$chosen repositorios"),
                    fontSize = 36.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text,
                )
                if (pack.plugins.isNotEmpty()) Text(t("the ones you use on the phone, from $chosen repositories", "los que usas en el teléfono, de $chosen repositorios"), fontSize = 15.sp, color = MugiDesign.Accent)
                Box(Modifier.fillMaxWidth().height(1.dp).background(MugiDesign.Border))
                Text(t("Never sent from the phone", "Nunca se envía desde el teléfono"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
                Text(
                    t("Accounts and logins, Debrid keys, Stremio add-on links. Sign in to those on the TV yourself.",
                        "Cuentas e inicios de sesión, claves Debrid, enlaces de add-ons de Stremio. Inicia sesión en la TV tú mismo."),
                    fontSize = 14.sp, color = MugiDesign.Muted,
                )
                Spacer(Modifier.weight(1f))
                BigButton(
                    if (chosen == rows.size) t("Add all", "Agregar todo") else t("Add $chosen", "Agregar $chosen"),
                    primary = true, enabled = chosen > 0, modifier = Modifier.focusRequester(first), onClick = onAdd,
                )
                BigButton(t("Not now", "Ahora no"), onClick = onClose)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChoiceRow(row: RepoRow) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        onClick = { row.chosen = !row.chosen },
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xB31C1430), focusedContainerColor = MugiDesign.SurfaceHigh,
            contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Text,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, MugiDesign.Border), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, MugiDesign.Glow), shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.size(28.dp).background(if (row.chosen) MugiDesign.AccentFill else Color.Transparent, RoundedCornerShape(8.dp))
                    .border(if (row.chosen) 0.dp else 2.dp, MugiDesign.Muted, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) { if (row.chosen) Text("✓", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(row.label, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(row.url, fontSize = 12.sp, color = MugiDesign.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (row.alreadyHere) {
                Text(
                    t("Already on this TV", "Ya está en esta TV"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Success,
                    modifier = Modifier.background(MugiDesign.Success.copy(alpha = 0.14f), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun Adding(rows: List<RepoRow>, done: Boolean, onRetry: (RepoRow) -> Unit, onOpenSources: () -> Unit, onClose: () -> Unit) {
    val chosen = rows.filter { it.chosen }
    val finished = chosen.count { it.status is RepoStatus.Done || it.status is RepoStatus.Failed }
    val added = chosen.sumOf { (it.status as? RepoStatus.Done)?.plugins ?: 0 }
    val failed = chosen.filter { it.status is RepoStatus.Failed }
    val action = remember { FocusRequester() }
    LaunchedEffect(done) { if (done) runCatching { action.requestFocus() } }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("Adding your extensions", "Agregando tus extensiones"), fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text)
                Text(t("This takes a moment for each repository.", "Tarda un momento por repositorio."), fontSize = 15.sp, color = MugiDesign.Muted)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(t("$finished of ${chosen.size} repositories", "$finished de ${chosen.size} repositorios"), fontSize = 14.sp, color = MugiDesign.Muted)
                }
                Box(Modifier.fillMaxWidth().height(10.dp).background(MugiDesign.SurfaceHigh, CircleShape)) {
                    val f = if (chosen.isEmpty()) 1f else finished / chosen.size.toFloat()
                    Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(androidx.compose.ui.graphics.Brush.horizontalGradient(MugiDesign.AccentGradient), CircleShape))
                }
            }
            Column(Modifier.fillMaxWidth().mugiGlass(RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                chosen.forEach { row -> StatusRow(row, onRetry) }
            }
        }
        if (done) {
            Column(
                Modifier.width(360.dp).mugiGlass(RoundedCornerShape(24.dp), island = true).padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    if (failed.isEmpty()) t("$added plugins added", "$added plugins agregados") else t("$added added, ${failed.size} didn't work", "$added agregados, ${failed.size} fallaron"),
                    fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text,
                )
                Text(t("They show up in Sources and on Home right away.", "Aparecen en Fuentes y en Inicio enseguida."), fontSize = 14.sp, color = MugiDesign.Muted)
                BigButton(t("Open Sources", "Abrir Fuentes"), primary = true, modifier = Modifier.focusRequester(action), onClick = onOpenSources)
                BigButton(t("Back to Home", "Volver a Inicio"), onClick = onClose)
            }
        }
    }
}

@Composable
private fun StatusRow(row: RepoRow, onRetry: (RepoRow) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xB31C1430), RoundedCornerShape(16.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val (mark, color) = when (row.status) {
            is RepoStatus.Done -> "✓" to MugiDesign.Success
            is RepoStatus.Failed -> "!" to MugiDesign.Danger
            RepoStatus.Adding -> "…" to MugiDesign.Accent
            RepoStatus.Waiting -> "·" to MugiDesign.Muted
        }
        Box(Modifier.size(26.dp).border(2.dp, color, CircleShape), contentAlignment = Alignment.Center) {
            Text(mark, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = color)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            (row.status as? RepoStatus.Failed)?.let { Text(it.reason, fontSize = 13.sp, color = MugiDesign.Muted) }
        }
        when (val s = row.status) {
            is RepoStatus.Done -> Text(t("${s.plugins} on", "${s.plugins} activos"), fontSize = 14.sp, color = MugiDesign.Success)
            RepoStatus.Adding -> Text(t("adding", "agregando"), fontSize = 14.sp, color = MugiDesign.Accent)
            RepoStatus.Waiting -> Text(t("waiting", "en espera"), fontSize = 14.sp, color = MugiDesign.Muted)
            is RepoStatus.Failed -> BigButton(t("Try again", "Reintentar"), primary = true, compact = true) { onRetry(row) }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BigButton(
    text: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val h = if (compact) 40.dp else 52.dp
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = (if (compact) modifier else modifier.fillMaxWidth()).height(h),
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) MugiDesign.Text else Color(0x0FFFFFFF),
            focusedContainerColor = Color.White,
            contentColor = if (primary) MugiDesign.Ink else MugiDesign.Text,
            focusedContentColor = MugiDesign.Ink,
            disabledContainerColor = Color(0x0FFFFFFF),
            disabledContentColor = MugiDesign.Muted,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color(0x4DFFFFFF)), shape = CircleShape),
            focusedBorder = Border(BorderStroke(2.dp, MugiDesign.Glow), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = if (compact) 15.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
