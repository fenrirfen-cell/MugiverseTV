package com.nuvio.tv.fenrir.assistant

import java.text.Normalizer

/** What you can say to the video that's playing ("go back 30 seconds", "Spanish subtitles", "next episode"). */
sealed interface PlayerCommand {
    data object Play : PlayerCommand
    data object Pause : PlayerCommand
    data object Next : PlayerCommand
    data object SkipIntro : PlayerCommand
    data class SeekBy(val seconds: Int) : PlayerCommand
    data class SeekTo(val seconds: Int) : PlayerCommand
    /** [on] false turns them off; [language] null keeps the last one used. */
    data class Subtitles(val on: Boolean, val language: String? = null) : PlayerCommand
    data class Audio(val language: String) : PlayerCommand
}

/**
 * English and Spanish, plain rules. Every word has to fit the command, so a title with one of these words in it
 * ("Play Back to the Future", "Pause") still goes to the normal assistant. Pure; unit-tested.
 */
object PlayerCommandParser {
    private val back = setOf("back", "backward", "backwards", "rewind", "atras", "regresa", "retrocede", "rebobina", "vuelve")
    private val forward = setOf("forward", "ahead", "skip", "adelante", "adelanta", "avanza", "salta")
    private val goTo = setOf("to", "al", "hasta")
    private val subtitleWords = setOf("subtitle", "subtitles", "subs", "sub", "captions", "caption", "subtitulo", "subtitulos")
    private val audioWords = setOf("audio", "sound", "voices", "language", "idioma", "voces", "sonido", "doblaje")
    private val offWords = setOf("off", "no", "without", "remove", "hide", "disable", "quita", "sin", "apaga", "oculta", "desactiva")
    private val introWords = setOf("intro", "opening", "recap", "resumen")
    private val filler = setOf(
        "please", "the", "a", "an", "go", "jump", "move", "fast", "for", "me", "it", "this", "that", "in", "with", "and", "turn", "on", "put", "show", "use", "set",
        "switch", "change", "some", "by", "now", "can", "you", "enable", "hey", "mugiverse", "track", "version", "play", "want", "i",
        "por", "favor", "el", "la", "los", "las", "un", "una", "en", "con", "y", "pon", "ponme", "ponlo", "ponla", "activa", "muestra", "usa", "cambia", "ve", "ir", "hacia", "de", "del", "quiero",
    )
    private val units = mapOf(
        "second" to 1, "seconds" to 1, "sec" to 1, "secs" to 1, "segundo" to 1, "segundos" to 1, "s" to 1,
        "minute" to 60, "minutes" to 60, "min" to 60, "mins" to 60, "minuto" to 60, "minutos" to 60,
        "hour" to 3600, "hours" to 3600, "hora" to 3600, "horas" to 3600,
    )
    private val numbers = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "ninety" to 90,
        "uno" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10,
        "quince" to 15, "veinte" to 20, "treinta" to 30, "cuarenta" to 40, "cincuenta" to 50, "sesenta" to 60, "noventa" to 90,
    )
    private val languages = mapOf(
        "english" to "en", "ingles" to "en", "spanish" to "es", "espanol" to "es", "latino" to "es", "castellano" to "es",
        "french" to "fr", "frances" to "fr", "german" to "de", "aleman" to "de", "italian" to "it", "italiano" to "it",
        "portuguese" to "pt", "portugues" to "pt", "japanese" to "ja", "japones" to "ja", "korean" to "ko", "coreano" to "ko",
        "chinese" to "zh", "chino" to "zh", "mandarin" to "zh", "arabic" to "ar", "arabe" to "ar", "hindi" to "hi",
        "russian" to "ru", "ruso" to "ru", "turkish" to "tr", "turco" to "tr", "dutch" to "nl", "polish" to "pl",
    )
    private val whole = mapOf<String, PlayerCommand>(
        "pause" to PlayerCommand.Pause, "pause it" to PlayerCommand.Pause, "stop" to PlayerCommand.Pause, "wait" to PlayerCommand.Pause,
        "pausa" to PlayerCommand.Pause, "pausalo" to PlayerCommand.Pause, "para" to PlayerCommand.Pause, "espera" to PlayerCommand.Pause,
        "play" to PlayerCommand.Play, "resume" to PlayerCommand.Play, "continue" to PlayerCommand.Play, "keep playing" to PlayerCommand.Play,
        "reproduce" to PlayerCommand.Play, "continua" to PlayerCommand.Play, "continuar" to PlayerCommand.Play, "sigue" to PlayerCommand.Play,
        "next" to PlayerCommand.Next, "next episode" to PlayerCommand.Next, "play next episode" to PlayerCommand.Next, "next one" to PlayerCommand.Next,
        "siguiente" to PlayerCommand.Next, "siguiente episodio" to PlayerCommand.Next, "proximo episodio" to PlayerCommand.Next, "siguiente capitulo" to PlayerCommand.Next,
        "start over" to PlayerCommand.SeekTo(0), "from beginning" to PlayerCommand.SeekTo(0), "from start" to PlayerCommand.SeekTo(0), "restart" to PlayerCommand.SeekTo(0),
        "desde principio" to PlayerCommand.SeekTo(0), "desde inicio" to PlayerCommand.SeekTo(0), "empieza de nuevo" to PlayerCommand.SeekTo(0),
    )

    fun parse(heard: String): PlayerCommand? {
        val words = Normalizer.normalize(heard.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("(\\d)([a-z])"), "$1 $2").replace(Regex("[^a-z0-9 ]"), " ").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val polite = setOf("please", "por", "favor", "the", "el", "la", "al", "hey", "mugiverse")
        whole[words.filter { it !in polite }.joinToString(" ")]?.let { return it }

        /** Only words this command knows. */
        fun only(vararg sets: Set<String>) = words.all { w -> w in filler || sets.any { w in it } }
        val language = words.mapNotNull { languages[it] }.distinct().singleOrNull()

        if (words.any { it in subtitleWords }) {
            if (!only(subtitleWords, languages.keys, offWords)) return null
            // "no English subtitles" is off too
            return if (words.any { it in offWords }) PlayerCommand.Subtitles(false) else PlayerCommand.Subtitles(true, language)
        }
        if (words.any { it in introWords }) return if (words.any { it in forward } && only(introWords, forward)) PlayerCommand.SkipIntro else null
        if (language != null) {
            // "Spanish audio", "switch to English", "ponlo en español"
            val asked = words.any { it in audioWords } || words.first() in setOf("switch", "change", "cambia", "ponlo", "ponla", "pon", "in", "en")
            return if (asked && only(audioWords, languages.keys, setOf("to", "a", "al"))) PlayerCommand.Audio(language) else null
        }

        val seconds = seconds(words)
        val known = units.keys + numbers.keys + setOf("half", "medio", "media", "bit", "little", "poco")
        if (!words.all { it in filler || it in back || it in forward || it in goTo || it in known || it.toIntOrNull() != null }) return null
        if (words.any { it in goTo }) return seconds?.let { PlayerCommand.SeekTo(it) }
        if (words.any { it in back }) return PlayerCommand.SeekBy(-(seconds ?: 10))
        if (words.any { it in forward }) return PlayerCommand.SeekBy(seconds ?: 10)
        return null
    }

    /** "1 hour 5 minutes", "a minute and a half" is not known, "half a minute", "minute 20", "30" (seconds). */
    private fun seconds(words: List<String>): Int? {
        fun number(w: String) = w.toIntOrNull() ?: numbers[w]
        var total = 0
        var found = false
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val n = number(w)
            // "twenty five"
            val n2 = if (n != null && n >= 20 && n % 10 == 0 && w.toIntOrNull() == null) words.getOrNull(i + 1)?.let { numbers[it] }?.takeIf { it < 10 } else null
            val value = if (n != null) n + (n2 ?: 0) else null
            val next = i + if (n2 != null) 2 else 1
            val unit = units[w]
            when {
                value != null && units[words.getOrNull(next)] != null -> { total += value * units.getValue(words[next]); found = true; i = next + 1 }
                value != null && words.size == next || value != null && total == 0 && !found -> { total += value; found = true; i = next }
                // "minute 20", "minuto 20"
                unit != null && words.getOrNull(i + 1)?.let(::number) != null -> { total += unit * number(words[i + 1])!!; found = true; i += 2 }
                // "a minute", "half a minute", "medio minuto"
                unit != null -> {
                    val half = words.take(i).takeLast(2).any { it == "half" || it == "medio" || it == "media" }
                    total += if (half) unit / 2 else unit
                    found = true
                    i++
                }
                else -> i++
            }
        }
        return total.takeIf { found && it in 0..36_000 }
    }

    /** Does a track in [trackLanguage] ("es", "spa", "es-419") or called [name] speak [language] ("es")? */
    fun matches(language: String, trackLanguage: String?, name: String?): Boolean {
        val code = trackLanguage?.lowercase()?.substringBefore('-')?.substringBefore('_').orEmpty()
        if (code == language || code in iso3[language].orEmpty()) return true
        if (code.isNotEmpty() && code != "und" && code.length <= 3) return false
        val text = " " + Normalizer.normalize(name.orEmpty().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z]+"), " ") + " "
        return languages.any { (word, l) -> l == language && " $word " in text }
    }

    private val iso3 = mapOf(
        "en" to setOf("eng"), "es" to setOf("spa", "esp"), "fr" to setOf("fre", "fra"), "de" to setOf("ger", "deu"), "it" to setOf("ita"),
        "pt" to setOf("por", "pob"), "ja" to setOf("jpn"), "ko" to setOf("kor"), "zh" to setOf("chi", "zho"), "ar" to setOf("ara"),
        "hi" to setOf("hin"), "ru" to setOf("rus"), "tr" to setOf("tur"), "nl" to setOf("dut", "nld"), "pl" to setOf("pol"),
    )
}
