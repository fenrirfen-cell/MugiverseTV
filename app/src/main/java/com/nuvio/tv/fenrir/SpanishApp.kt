package com.nuvio.tv.fenrir

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.LocaleCache
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * "MugiVerse TV Español": a separate, Spanish-only app built from the same code
 * (Gradle property mugiverseSpanish=true, app id com.fenrirread.tv.es).
 *
 * Modo español is always on and can't be turned off: the app, show info, audio and
 * subtitles are Spanish, and only Spanish links are shown. Mixed-language households
 * use the main app with Personal Audio instead (work plan, Phase 4).
 */
object SpanishApp {
    val enabled: Boolean get() = BuildConfig.MUGIVERSE_SPANISH

    private const val SPANISH = "es"

    /**
     * Release tags the in-app updater may install. Main app: "fenrirtv-..." or "mugiversetv-...";
     * Spanish app: "mugiversetv-es-..." only. Each app never picks up the other's APK.
     */
    fun isOwnRelease(tag: String): Boolean =
        if (enabled) tag.startsWith("mugiversetv-es-")
        else !tag.startsWith("mugiversetv-es-") && (tag.startsWith("mugiversetv-") || tag.startsWith("fenrirtv-"))
    private const val KEY_DEFAULTS_DONE = "spanish_app_defaults_done"

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Settings {
        fun playerSettings(): PlayerSettingsDataStore
        fun tmdbSettings(): TmdbSettingsDataStore
    }

    /** Called from FenrirSpanishMode.init at app start (before any screen opens). */
    fun applyAtStart(context: Context) {
        if (!enabled) return
        val app = context.applicationContext
        // App language: always Spanish, set before the first Activity reads it.
        app.getSharedPreferences("app_locale", Context.MODE_PRIVATE).edit().putString("locale_tag", SPANISH).apply()
        LocaleCache.localeTag = SPANISH
        // Show info, audio and subtitles in Spanish: once, so later tweaks (e.g. es-419 vs es-ES) stick.
        val prefs = FenrirSpanishMode.prefs(app)
        if (prefs.getBoolean(KEY_DEFAULTS_DONE, false)) return
        val settings = EntryPointAccessors.fromApplication(app, Settings::class.java)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { settings.tmdbSettings().setLanguage(SPANISH) }
            runCatching { settings.playerSettings().setPreferredAudioLanguage(SPANISH) }
            runCatching { settings.playerSettings().setSubtitlePreferredLanguage(SPANISH) }
            prefs.edit().putBoolean(KEY_DEFAULTS_DONE, true).apply()
        }
    }
}
