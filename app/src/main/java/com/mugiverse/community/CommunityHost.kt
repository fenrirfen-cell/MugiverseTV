package com.mugiverse.community

import kotlinx.coroutines.flow.StateFlow

/**
 * Everything Community needs from the main MugiVerse app, and nothing more. The main app
 * implements this once; Community never reads the app's profiles, libraries, history,
 * sources or settings directly.
 *
 * Privacy contract (enforced by what is NOT here):
 *  - no profile names, avatars, emails or device identifiers,
 *  - no watch/reading history, library contents or source/add-on information,
 *  - no Secret Library or private-mode data of any kind.
 */
interface CommunityHost {
    /** Off by default. Community shows nothing and makes no network calls while false. */
    val enabled: StateFlow<Boolean>

    /** Community server address, e.g. the local dev server. Null = not configured (Community stays hidden). */
    val serverUrl: String?

    /**
     * An opaque key for the active local profile, used only to keep each profile's Community
     * key, session and caches separate. It is never sent to the server.
     */
    val localProfileKey: StateFlow<String>

    /**
     * True while anything private is on screen or unlocked (Secret Library open, future private
     * modes). Community hides itself and live chat overlays while this is true.
     */
    val privateContextActive: StateFlow<Boolean>

    /**
     * Confirmed progress for one public title, read from the app's own Cinema progress.
     * Returns null when unknown. Must return null for anything in the Secret Library.
     * The result stays on the device; Community never uploads it.
     */
    suspend fun confirmedProgress(mediaKey: String): ConfirmedProgress?

    /** Public catalog details (title and artwork) for a public id; null if unknown. */
    suspend fun publicTitle(mediaKey: String): PublicTitle?

    /** Small key-value store, partitioned by local profile, for device-only settings (spoiler picker). */
    fun localStore(profileKey: String): LocalStore

    /** Opens an app screen for a public title (title details). */
    fun openTitle(mediaKey: String)

    /**
     * Watch Party: opens the app's normal flow to play this public title (and episode) with the
     * participant's own source, then attaches the player with
     * `controller.activeParty.value?.attachPlayer(player, SourceEligibility.checkSource(key, facts))`. Community never sees the source.
     */
    fun watchTogether(mediaKey: String, mediaType: String, title: String, episode: com.mugiverse.community.model.PartyEpisode?) {}

    /**
     * The Turnstile bot check before sign-up and recovery; returns a token or null if cancelled.
     * The app can use [com.mugiverse.community.turnstile.AndroidTurnstile] (androidMain).
     * [siteKey] comes from the server's public config.
     */
    suspend fun turnstileToken(siteKey: String): String?

    /**
     * Saves the member's data export (JSON text) as a local file where they choose (Android
     * "Create document" / Storage Access Framework). Never the share sheet or another app:
     * Friends content isn't shared outside MugiVerse.
     */
    fun saveExport(fileName: String, json: String)

    // ---------------------------------------------------------------- MugiVerse Friends (optional; defaults do nothing)

    /** "Save to Library / My List" for a shared title (catalog titles; originals by title and format). */
    fun saveTitle(story: com.mugiverse.community.model.StoryIdentity) {}

    /** "Find in my sources": the app's own search for this title, with the member's own sources. */
    fun findInMySources(story: com.mugiverse.community.model.StoryIdentity) {}

    /** Reading Together: opens the member's own reader for this story (nothing is shared). */
    fun readTogether(story: com.mugiverse.community.model.StoryIdentity) {}

    /**
     * "Send my extensions" (owner decision, Dec 18): this phone's extension list, packed (repository addresses and plugin
     * names only; never accounts, logins, Debrid keys or Stremio add-on links). Null when there's nothing to send.
     */
    suspend fun extensionsPack(): String? = null

    /** "3 reading · 2 watching repositories" for a pack, or null if it can't be read. */
    fun describeExtensions(pack: String): String? = null

    /** A friend's "Add all": the app asks first (they run on this phone), then adds them. */
    fun importExtensions(pack: String, from: String) {}

    /** Sends the pack as a link through the phone's share menu (any chat app). */
    fun shareExtensionsLink(pack: String) {}
    /** Opens the phone's share menu with [text] (the Friends invite message). */
    fun shareText(text: String, title: String) {}
    /** Copies [text] to the clipboard. */
    fun copyText(text: String) {}

    /** The same link as text, for the QR code. */
    fun extensionsLink(pack: String): String? = null

    /**
     * Local reminder for a scheduled Watch Party (no Firebase). The text is fixed by Community and
     * never includes titles, names, messages or spoilers.
     */
    fun scheduleReminder(id: String, atMs: Long, text: String) {}

    fun cancelReminder(id: String) {}
}

/** Where a reader or watcher has confirmed they are, for one title. Device-only. */
data class ConfirmedProgress(
    val version: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val volume: Int? = null,
    val chapter: Double? = null,
    val finished: Boolean = false,
)

data class PublicTitle(
    val mediaKey: String,
    val mediaType: String,
    val title: String,
    val artworkUrl: String?,
)

interface LocalStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}
