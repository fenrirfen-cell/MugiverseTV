package com.mugiverse.community.party

// Watch Party source eligibility, decided on the device only. Nothing here is ever sent anywhere:
// the party server only learns "supported" or "unsupported" (as the member's status), never the
// source, its host, URL, plugin, file name or account.
//
// The app builds SourceFacts from what it already knows when playback starts (and again whenever
// the source changes): the stream's source type, the plugin's own metadata, the title's public
// catalog identity and adult classification, and the hosts the stream was requested from and
// finally resolved to. No single signal decides alone: a plugin calling itself Nuvio, Stremio or
// Aniyomi gets no pass, and a host list is only one check among several.
//
// Limits (also in the integration guide): plugin adult flags are self-declared, and Nuvio plugins
// have none; file hosts can hide behind other domains (mirrors, proxies, workers); a modified app
// can skip these checks. This protects ordinary use; it is not complete protection.

/** Where the stream comes from, as the player/source layer knows it. */
enum class SourceKind {
    /** A stream from a compatible plugin or add-on catalog (Nuvio, Stremio, Aniyomi, CloudStream, Fenrir…). */
    PluginStream,
    /** A torrent stream from a compatible add-on, played by the built-in engine. */
    PluginTorrent,
    /** The user's own files: local storage, downloads. */
    LocalFile,
    Download,
    /** A link or playlist the user typed or imported. */
    CustomUrl,
    Playlist,
    /** Personal cloud libraries (Debrid "my files"/cloud, Premiumize/TorBox cloud, Drive, OneDrive, Dropbox, MEGA…). */
    PersonalCloud,
    /** Personal media servers (Plex, Jellyfin, Emby). */
    MediaServer,
    /** Screen sharing, webcams, uploads. */
    ScreenShare,
    /** Anything the app can't classify. */
    Unknown,
}

data class SourceFacts(
    val kind: SourceKind,
    /** The plugin's own adult/NSFW flag: true, false, or null when the plugin system has no such flag (Nuvio). */
    val providerAdult: Boolean?,
    /** Public catalog identity of the title ("tmdb:movie:603", "anilist:21"…); null when there is none. */
    val catalogId: String?,
    /** The catalog's adult classification (TMDB adult, AniList isAdult); null when it couldn't be checked. */
    val catalogAdult: Boolean?,
    /** Host the plugin asked the player to open, and the host it finally resolved to (after redirects). */
    val requestedHost: String? = null,
    val resolvedHost: String? = null,
    /** The URL path, lower-cased (only for pattern checks such as Drive index mirrors). */
    val resolvedPath: String? = null,
    /** Resolved through a Debrid service from a compatible plugin's catalog result. */
    val debridResolved: Boolean = false,
    /** The source or plugin says this item comes from the user's personal library or cloud folder. */
    val personalLibrary: Boolean = false,
    /** Playback is handed to another app. */
    val externalPlayer: Boolean = false,
    /**
     * The plugin exists to serve the user's own storage (see [StoragePluginSignals]). Mixed-source
     * plugins are false here: their streams are judged one by one.
     */
    val dedicatedStoragePlugin: Boolean = false,
)

/**
 * Signals about one installed plugin, gathered on the device, for telling a dedicated personal-
 * storage plugin (a Drive/OneDrive/MEGA/Debrid-cloud browser) from a mixed-source plugin that
 * sometimes returns file-hosted streams. Names are deliberately not a signal.
 */
data class StoragePluginSignals(
    /** The plugin's config asks for a storage provider sign-in or token (OAuth client, refresh token, folder id…). */
    val requiresStorageCredential: Boolean = false,
    /** The plugin's catalog items use its own ids rather than public catalog ids (it lists files, not titles). */
    val catalogUsesPrivateIds: Boolean = false,
    /** Of the streams it recently returned (counted on the device), how many and how many were on file hosts. */
    val recentStreams: Int = 0,
    val recentFileHostStreams: Int = 0,
    /** The member marked this plugin as personal storage in settings. */
    val userMarkedPersonal: Boolean = false,
)

/** A source the app checked, tied to an opaque local key for exactly that source (never sent). */
data class CheckedSource(val key: String, val eligibility: Eligibility)

sealed interface Eligibility {
    data object Supported : Eligibility
    data class Unsupported(val reason: Reason) : Eligibility

    enum class Reason(val message: String) {
        PersonalMedia("Personal files, downloads and links can't be used in Watch Party."),
        PersonalCloud("Personal cloud storage and media servers can't be used in Watch Party."),
        FileHost("File-sharing services can't be used in Watch Party."),
        ExternalPlayer("Watch Party needs the built-in player."),
        NoCatalogTitle("Watch Party needs a title from the public catalog."),
        Unverified("This title couldn't be checked, so it can't be synced."),
        AdultTitle("Adult titles can't be used in Watch Party."),
        AdultPlugin("Content from adult sources can't be used in Watch Party."),
        UnknownSource("This source can't be checked, so it can't be synced."),
        SourceChanged("The source changed. It's being checked before syncing again."),
    }
}

object SourceEligibility {
    private val CATALOG_ID = Regex("^(tmdb:(movie|tv):\\d{1,10}|imdb:tt\\d{5,10}|anilist:\\d{1,10}|mal:\\d{1,10}|kitsu:\\d{1,10}|mangadex:[0-9a-f-]{36}|mu:[a-z0-9]{1,20})$")

    /**
     * Services used to store and share personal files. Matched on the registrable domain and any
     * subdomain. Only one of several checks: mirrors and proxies are also caught by path patterns
     * and by the plugin's own source type.
     */
    private val FILE_HOSTS = listOf(
        "drive.google.com", "docs.google.com", "drive.usercontent.google.com", "googledrive.com",
        "onedrive.live.com", "1drv.ms", "onedrive.com", "sharepoint.com", "sharepoint-df.com",
        "dropbox.com", "dropboxusercontent.com", "db.tt",
        "mega.nz", "mega.co.nz", "mega.io", "userstorage.mega.co.nz",
        "box.com", "boxcloud.com", "pcloud.com", "pcloud.link", "mediafire.com", "icloud.com", "icloud-content.com",
        "terabox.com", "1024tera.com", "4shared.com", "zippyshare.com", "gofile.io", "pixeldrain.com", "krakenfiles.com",
        "sendspace.com", "wetransfer.com", "we.tl", "yandex.ru", "disk.yandex.com", "disk.yandex.ru",
    )

    /** Google-hosted file downloads served from googleusercontent (Drive "doc-…" hosts). */
    private val DRIVE_CONTENT_HOST = Regex("^doc-[0-9a-z-]+\\.(googleusercontent|drive\\.usercontent\\.google)\\.com$")

    /** Paths used by Drive/OneDrive index and mirror sites (often on generic hosting). */
    private val MIRROR_PATHS = listOf(
        Regex("^/[0-9]+:/"),              // GDIndex / Google Drive index ("/0:/Movies/…")
        Regex("/file/d/[a-z0-9_-]{10,}"), // Drive file links
        Regex("[?&]export=download"),
        Regex("^/uc[?/]"),
        Regex("/drive/(folders|u/\\d+)/"),
        Regex("/(onedrive|gdrive|megafile)/"),
    )

    fun check(facts: SourceFacts): Eligibility {
        fun no(r: Eligibility.Reason) = Eligibility.Unsupported(r)
        when (facts.kind) {
            SourceKind.LocalFile, SourceKind.Download, SourceKind.CustomUrl, SourceKind.Playlist, SourceKind.ScreenShare -> return no(Eligibility.Reason.PersonalMedia)
            SourceKind.PersonalCloud, SourceKind.MediaServer -> return no(Eligibility.Reason.PersonalCloud)
            SourceKind.Unknown -> return no(Eligibility.Reason.UnknownSource)
            SourceKind.PluginStream, SourceKind.PluginTorrent -> Unit
        }
        if (facts.externalPlayer) return no(Eligibility.Reason.ExternalPlayer)
        if (facts.dedicatedStoragePlugin) return no(Eligibility.Reason.PersonalCloud)
        // Personal Debrid/cloud items stay excluded even when a plugin delivers them.
        if (facts.personalLibrary) return no(Eligibility.Reason.PersonalCloud)
        if (facts.requestedHost != null && isFileHost(facts.requestedHost)) return no(Eligibility.Reason.FileHost)
        if (facts.resolvedHost != null && isFileHost(facts.resolvedHost)) return no(Eligibility.Reason.FileHost)
        if (facts.resolvedPath != null && MIRROR_PATHS.any { it.containsMatchIn(facts.resolvedPath.lowercase()) }) return no(Eligibility.Reason.FileHost)
        val catalog = facts.catalogId?.lowercase()
        if (catalog == null || !CATALOG_ID.matches(catalog)) return no(Eligibility.Reason.NoCatalogTitle)
        // A missing plugin flag isn't an adult flag; the title's own classification decides.
        if (facts.providerAdult == true) return no(Eligibility.Reason.AdultPlugin)
        return when (facts.catalogAdult) {
            true -> no(Eligibility.Reason.AdultTitle)
            null -> no(Eligibility.Reason.Unverified)
            false -> Eligibility.Supported
        }
    }

    /** Checks a source and ties the result to its local key (see [WatchPartySession.attachPlayer]). */
    fun checkSource(key: String, facts: SourceFacts): CheckedSource = CheckedSource(key, check(facts))

    /**
     * Dedicated personal-storage plugin: the member marked it, or it needs a storage sign-in and
     * lists private items, or nearly everything it returns (at least 10 recent streams, 90%+) is
     * on file hosts while listing private items. A mixed plugin that sometimes uses file hosts
     * stays a mixed plugin: only those particular streams are excluded.
     */
    fun isDedicatedStoragePlugin(s: StoragePluginSignals): Boolean = when {
        s.userMarkedPersonal -> true
        s.requiresStorageCredential && s.catalogUsesPrivateIds -> true
        s.catalogUsesPrivateIds && s.recentStreams >= 10 && s.recentFileHostStreams * 10 >= s.recentStreams * 9 -> true
        else -> false
    }

    fun isFileHost(host: String): Boolean {
        val h = host.lowercase().trimEnd('.').substringBefore(':')
        if (DRIVE_CONTENT_HOST.matches(h)) return true
        return FILE_HOSTS.any { h == it || h.endsWith(".$it") }
    }
}
