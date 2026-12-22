package com.nuvio.tv.ui.screens.anidrama

import org.junit.Assert.assertEquals
import org.junit.Test

class MugiBannerTest {
    private fun entry(name: String, date: String, at: Long, score: String, wide: Boolean = true) = AniDramaScheduleEntry(
        item = AniDramaItem(key = name, title = name, poster = null, backdrop = if (wide) "x" else null, source = AniDramaSource.AniList(1, null, false), badge = score),
        weekday = 0, dateIso = date, episode = 3, airEpochMs = at, timeLabel = "9:30 PM", episodeLabel = "", sortKey = at,
    )

    @Test fun todayFirstAndOutAlreadyBeforeLater() {
        val list = listOf(
            entry("later", "2026-12-21", 200, "9.0"), entry("out", "2026-12-21", 50, "7.0"), entry("best out", "2026-12-21", 60, "8.0"),
            entry("no picture", "2026-12-21", 10, "9.9", wide = false), entry("tomorrow", "2026-12-22", 300, "9.9"),
        )
        assertEquals(listOf("best out", "out", "later"), MugiBanner.pick(list, today = "2026-12-21", now = 100).map { it.item.title })
    }

    @Test fun quietDayShowsWhatsNext() {
        val list = listOf(entry("friday", "2026-12-25", 400, "9.0"), entry("tomorrow", "2026-12-22", 300, "5.0"), entry("yesterday", "2026-12-20", 20, "9.0"))
        assertEquals(listOf("tomorrow", "friday"), MugiBanner.pick(list, today = "2026-12-21", now = 100).map { it.item.title })
    }
}
