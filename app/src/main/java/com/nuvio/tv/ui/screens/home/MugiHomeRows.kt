package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.fenrir.MugiFollow
import com.nuvio.tv.fenrir.MugiForYou
import com.nuvio.tv.fenrir.MugiRediscover
import com.nuvio.tv.fenrir.MugiTop10
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * MugiVerse rows on Home, in this order before your add-on rows: Top 10, Coming up, For you, Rediscover.
 * Called once from the Home catalog pipeline (the only hook in Nuvio's code for these rows).
 */
internal suspend fun HomeViewModel.mugiHomeRows(displayRows: List<CatalogRow>): List<CatalogRow> {
    val rebuild = { scheduleUpdateCatalogRows() }
    val withTop = MugiTop10.withRow(displayRows, rebuild)
    val mugiIds = setOf(MugiFollow.CATALOG_ID, MugiForYou.CATALOG_ID, MugiRediscover.CATALOG_ID)
    val base = withTop.filterNot { it.catalogId in mugiIds }

    val state = _uiState.value
    val inContinue = state.continueWatchingItems.map { item ->
        when (item) {
            is ContinueWatchingItem.InProgress -> item.progress.contentId
            is ContinueWatchingItem.NextUp -> item.info.contentId
        }
    }.toSet()
    val progress = withTimeoutOrNull(1_500) { watchProgressRepository.allProgress.first() }.orEmpty()
    val saved = withTimeoutOrNull(1_500) { libraryRepository.libraryItems.first() }.orEmpty()

    val seeds = buildList {
        progress.forEach { add(MugiForYou.Seed(it.contentId, it.contentType, it.name, it.lastWatched)) }
        // Saved counts less than watched, like the phone.
        saved.forEach { add(MugiForYou.Seed(it.id, it.type, it.name, 0L)) }
    }.filter { it.title.isNotBlank() }
    val profileId = profileManager.activeProfileId.value
    val comingUp = MugiFollow.row(appContext, profileId, rebuild)
    val forYou = MugiForYou.row(appContext, profileId, seeds, rebuild)
    val rediscover = MugiRediscover.row(progress, saved, inContinue)

    val hidden = com.nuvio.tv.fenrir.MugiHomeRowSettings.hidden(appContext)
    val extra = listOfNotNull(comingUp, forYou, rediscover).filterNot { it.catalogId in hidden }
    val visibleBase = base.filterNot { it.catalogId == MugiTop10.CATALOG_ID && MugiTop10.CATALOG_ID in hidden }
    val at = if (visibleBase.firstOrNull()?.catalogId == MugiTop10.CATALOG_ID) 1 else 0
    if (extra.isEmpty()) return visibleBase
    return visibleBase.take(at) + extra + visibleBase.drop(at)
}
