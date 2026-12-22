package com.nuvio.tv.ui.screens.anidrama

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/** MugiVerse Ani-Drama featured banner (owner-approved mockup, Dec 21): up to five of today's new episodes. */
internal object MugiBanner {
    const val SLIDES = 5

    /** Today's episodes with wide artwork, out already first; on a quiet day, the next ones this week. */
    fun pick(entries: List<AniDramaScheduleEntry>, today: String = AniDramaTime.todayIso(), now: Long = System.currentTimeMillis()): List<AniDramaScheduleEntry> {
        val wide = entries.filter { !it.item.backdrop.isNullOrBlank() }
        fun score(e: AniDramaScheduleEntry) = e.item.badge?.toDoubleOrNull() ?: 0.0
        val here = wide.filter { it.dateIso == today }
            .sortedWith(compareByDescending<AniDramaScheduleEntry> { out(it, now) }.thenByDescending { score(it) })
        val next = wide.filter { it.dateIso > today }.sortedWith(compareBy<AniDramaScheduleEntry> { it.dateIso }.thenByDescending { score(it) })
        return (here.ifEmpty { next }).distinctBy { it.item.key }.take(SLIDES)
    }

    /** Dramas only have a date: they count as out from that day on. */
    fun out(e: AniDramaScheduleEntry, now: Long = System.currentTimeMillis()): Boolean =
        if (e.timeLabel == null) e.dateIso <= AniDramaTime.todayIso() else (e.airEpochMs ?: Long.MAX_VALUE) <= now

    /** The link list for this episode, when the show's id and episode number are certain; else null (open its page). */
    fun playRoute(e: AniDramaScheduleEntry, target: AniDramaTarget): String? {
        if (e.episode <= 0 || (e.item.source as? AniDramaSource.AniList)?.isMovie == true) return null
        val byShow = target.id.startsWith("kitsu:") || target.id.startsWith("mal:") || target.id.startsWith("anilist:")
        val season = e.season
        // add-ons know dramas by their IMDb id
        val id = if (byShow) target.id else e.item.matchIds.firstOrNull { it.startsWith("tt") } ?: target.id
        val videoId = when {
            byShow -> "$id:${e.episode}"
            season != null -> "$id:$season:${e.episode}"
            else -> return null
        }
        return Screen.Stream.createRoute(
            videoId = videoId, contentType = target.type, title = e.item.title, poster = e.item.poster, backdrop = e.item.backdrop,
            season = season ?: 1, episode = e.episode, year = e.item.year, contentId = id, contentName = e.item.title,
        )
    }
}

private fun t(en: String, es: String) =
    if (com.nuvio.tv.fenrir.SpanishApp.enabled || com.nuvio.tv.fenrir.FenrirSpanishMode.enabled.value) es else en

@Composable
internal fun MugiAniDramaBanner(slides: List<AniDramaScheduleEntry>, addons: List<Addon>, onOpen: (AniDramaItem) -> Unit, onPlay: (id: String, route: String) -> Unit) {
    if (slides.isEmpty()) return
    val context = LocalContext.current
    LaunchedEffect(Unit) { MugiReminders.load(context) }
    val reminders by MugiReminders.state.collectAsState()
    var index by remember(slides) { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val e = slides[index.coerceIn(slides.indices)]
    // it turns by itself, but never while you're on its buttons
    LaunchedEffect(slides, index, focused) {
        if (!focused && slides.size > 1) {
            delay(8_000)
            index = (index + 1) % slides.size
        }
    }
    val today = remember(slides) { AniDramaTime.todayIso() }
    val out = MugiBanner.out(e)
    val target = remember(e, addons) { e.item.target(addons) }
    val route = remember(e, target) { if (out) MugiBanner.playRoute(e, target) else null }
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxWidth().padding(horizontal = AniDramaEdge).height(236.dp).clip(shape).background(MugiDesign.Surface).border(1.dp, MugiDesign.Rim, shape)
            .onFocusChanged { focused = it.hasFocus },
    ) {
        Crossfade(e, animationSpec = tween(500), label = "banner") { slide ->
            AsyncImage(model = slide.item.backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF20F0A1A), 0.45f to Color(0xB80F0A1A), 0.85f to Color.Transparent)))
        Column(Modifier.fillMaxHeight().width(440.dp).padding(start = 24.dp, top = 22.dp, bottom = 22.dp)) {
            Text(
                when {
                    e.dateIso != today -> t("New episode ", "Episodio nuevo ") + AniDramaTime.shortDayLabel(e.dateIso)
                    e.isPremiere -> t("First episode today", "Primer episodio hoy")
                    else -> t("New episode today", "Episodio nuevo hoy")
                } + (if (!out) e.timeLabel?.let { " · $it" }.orEmpty() else ""),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MugiDesign.Accent,
            )
            Text(e.item.title, fontSize = 27.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            e.item.description?.replace('\n', ' ')?.takeIf { it.isNotBlank() }?.let {
                Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = Color(0xFFD5D0E2), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val open = { onOpen(e.item) }
                // Right on the last button shows the next one
                val next = Modifier.onPreviewKeyEvent { k ->
                    val n = k.nativeKeyEvent
                    if (n.keyCode != android.view.KeyEvent.KEYCODE_DPAD_RIGHT || slides.size < 2) return@onPreviewKeyEvent false
                    if (n.action == android.view.KeyEvent.ACTION_DOWN && n.repeatCount == 0) index = (index + 1) % slides.size
                    true
                }
                if (out) {
                    if (route != null) BannerButton(t("Play episode ${e.episode}", "Ver episodio ${e.episode}"), primary = true) { onPlay(target.id, route) }
                    else BannerButton(if (e.episode > 0) t("See episode ${e.episode}", "Ir al episodio ${e.episode}") else t("Open", "Abrir"), primary = true, onClick = open)
                    BannerButton(t("More info", "Más información"), modifier = next, onClick = open)
                } else {
                    BannerButton(t("More info", "Más información"), primary = true, onClick = open)
                    val on = remember(reminders, e) { MugiReminders.isOn(e) }
                    BannerButton(if (on) t("Reminder on", "Aviso activado") else t("Remind me", "Avisarme"), modifier = next) { MugiReminders.toggle(context, e) }
                }
            }
        }
        if (slides.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 22.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            slides.indices.forEach { i -> Box(Modifier.width(if (i == index) 20.dp else 7.dp).height(4.dp).background(if (i == index) MugiDesign.Accent else Color(0x59FFFFFF), CircleShape)) }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BannerButton(text: String, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) MugiDesign.Text else Color(0x33FFFFFF), focusedContainerColor = Color.White,
            contentColor = if (primary) MugiDesign.Ink else MugiDesign.Text, focusedContentColor = MugiDesign.Ink,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
            focusedBorder = Border(border = NuvioTheme.focusRing.border(3.dp), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) { Box(Modifier.height(40.dp).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1) } }
}
