package com.nuvio.tv.ui.screens.anidrama

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Gives the Ani-drama tab your add-ons (so anime opens with IDs they understand) and library. */
@HiltViewModel
class AniDramaViewModel @Inject constructor(
    addonRepository: AddonRepository,
    libraryRepository: LibraryRepository,
    watchProgressRepository: WatchProgressRepository,
    @ApplicationContext context: Context,
) : ViewModel() {
    init {
        MugiAniDramaCache.init(context)
        MugiReminders.load(context)
    }

    /** MugiVerse: Continue row — anime, Asian drama and CloudStream titles you're partway through. */
    val continueItems: StateFlow<List<MugiAniDramaContinueItem>> = watchProgressRepository.continueWatching
        .map { list ->
            list.filter { MugiAniDramaOpened.belongs(context, it.contentId) }
                .sortedByDescending { it.lastWatched }
                .distinctBy { it.contentId }
                .take(15)
                .map { p ->
                    val pct = p.progressPercent?.div(100f) ?: if (p.duration > 0) p.position.toFloat() / p.duration else null
                    MugiAniDramaContinueItem(
                        id = p.contentId,
                        type = p.contentType,
                        title = p.name,
                        image = p.backdrop ?: p.poster,
                        label = if (p.season != null && p.episode != null) "S${p.season} E${p.episode}" else (p.episodeTitle ?: ""),
                        progress = pct,
                    )
                }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** IDs in your library, for the calendar's "My shows". */
    val libraryIds: StateFlow<Set<String>> = libraryRepository.libraryItems
        .map { items -> items.mapTo(HashSet()) { it.id } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val addons: StateFlow<List<Addon>> = addonRepository.getInstalledAddons()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
}
