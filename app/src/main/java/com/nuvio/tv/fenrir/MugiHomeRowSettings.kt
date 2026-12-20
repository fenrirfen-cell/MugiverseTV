package com.nuvio.tv.fenrir

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * MugiVerse Home rows on or off (Settings > Layout > Home content). Nuvio's own row organizer
 * hides and pins your add-on rows; these four rows aren't add-on catalogs, so they get switches
 * here. All on by default. Device-wide.
 */
object MugiHomeRowSettings {
    private const val PREFS = "mugiverse_home_rows"

    enum class HomeRowKind(val key: String, val en: String, val es: String, val enSub: String, val esSub: String) {
        TOP10(MugiTop10.CATALOG_ID, "Top 10", "Top 10", "TMDB's trending shows this week", "Las series en tendencia esta semana (TMDB)"),
        COMING_UP(MugiFollow.CATALOG_ID, "Coming up", "Próximamente", "New and upcoming for what you follow", "Lo nuevo y lo próximo de lo que sigues"),
        FOR_YOU(MugiForYou.CATALOG_ID, "For you", "Para ti", "Titles like what you watched", "Títulos como los que viste"),
        REDISCOVER(MugiRediscover.CATALOG_ID, "Rediscover", "Redescubre", "Unfinished and saved titles you set aside", "Lo que dejaste a medias o guardaste"),
    }

    private val state = MutableStateFlow<Set<String>?>(null) // hidden catalog ids

    fun hidden(context: Context): Set<String> =
        state.value ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("hidden", emptySet()).orEmpty().toSet().also { state.value = it }

    fun setShown(context: Context, kind: HomeRowKind, shown: Boolean) {
        val next = if (shown) hidden(context) - kind.key else hidden(context) + kind.key
        state.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("hidden", next).apply()
    }

    @Composable
    fun Toggles() {
        val context = LocalContext.current
        remember { hidden(context) }
        val hidden by state.collectAsState()
        val spanish = SpanishApp.enabled || FenrirSpanishMode.enabled.value
        HomeRowKind.entries.forEach { kind ->
            val shown = kind.key !in hidden.orEmpty()
            SettingsToggleRow(
                title = (if (spanish) "Fila: " else "Row: ") + if (spanish) kind.es else kind.en,
                subtitle = if (spanish) kind.esSub else kind.enSub,
                checked = shown,
                onToggle = { setShown(context, kind, !shown) },
            )
        }
    }
}
