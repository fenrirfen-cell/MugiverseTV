package com.nuvio.tv.ui.screens.player

import com.mugiverse.community.party.PlayerCommand
import com.mugiverse.community.party.PlayerSnapshot
import com.mugiverse.community.party.SourceEligibility
import com.mugiverse.community.party.SourceFacts
import com.mugiverse.community.party.SourceKind
import com.mugiverse.community.party.WatchPartyPlayer
import com.mugiverse.community.party.WatchPartySession
import com.nuvio.tv.fenrir.social.MugiWatchTogether
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/*
 * MugiVerse Watch Together in the TV player (Phase 3). Same rules as the phone (PlayerScreenRuntimeFriends):
 *  - attaches only while the party's title (and episode) is the one playing,
 *  - the source is checked on the TV with Friends' rules, again whenever the stream / episode changes; nothing about
 *    it is sent,
 *  - the person's own play / pause / seek are reported through the player's old party points (publishPartyPlayback),
 *  - party commands go straight to the engine, so they never echo back.
 */

private fun PlayerRuntimeController.mugiSourceKey(): String? =
    _uiState.value.currentStreamUrl?.let { "${it.hashCode()}:${currentSeason}:${currentEpisode}" }

private fun hostOf(url: String?): String? =
    url?.substringAfter("://", "")?.substringBefore('/')?.substringBefore('?')?.substringAfterLast('@')?.lowercase()?.takeIf { it.isNotBlank() }

private fun pathOf(url: String?): String? =
    url?.substringAfter("://", "")?.let { rest -> rest.indexOf('/').takeIf { it >= 0 }?.let { rest.substring(it) } }?.lowercase()

private fun PlayerRuntimeController.mugiSourceFacts(catalogId: String?, catalogAdult: Boolean?): SourceFacts {
    val url = _uiState.value.currentStreamUrl
    val scheme = url?.substringBefore("://", "")?.lowercase().orEmpty()
    val kind = when {
        url.isNullOrBlank() -> SourceKind.Unknown
        scheme == "file" || scheme == "content" -> SourceKind.LocalFile
        scheme == "magnet" -> SourceKind.PluginTorrent
        else -> SourceKind.PluginStream
    }
    return SourceFacts(
        kind = kind,
        providerAdult = null,
        catalogId = catalogId,
        catalogAdult = catalogAdult,
        requestedHost = hostOf(url),
        resolvedHost = hostOf(url),
        resolvedPath = pathOf(url),
    )
}

private class MugiPartyAdapter(private val c: PlayerRuntimeController) : WatchPartyPlayer {
    override fun snapshot() = PlayerSnapshot(
        positionMs = c.currentPlaybackPositionMs() ?: 0L,
        isPlaying = c.hasActivePlayIntent(),
        isLoading = c._uiState.value.isBuffering,
        durationMs = c.currentPlaybackDurationMs().coerceAtLeast(0L),
        speed = c._uiState.value.playbackSpeed,
        sourceKey = c.mugiSourceKey(),
        quality = c._uiState.value.let { s -> com.nuvio.tv.fenrir.assistant.MugiAssistant.qualityOf(listOfNotNull(s.currentStreamName, s.currentStreamDescription).joinToString(" ")) },
    )

    override fun apply(command: PlayerCommand) {
        when (command) {
            PlayerCommand.Play -> { c.userPausedManually = false; c.setPlaybackPaused(false) }
            PlayerCommand.Pause -> { c.userPausedManually = true; c.setPlaybackPaused(true) }
            is PlayerCommand.SeekTo -> c.seekPlaybackTo(command.positionMs.coerceAtLeast(0L))
            is PlayerCommand.SetSpeed -> c.setPlaybackSpeedInternal(command.rate)
        }
        c.mugiLastPaused = !c.hasActivePlayIntent()
    }
}

/** The adapter attached right now (null = not in a party for this title). */
private val attached = java.util.WeakHashMap<PlayerRuntimeController, Pair<WatchPartySession, MugiPartyAdapter>>()

/** Called from the old party publish point: the person's own play / pause / seek. */
internal fun PlayerRuntimeController.publishMugiWatchTogether(positionMs: Long, paused: Boolean) {
    val (session, _) = attached[this] ?: return
    val before = mugiLastPaused
    mugiLastPaused = paused
    when {
        before == null || before != paused -> if (paused) session.onLocalPause(positionMs) else session.onLocalPlay(positionMs)
        else -> session.onLocalSeek(positionMs)
    }
}

/** Watches for a Watch Together party and attaches this player while its title / episode is playing. */
internal fun PlayerRuntimeController.bindMugiWatchTogether() {
    val sessions = MugiWatchTogether.sessionFlow(context) ?: return
    scope.launch {
        combine(sessions, MugiWatchTogether.partyMedia) { s, media -> s to media }.collectLatest { (session, media) ->
            attached.remove(this@bindMugiWatchTogether)?.first?.attachPlayer(null, null)
            MugiWatchTogether.attachedSession.value = null
            if (session == null || media == null) return@collectLatest
            val (catalogId, adult) = MugiWatchTogether.catalogFor(contentId, contentType)
            // Episode and stream changes re-check the source; a different title or episode detaches.
            _uiState.map { it.currentStreamUrl to (currentSeason to currentEpisode) }.distinctUntilChanged().collect {
                val partyEp = session.view.value.state?.episode ?: media.second
                val matches = catalogId != null && catalogId == media.first &&
                    (partyEp == null || (partyEp.season == currentSeason && partyEp.episode == currentEpisode))
                val current = attached[this@bindMugiWatchTogether]
                if (!matches) {
                    if (current != null) { session.attachPlayer(null, null); attached.remove(this@bindMugiWatchTogether); MugiWatchTogether.attachedSession.value = null }
                    return@collect
                }
                val key = mugiSourceKey() ?: ""
                val checked = SourceEligibility.checkSource(key, mugiSourceFacts(catalogId, adult))
                if (current == null) {
                    val adapter = MugiPartyAdapter(this@bindMugiWatchTogether)
                    attached[this@bindMugiWatchTogether] = session to adapter
                    mugiLastPaused = !hasActivePlayIntent()
                    session.attachPlayer(adapter, checked)
                    MugiWatchTogether.attachedSession.value = session
                    tryAnotherLength(session)
                    // A party started from a title page has no episode yet: the host's first episode sets it.
                    val cs = currentSeason; val ce = currentEpisode
                    if (session.view.value.isHost && session.view.value.state?.episode == null && cs != null && ce != null) session.setEpisode(cs, ce)
                } else {
                    session.updateSource(checked)
                }
            }
        }
    }
}

/** Your link was picked by itself and turns out to be another cut than the host's: try the next best ones. */
private fun PlayerRuntimeController.tryAnotherLength(session: WatchPartySession) {
    val join = com.nuvio.tv.fenrir.social.MugiPartyJoin.forVideo(currentVideoId) ?: return
    scope.launch {
        while (attached[this@tryAnotherLength]?.first === session) {
            kotlinx.coroutines.delay(2_000)
            if (_uiState.value.isBuffering || currentPlaybackDurationMs() <= 0L || session.myVersion() != "different") continue
            // the server hears about a new link a moment later: look twice
            kotlinx.coroutines.delay(2_500)
            if (session.myVersion() != "different" || _uiState.value.isBuffering) continue
            // you picked another link yourself: that one stays
            if (join.pickedUrl == null || _uiState.value.currentStreamUrl != join.pickedUrl) return@launch
            val another = join.next.firstOrNull() ?: return@launch
            join.next = join.next.drop(1)
            switchToSourceStream(another)
            kotlinx.coroutines.delay(8_000)
            join.pickedUrl = _uiState.value.currentStreamUrl
        }
    }
}

internal fun PlayerRuntimeController.unbindMugiWatchTogether() {
    attached.remove(this)?.first?.attachPlayer(null, null)
    MugiWatchTogether.attachedSession.value = null
}

/**
 * "What you're watching now" (Privacy, off for everyone by default): says the title to the Friends server every few
 * minutes while it plays, and only when someone may see it. Never adult titles (or ones that can't be checked), Safe
 * Browse profiles or Shared screen; never the source.
 */
internal fun PlayerRuntimeController.bindMugiWatching() {
    if (!com.nuvio.tv.fenrir.social.MugiSocial.configured) return
    val controller = com.nuvio.tv.fenrir.social.MugiSocial.controller(context)
    scope.launch {
        var said = false
        try {
            while (true) {
                kotlinx.coroutines.delay(if (said) 4 * 60_000L else 45_000L)
                val quiet = com.nuvio.tv.fenrir.MugiSharedScreen.noSave() || com.nuvio.tv.fenrir.MugiSharedScreen.state.value.on ||
                    com.nuvio.tv.fenrir.MugiOwner.safe() != com.nuvio.tv.fenrir.MugiOwner.Safe.OFF ||
                    controller.state.value !is com.mugiverse.community.state.CommunityState.Ready
                if (quiet || !hasActivePlayIntent()) continue
                val (key, adult) = MugiWatchTogether.catalogFor(contentId, contentType)
                val name = contentName?.trim().orEmpty() // never the player title: it can be a file name
                if (key == null || adult != false || name.isEmpty()) continue
                val shared = runCatching { controller.call { it.setWatching(key, if (contentType == "movie") "movie" else "tv", name.take(120)) } }
                    .getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; null }
                said = shared == true
                // nobody may see it, or the server said no: look again much later
                if (shared != true) kotlinx.coroutines.delay(10 * 60_000L)
            }
        } finally {
            if (said) com.nuvio.tv.fenrir.social.MugiSocial.stoppedWatching()
        }
    }
}

/** Debrid at home: while this plays, your other devices know its debrid service is in use. */
internal fun PlayerRuntimeController.bindMugiDebridTurns() {
    scope.launch {
        com.nuvio.tv.fenrir.MugiDebridTurns.hold {
            val url = currentStreamUrl
            val service = com.nuvio.tv.fenrir.MugiDebridTurnRules.fromText(uiState.value.currentStreamName)
                ?: com.nuvio.tv.fenrir.MugiDebridTurnRules.fromUrl(url)
            service?.takeIf { url.startsWith("http", ignoreCase = true) }?.let { it to currentAddonName }
        }
    }
}

/** Whether this player is in a Watch Together party right now (for the overlay). */
internal fun PlayerRuntimeController.mugiWatchTogetherSession(): WatchPartySession? = attached[this]?.first
