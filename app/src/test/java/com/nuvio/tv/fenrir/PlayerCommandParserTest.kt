package com.nuvio.tv.fenrir

import com.nuvio.tv.fenrir.assistant.PlayerCommand
import com.nuvio.tv.fenrir.assistant.PlayerCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PlayerCommandParserTest {
    private fun check(expected: PlayerCommand?, vararg said: String) = said.forEach { assertEquals(it, expected, PlayerCommandParser.parse(it)) }

    @Test fun moving() {
        check(PlayerCommand.SeekBy(-30), "Go back 30 seconds", "go back thirty seconds", "rewind 30", "Atrás 30 segundos", "regresa treinta segundos", "go back half a minute")
        check(PlayerCommand.SeekBy(-10), "go back", "go back a little bit", "regresa un poco")
        check(PlayerCommand.SeekBy(120), "skip 2 minutes", "fast forward two minutes", "adelanta dos minutos")
        check(PlayerCommand.SeekBy(60), "go forward a minute", "adelanta un minuto")
        check(PlayerCommand.SeekBy(25), "skip ahead twenty five seconds")
        check(PlayerCommand.SeekTo(1200), "go to 20 minutes", "go to minute 20", "ve al minuto 20", "jump to twenty minutes")
        check(PlayerCommand.SeekTo(3900), "go to 1 hour and 5 minutes", "ve hasta 1 hora y 5 minutos")
        check(PlayerCommand.SeekTo(0), "start over", "from the beginning", "desde el principio")
    }

    @Test fun simple() {
        check(PlayerCommand.Pause, "Pause", "pausa", "stop please")
        check(PlayerCommand.Play, "play", "resume", "continúa")
        check(PlayerCommand.Next, "Next episode", "play the next episode", "siguiente episodio", "el próximo episodio")
        check(PlayerCommand.SkipIntro, "skip intro", "skip the intro", "salta la intro", "skip the recap")
    }

    @Test fun subtitlesAndAudio() {
        check(PlayerCommand.Subtitles(true, "es"), "Spanish subtitles", "subtitles in Spanish", "turn on Spanish subtitles please", "subtítulos en español", "pon subtítulos en español")
        check(PlayerCommand.Subtitles(true), "subtitles", "turn on subtitles", "turn on the captions", "activa los subtítulos")
        check(PlayerCommand.Subtitles(false), "subtitles off", "turn off the subtitles", "no subtitles", "quita los subtítulos")
        check(PlayerCommand.Audio("en"), "English audio", "switch to English", "change the language to English", "audio en inglés", "ponlo en inglés", "cambia a inglés")
    }

    @Test fun titlesAreLeftToTheAssistant() {
        check(null, "", "play Back to the Future", "resume Petal Signal", "next episode of Harbor Lights", "Harbor Lights in Spanish", "play Night Shift in English",
            "the English Patient", "back to school", "skip beat", "go to the mountain", "the long pass")
    }

    @Test fun tracks() {
        assertTrue(PlayerCommandParser.matches("es", "spa", null))
        assertTrue(PlayerCommandParser.matches("es", "es-419", "Track 2"))
        assertTrue(PlayerCommandParser.matches("es", null, "Español (Latino)"))
        assertTrue(PlayerCommandParser.matches("en", "und", "English 5.1"))
        assertFalse(PlayerCommandParser.matches("en", "ja", "English signs"))
        assertFalse(PlayerCommandParser.matches("es", null, "Track 2"))
    }

    @Test fun sharedScreenLasts() {
        fun at(day: Int, hour: Int) = Calendar.getInstance().apply { clear(); set(2026, 11, day, hour, 0) }.timeInMillis
        assertEquals(0L, MugiSharedScreen.Keep.UNTIL_OFF.until(at(21, 20)))
        assertEquals(at(21, 23), MugiSharedScreen.Keep.THREE_HOURS.until(at(21, 20)))
        assertEquals(at(22, 5), MugiSharedScreen.Keep.TOMORROW.until(at(21, 20)))
        assertEquals(at(22, 5), MugiSharedScreen.Keep.TOMORROW.until(at(22, 1)))
    }
}
