package com.nuvio.tv.fenrir

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * MugiVerse header alerts: a bell on Home with a count of what's new — episodes of shows you follow that came
 * out in the last 3 days, and Ani-Drama reminders for today. Opening it marks them seen.
 */
object MugiAlerts {
    private const val PREFS = "mugiverse_alerts"
    private val recent = Regex("""(Out|Hace) (\d+) (days ago|días)""")

    private fun spanish() = SpanishApp.enabled || FenrirSpanishMode.enabled.value

    /** The Coming up row's items that count as alerts. */
    fun items(context: Context, profileId: Int): List<MetaPreview> {
        val row = runCatching { MugiFollow.row(context, profileId) { } }.getOrNull() ?: return emptyList()
        return row.items.filter { m ->
            val info = m.releaseInfo.orEmpty()
            "Today" in info || "Hoy" in info ||
                (recent.find(info)?.groupValues?.get(2)?.toIntOrNull()?.let { it <= 3 } == true)
        }
    }

    private fun key(m: MetaPreview) = m.id + "|" + m.releaseInfo
    private fun seen(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("seen", emptySet()).orEmpty()
    private fun markSeen(context: Context, list: List<MetaPreview>) {
        val next = (seen(context) + list.map(::key)).toList().takeLast(300).toSet()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("seen", next).apply()
    }

    /** Bell for the Home header. [onOpen] opens a title page. */
    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Bell(profileId: Int, onOpen: (id: String, type: String) -> Unit) {
        val context = LocalContext.current
        var refresh by remember { mutableStateOf(0) }
        val alerts by produceState(emptyList<MetaPreview>(), profileId, refresh) {
            while (true) {
                value = items(context, profileId)
                delay(30_000) // the row fills in the background
            }
        }
        val unseen = remember(alerts, refresh) { val s = seen(context); alerts.count { key(it) !in s } }
        var open by remember { mutableStateOf(false) }
        Box {
            Surface(
                onClick = { open = true },
                modifier = Modifier.size(38.dp),
                shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = MugiDesign.Surface.copy(alpha = 0.85f),
                    focusedContainerColor = Color.White,
                    contentColor = MugiDesign.Text,
                    focusedContentColor = MugiDesign.Ink,
                ),
                border = ClickableSurfaceDefaults.border(
                    border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
                    focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            ) {
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Notifications, contentDescription = if (spanish()) "Alertas" else "Alerts", modifier = Modifier.size(20.dp))
                }
            }
            if (unseen > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-3).dp).size(17.dp).background(MugiDesign.Danger, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(if (unseen > 9) "9+" else "$unseen", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            }
        }
        if (open) {
            LaunchedEffect(Unit) { markSeen(context, alerts) }
            NuvioDialog(
                onDismiss = { open = false; refresh++ },
                title = if (spanish()) "Alertas" else "Alerts",
                subtitle = if (spanish()) "Episodios nuevos de lo que sigues y tus recordatorios de hoy."
                else "New episodes of what you follow, and today's reminders.",
                width = 560.dp,
            ) {
                if (alerts.isEmpty()) {
                    Text(
                        if (spanish()) "Nada nuevo por ahora. Usa ＋ Seguir en una serie o 🔔 en el calendario."
                        else "Nothing new right now. Use ＋ Follow on a show, or 🔔 on the calendar.",
                        fontSize = 14.sp, color = MugiDesign.Muted,
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(alerts, key = { key(it) }) { m -> Row_(m) { open = false; refresh++; onOpen(m.id, m.apiType) } }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Row_(m: MetaPreview, onClick: () -> Unit) {
        val shape = RoundedCornerShape(12.dp)
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent, focusedContainerColor = MugiDesign.SurfaceHigh,
                contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Text,
            ),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = shape)),
        ) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(44.dp).height(64.dp).clip(RoundedCornerShape(6.dp)).background(MugiDesign.SurfaceHigh)) {
                    m.poster?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(64.dp)) }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.releaseInfo.orEmpty(), fontSize = 12.sp, color = MugiDesign.Accent, maxLines = 1)
                }
            }
        }
    }
}
