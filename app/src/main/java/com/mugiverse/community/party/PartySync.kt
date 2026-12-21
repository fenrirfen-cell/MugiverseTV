package com.mugiverse.community.party

import com.mugiverse.community.model.PartyState
import kotlin.math.abs
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// Playback synchronization for Community Watch Party.
//
// Adapted from the existing MugiVerse/Nuvio party code (composeApp features/party: PartySync.kt
// and PartyClock.kt, GPL-3.0 like the rest of this repository). The drift thresholds, the gentle
// speed "nudge" and the seek fallback are the same; the state now comes from the Community
// server (server-authoritative) instead of the Nuvio party service, and nothing about the
// stream, its source or the participant's profile is ever sent.

/** What the app's player reports. Positions are local only; only rounded gaps reach others. */
data class PlayerSnapshot(
    val positionMs: Long,
    val isPlaying: Boolean,
    val isLoading: Boolean = false,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    /**
     * Opaque local key of the source playing right now (for example a hash the app makes of the
     * stream it opened). Never sent. Sync runs only while it matches the source that was checked.
     */
    val sourceKey: String? = null,
)

/** What the sync engine asks the player to do. */
sealed interface PlayerCommand {
    data object Play : PlayerCommand
    data object Pause : PlayerCommand
    data class SeekTo(val positionMs: Long) : PlayerCommand
    data class SetSpeed(val rate: Float) : PlayerCommand
}

/**
 * The host app's player, implemented by the app (the main MugiVerse player). Each participant
 * plays the title from their own authorized source; Watch Party never asks for or shares it.
 */
interface WatchPartyPlayer {
    fun snapshot(): PlayerSnapshot
    fun apply(command: PlayerCommand)
}

object PartySync {
    const val NUDGE_START_MS = 250L
    const val NUDGE_STOP_MS = 80L
    const val SEEK_THRESHOLD_MS = 1_500L
    const val PAUSED_TOLERANCE_MS = 500L
    const val NUDGE_FACTOR = 0.05f
    const val REJOIN_GAP_MS = 2_000L
    const val SEEK_SETTLE_MS = 1_500L
    const val CORRECTION_INTERVAL_MS = 1_000L

    fun expectedPositionMs(state: PartyState, serverNowMs: Long, durationMs: Long = 0L): Long {
        val position = if (!state.playing) state.positionMs else state.positionMs + ((serverNowMs - state.at).coerceAtLeast(0L) * state.rate).toLong()
        val clamped = position.coerceAtLeast(0L)
        return if (durationMs > 0L) clamped.coerceAtMost(durationMs) else clamped
    }

    sealed interface Correction {
        data object InSync : Correction
        data class Seek(val positionMs: Long) : Correction
        data class Nudge(val rate: Float) : Correction
    }

    fun correction(localPositionMs: Long, expectedPositionMs: Long, state: PartyState, nudging: Boolean): Correction {
        val drift = localPositionMs - expectedPositionMs
        val distance = abs(drift)
        if (!state.playing) return if (distance > PAUSED_TOLERANCE_MS) Correction.Seek(expectedPositionMs) else Correction.InSync
        val threshold = if (nudging) NUDGE_STOP_MS else NUDGE_START_MS
        return when {
            distance > SEEK_THRESHOLD_MS -> Correction.Seek(expectedPositionMs)
            distance > threshold -> Correction.Nudge(state.rate * if (drift > 0L) 1f - NUDGE_FACTOR else 1f + NUDGE_FACTOR)
            else -> Correction.InSync
        }
    }
}

/** Estimates the server clock from round trips (keeps the sample with the shortest round trip). */
class PartyClock(private val timeSource: TimeSource = TimeSource.Monotonic) {
    private var anchorServerMs: Long? = null
    private var anchorMark: TimeMark? = null
    private var bestRoundTripMs = Long.MAX_VALUE

    val isSynced: Boolean get() = anchorServerMs != null

    fun mark(): TimeMark = timeSource.markNow()

    /** Server time now; falls back to the last value the server sent when not synced yet. */
    fun nowMs(fallback: Long): Long {
        val server = anchorServerMs ?: return fallback
        val mark = anchorMark ?: return fallback
        return server + mark.elapsedNow().inWholeMilliseconds
    }

    fun addSample(serverMs: Long, sentAt: TimeMark) {
        val roundTripMs = sentAt.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)
        if (roundTripMs > bestRoundTripMs) return
        bestRoundTripMs = roundTripMs
        anchorServerMs = serverMs + roundTripMs / 2
        anchorMark = timeSource.markNow()
    }

    /** After a reconnect, network conditions may differ: start measuring again. */
    fun reset() {
        anchorServerMs = null
        anchorMark = null
        bestRoundTripMs = Long.MAX_VALUE
    }
}

/**
 * Turns the party state and the local player into player commands. Deterministic: the caller
 * passes the server time and how long ago the last seek happened, so it's easy to test.
 *
 * "Behind" mode: a participant who isn't allowed to control can still pause for themselves; the
 * party carries on and they see "Behind by N s · Rejoin".
 */
class SyncDriver {
    private var lastSeq: Long? = null
    private var nudging: Float? = null
    var behind: Boolean = false
        private set

    /** Currently nudging the speed or settling after a correction seek. */
    val correcting: Boolean get() = nudging != null

    /** Manual timing adjustment (e.g. a version with a longer intro): added to the party position. */
    var offsetMs: Long = 0L

    fun reset() {
        lastSeq = null
        nudging = null
        behind = false
    }

    /** A participant without control paused (or seeked back) themselves. */
    fun goBehind() {
        behind = true
    }

    fun rejoin() {
        behind = false
        lastSeq = null
    }

    /**
     * One step. [msSinceSeek] is the time since the engine's last seek (null = none yet);
     * [msSinceCorrection] since the last drift correction.
     */
    fun step(state: PartyState, player: PlayerSnapshot, serverNowMs: Long, msSinceSeek: Long?, msSinceCorrection: Long?): List<PlayerCommand> {
        if (state.ended) return listOf(PlayerCommand.Pause)
        val expected = (PartySync.expectedPositionMs(state, serverNowMs, player.durationMs) + offsetMs).coerceAtLeast(0L)
            .let { if (player.durationMs > 0L) it.coerceAtMost(player.durationMs) else it }
        val out = mutableListOf<PlayerCommand>()
        if (behind) {
            val gap = expected - player.positionMs
            if (state.playing && player.isPlaying && gap in -PartySync.REJOIN_GAP_MS..PartySync.REJOIN_GAP_MS) behind = false else return clearNudge(state, out)
        }
        if (state.seq != lastSeq) {
            lastSeq = state.seq
            out += if (state.playing) PlayerCommand.Play else PlayerCommand.Pause
            if (abs(player.positionMs - expected) > PartySync.PAUSED_TOLERANCE_MS) out += PlayerCommand.SeekTo(expected)
            if (nudging == null && abs(player.speed - state.rate) > 0.01f) out += PlayerCommand.SetSpeed(state.rate)
            return out
        }
        if (player.isLoading) return out
        if (player.isPlaying != state.playing) {
            out += if (state.playing) PlayerCommand.Play else PlayerCommand.Pause
            return out
        }
        val settled = msSinceSeek == null || msSinceSeek > PartySync.SEEK_SETTLE_MS
        val due = msSinceCorrection == null || msSinceCorrection >= PartySync.CORRECTION_INTERVAL_MS
        if (!settled || !due) return out
        when (val c = PartySync.correction(player.positionMs, expected, state, nudging != null)) {
            is PartySync.Correction.Seek -> {
                clearNudge(state, out)
                out += PlayerCommand.SeekTo(if (player.durationMs > 0L) c.positionMs.coerceAtMost(player.durationMs) else c.positionMs)
            }
            is PartySync.Correction.Nudge -> if (nudging != c.rate) {
                nudging = c.rate
                out += PlayerCommand.SetSpeed(c.rate)
            }
            PartySync.Correction.InSync -> clearNudge(state, out)
        }
        return out
    }

    private fun clearNudge(state: PartyState, out: MutableList<PlayerCommand>): MutableList<PlayerCommand> {
        if (nudging != null) {
            nudging = null
            out += PlayerCommand.SetSpeed(state.rate)
        }
        return out
    }
}
