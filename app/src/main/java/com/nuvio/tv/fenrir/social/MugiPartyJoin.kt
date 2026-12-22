package com.nuvio.tv.fenrir.social

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.mugiverse.community.model.PartyInfo
import com.mugiverse.community.party.WatchPartySession
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.MugiDesign.mugiGlass
import com.nuvio.tv.fenrir.SpanishApp
import com.nuvio.tv.fenrir.assistant.AssistantAction
import com.nuvio.tv.fenrir.assistant.AssistantCommand
import com.nuvio.tv.fenrir.assistant.MugiAssistant

private fun t(en: String, es: String) = if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) es else en

/**
 * Joining a Watch Together party: your own best link is picked by itself, like on the phone (owner-approved mockup,
 * Dec 22). The host's link is never used or known; only the quality and whether the lengths match come from the party.
 */
class MugiPartyJoin(val host: String, val hostAvatar: String, val videoId: String, private val session: WatchPartySession) {
    /** The next best links, tried when the first one turns out to be another cut (another length). */
    @Volatile var next: List<Stream> = emptyList()
    @Volatile var pickedUrl: String? = null

    val hostQuality: String? get() = session.hostQuality()
    val positionMs: Long? get() = session.positionNow()
    val version: String get() = session.myVersion()

    companion object {
        @Volatile var current: MugiPartyJoin? = null

        fun forVideo(videoId: String?): MugiPartyJoin? =
            current?.takeIf { videoId != null && (it.videoId == videoId || java.net.URLDecoder.decode(videoId, "UTF-8") == it.videoId) }

        /** False = open the title page instead (an anime tracker id, or no episode known yet). */
        suspend fun start(party: PartyInfo, session: WatchPartySession): Boolean {
            current = null
            val go = MugiSocial.openRouteHandler ?: return false
            val parts = party.mediaKey.split(":")
            if (parts.size != 3 || parts[0] != "tmdb") return false
            val state = session.view.value.state
            val target = MugiAssistant.targetFor(parts[2].toIntOrNull() ?: return false, parts[1] == "movie", party.title, state?.episode?.season, state?.episode?.episode) ?: return false
            val host = party.profiles.firstOrNull { it.id == state?.host }
            current = MugiPartyJoin(host?.handle ?: t("your friend", "tu amigo"), host?.avatar ?: "avatar_01", target.videoId, session)
            val command = AssistantCommand(AssistantAction.PLAY, target.title, season = target.season, episode = target.episode,
                language = if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) "es" else null, qualityFirst = session.hostQuality())
            go(MugiAssistant.routeFor(target, command))
            return true
        }

        /** Worth trying after [picked]: plays right away, and isn't the same release again. */
        fun fallbacks(picked: Stream, ranked: List<Stream>): List<Stream> {
            fun release(s: Stream) = s.behaviorHints?.filename?.takeIf { it.isNotBlank() } ?: "${s.name}|${s.description}"
            return ranked.filter { !it.url.isNullOrBlank() && release(it) != release(picked) }.distinctBy { release(it) }.take(3)
        }
    }
}

/** "Joining …" over the link list while your link is found; [picked] = it was, and starts now. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun MugiPartyJoinOverlay(join: MugiPartyJoin, title: String, season: Int?, episode: Int?, art: String?, found: Int, picked: Stream?, onPickMyself: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().background(MugiDesign.Background)) {
        AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to MugiDesign.Background, 0.45f to MugiDesign.Background.copy(alpha = 0.85f), 1f to Color.Transparent)))
        Column(Modifier.align(Alignment.CenterStart).padding(start = 56.dp).width(470.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SocialAvatar(join.host, join.hostAvatar, 32)
                Text(t("Joining ", "Uniéndote a ") + join.host, fontSize = 16.sp, color = MugiDesign.Muted)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (season != null && episode != null) Text(t("Season $season, episode $episode", "Temporada $season, episodio $episode"), fontSize = 17.sp, color = MugiDesign.Muted)
            }
            Column(Modifier.fillMaxWidth().mugiGlass(RoundedCornerShape(22.dp), island = true).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (picked == null) {
                    Text(t("Finding your best source", "Buscando tu mejor fuente"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                    Text(t("Looking for one that matches ${join.host}'s video, from your own sources", "Buscando una como la de ${join.host}, entre tus propias fuentes"), fontSize = 15.sp, lineHeight = 21.sp, color = MugiDesign.Muted)
                    Text(t("$found found so far", "$found encontradas"), fontSize = 14.sp, color = MugiDesign.Accent)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        Box(Modifier.size(42.dp).background(MugiDesign.AccentFill, CircleShape), contentAlignment = Alignment.Center) { Text("✓", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                        Column {
                            Text(t("Found a match", "Encontrada"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MugiDesign.Text)
                            Text(t("Starting where ${join.host} is", "Empieza donde está ${join.host}"), fontSize = 15.sp, color = MugiDesign.Muted)
                        }
                    }
                    val quality = MugiAssistant.qualityOf(listOfNotNull(picked.name, picked.title, picked.description).joinToString(" "))
                    if (quality != null) Text(
                        (if (quality == "2160p") "4K" else quality) + if (quality == join.hostQuality) t(", same as ${join.host}", ", igual que ${join.host}") else "",
                        fontSize = 14.sp, color = MugiDesign.Accent,
                    )
                }
            }
            Surface(
                onClick = onPickMyself, modifier = Modifier.height(46.dp).focusRequester(focus),
                shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
                colors = ClickableSurfaceDefaults.colors(containerColor = MugiDesign.SurfaceHigh, focusedContainerColor = Color.White, contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Ink),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
            ) {
                Box(Modifier.fillMaxHeight().padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
                    Text(if (picked == null) t("Pick it myself", "Elegir yo") else t("Use a different one", "Usar otra"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
