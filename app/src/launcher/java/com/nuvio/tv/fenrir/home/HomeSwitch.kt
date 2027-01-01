package com.nuvio.tv.fenrir.home

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.Immutable

@Immutable
internal data class OtherHome(val pkg: String, val cls: String, val name: String)

/** Becoming the home screen, and going back to another one. */
internal object HomeSwitch {
    private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    fun isHome(context: Context): Boolean =
        context.packageManager.resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == context.packageName

    fun helperOn(context: Context): Boolean =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any {
                ComponentName.unflattenFromString(it)?.let { c ->
                    c.packageName == context.packageName && c.className == HomeHelperService::class.java.name
                } == true
            } == true

    /** Asks the TV to make MugiVerse the home screen. False when this TV has no way to ask. */
    fun ask(activity: Activity): Boolean {
        HomePrefs(activity).takeHome = true
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = activity.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                val asked = runCatching {
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 71)
                }.isSuccess
                if (asked) return true
            }
        }
        return chooser(activity)
    }

    /** The TV's own list of home screens, where it has one. */
    fun chooser(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_HOME_SETTINGS)
        return intent.resolveActivity(context.packageManager) != null && HomeApps.start(context, intent)
    }

    fun openHelperSettings(context: Context): Boolean =
        HomeApps.start(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) || HomeApps.start(context, Intent(Settings.ACTION_SETTINGS))

    fun others(context: Context): List<OtherHome> {
        val pm = context.packageManager
        return pm.queryIntentActivities(homeIntent(), 0)
            .filter { it.activityInfo.packageName != context.packageName && it.activityInfo.exported }
            // Android's own stand-in for "no home screen yet", and setup screens, are not launchers.
            .filter { it.priority >= 0 && "setup" !in it.activityInfo.packageName && it.activityInfo.packageName != "com.android.tv.settings" }
            .distinctBy { it.activityInfo.packageName }
            .map { OtherHome(it.activityInfo.packageName, it.activityInfo.name, it.loadLabel(pm).toString()) }
    }

    /** Hands the Home button back, then opens the chosen home screen. */
    fun backTo(context: Context, other: OtherHome) {
        HomePrefs(context).takeHome = false
        if (isHome(context)) {
            @Suppress("DEPRECATION")
            runCatching { context.packageManager.clearPackagePreferredActivities(context.packageName) }
        }
        val opened = HomeApps.start(context, homeIntent().setComponent(ComponentName(other.pkg, other.cls)))
        if (!opened) chooser(context)
    }
}

/**
 * Optional helper for TVs that insist on their own home screen. It only learns which screen just opened (never what is
 * on it): when that is the TV's home screen, it opens MugiVerse instead. It also ends the sleep timer.
 */
class HomeHelperService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { HomePrefs(this) }
    private var lastJump = 0L

    private val tick = object : Runnable {
        override fun run() {
            val at = prefs.sleepAt
            if (at > 0 && System.currentTimeMillis() >= at) {
                // A timer that ran out while the TV was off is only cleared.
                val late = System.currentTimeMillis() - at > 10 * 60_000L
                prefs.sleepAt = 0
                if (!late) goToSleep()
            }
            handler.postDelayed(this, 15_000L)
        }
    }

    override fun onServiceConnected() {
        handler.removeCallbacks(tick)
        handler.post(tick)
        // The TV just started and its own home screen was faster: that one moment is not announced to us.
        if (prefs.takeHome && SystemClock.elapsedRealtime() < 180_000L) openMugi()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || !prefs.takeHome) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in STOCK) return
        // Only its home page: the same app also draws quick settings and the profile chooser on some TVs.
        val cls = event.className?.toString().orEmpty().substringAfterLast('.')
        if (!cls.contains("Home", ignoreCase = true) && cls != "MainActivity") return
        val now = System.currentTimeMillis()
        if (now - lastJump < 700L) return
        lastJump = now
        openMugi()
    }

    private fun openMugi() {
        runCatching {
            startActivity(
                Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
        }.onFailure { Log.w(TAG, "Could not open MugiVerse Home", it) }
    }

    private fun goToSleep() {
        runCatching {
            val audio = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
        if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else performGlobalAction(GLOBAL_ACTION_HOME)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private companion object {
        val STOCK = setOf(
            "com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher", "com.google.android.leanbacklauncher",
            "com.amazon.tv.launcher",
        )
    }
}
