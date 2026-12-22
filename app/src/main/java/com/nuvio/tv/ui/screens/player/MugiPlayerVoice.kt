package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.fenrir.MugiDesign
import com.nuvio.tv.fenrir.assistant.MugiAssistant
import com.nuvio.tv.fenrir.assistant.MugiAssistant.t
import com.nuvio.tv.fenrir.assistant.PlayerCommand
import com.nuvio.tv.fenrir.assistant.PlayerCommandParser
import com.nuvio.tv.ui.theme.NuvioTheme
import java.util.Locale

/** While the player is open, the assistant can act on what's playing. */
@Composable
internal fun MugiPlayerVoice(viewModel: PlayerViewModel, uiState: PlayerUiState) {
    val latest by rememberUpdatedState(uiState)
    DisposableEffect(viewModel) {
        val hook: (PlayerCommand) -> String = { runCommand(it, viewModel, latest) }
        MugiAssistant.player.value = hook
        onDispose { if (MugiAssistant.player.value === hook) MugiAssistant.player.value = null }
    }
}

private fun languageName(code: String): String =
    Locale.forLanguageTag(code).getDisplayLanguage(if (t("en", "es") == "es") Locale.forLanguageTag("es") else Locale.ENGLISH)
        .replaceFirstChar { it.uppercase() }

private fun clock(seconds: Long): String {
    val tail = "%02d:%02d".format(seconds / 60 % 60, seconds % 60)
    return if (seconds >= 3600) "${seconds / 3600}:$tail" else tail
}

/** Does it with the player's own actions, and says what happened. */
private fun runCommand(c: PlayerCommand, vm: PlayerViewModel, ui: PlayerUiState): String {
    val live = ui.isLive
    return when (c) {
        PlayerCommand.Play -> { vm.onEvent(PlayerEvent.OnSetPlaybackPaused(false)); t("Playing", "Reproduciendo") }
        PlayerCommand.Pause -> { vm.onEvent(PlayerEvent.OnSetPlaybackPaused(true)); t("Paused", "En pausa") }
        PlayerCommand.Next ->
            if (ui.nextEpisode?.hasAired == true) { vm.onEvent(PlayerEvent.OnPlayNextEpisode); t("Next episode", "Siguiente episodio") }
            else t("There's no next episode yet", "Aún no hay siguiente episodio")
        PlayerCommand.SkipIntro ->
            if (ui.activeSkipInterval != null) { vm.onEvent(PlayerEvent.OnSkipIntro); t("Skipped", "Saltado") }
            else t("Nothing to skip right now", "No hay nada que saltar ahora")
        is PlayerCommand.SeekBy -> if (live) t("Not on a live channel", "No en un canal en vivo") else {
            vm.onEvent(PlayerEvent.OnSeekBy(c.seconds * 1000L))
            val n = kotlin.math.abs(c.seconds)
            val amount = if (n % 60 == 0) "${n / 60} min" else t("$n seconds", "$n segundos")
            if (c.seconds < 0) t("Back $amount", "$amount atrás") else t("Forward $amount", "$amount adelante")
        }
        is PlayerCommand.SeekTo -> {
            val end = vm.playbackTimeline.value.duration
            when {
                live -> t("Not on a live channel", "No en un canal en vivo")
                end in 1..(c.seconds * 1000L) -> t("It isn't that long", "No dura tanto")
                else -> { vm.onEvent(PlayerEvent.OnSeekTo(c.seconds * 1000L)); if (c.seconds == 0) t("From the start", "Desde el principio") else t("At ", "En ") + clock(c.seconds.toLong()) }
            }
        }
        is PlayerCommand.Subtitles -> subtitles(c, vm, ui)
        is PlayerCommand.Audio -> {
            val name = languageName(c.language)
            val track = ui.audioTracks.firstOrNull { PlayerCommandParser.matches(c.language, it.language, it.name) }
            if (track == null) t("No $name audio in this video", "Este video no tiene audio en $name")
            else { vm.onEvent(PlayerEvent.OnSelectAudioTrack(track.index)); t("$name audio", "Audio en $name") }
        }
    }
}

private fun subtitles(c: PlayerCommand.Subtitles, vm: PlayerViewModel, ui: PlayerUiState): String {
    if (!c.on) { vm.onEvent(PlayerEvent.OnDisableSubtitles); return t("Subtitles off", "Subtítulos desactivados") }
    val language = c.language
    if (language == null) {
        val showing = ui.selectedSubtitleTrackIndex >= 0 || ui.selectedAddonSubtitle != null
        if (ui.subtitleTracks.isEmpty() && ui.addonSubtitles.isEmpty()) return t("No subtitles for this video", "Este video no tiene subtítulos")
        if (!showing) vm.onEvent(PlayerEvent.OnToggleSubtitles)
        return t("Subtitles on", "Subtítulos activados")
    }
    val name = languageName(language)
    val inside = ui.subtitleTracks.filter { PlayerCommandParser.matches(language, it.language, it.name) }
    val track = inside.firstOrNull { !it.isForced }
    val addon = ui.addonSubtitles.firstOrNull { PlayerCommandParser.matches(language, it.lang, it.label ?: it.lang) }
    when {
        track != null -> vm.onEvent(PlayerEvent.OnSelectSubtitleTrack(track.index))
        addon != null -> vm.onEvent(PlayerEvent.OnSelectAddonSubtitle(addon))
        // "forced" ones only cover foreign lines: better than nothing
        inside.isNotEmpty() -> vm.onEvent(PlayerEvent.OnSelectSubtitleTrack(inside.first().index))
        else -> return t("No $name subtitles for this video", "Este video no tiene subtítulos en $name")
    }
    return t("$name subtitles", "Subtítulos en $name")
}

/** "Ask" at the end of the player's buttons (owner-approved mockup, Dec 21). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun MugiAskButton(upTarget: FocusRequester, onDownKey: () -> Unit, onFocused: () -> Unit) {
    Surface(
        onClick = { MugiAssistant.requestOpen() },
        modifier = Modifier.height(40.dp).focusProperties { up = upTarget }
            .onPreviewKeyEvent { e ->
                val k = e.nativeKeyEvent
                if (k.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (k.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> { runCatching { upTarget.requestFocus() }; true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { onDownKey(); true }
                    else -> false
                }
            }
            .onFocusChanged { if (it.isFocused) onFocused() },
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x12FFFFFF), focusedContainerColor = Color.White,
            contentColor = MugiDesign.Text, focusedContentColor = MugiDesign.Ink,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
            focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) {
        Row(Modifier.height(40.dp).padding(start = 13.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(7.dp))
            Text(t("Ask", "Pedir"), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}
