package com.nuvio.tv.fenrir

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.homeItemStatusKey
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * MugiVerse (from the phone app): "Surprise me" in the Home header opens a random title from
 * your Home rows that you haven't watched or started.
 */
object MugiSurpriseMe {

    /** A random title from Home's rows, leaving out watched movies and anything in Continue watching. */
    fun pick(state: HomeUiState): MetaPreview? {
        val started = state.continueWatchingItems.map { item ->
            when (item) {
                is ContinueWatchingItem.InProgress -> item.progress.contentId
                is ContinueWatchingItem.NextUp -> item.info.contentId
            }
        }.toSet()
        val candidates = state.catalogRows
            .flatMap { it.items }
            .filter { it.id.isNotBlank() && !it.id.startsWith("__placeholder_") }
            .distinctBy { it.id }
            .filter { it.id !in started }
            .filter { state.movieWatchedStatus[homeItemStatusKey(it.id, it.apiType)] != true }
        return candidates.randomOrNull()
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun Button(onClick: () -> Unit, modifier: Modifier = Modifier) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = MugiDesign.Surface.copy(alpha = 0.85f),
                focusedContainerColor = Color.White,
                contentColor = Color.White,
                focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(border = androidx.compose.foundation.BorderStroke(1.dp, MugiDesign.Rim), shape = CircleShape),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = CircleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("⚄", fontSize = 15.sp)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (SpanishApp.enabled || FenrirSpanishMode.enabled.value) "Sorpréndeme" else "Surprise me",
                    fontSize = 13.sp,
                )
            }
        }
    }
}
