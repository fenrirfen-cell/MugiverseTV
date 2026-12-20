package com.nuvio.tv.fenrir

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.WatchProgress

/**
 * MugiVerse (from the phone app's Rediscovery shelf): things you set aside, from your watch
 * history and My list. Local only: no network and no AI.
 *
 * - Unfinished: started, stopped part-way, untouched for 3+ weeks, and no longer in Continue watching.
 * - Saved, not started: on My list but never played.
 *
 * Not yet on TV (they need Atlas or tracker ratings): "New season out" and "Forgotten favourite".
 */
object MugiRediscover {
    const val CATALOG_ID = "mugiverse_rediscover"
    private const val DAY_MS = 86_400_000L
    private const val LIMIT = 15

    fun row(
        progress: List<WatchProgress>,
        saved: List<LibraryEntry>,
        inContinue: Set<String>,
        now: Long = System.currentTimeMillis(),
    ): CatalogRow? {
        val touched = progress.map { it.contentId }.toSet()

        val unfinished = progress
            .filter { !it.isCompleted() && it.lastWatched > 0 && now - it.lastWatched >= 21 * DAY_MS }
            .groupBy { it.contentId }
            .mapNotNull { (_, list) -> list.maxByOrNull { it.lastWatched } }
            .filter { it.contentId !in inContinue }
            .sortedByDescending { it.lastWatched }
            .map { p ->
                val isMovie = p.contentType == "movie"
                MetaPreview(
                    id = p.contentId,
                    type = if (isMovie) ContentType.MOVIE else ContentType.SERIES,
                    rawType = p.contentType,
                    name = p.name,
                    poster = p.poster,
                    posterShape = PosterShape.POSTER,
                    background = p.backdrop,
                    logo = p.logo,
                    description = null,
                    releaseInfo = if (p.season != null && p.episode != null) "S${p.season} E${p.episode}" else null,
                    imdbRating = null,
                    genres = emptyList(),
                    rawPosterUrl = p.poster,
                )
            }

        val notStarted = saved
            .filter { it.id !in touched && it.id !in inContinue }
            .map { e ->
                MetaPreview(
                    id = e.id,
                    type = if (e.type == "movie") ContentType.MOVIE else ContentType.SERIES,
                    rawType = e.type,
                    name = e.name,
                    poster = e.poster,
                    posterShape = e.posterShape,
                    background = e.background,
                    logo = e.logo,
                    description = e.description,
                    releaseInfo = e.releaseInfo,
                    imdbRating = e.imdbRating,
                    genres = e.genres,
                    rawPosterUrl = e.poster,
                )
            }

        // Alternate the two kinds so neither fills the row on its own.
        val items = buildList {
            val a = unfinished.iterator()
            val b = notStarted.iterator()
            while (size < LIMIT && (a.hasNext() || b.hasNext())) {
                if (a.hasNext()) add(a.next())
                if (size < LIMIT && b.hasNext()) add(b.next())
            }
        }.filter { it.poster != null }.distinctBy { it.id }
        if (items.size < 3) return null
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        return CatalogRow(
            addonId = MugiTop10.ADDON_ID,
            addonName = "MugiVerse",
            addonBaseUrl = "",
            catalogId = CATALOG_ID,
            catalogName = if (spanish) "Redescubre" else "Rediscover",
            type = ContentType.SERIES,
            rawType = "series",
            items = items,
            hasMore = false,
        )
    }
}
