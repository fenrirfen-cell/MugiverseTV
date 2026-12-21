package com.nuvio.tv.fenrir

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

/** MugiVerse source screens: the full Sources list, one source's panel, and pieces for the Home menu. */
object MugiSourcesUi {
    private val Bg = com.nuvio.tv.fenrir.MugiDesign.Background
    private val CardBg = com.nuvio.tv.fenrir.MugiDesign.Background
    private val Muted = Color(0xFFA7A7B2)
    private val Accent = com.nuvio.tv.fenrir.MugiDesign.Accent

    private fun spanish() = SpanishApp.enabled || FenrirSpanishMode.enabled.value

    /** Opens the Sources screen; set by the navigation host (used by Settings > Plugins). */
    var openSources: (() -> Unit)? = null

    fun color(h: MugiSources.Health): Color = when (h) {
        MugiSources.Health.WORKS -> Color(0xFF5DCAA5)
        MugiSources.Health.SLOW -> Color(0xFFEF9F27)
        MugiSources.Health.DOWN -> Color(0xFFE24B4A)
        MugiSources.Health.NEEDS_LOGIN -> Color(0xFF7F77DD)
        MugiSources.Health.UNKNOWN -> Color(0xFF55555F)
    }

    fun label(h: MugiSources.Health): String = when (h) {
        MugiSources.Health.WORKS -> if (spanish()) "Funciona" else "Works"
        MugiSources.Health.SLOW -> if (spanish()) "Lenta" else "Slow"
        MugiSources.Health.DOWN -> if (spanish()) "Caída" else "Down"
        MugiSources.Health.NEEDS_LOGIN -> if (spanish()) "Necesita iniciar sesión" else "Needs login"
        MugiSources.Health.UNKNOWN -> if (spanish()) "Sin comprobar" else "Not checked"
    }

    private fun ago(ms: Long): String {
        if (ms <= 0) return if (spanish()) "nunca" else "never"
        val min = (System.currentTimeMillis() - ms) / 60_000
        return when {
            min < 1 -> if (spanish()) "ahora mismo" else "just now"
            min < 60 -> if (spanish()) "hace $min min" else "$min min ago"
            min < 60 * 24 -> if (spanish()) "hace ${min / 60} h" else "${min / 60} hours ago"
            else -> if (spanish()) "hace ${min / 1440} días" else "${min / 1440} days ago"
        }
    }

    @Composable
    fun HealthDot(id: String, modifier: Modifier = Modifier) {
        val st by MugiSources.state.collectAsState()
        val h = st.status[id]?.health ?: MugiSources.Health.UNKNOWN
        Box(modifier.size(9.dp).clip(CircleShape).background(color(h)))
    }

    /** "N plugin updates · Update N" (only when there are updates). */
    @Composable
    fun UpdatesBanner(tools: FenrirCloudStreamBrowser, modifier: Modifier = Modifier) {
        val context = LocalContext.current
        val st by MugiSources.state.collectAsState()
        if (st.updates.isEmpty()) return
        val es = spanish()
        Row(
            modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A1517)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Download, contentDescription = null, tint = Accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (es) "${st.updates.size} actualizaciones de plugins" else "${st.updates.size} plugin update" + if (st.updates.size == 1) "" else "s",
                    fontSize = 15.sp, color = Color.White,
                )
                Text(st.updates.take(4).joinToString(", "), fontSize = 12.sp, color = Muted, maxLines = 1)
            }
            Pill(
                if (st.updating) (if (es) "Actualizando…" else "Updating…") else (if (es) "Actualizar ${st.updates.size}" else "Update ${st.updates.size}"),
                primary = true,
            ) {
                MugiSources.updateAll(tools) { ok ->
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(context, if (ok) (if (es) "Plugins actualizados" else "Plugins updated")
                            else (if (es) "No se pudieron actualizar todos" else "Some plugins couldn't update"), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ full screen

    @Composable
    fun Screen(tools: FenrirCloudStreamBrowser) {
        val context = LocalContext.current
        val es = spanish()
        val st by MugiSources.state.collectAsState()
        var sources by remember { mutableStateOf<List<FenrirHomeSource>?>(null) }
        var open by remember { mutableStateOf<FenrirHomeSource?>(null) }
        LaunchedEffect(Unit) {
            MugiSources.init(context)
            sources = runCatching { tools.allSources() }.getOrDefault(emptyList())
            MugiSources.checkIfDue(tools)
        }
        fun toast(text: String) = android.os.Handler(android.os.Looper.getMainLooper()).post {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().background(Bg),
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (es) "Fuentes" else "Sources", fontSize = 28.sp, color = Color.White, modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(if (st.checking) (if (es) "Comprobando…" else "Checking…") else (if (es) "Comprobar ahora" else "Check now"),
                            icon = Icons.Default.MonitorHeart) { MugiSources.checkNow(tools) }
                        Pill(if (es) "Copia de seguridad" else "Backup", icon = Icons.Default.Archive) {
                            MugiSources.backup(context, tools) { ok -> toast(if (ok) (if (es) "Copia guardada" else "Backup saved") else (if (es) "No se pudo guardar" else "Couldn't save the backup")) }
                        }
                        if (st.backupAt > 0) {
                            Pill(if (es) "Restaurar" else "Restore", icon = Icons.Default.Restore) {
                                MugiSources.restore(context, tools) { ok -> toast(if (ok) (if (es) "Configuración restaurada" else "Setup restored") else (if (es) "No se pudo restaurar" else "Couldn't restore")) }
                            }
                        }
                    }
                }
            }
            item(key = "updates") { UpdatesBanner(tools) }
            item(key = "legend") {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    listOf(MugiSources.Health.WORKS, MugiSources.Health.SLOW, MugiSources.Health.DOWN, MugiSources.Health.NEEDS_LOGIN).forEach { h ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(color(h)))
                            Spacer(Modifier.width(6.dp)); Text(label(h), fontSize = 12.sp, color = Muted)
                        }
                    }
                }
            }
            when (val list = sources) {
                null -> item(key = "loading") { Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                else -> if (list.isEmpty()) {
                    item(key = "empty") {
                        Text(if (es) "Aún no hay fuentes de CloudStream. Añade plugins en Ajustes > Plugins."
                            else "No CloudStream sources yet. Add plugins in Settings > Plugins.", fontSize = 15.sp, color = Muted)
                    }
                } else {
                    val ordered = st.pinned.mapNotNull { id -> list.firstOrNull { it.id == id } } + list.filter { it.id !in st.pinned }
                    items(ordered, key = { it.id }) { src -> SourceListRow(src) { open = src } }
                }
            }
            item(key = "footer") {
                Text(
                    (if (es) "Comprobado " else "Checked ") + ago(st.lastCheck) +
                        (if (es) " · se comprueba al iniciar y cada 6 horas" else " · checks run at start-up and every 6 hours"),
                    fontSize = 12.sp, color = Muted,
                )
            }
        }
        open?.let { src -> Panel(src, tools) { open = null } }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun SourceListRow(src: FenrirHomeSource, onClick: () -> Unit) {
        val st by MugiSources.state.collectAsState()
        val es = spanish()
        val status = st.status[src.id]
        val flags = st.flags[src.id] ?: MugiSources.Flags()
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = CardBg, focusedContainerColor = Color(0xFF22222B)),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = RoundedCornerShape(12.dp)),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                SourceIcon(src)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(src.name, fontSize = 15.sp, color = Color.White)
                        if (src.id in st.pinned) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Default.PushPin, contentDescription = null, tint = Accent, modifier = Modifier.size(14.dp))
                        }
                        if (status?.autoOff != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(if (es) "apagada auto." else "auto-off", fontSize = 11.sp, color = Color(0xFFF09595),
                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFF3A2020)).padding(horizontal = 6.dp, vertical = 1.dp))
                        }
                    }
                    val uses = listOfNotNull(
                        (if (es) "Inicio" else "Home").takeIf { flags.home },
                        (if (es) "Enlaces" else "Links").takeIf { flags.links },
                    )
                    Text(
                        when {
                            status?.autoOff != null -> if (es) "Caída 2 días · vuelve sola cuando funcione" else "Down for 2 days · back on when it works"
                            status?.health == MugiSources.Health.NEEDS_LOGIN -> if (es) "Fuera de las búsquedas automáticas" else "Held back from automatic link searches"
                            uses.isEmpty() -> if (es) "Sin usar" else "Not used"
                            else -> uses.joinToString(" · ")
                        },
                        fontSize = 12.sp, color = Muted,
                    )
                }
                status?.let {
                    if (it.millis > 0 && it.health != MugiSources.Health.DOWN) {
                        Text(String.format(java.util.Locale.US, "%.1fs", it.millis / 1000.0), fontSize = 12.sp, color = Muted)
                        Spacer(Modifier.width(8.dp))
                    }
                }
                HealthDot(src.id)
            }
        }
    }

    @Composable
    private fun SourceIcon(src: FenrirHomeSource) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(com.nuvio.tv.fenrir.MugiDesign.SurfaceHigh), contentAlignment = Alignment.Center) {
            Text(src.name.take(2), fontSize = 13.sp, color = Color(0xFFB4B2A9))
            if (src.iconUrl != null) {
                AsyncImage(model = src.iconUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
    }

    // ------------------------------------------------------------------ one source

    /** Where to use it, health and actions for one source. Opened from the Sources list or the Home menu. */
    @Composable
    fun Panel(src: FenrirHomeSource, tools: FenrirCloudStreamBrowser, onDismiss: () -> Unit) {
        val st by MugiSources.state.collectAsState()
        val es = spanish()
        val flags = st.flags[src.id] ?: MugiSources.Flags()
        val pinned = src.id in st.pinned
        val status = st.status[src.id]
        NuvioDialog(
            onDismiss = onDismiss,
            title = src.name,
            subtitle = listOf(src.subtitle, label(status?.health ?: MugiSources.Health.UNKNOWN) +
                (status?.checkedAt?.takeIf { it > 0 }?.let { " · " + ago(it) } ?: "")).filter { it.isNotBlank() }.joinToString(" · "),
            width = 560.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(max = 460.dp)) {
                Toggle(Icons.Default.Home, if (es) "En el menú MUGIVERSE TV ▾" else "In the MUGIVERSE TV ▾ menu", flags.home) {
                    MugiSources.setFlags(src.id, flags.copy(home = it))
                }
                Toggle(Icons.Default.PushPin, if (es) "Fijada arriba" else "Pinned to the top", pinned) {
                    MugiSources.setPinned(src.id, it)
                }
                if (pinned && st.pinned.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 40.dp)) {
                        Pill(if (es) "Subir" else "Move up") { MugiSources.movePinned(src.id, up = true) }
                        Pill(if (es) "Bajar" else "Move down") { MugiSources.movePinned(src.id, up = false) }
                    }
                }
                // Section of the source menu.
                val section = MugiSources.sectionOf(src)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    Text(if (es) "Sección" else "Section", fontSize = 14.sp, color = com.nuvio.tv.fenrir.MugiDesign.Muted)
                    MugiSources.Section.entries.forEach { s ->
                        Pill((if (s == section) "✓ " else "") + s.label(es), primary = s == section) { MugiSources.setSection(src.id, s) }
                    }
                }
                Toggle(Icons.Default.Link, if (es) "Se usa para buscar enlaces" else "Used to find links", flags.links) {
                    MugiSources.setFlags(src.id, flags.copy(links = it))
                }
                if (status?.health == MugiSources.Health.NEEDS_LOGIN) {
                    Text(
                        if (es) "Necesita iniciar sesión o verificación: queda fuera de las búsquedas automáticas de enlaces hasta que funcione sin ello."
                        else "It needs a login or verification, so it's held back from automatic link searches until it works without one.",
                        fontSize = 12.sp, color = Muted,
                    )
                }
                if (status?.autoOff != null) {
                    Text(
                        if (es) "Se apagó sola tras 2 días caída; vuelve a su sitio cuando funcione. Si la cambias tú, deja de gestionarse sola."
                        else "Turned off automatically after 2 days down; it comes back to its place when it works. Changing it yourself stops that.",
                        fontSize = 12.sp, color = Muted,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(if (st.checking) (if (es) "Comprobando…" else "Checking…") else (if (es) "Probar ahora" else "Test now"),
                        icon = Icons.Default.MonitorHeart) { MugiSources.checkNow(tools, only = src.id) }
                }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Toggle(icon: ImageVector, label: String, on: Boolean, onChange: (Boolean) -> Unit) {
        Surface(
            onClick = { onChange(!on) },
            modifier = Modifier.fillMaxWidth(),
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = CardBg, focusedContainerColor = Color.White,
                contentColor = Color.White, focusedContentColor = Bg,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(12.dp))
                Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(width = 36.dp, height = 20.dp).clip(CircleShape)
                        .background(if (on) Accent else Color(0xFF3A3A46)),
                    contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
                ) { Box(Modifier.padding(3.dp).size(14.dp).clip(CircleShape).background(Color.White)) }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Pill(label: String, icon: ImageVector? = null, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (primary) Color.White else Color(0xFF1C1C24),
                focusedContainerColor = if (primary) Color.White else Color(0xFF3A3A46),
                contentColor = if (primary) Bg else Color(0xFFCFCFD6),
                focusedContentColor = if (primary) Bg else Color.White,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, com.nuvio.tv.fenrir.MugiDesign.Rim), shape = CircleShape),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(label, fontSize = 13.sp)
            }
        }
    }

    /** Small gear button for a source row in the Home menu. */
    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun GearButton(onClick: () -> Unit) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent, focusedContainerColor = Color.White,
                contentColor = Muted, focusedContentColor = Bg,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        ) {
            Icon(Icons.Default.Settings, contentDescription = if (spanish()) "Ajustes de la fuente" else "Source settings",
                modifier = Modifier.padding(8.dp).size(18.dp))
        }
    }
}
