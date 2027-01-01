package com.nuvio.tv.fenrir.home

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val TAG = "MugiHome"

/** A real permission the TV asks about; the SDK just leaves out its name. */
internal const val READ_TV_LISTINGS = "android.permission.READ_TV_LISTINGS"

internal enum class AppGroup { WATCH, MUSIC, GAMES, TOOLS }

@Immutable
internal data class HomeApp(
    val pkg: String,
    val name: String,
    val icon: ImageBitmap,
    val tint: Color,
    val group: AppGroup,
    val system: Boolean,
)

/** What an app last had open, when that app shares it with the TV. */
@Immutable
internal data class LastWatched(
    val title: String,
    val detail: String?,
    val art: String?,
    val progress: Float?,
    val intentUri: String?,
    val at: Long,
)

@Immutable
internal data class TvPort(val id: String, val name: String)

/** The launcher's own choices. Kept apart from every other setting of the app. */
internal class HomePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("mugi_home", Context.MODE_PRIVATE)

    var pinned: List<String>?
        get() = prefs.getString("pinned", null)?.split('\n')?.filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("pinned", v?.joinToString("\n")).apply()

    var hidden: Set<String>
        get() = prefs.getStringSet("hidden", null)?.toSet().orEmpty()
        set(v) = prefs.edit().putStringSet("hidden", v.toSet()).apply()

    var welcomed: Boolean
        get() = prefs.getBoolean("welcomed", false)
        set(v) = prefs.edit().putBoolean("welcomed", v).apply()

    /** The Home button helper only acts while this is on, so "switch back" really switches back. */
    var takeHome: Boolean
        get() = prefs.getBoolean("take_home", true)
        set(v) = prefs.edit().putBoolean("take_home", v).apply()

    /** When the sleep timer ends (wall clock), 0 = off. */
    var sleepAt: Long
        get() = prefs.getLong("sleep_at", 0L)
        set(v) = prefs.edit().putLong("sleep_at", v).apply()
}

internal object HomeApps {
    private val music = listOf("spotify", "music", "tidal", "deezer", "pandora", "podcast", "radio", "soundcloud", "tunein", "iheart")
    private val games = listOf("geforcenow", "steamlink", "retroarch", "xbox", "moonlight", "limelight", "gamepass", "emulator", "ppsspp", "games")
    private val watch = listOf(
        "youtube", "netflix", "amazonvideo", "primevideo", "plex", "disney", "hulu", "hbo", "wbd.stream", "max",
        "jellyfin", "emby", "twitch", "crunchyroll", "peacock", "paramount", "cbs", "apple.atve", "tubi", "pluto",
        "stremio", "nuvio", "fenrirread", "kodi", "vlc", "videolan", "vudu", "fandango", "roku", "sling", "fubo",
        "espn", "starz", "showtime", "discovery", "bbc", "itv", "dazn", "viki", "rakuten", "smarttube", "mubi",
    )
    private val tools = listOf(
        "com.android.vending", "settings", "file", "browser", "chrome", "downloader", "photos", "vpn", "launcher",
        "cleaner", "speedtest", "calculator", "keyboard", "remote", "tools", "manager", "aftvnews",
    )

    suspend fun load(context: Context): List<HomeApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        fun query(category: String): List<ResolveInfo> =
            runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0) }.getOrDefault(emptyList())
        val tv = query(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val tvPackages = tv.mapTo(HashSet()) { it.activityInfo.packageName }
        (tv + query(Intent.CATEGORY_LAUNCHER))
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != context.packageName }
            .mapNotNull { info ->
                runCatching {
                    val app = info.activityInfo.applicationInfo
                    val bitmap = info.loadIcon(pm).toBitmap(144, 144)
                    val system = app.flags and ApplicationInfo.FLAG_SYSTEM != 0
                    HomeApp(
                        pkg = app.packageName,
                        name = info.loadLabel(pm).toString().ifBlank { app.packageName },
                        icon = bitmap.asImageBitmap(),
                        tint = tint(bitmap),
                        group = group(app, system, app.packageName in tvPackages),
                        system = system,
                    )
                }.onFailure { Log.w(TAG, "Skipped an app", it) }.getOrNull()
            }
            .sortedWith(compareBy({ rank(it.pkg) }, { it.name.lowercase() }))
    }

    private fun rank(pkg: String): Int = watch.indexOfFirst { pkg.contains(it, ignoreCase = true) }.let { if (it < 0) 999 else it }

    private fun group(app: ApplicationInfo, system: Boolean, forTv: Boolean): AppGroup {
        val pkg = app.packageName.lowercase()
        if (Build.VERSION.SDK_INT >= 26) when (app.category) {
            ApplicationInfo.CATEGORY_GAME -> return AppGroup.GAMES
            ApplicationInfo.CATEGORY_AUDIO -> return AppGroup.MUSIC
        }
        return when {
            music.any { it in pkg } -> AppGroup.MUSIC
            games.any { it in pkg } -> AppGroup.GAMES
            watch.any { it in pkg } -> AppGroup.WATCH
            tools.any { it in pkg } || system || !forTv -> AppGroup.TOOLS
            else -> AppGroup.WATCH
        }
    }

    /** The icon's own colour, kept dark enough for white text. */
    private fun tint(icon: Bitmap): Color {
        val small = Bitmap.createScaledBitmap(icon, 16, 16, true)
        var r = 0f; var g = 0f; var b = 0f; var sum = 0f
        val hsv = FloatArray(3)
        for (x in 0 until 16) for (y in 0 until 16) {
            val p = small.getPixel(x, y)
            if (android.graphics.Color.alpha(p) < 128) continue
            android.graphics.Color.colorToHSV(p, hsv)
            val w = 0.05f + hsv[1] * hsv[2]
            r += android.graphics.Color.red(p) * w; g += android.graphics.Color.green(p) * w; b += android.graphics.Color.blue(p) * w
            sum += w
        }
        if (sum <= 0f) return Color(0xFF3A2A5A)
        android.graphics.Color.RGBToHSV((r / sum).toInt(), (g / sum).toInt(), (b / sum).toInt(), hsv)
        hsv[2] = hsv[2].coerceIn(0.28f, 0.62f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    fun open(context: Context, pkg: String): Boolean {
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: return false
        return start(context, intent)
    }

    fun start(context: Context, intent: Intent): Boolean =
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.w(TAG, "Could not open", it) }.isSuccess

    /** Opens exactly what the app left behind, but only ever inside that same app. */
    fun resume(context: Context, pkg: String, item: LastWatched): Boolean {
        val intent = item.intentUri?.let { uri -> runCatching { Intent.parseUri(uri, Intent.URI_INTENT_SCHEME) }.getOrNull() }
        if (intent != null) {
            intent.selector = null
            intent.clipData = null
            intent.flags = 0
            if (intent.component?.packageName.let { it == null || it == pkg }) {
                intent.setPackage(pkg)
                if (start(context, intent)) return true
            }
        }
        return open(context, pkg)
    }

    fun canSeeLastWatched(context: Context): Boolean = Build.VERSION.SDK_INT >= 26 &&
        ContextCompat.checkSelfPermission(context, READ_TV_LISTINGS) == PackageManager.PERMISSION_GRANTED

    suspend fun lastWatched(context: Context): Map<String, LastWatched> = withContext(Dispatchers.IO) {
        if (!canSeeLastWatched(context)) return@withContext emptyMap()
        runCatching {
            val out = HashMap<String, LastWatched>()
            context.contentResolver.query(Uri.parse("content://android.media.tv/watch_next_program"), null, null, null, null)?.use { c ->
                fun text(name: String): String? = c.getColumnIndex(name).takeIf { it >= 0 }?.let { c.getString(it) }?.takeIf { it.isNotBlank() }
                fun number(name: String): Long = c.getColumnIndex(name).takeIf { it >= 0 }?.let { c.getLong(it) } ?: 0L
                while (c.moveToNext()) {
                    val pkg = text("package_name") ?: continue
                    val title = text("title") ?: continue
                    val at = number("last_engagement_time_utc_millis")
                    if ((out[pkg]?.at ?: -1L) >= at) continue
                    val duration = number("duration_millis")
                    val position = number("last_playback_position_millis")
                    val season = text("season_display_number")
                    val episode = text("episode_display_number")
                    val left = if (duration > 0 && position in 1 until duration) "${((duration - position) / 60_000L).coerceAtLeast(1)} min left" else null
                    val place = episode?.let { if (season != null) "Season $season, episode $it" else "Episode $it" }
                    out[pkg] = LastWatched(
                        title = title,
                        detail = listOfNotNull(place, left).joinToString(", ").ifBlank { null },
                        art = text("poster_art_uri"),
                        progress = if (duration > 0 && position > 0) (position.toFloat() / duration).coerceIn(0.02f, 1f) else null,
                        intentUri = text("intent_uri"),
                        at = at,
                    )
                }
            }
            out
        }.onFailure { Log.w(TAG, "No last watched", it) }.getOrDefault(emptyMap())
    }

    suspend fun ports(context: Context): List<TvPort> = withContext(Dispatchers.IO) {
        runCatching {
            val manager = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return@runCatching emptyList()
            val all = manager.tvInputList.filter { it.type == TvInputInfo.TYPE_HDMI && it.isPassthroughInput }
            // A named device (a console, say) replaces the bare port it is plugged into.
            val parents = all.mapNotNull { it.parentId }.toSet()
            all.filter { it.id !in parents }.map { input ->
                val name = if (Build.VERSION.SDK_INT >= 24) input.loadCustomLabel(context) else null
                TvPort(input.id, (name?.takeIf { it.isNotBlank() } ?: input.loadLabel(context))?.toString().orEmpty().ifBlank { "HDMI" })
            }.sortedBy { it.name }.take(4)
        }.getOrDefault(emptyList())
    }

    fun openPort(context: Context, port: TvPort): Boolean =
        start(context, Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(port.id)))
}
