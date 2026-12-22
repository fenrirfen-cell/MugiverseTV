package com.nuvio.tv.fenrir.assistant

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.SpanishApp
import com.nuvio.tv.ui.navigation.Screen
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/**
 * MugiVerse TV voice assistant (Phase 2). Same commands as the phone ("play", "resume", "next episode",
 * "latest episode", language, dub/sub, quality, size, "from <source>"); plain rules, no AI service.
 * It finds the title (Continue watching first, then TMDB), works out the episode, shows what it understood,
 * then opens the link list with the assistant's choice: the best matching link starts on its own.
 */
object MugiAssistant {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun progress(): WatchProgressRepository
        fun meta(): MetaRepository
        fun addons(): AddonRepository
    }

    /** One thing to play. */
    data class Target(
        val title: String,
        val type: String,          // "movie" | "series"
        val contentId: String,     // imdb id when known, else tmdb:/kitsu: id
        val videoId: String,       // what the link list asks add-ons for
        val season: Int? = null,
        val episode: Int? = null,
        val episodeName: String? = null,
        val poster: String? = null,
        val backdrop: String? = null,
        val year: String? = null,
        val note: String,          // "Next episode · S1 E4 · Glass Choir"
        val fromStart: Boolean = false,
    )

    data class Candidate(val tmdbId: Int, val isMovie: Boolean, val name: String, val year: String?, val poster: String?, val backdrop: String?, val popularity: Double)

    sealed interface State {
        data object Idle : State
        data class Listening(val words: String, val level: Float = 0f) : State
        data class Working(val heard: String) : State
        data class Ready(val heard: String, val command: AssistantCommand, val target: Target) : State
        data class Choose(val heard: String, val command: AssistantCommand, val options: List<Candidate>) : State
        data class Failed(val heard: String, val message: String) : State
        /** In the player: it was done; [message] says what. */
        data class Done(val message: String) : State
    }

    val state = MutableStateFlow<State>(State.Idle)

    /** Set while a video is open: does a [PlayerCommand] and answers with what happened. */
    val player = MutableStateFlow<((PlayerCommand) -> String)?>(null)

    /** Set when the remote's mic/search key is pressed; the overlay listens for it. */
    val openRequests = MutableStateFlow(0)
    fun requestOpen() { openRequests.value++ }

    /** Handed to the link list (consumed once). */
    data class Request(val command: AssistantCommand, val videoId: String, val at: Long = System.currentTimeMillis())
    @Volatile private var pending: Request? = null
    fun consumeRequest(videoId: String?): Request? {
        val p = pending ?: return null
        pending = null
        val fresh = System.currentTimeMillis() - p.at < 20_000
        return p.takeIf { fresh && (videoId == null || it.videoId == videoId || java.net.URLDecoder.decode(it.videoId, "UTF-8") == videoId) }
    }

    private fun spanish() = SpanishApp.enabled || FenrirSpanishMode.enabled.value
    fun t(en: String, es: String) = if (spanish()) es else en

    // ------------------------------------------------------------------ understanding

    /** Spanish phrasing → the phone parser's English phrasing. */
    private fun normalizeSpanish(raw: String): String {
        var s = " " + raw.lowercase() + " "
        val map = listOf(
            "siguiente episodio de" to "next episode of", "siguiente capítulo de" to "next episode of",
            "próximo episodio de" to "next episode of", "proximo episodio de" to "next episode of",
            "último episodio de" to "latest episode of", "ultimo episodio de" to "latest episode of",
            "nuevo episodio de" to "latest episode of",
            "seguir viendo" to "resume", "continuar" to "resume", "continúa" to "resume", "continua" to "resume",
            "desde el principio" to "from the start", "desde el inicio" to "from the start",
            "temporada" to "season", "episodio" to "episode", "capítulo" to "episode", "capitulo" to "episode",
            "en español" to "in spanish", "en espanol" to "in spanish", "en inglés" to "in english", "en ingles" to "in english",
            "doblado" to "dubbed", "doblada" to "dubbed", "subtitulado" to "subbed", "subtitulada" to "subbed", "con subtítulos" to "subbed",
            "la película" to "movie", "la pelicula" to "movie", "película" to "movie", "pelicula" to "movie",
            "la serie" to "the series",
        )
        map.forEach { (a, b) -> s = s.replace(" $a ", " $b ") }
        s = s.replace(Regex("^\\s*(pon|ponme|reproduce|reproducir|quiero ver|ver|mira|abre)\\b"), " play ")
        return s.trim()
    }

    fun understand(heard: String): AssistantCommand? = AssistantCommandParser.parse(normalizeSpanish(heard))

    // ------------------------------------------------------------------ resolving

    suspend fun resolve(context: Context, heard: String, picked: Candidate? = null): State {
        val deps = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java)
        // "from <source>": installed add-ons, read before parsing.
        val sourceNames = runCatching { withTimeoutOrNull(3000) { deps.addons().getInstalledAddons().first() } }.getOrNull().orEmpty()
            .map { it.displayName.lowercase() }
        AssistantCommandParser.knownSource = { word -> sourceNames.any { it.contains(word) } }
        val command = understand(heard)
            ?: return State.Failed(heard, t("I didn't catch a title. Try \"Play\" and a name.", "No entendí el título. Prueba \"Pon\" y un nombre."))
        if (command.unsupported) return State.Failed(heard, t("I can play, resume, or find the next or latest episode — not recommend yet.", "Puedo poner, continuar o buscar el siguiente o último episodio; aún no recomiendo."))

        // Shared screen: the assistant doesn't know what you've watched either
        val shared = com.nuvio.tv.fenrir.MugiSharedScreen.state.value.hideWatched
        // 1) Continue watching ("resume Petal Signal", "next episode of …")
        if (!shared && picked == null && command.title.isNotBlank()) {
            val progress = runCatching { withTimeoutOrNull(4000) { deps.progress().continueWatching.first() } }.getOrNull().orEmpty()
            val hit = bestProgress(progress, command)
            if (hit != null) {
                fromProgress(deps, hit, command)?.let { return State.Ready(heard, command, it) }
            }
        }
        // "resume" with no title: the last thing watched
        if (picked == null && command.title.isBlank() && command.action == AssistantAction.RESUME) {
            val last = (if (shared) null else runCatching { deps.progress().continueWatching.first() }.getOrNull())?.maxByOrNull { it.lastWatched }
                ?: return State.Failed(heard, t("Nothing to resume yet.", "Aún no hay nada que continuar."))
            fromProgress(deps, last, command)?.let { return State.Ready(heard, command, it) }
        }

        // 2) TMDB
        if (BuildConfig.TMDB_API_KEY.isBlank()) return State.Failed(heard, t("Title search isn't set up in this build.", "La búsqueda no está lista en esta versión."))
        val candidate = picked ?: run {
            val found = searchTmdb(command)
            if (found.isEmpty()) return State.Failed(heard, t("I couldn't find \"${command.title}\".", "No encontré \"${command.title}\"."))
            val top = found.first()
            val exact = found.filter { norm(it.name) == norm(command.title) }
            when {
                exact.size == 1 -> exact.first()
                found.size == 1 -> top
                exact.isEmpty() && found[1].popularity < top.popularity * 0.35 -> top
                else -> return State.Choose(heard, command, (exact.ifEmpty { found }).take(3))
            }
        }
        val target = fromTmdb(candidate, command)
            ?: return State.Failed(heard, t("I found ${candidate.name}, but couldn't work out the episode.", "Encontré ${candidate.name}, pero no el episodio."))
        return State.Ready(heard, command, target)
    }

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun bestProgress(list: List<WatchProgress>, c: AssistantCommand): WatchProgress? {
        val want = norm(c.title)
        if (want.isBlank()) return null
        return list.filter {
            val n = norm(it.name)
            n == want || (want.length >= 4 && (n.startsWith(want) || n.contains(" $want") || want.contains(n) && n.length >= 4))
        }.filter { !(c.wantsMovie && it.contentType != "movie") && !(c.wantsSeries && it.contentType == "movie") }
            .maxByOrNull { it.lastWatched }
    }

    private suspend fun fromProgress(deps: Deps, p: WatchProgress, c: AssistantCommand): Target? {
        val isSeries = p.contentType != "movie"
        if (!isSeries) {
            return Target(p.name, "movie", p.contentId, p.videoId, poster = p.poster, backdrop = p.backdrop,
                note = if (c.fromStart) t("Movie · from the start", "Película · desde el principio") else t("Resume movie", "Continuar película"),
                fromStart = c.fromStart)
        }
        val videos = episodes(deps, p.contentType, p.contentId)
        fun at(s: Int?, e: Int?) = videos.firstOrNull { it.season == s && it.episode == e }
        val (season, episode, label) = when {
            c.season != null && c.episode != null -> Triple(c.season, c.episode, t("Episode", "Episodio"))
            c.action == AssistantAction.LATEST -> {
                val today = java.time.LocalDate.now().toString()
                val latest = videos.filter { (it.season ?: 0) > 0 && (it.released?.take(10) ?: "") <= today }.lastOrNull()
                    ?: return null
                Triple(latest.season, latest.episode, t("Latest episode", "Último episodio"))
            }
            c.action == AssistantAction.NEXT || p.isCompleted() -> {
                val idx = videos.indexOfFirst { it.season == p.season && it.episode == p.episode }
                val next = if (idx >= 0) videos.drop(idx + 1).firstOrNull { (it.season ?: 0) > 0 } else null
                if (next != null) Triple(next.season, next.episode, t("Next episode", "Siguiente episodio"))
                else if (idx < 0 && p.season != null && p.episode != null) Triple(p.season, p.episode!! + 1, t("Next episode", "Siguiente episodio"))
                else return null
            }
            else -> Triple(p.season, p.episode, t("Resume", "Continuar"))
        }
        val v = at(season, episode)
        val videoId = v?.id ?: if (season != null && episode != null) "${p.contentId}:$season:$episode" else p.videoId
        return Target(
            title = p.name, type = p.contentType, contentId = p.contentId, videoId = videoId,
            season = season, episode = episode, episodeName = v?.title ?: p.episodeTitle,
            poster = p.poster, backdrop = p.backdrop,
            note = listOfNotNull(label, if (season != null && episode != null) "S$season E$episode" else null, v?.title?.takeIf { it.isNotBlank() }).joinToString(" · "),
            fromStart = c.fromStart,
        )
    }

    private suspend fun episodes(deps: Deps, type: String, id: String): List<com.nuvio.tv.domain.model.Video> =
        runCatching {
            withTimeoutOrNull(8000) {
                deps.meta().getMetaFromAllAddons(type, id).first { it !is NetworkResult.Loading }
            }
        }.getOrNull().let { (it as? NetworkResult.Success<com.nuvio.tv.domain.model.Meta>)?.data?.videos.orEmpty() }
            .filter { it.season != null && it.episode != null }
            .sortedWith(compareBy({ it.season }, { it.episode }))

    // ------------------------------------------------------------------ TMDB

    private suspend fun tmdbGet(path: String, params: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val lang = if (spanish()) "es-MX" else "en-US"
        val q = (params + mapOf("api_key" to BuildConfig.TMDB_API_KEY, "language" to lang))
            .entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val c = URL("https://api.themoviedb.org/3/$path?$q").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try { JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }

    private suspend fun searchTmdb(c: AssistantCommand): List<Candidate> {
        val kind = when { c.wantsMovie -> "movie"; c.wantsSeries -> "tv"; else -> "multi" }
        val title = c.title.replace(Regex("\\b(19[2-9]\\d|20[0-4]\\d)\\b"), "").trim().ifBlank { c.title }
        val params = buildMap { put("query", title); put("include_adult", "false"); c.year?.let { if (kind == "movie") put("year", it) } }
        val res = runCatching { tmdbGet("search/$kind", params).optJSONArray("results") }.getOrNull() ?: return emptyList()
        return (0 until res.length()).map { res.getJSONObject(it) }.mapNotNull { o ->
            val type = if (kind == "multi") o.optString("media_type") else kind
            if (type != "movie" && type != "tv") return@mapNotNull null
            val movie = type == "movie"
            val name = (if (movie) o.optString("title") else o.optString("name")).ifBlank { return@mapNotNull null }
            val year = (if (movie) o.optString("release_date") else o.optString("first_air_date")).take(4).ifBlank { null }
            if (c.year != null && year != null && kotlin.math.abs(year.toInt() - c.year.toInt()) > 1 && norm(name) != norm(c.title)) return@mapNotNull null
            Candidate(o.optInt("id"), movie, name, year,
                o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w342$it" },
                o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/w780$it" },
                o.optDouble("popularity", 0.0))
        }.sortedByDescending { it.popularity }
    }

    /** Joining a Watch Together party: this exact title / episode, looked up by its public id. */
    suspend fun targetFor(tmdbId: Int, isMovie: Boolean, title: String, season: Int?, episode: Int?): Target? {
        val details = runCatching { tmdbGet(if (isMovie) "movie/$tmdbId" else "tv/$tmdbId", emptyMap()) }.getOrNull()
        fun image(key: String, size: String) = details?.optString(key)?.takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/$size$it" }
        val name = details?.optString(if (isMovie) "title" else "name")?.takeIf { it.isNotBlank() } ?: title
        val candidate = Candidate(tmdbId, isMovie, name, details?.optString(if (isMovie) "release_date" else "first_air_date")?.take(4)?.ifBlank { null },
            image("poster_path", "w342"), image("backdrop_path", "w1280"), 0.0)
        if (!isMovie && (season == null || episode == null)) return null
        return fromTmdb(candidate, AssistantCommand(AssistantAction.PLAY, name, season = season, episode = episode))
    }

    private val art = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** A wide picture for a public title id ("tmdb:tv:1399"), for cards in chats. */
    suspend fun artFor(mediaKey: String): String? {
        art[mediaKey]?.let { return it }
        val parts = mediaKey.split(":")
        val id = parts.getOrNull(2)?.toIntOrNull() ?: return null
        if (parts[0] != "tmdb" || BuildConfig.TMDB_API_KEY.isBlank()) return null
        val o = runCatching { tmdbGet(if (parts[1] == "movie") "movie/$id" else "tv/$id", emptyMap()) }.getOrNull() ?: return null
        val path = listOf("backdrop_path", "poster_path").firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() && it != "null" } } ?: return null
        return "https://image.tmdb.org/t/p/w780$path".also { art[mediaKey] = it }
    }

    /** The quality a link's text says ("2160p", "1080p" …), or null. */
    fun qualityOf(text: String): String? = when {
        Regex("2160p|\\b4k\\b|\\buhd\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "2160p"
        Regex("1440p", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "1440p"
        Regex("1080[pi]", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "1080p"
        Regex("720p", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "720p"
        Regex("480p", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "480p"
        else -> null
    }

    private suspend fun fromTmdb(cand: Candidate, c: AssistantCommand): Target? {
        val path = if (cand.isMovie) "movie/${cand.tmdbId}" else "tv/${cand.tmdbId}"
        val details = runCatching { tmdbGet(path, mapOf("append_to_response" to "external_ids")) }.getOrNull() ?: return null
        val imdb = (details.optJSONObject("external_ids")?.optString("imdb_id") ?: details.optString("imdb_id"))
            .takeIf { it.startsWith("tt") }
        val contentId = imdb ?: "tmdb:${cand.tmdbId}"
        if (cand.isMovie) {
            return Target(cand.name, "movie", contentId, contentId, poster = cand.poster, backdrop = cand.backdrop, year = cand.year,
                note = listOfNotNull(t("Movie", "Película"), cand.year).joinToString(" · "), fromStart = c.fromStart)
        }
        val (season, episode, label) = when {
            c.season != null && c.episode != null -> Triple(c.season, c.episode, t("Episode", "Episodio"))
            c.season != null -> Triple(c.season, 1, t("Season start", "Inicio de temporada"))
            c.episode != null -> Triple(1, c.episode, t("Episode", "Episodio"))
            c.action == AssistantAction.LATEST -> {
                val last = details.optJSONObject("last_episode_to_air") ?: return null
                Triple(last.optInt("season_number"), last.optInt("episode_number"), t("Latest episode", "Último episodio"))
            }
            else -> Triple(1, 1, t("First episode", "Primer episodio"))
        }
        val epName = runCatching { tmdbGet("tv/${cand.tmdbId}/season/$season/episode/$episode", emptyMap()).optString("name") }.getOrNull()?.ifBlank { null }
        return Target(cand.name, "series", contentId, "$contentId:$season:$episode", season, episode, epName,
            cand.poster, cand.backdrop, cand.year,
            note = listOfNotNull(label, "S$season E$episode", epName).joinToString(" · "), fromStart = c.fromStart)
    }

    // ------------------------------------------------------------------ playing

    /** The link list route for [target]; the link list then starts the best match on its own. */
    fun routeFor(target: Target, command: AssistantCommand): String {
        pending = Request(command, target.videoId)
        val lang = command.language?.takeIf { it != "any" }
        return Screen.Stream.createRoute(
            videoId = target.videoId,
            contentType = target.type,
            title = target.title,
            poster = target.poster,
            backdrop = target.backdrop,
            season = target.season,
            episode = target.episode,
            episodeName = target.episodeName,
            year = target.year,
            contentId = target.contentId,
            contentName = target.title,
            startFromBeginning = target.fromStart,
            contentLanguage = lang,
        )
    }

    /**
     * Orders links so the best match for the spoken request comes first:
     * source asked for, language / dub / sub, quality order, size limit, cached, HDR.
     */
    fun rank(streams: List<Stream>, r: Request): List<Stream> {
        val c = r.command
        val qualityOrder = listOfNotNull(c.qualityFirst) + listOf("1080p", "2160p", "720p", "480p").filter { it != c.qualityFirst }
        val langWords = mapOf(
            "es" to listOf("spanish", "español", "espanol", "latino", "castellano", "spa", "lat", "🇪🇸", "🇲🇽"),
            "en" to listOf("english", "eng", "🇬🇧", "🇺🇸"),
            "fr" to listOf("french", "français", "francais", "vf", "🇫🇷"),
            "de" to listOf("german", "deutsch", "🇩🇪"), "it" to listOf("italian", "ita", "🇮🇹"),
            "pt" to listOf("portuguese", "português", "dublado", "🇧🇷", "🇵🇹"), "ja" to listOf("japanese", "jpn", "🇯🇵"),
            "ko" to listOf("korean", "kor", "🇰🇷"),
        )
        fun text(s: Stream) = listOfNotNull(s.name, s.title, s.description, s.addonName, s.pluginSourceName).joinToString(" ").lowercase()
        fun quality(t: String) = when {
            Regex("2160p|\\b4k\\b|uhd").containsMatchIn(t) -> "2160p"
            "1080" in t -> "1080p"; "720" in t -> "720p"; Regex("480p|\\bsd\\b").containsMatchIn(t) -> "480p"
            else -> null
        }
        fun sizeGb(t: String): Double? = Regex("(\\d+(?:[.,]\\d+)?)\\s*(gb|gib|mb|mib)").find(t)?.let {
            val v = it.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            if (it.groupValues[2].startsWith("m")) v / 1024 else v
        }
        fun score(s: Stream): Int {
            val t = text(s)
            var p = 0
            c.addonHint?.let { if (it in s.addonName.lowercase() || it in (s.pluginSourceName ?: "").lowercase()) p += 1000 }
            c.language?.takeIf { it != "any" }?.let { code ->
                if (langWords[code].orEmpty().any { it in t }) p += 400
                else if (code != "en" && langWords.values.flatten().any { it in t }) p -= 150
            }
            when (c.audio) {
                AssistantAudio.DUB -> if (Regex("\\bdub|dual|multi").containsMatchIn(t)) p += 120
                AssistantAudio.SUB -> if (Regex("\\bsub").containsMatchIn(t)) p += 120
                else -> Unit
            }
            val q = quality(t)
            p += if (q == null) 20 else (qualityOrder.size - qualityOrder.indexOf(q)).coerceAtLeast(0) * 50
            c.maxSizeGb?.let { max -> sizeGb(t)?.let { if (it > max) p -= 600 } }
            if (c.cachedOnly != false && Regex("\\[(rd|ad|pm|tb|dl|ed)\\+]|⚡|cached|instant").containsMatchIn(t)) p += 80
            if (c.avoidHdr == true && Regex("\\bhdr|dolby vision|\\bdv\\b").containsMatchIn(t)) p -= 200
            if (c.avoidHdr == false && Regex("\\bhdr|dolby vision").containsMatchIn(t)) p += 40
            return p
        }
        return streams.withIndex().sortedWith(compareByDescending<IndexedValue<Stream>> { score(it.value) }.thenBy { it.index }).map { it.value }
    }
}
