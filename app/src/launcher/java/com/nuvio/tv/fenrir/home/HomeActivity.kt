package com.nuvio.tv.fenrir.home

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class HomePage { HOME, APPS }

internal sealed interface HomeDialog {
    data object Welcome : HomeDialog
    data object Helper : HomeDialog
    data object Options : HomeDialog
    data object SwitchBack : HomeDialog
    data object Sleep : HomeDialog
    data class App(val app: HomeApp) : HomeDialog
}

/**
 * The home screen of MugiVerse Home. A light screen of its own, apart from MainActivity, so the TV always has a
 * working home screen even when something goes wrong in the app or the player.
 */
class HomeActivity : ComponentActivity() {
    internal lateinit var prefs: HomePrefs
        private set

    internal var page by mutableStateOf(HomePage.HOME)
    internal var dialog by mutableStateOf<HomeDialog?>(null)
    internal var homePresses by mutableIntStateOf(0)
        private set
    internal var apps by mutableStateOf<List<HomeApp>>(emptyList())
        private set
    internal var lastWatched by mutableStateOf<Map<String, LastWatched>>(emptyMap())
        private set
    internal var ports by mutableStateOf<List<TvPort>>(emptyList())
        private set
    internal var pinned by mutableStateOf<List<String>>(emptyList())
        private set
    internal var hidden by mutableStateOf<Set<String>>(emptySet())
        private set
    internal var isHome by mutableStateOf(false)
        private set
    internal var helperOn by mutableStateOf(false)
        private set
    internal var seesLastWatched by mutableStateOf(false)
        private set
    internal var sleepAt by mutableLongStateOf(0L)
        private set

    private var loading: Job? = null
    private var askedForHome = false

    private val askLastWatched = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast("This TV didn't allow it.")
        refresh()
    }

    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = HomePrefs(this)
        pinned = prefs.pinned.orEmpty()
        hidden = prefs.hidden
        if (!prefs.welcomed) dialog = HomeDialog.Welcome
        ContextCompat.registerReceiver(
            this, packages,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        setContent { NuvioTheme { HomeUi(this) } }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (askedForHome) checkAsked()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(packages) }
        super.onDestroy()
    }

    /** The Home button while already here: back to the top of the first page. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        page = HomePage.HOME
        if (dialog != HomeDialog.Welcome) dialog = null
        homePresses++
    }

    private fun refresh() {
        isHome = HomeSwitch.isHome(this)
        helperOn = HomeSwitch.helperOn(this)
        seesLastWatched = HomeApps.canSeeLastWatched(this)
        sleepAt = prefs.sleepAt
        loading?.cancel()
        loading = lifecycleScope.launch {
            val found = HomeApps.load(this@HomeActivity)
            if (prefs.pinned == null && found.isNotEmpty()) savePinned(found.filter { it.group == AppGroup.WATCH || it.group == AppGroup.MUSIC }.take(8).map { it.pkg })
            apps = found
            lastWatched = HomeApps.lastWatched(this@HomeActivity)
            ports = HomeApps.ports(this@HomeActivity)
        }
    }

    // ---- My apps

    internal fun savePinned(list: List<String>) {
        pinned = list
        prefs.pinned = list
    }

    internal fun move(pkg: String, by: Int) {
        // Apps that are gone or hidden don't take up a place.
        val shown = pinned.filter { p -> p !in hidden && apps.any { it.pkg == p } }.toMutableList()
        val from = shown.indexOf(pkg)
        if (from < 0) return
        val to = (from + by).coerceIn(0, shown.lastIndex)
        shown.add(to, shown.removeAt(from))
        savePinned(shown + pinned.filter { it !in shown })
    }

    internal fun saveHidden(set: Set<String>) {
        hidden = set
        prefs.hidden = set
    }

    // ---- Doing things

    internal fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    internal fun openApp(app: HomeApp) {
        if (!HomeApps.open(this, app.pkg)) toast("${app.name} didn't open.")
    }

    internal fun appInfo(app: HomeApp) {
        if (!HomeApps.start(this, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.pkg, null)))) toast("This TV has no page for that.")
    }

    internal fun uninstall(app: HomeApp) {
        if (!HomeApps.start(this, Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null)))) appInfo(app)
    }

    internal fun openPort(port: TvPort) {
        if (!HomeApps.openPort(this, port)) toast("This TV doesn't let other apps open ${port.name}.")
    }

    internal fun search() {
        val asked = listOf("android.search.action.GLOBAL_SEARCH", Intent.ACTION_ASSIST).any { HomeApps.start(this, Intent(it)) }
        if (!asked) HomeMugi.openApp(this)
    }

    internal fun tvSettings() {
        HomeApps.start(this, Intent(Settings.ACTION_SETTINGS))
    }

    internal fun network() {
        if (!HomeApps.start(this, Intent(Settings.ACTION_WIFI_SETTINGS))) tvSettings()
    }

    internal fun askForLastWatched() {
        if (android.os.Build.VERSION.SDK_INT < 26) toast("This TV is too old for that.")
        else askLastWatched.launch(Manifest.permission.READ_TV_LISTINGS)
    }

    internal fun setSleep(minutes: Int?) {
        if (minutes != null && !helperOn) {
            dialog = HomeDialog.Helper
            return
        }
        prefs.sleepAt = if (minutes == null) 0L else System.currentTimeMillis() + minutes * 60_000L
        sleepAt = prefs.sleepAt
        dialog = null
    }

    // ---- Being the home screen

    internal fun becomeHome() {
        prefs.welcomed = true
        dialog = null
        askedForHome = true
        if (!HomeSwitch.ask(this)) checkAsked()
    }

    private fun checkAsked() {
        askedForHome = false
        isHome = HomeSwitch.isHome(this)
        helperOn = HomeSwitch.helperOn(this)
        if (isHome || helperOn) toast("MugiVerse is now your home screen.") else dialog = HomeDialog.Helper
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 71 && resultCode == Activity.RESULT_OK) isHome = true
    }
}
