package com.nuvio.tv.ui.screens.player

import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * MugiVerse (ported from the phone app): a link that started playing but stays stuck buffering
 * mid-play for [FenrirSourceFallback.STALL_SECONDS] switches to the next source, continuing at the
 * same spot. Only with "Try the next source automatically" on. Works for both players, since it
 * watches the shared isBuffering state rather than one engine's events.
 */
internal fun PlayerRuntimeController.startFenrirStallWatch() {
    scope.launch {
        _uiState
            .map { it.isBuffering && it.error == null && !it.playbackEnded }
            .distinctUntilChanged()
            .collectLatest { buffering ->
                if (!buffering) return@collectLatest
                val url = currentStreamUrl
                delay(FenrirSourceFallback.STALL_SECONDS * 1_000L)
                val state = _uiState.value
                val stillStuck = hasRenderedFirstFrame && !tunneledFirstFrameAssumed &&
                    state.isBuffering && state.error == null && !state.playbackEnded &&
                    !isInBackground && currentStreamUrl == url
                if (!stillStuck) return@collectLatest
                if (tryFallbackToNextSourceAfterError("This link kept buffering.", stalled = true)) {
                    Log.w(PlayerRuntimeController.TAG, "Link buffered ${FenrirSourceFallback.STALL_SECONDS}s mid-play, switching source")
                }
            }
    }
}
