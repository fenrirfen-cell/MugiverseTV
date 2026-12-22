package com.nuvio.tv.fenrir.social

import android.content.Context
import com.mugiverse.community.model.PartyEpisode
import com.mugiverse.community.party.WatchPartySession
import com.nuvio.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Watch Together on TV (Phase 3), the phone's rules: each person opens the title with their own source, audio and
 * subtitles; only play / pause / seek / position sync. The source is checked on the TV and never sent.
 */
object MugiWatchTogether {
    /** The party's title (public id, e.g. "tmdb:tv:1399") and the episode it started on. */
    val partyMedia = MutableStateFlow<Pair<String, PartyEpisode?>?>(null)
    val partyTitle = MutableStateFlow<String?>(null)
    /** The party the player is attached to right now (for the player overlay). */
    val attachedSession = MutableStateFlow<WatchPartySession?>(null)

    fun session(context: Context): WatchPartySession? =
        if (!MugiSocial.configured) null else MugiSocial.controller(context).activeParty.value

    fun sessionFlow(context: Context): StateFlow<WatchPartySession?>? =
        if (!MugiSocial.configured) null else MugiSocial.controller(context).activeParty

    /** Accept (if invited), connect, then open the title page so the person picks their own link. */
    suspend fun join(context: Context, partyId: String, accept: Boolean) {
        val controller = MugiSocial.controller(context)
        val party = if (accept) controller.call { it.acceptPartyInvite(partyId) } else controller.call { it.party(partyId) }
        val session = controller.watchParty(party.id)
        partyMedia.value = party.mediaKey to session.view.value.state?.episode
        partyTitle.value = party.title
        // the party says who hosts and which episode a moment after connecting
        withTimeoutOrNull(5_000) { session.view.first { it.state != null && it.you != null } }
        val now = session.view.value
        partyMedia.value = party.mediaKey to now.state?.episode
        if (now.state != null && !now.isHost && MugiPartyJoin.start(party, session)) return
        MugiSocial.titleFor(party.mediaKey, party.mediaType)?.let { (id, type) -> MugiSocial.openTitleHandler?.invoke(id, type) }
    }

    fun leave(context: Context) {
        val controller = if (MugiSocial.configured) MugiSocial.controller(context) else return
        controller.activeParty.value?.let { controller.closeParty(it.partyId) }
        partyMedia.value = null
        partyTitle.value = null
    }

    // ------------------------------------------------------------------ public catalog id of what's playing

    private val catalogCache = ConcurrentHashMap<String, Pair<String?, Boolean?>>()

    /**
     * "tt0944947" / "tmdb:1399" + type → ("tmdb:tv:1399", adult flag). Anime tracker ids keep their id with no adult
     * answer yet (the session then reports it can't be checked, like the phone).
     */
    suspend fun catalogFor(contentId: String?, contentType: String?): Pair<String?, Boolean?> {
        val id = contentId?.trim().orEmpty()
        if (id.isEmpty()) return null to null
        catalogCache[id]?.let { return it }
        listOf("anilist:", "mal:", "kitsu:").firstOrNull { id.startsWith(it) }?.let { prefix ->
            val n = id.removePrefix(prefix).substringBefore(':').takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                ?: return null to null
            // Adult from AniList (anilist / mal) or Kitsu; null when they can't be reached (→ unverified, retried later).
            val adult = runCatching { animeAdult(prefix.removeSuffix(":"), n) }.getOrNull()
            return ("$prefix$n" to adult).also { if (adult != null) catalogCache[id] = it }
        }
        val movie = contentType == "movie"
        val result = runCatching {
            when {
                id.startsWith("tmdb:") -> {
                    val n = id.removePrefix("tmdb:").substringBefore(':')
                    val o = tmdb("${if (movie) "movie" else "tv"}/$n")
                    "tmdb:${if (movie) "movie" else "tv"}:$n" to o.optBoolean("adult", false)
                }
                id.startsWith("tt") -> {
                    val o = tmdb("find/${id.substringBefore(':')}", "external_source=imdb_id")
                    val m = o.optJSONArray("movie_results")?.optJSONObject(0)
                    val t = o.optJSONArray("tv_results")?.optJSONObject(0)
                    val hit = if (movie) m ?: t else t ?: m
                    val isMovie = hit === m
                    if (hit == null) ("imdb:${id.substringBefore(':')}" to null)
                    else "tmdb:${if (isMovie) "movie" else "tv"}:${hit.optInt("id")}" to hit.optBoolean("adult", false)
                }
                else -> null to null
            }
        }.getOrDefault(null to null)
        if (result.first != null) catalogCache[id] = result
        return result
    }

    /** Same lookup as the phone's AnimeAdultCheck: AniList isAdult (anilist id or MAL id), Kitsu nsfw. */
    private suspend fun animeAdult(source: String, n: String): Boolean? = withContext(Dispatchers.IO) {
        when (source) {
            "anilist", "mal" -> {
                val query = if (source == "anilist") "query(\$id:Int){Media(id:\$id){isAdult}}"
                else "query(\$id:Int){Media(idMal:\$id,type:ANIME){isAdult}}"
                val body = JSONObject().put("query", query).put("variables", JSONObject().put("id", n.toInt())).toString()
                val c = URL("https://graphql.anilist.co").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Accept", "application/json")
                try {
                    c.outputStream.use { it.write(body.toByteArray()) }
                    val media = JSONObject(c.inputStream.bufferedReader().readText()).optJSONObject("data")?.optJSONObject("Media")
                    if (media == null || !media.has("isAdult") || media.isNull("isAdult")) null else media.getBoolean("isAdult")
                } finally { c.disconnect() }
            }
            "kitsu" -> {
                val c = URL("https://kitsu.io/api/edge/anime/$n").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/vnd.api+json")
                try {
                    val attrs = JSONObject(c.inputStream.bufferedReader().readText()).optJSONObject("data")?.optJSONObject("attributes")
                    if (attrs == null || !attrs.has("nsfw") || attrs.isNull("nsfw")) null else attrs.getBoolean("nsfw")
                } finally { c.disconnect() }
            }
            else -> null
        }
    }

    private suspend fun tmdb(path: String, extra: String = ""): JSONObject = withContext(Dispatchers.IO) {
        val c = URL("https://api.themoviedb.org/3/$path?api_key=${BuildConfig.TMDB_API_KEY}${if (extra.isNotEmpty()) "&$extra" else ""}")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try { JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }
}

/**
 * Player: a small glass pill while in a Watch Together party — who's here and the sync status (In sync, Synchronizing,
 * N s behind, can't sync this source). It stays up while controls show, or when something needs attention. Reactions
 * from friends float up for a few seconds. Not focusable; the party is managed from Social.
 */
@androidx.compose.runtime.Composable
fun MugiPartyStatusPill(controlsVisible: Boolean, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val session by MugiWatchTogether.attachedSession.collectAsState()
    val s = session ?: return
    val view by s.view.collectAsState()
    val es = com.nuvio.tv.fenrir.SpanishApp.enabled || com.nuvio.tv.fenrir.FenrirSpanishMode.enabled.value
    val status = when {
        !view.connected -> if (es) "Reconectando…" else "Reconnecting…"
        view.syncStatus == com.mugiverse.community.party.SyncStatus.UnsupportedSource ->
            if (es) "Esta fuente no se puede sincronizar" else "This source can't be synced"
        view.waitingForHost -> if (es) "Esperando el video del anfitrión" else "Waiting for the host's video"
        (view.behindMs ?: 0L) > 1500 -> (if (es) "Atrasado " else "Behind ") + "${(view.behindMs ?: 0L) / 1000}s"
        else -> when (view.syncStatus) {
            com.mugiverse.community.party.SyncStatus.InSync -> if (es) "Sincronizado" else "In sync"
            com.mugiverse.community.party.SyncStatus.Buffering -> if (es) "Cargando" else "Buffering"
            com.mugiverse.community.party.SyncStatus.DifferentVersion -> if (es) "Otra versión" else "Different version"
            com.mugiverse.community.party.SyncStatus.TimingUncertain -> if (es) "Tiempo incierto" else "Timing uncertain"
            else -> if (es) "Sincronizando…" else "Synchronizing…"
        }
    }
    val attention = view.syncStatus != com.mugiverse.community.party.SyncStatus.InSync || !view.connected || view.waitingForHost
    val recent = view.reactions.takeLast(3)
    androidx.compose.foundation.layout.Column(modifier, horizontalAlignment = androidx.compose.ui.Alignment.End) {
        if (controlsVisible || attention) {
            val shape = androidx.compose.foundation.shape.CircleShape
            androidx.compose.foundation.layout.Row(
                with(com.nuvio.tv.fenrir.MugiDesign) { androidx.compose.ui.Modifier.mugiGlass(shape) }
                    .then(androidx.compose.ui.Modifier.padding(horizontal = 14.dp, vertical = 7.dp)),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.padding(end = 8.dp).size(8.dp).background(
                        if (attention) com.nuvio.tv.fenrir.MugiDesign.Gold else com.nuvio.tv.fenrir.MugiDesign.Success, shape,
                    ),
                )
                val people = view.presence.size.coerceAtLeast(1)
                androidx.tv.material3.Text(
                    (if (es) "Viendo juntos · " else "Watching together · ") + "$people · $status",
                    fontSize = 12.sp, color = com.nuvio.tv.fenrir.MugiDesign.Text, maxLines = 1,
                )
            }
        }
        recent.forEach { r ->
            androidx.tv.material3.Text(r.emoji, fontSize = 30.sp, modifier = androidx.compose.ui.Modifier.padding(top = 6.dp, end = 10.dp))
        }
    }
}
