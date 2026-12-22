package com.mugiverse.community.audio

import kotlin.math.abs

// Personal Audio, timing test (Dec 22): the TV shows the picture, the phone plays the same video's sound in another
// language, through your own headphones. Pure rules, unit-tested; the TV app has a copy of this file: keep them in step.

/** What the TV last said: where it was at [atMs] on the TV's own clock. */
data class TvState(val positionMs: Long, val atMs: Long, val playing: Boolean, val speed: Float = 1f) {
    fun positionAt(tvNowMs: Long): Long = if (playing) positionMs + ((tvNowMs - atMs) * speed).toLong() else positionMs
}

/** The TV's clock, seen from the phone. The quickest answers are the most exact, so only those count. */
class TvClock(private val keep: Int = 20) {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    val ready: Boolean get() = samples.isNotEmpty()

    /** A question sent at [sentMs] and answered at [receivedMs] (this phone's clock); [tvMs] is what the TV's clock said. */
    fun add(sentMs: Long, tvMs: Long, receivedMs: Long) {
        val round = receivedMs - sentMs
        if (round < 0) return
        samples.addLast(round to tvMs + round / 2 - receivedMs)
        if (samples.size > keep) samples.removeFirst()
    }

    fun nowMs(phoneMs: Long): Long = phoneMs + (samples.minByOrNull { it.first }?.second ?: 0L)

    fun reset() = samples.clear()
}

/**
 * Keeps the phone's sound on the TV's picture. Far off: jump, landing where the TV will be once the sound plays again.
 * A little off: play slightly faster or slower for exactly as long as it takes, then look again. A voice at 2 to 4 %
 * keeps its pitch and isn't noticed; correcting all the time would be.
 */
class ListenSync {
    sealed interface Step {
        data object None : Step
        data class Seek(val toMs: Long) : Step
        data class Speed(val rate: Float) : Step
    }

    private val recent = ArrayDeque<Long>()
    private var quietUntil = 0L
    private var nudgeUntil: Long? = null
    private var afterSeek = false
    private var speed = 1f

    /** How long the sound takes to come back after a jump, learned from the last ones. */
    var leadMs = 400L
        private set

    /** The last steady measurement: minus = the phone is behind the TV. */
    var offByMs: Long? = null
        private set

    fun reset() {
        recent.clear()
        quietUntil = 0L
        nudgeUntil = null
        afterSeek = false
        speed = 1f
        offByMs = null
    }

    /** Only while the TV plays. [targetMs] = where the sound should be now, [positionMs] = where it is. */
    fun step(nowMs: Long, targetMs: Long, positionMs: Long, loading: Boolean, tvSpeed: Float = 1f): Step {
        if (speed != tvSpeed && nudgeUntil == null) {
            speed = tvSpeed
            recent.clear()
            return Step.Speed(tvSpeed)
        }
        if (loading) {
            recent.clear()
            return Step.None
        }
        nudgeUntil?.let { until ->
            if (nowMs < until) return Step.None
            nudgeUntil = null
            speed = tvSpeed
            settle(nowMs, 800)
            return Step.Speed(tvSpeed)
        }
        if (nowMs < quietUntil) return Step.None
        recent.addLast(positionMs - targetMs)
        if (recent.size < MEASURES) return Step.None
        if (recent.size > MEASURES) recent.removeFirst()
        val off = recent.sorted()[MEASURES / 2]
        offByMs = off
        if (afterSeek) {
            afterSeek = false
            leadMs = (leadMs - off).coerceIn(0L, 5_000L)
        }
        if (abs(off) > SEEK_FROM_MS) {
            afterSeek = true
            settle(nowMs, 600)
            return Step.Seek((targetMs + (leadMs * tvSpeed).toLong()).coerceAtLeast(0L))
        }
        if (abs(off) < NUDGE_FROM_MS) return Step.None
        val rate = if (abs(off) > 60) 0.04f else 0.02f
        nudgeUntil = nowMs + (abs(off) / (rate * tvSpeed)).toLong()
        recent.clear()
        speed = tvSpeed * (if (off < 0) 1f + rate else 1f - rate)
        return Step.Speed(speed)
    }

    private fun settle(nowMs: Long, ms: Long) {
        recent.clear()
        quietUntil = nowMs + ms
    }

    companion object {
        const val MEASURES = 5
        const val NUDGE_FROM_MS = 15L
        const val SEEK_FROM_MS = 400L
    }
}
