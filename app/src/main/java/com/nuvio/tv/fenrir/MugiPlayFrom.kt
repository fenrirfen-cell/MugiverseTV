package com.nuvio.tv.fenrir

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/**
 * MugiVerse "Play from ▾": the CloudStream source a title plays from. It remembers the source you
 * last played each title from, and you can pick one on the title page. That source's links come
 * first in the link list.
 */
object MugiPlayFrom {
    private const val PREFS = "mugiverse_play_from"

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun cloudStream(): FenrirCloudStreamBrowser
    }

    /** Title id → source name. */
    private val choices = MutableStateFlow<Map<String, String>?>(null)

    /** The title the link list is open for (set by the link screen). */
    @Volatile var currentTitle: String? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun all(c: Context): Map<String, String> = choices.value ?: runCatching {
        val o = JSONObject(prefs(c).getString("map", "{}")!!)
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap()).also { choices.value = it }

    @Volatile private var appContext: Context? = null
    fun init(c: Context) { if (appContext == null) appContext = c.applicationContext }

    fun sourceFor(titleId: String?): String? {
        val c = appContext ?: return null
        return titleId?.let { all(c)[it] }
    }

    fun set(c: Context, titleId: String, source: String?) {
        val next = all(c).toMutableMap().apply { if (source == null) remove(titleId) else put(titleId, source) }
        // Keep the newest 500.
        val trimmed = if (next.size > 500) next.entries.toList().takeLast(500).associate { it.key to it.value } else next
        choices.value = trimmed
        prefs(c).edit().putString("map", JSONObject(trimmed).toString()).apply()
    }

    /** Called when a link is played: remembers its CloudStream source for this title. */
    fun remember(stream: Stream) {
        val c = appContext ?: return
        val title = currentTitle ?: return
        val source = stream.pluginSourceName?.takeIf { it.isNotBlank() } ?: return
        if (all(c)[title] != source) set(c, title, source)
    }

    /** Puts the chosen source's links first. */
    fun preferFirst(streams: List<Stream>): List<Stream> {
        val source = sourceFor(currentTitle) ?: return streams
        val (mine, rest) = streams.partition {
            // Plugin name, or the site's name inside the link name (plugins with several sites).
            it.pluginSourceName == source || it.addonName == source ||
                (it.pluginSourceName != null && it.name?.contains(source, ignoreCase = true) == true)
        }
        return if (mine.isEmpty()) streams else mine + rest
    }

    // ------------------------------------------------------------ title page chip

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Button(meta: Meta, onFocused: () -> Unit = {}) {
        val context = LocalContext.current
        LaunchedEffect(Unit) { init(context) }
        val map by choices.collectAsState()
        val chosen = remember(map, meta.id) { all(context)[meta.id] }
        var open by remember { mutableStateOf(false) }
        val es = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        Surface(
            onClick = { open = true },
            modifier = Modifier.onFocusChanged { if (it.isFocused) onFocused() },
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = com.nuvio.tv.fenrir.MugiDesign.Surface.copy(alpha = 0.85f),
                focusedContainerColor = Color.White,
                contentColor = Color.White,
                focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, com.nuvio.tv.fenrir.MugiDesign.Rim), shape = CircleShape),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Text(
                (if (es) "Ver desde: " else "Play from: ") + (chosen ?: (if (es) "Auto" else "Auto")) + " ▾",
                fontSize = 14.sp,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
        if (open) Picker(meta, chosen) { open = false }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Picker(meta: Meta, chosen: String?, onDismiss: () -> Unit) {
        val context = LocalContext.current
        val es = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        var sources by remember { mutableStateOf<List<FenrirHomeSource>?>(null) }
        LaunchedEffect(Unit) {
            val browser = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).cloudStream()
            sources = runCatching { browser.allSources() }.getOrDefault(emptyList()).filter { MugiSources.linksOn(it.id) }
        }
        NuvioDialog(
            onDismiss = onDismiss,
            title = if (es) "Ver desde" else "Play from",
            subtitle = if (es) "Los enlaces de esta fuente salen primero para ${meta.name}." else "This source's links come first for ${meta.name}.",
            width = 520.dp,
        ) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item(key = "auto") {
                    Row_(if (es) "Auto (el mejor enlace)" else "Auto (best link)", null, chosen == null) { set(context, meta.id, null); onDismiss() }
                }
                when (val list = sources) {
                    null -> item(key = "loading") { Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.Center) { LoadingIndicator() } }
                    else -> items(list, key = { it.id }) { src ->
                        Row_(src.name, MugiSources.sectionOf(src).label(es), chosen == src.id) { set(context, meta.id, src.id); onDismiss() }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    private fun Row_(name: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
        val shape = RoundedCornerShape(10.dp)
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (selected) Color.White.copy(alpha = 0.12f) else Color.Transparent,
                focusedContainerColor = com.nuvio.tv.fenrir.MugiDesign.SurfaceHigh,
                contentColor = Color.White, focusedContentColor = Color.White,
            ),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = shape)),
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, fontSize = 15.sp)
                    sub?.let { Text(it, fontSize = 12.sp, color = com.nuvio.tv.fenrir.MugiDesign.Muted) }
                }
                if (selected) { Spacer(Modifier.width(8.dp)); Text("✓", fontSize = 16.sp, color = com.nuvio.tv.fenrir.MugiDesign.Accent) }
            }
        }
    }
}
