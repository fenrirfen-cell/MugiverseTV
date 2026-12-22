package com.nuvio.tv.fenrir

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * MugiVerse owner profile and Safe Browse.
 *  - The first profile (id 1) is the owner (crown on the profile screen).
 *  - The owner PIN is kept on this TV only (salted hash), never synced.
 *  - Owner-only areas (add-ons, plugins, sources, updates) ask other profiles for the PIN when one is set;
 *    Kids profiles always need it.
 *  - Safe Browse per profile: Off / Teen (adult-only sources hidden) / Kids (also no add-ons, plugins or sources).
 */
object MugiOwner {
    const val OWNER_ID = 1
    private const val PREFS = "mugiverse_owner"
    private const val UNLOCK_MS = 15 * 60 * 1000L

    enum class Safe(private val en: String, private val es: String) {
        OFF("Off", "No"), TEEN("Teen", "Adolescente"), KIDS("Kids", "Niños");
        fun label(spanish: Boolean) = if (spanish) es else en
    }

    enum class Area(val en: String, val es: String) {
        ADDONS("Add-ons", "Add-ons"), PLUGINS("Plugins", "Plugins"), SOURCES("Sources", "Fuentes"), UPDATES("Updates", "Actualizaciones");
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun profiles(): ProfileManager }

    @Volatile private var appContext: Context? = null
    /** Bumps when PIN or Safe Browse changes, so screens redraw. */
    val version = MutableStateFlow(0)
    @Volatile private var unlockedFor: Pair<Int, Long>? = null

    fun init(c: Context) { if (appContext == null) appContext = c.applicationContext }
    private fun prefs() = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun activeProfile(): Int = appContext?.let {
        runCatching { EntryPointAccessors.fromApplication(it, Deps::class.java).profiles().activeProfileId.value }.getOrNull()
    } ?: OWNER_ID

    fun isOwner(profileId: Int = activeProfile()) = profileId == OWNER_ID

    // ------------------------------------------------------------ PIN

    fun hasPin(): Boolean = prefs()?.getString("pinHash", null) != null

    private fun hash(pin: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    fun setPin(pin: String?) {
        val p = prefs() ?: return
        if (pin == null) p.edit().remove("pinHash").remove("pinSalt").apply()
        else {
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            p.edit().putString("pinSalt", salt).putString("pinHash", hash(pin, salt)).apply()
        }
        version.value++
    }

    /** Is this the PIN? Opens nothing by itself (see [checkPin]). */
    fun isPin(pin: String): Boolean {
        val p = prefs() ?: return false
        val salt = p.getString("pinSalt", null) ?: return false
        return p.getString("pinHash", null) == hash(pin, salt)
    }

    fun checkPin(pin: String): Boolean {
        val ok = isPin(pin)
        if (ok) { unlockedFor = activeProfile() to System.currentTimeMillis(); version.value++ }
        return ok
    }

    // ------------------------------------------------------------ Safe Browse

    fun safe(profileId: Int = activeProfile()): Safe =
        if (isOwner(profileId)) Safe.OFF
        else runCatching { Safe.valueOf(prefs()?.getString("safe_$profileId", null) ?: Safe.OFF.name) }.getOrDefault(Safe.OFF)

    fun setSafe(profileId: Int, safe: Safe) {
        prefs()?.edit()?.putString("safe_$profileId", safe.name)?.apply()
        version.value++
    }

    /** Adult-only CloudStream sources are shown and used. */
    fun adultAllowed(): Boolean = safe() == Safe.OFF

    fun isAdultSource(kinds: Set<String>) = "NSFW" in kinds

    /** The owner-only areas are open for the profile in use right now. */
    fun areaOpen(): Boolean {
        val id = activeProfile()
        if (isOwner(id)) return true
        unlockedFor?.let { (p, at) -> if (p == id && System.currentTimeMillis() - at < UNLOCK_MS) return true }
        if (safe(id) == Safe.KIDS) return false
        return !hasPin()
    }

    private fun spanish() = SpanishApp.enabled || FenrirSpanishMode.enabled.value

    // ------------------------------------------------------------ UI

    /** Wraps an owner-only screen: shows the PIN pad until it's open. */
    @Composable
    fun Gate(area: Area, onBack: () -> Unit, content: @Composable () -> Unit) {
        val context = LocalContext.current
        LaunchedEffect(Unit) { init(context) }
        init(context)
        val v by version.collectAsState()
        val open = remember(v) { areaOpen() }
        if (open) { content(); return }
        val es = spanish()
        val canUnlock = hasPin()
        Box(Modifier.fillMaxSize().background(com.nuvio.tv.fenrir.MugiDesign.Background), contentAlignment = Alignment.Center) {
            if (canUnlock) {
                PinPad(
                    title = (if (es) "Solo el dueño: " else "Owner only: ") + if (es) area.es else area.en,
                    subtitle = if (es) "Escribe el PIN del dueño." else "Enter the owner PIN.",
                    onCancel = onBack,
                    onDone = { pin -> checkPin(pin) },
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = com.nuvio.tv.fenrir.MugiDesign.Accent, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(if (es) "Pídele al dueño que abra esto." else "Ask the owner to open this.", fontSize = 22.sp, color = Color.White)
                    Text(if (es) "Los perfiles de niños no pueden cambiar add-ons, plugins ni fuentes."
                        else "Kids profiles can't change add-ons, plugins or sources.", fontSize = 14.sp, color = com.nuvio.tv.fenrir.MugiDesign.Muted)
                }
            }
        }
    }

    /** Runs [action] when the owner areas are open, or after the PIN is entered. */
    @Composable
    fun rememberGuard(area: Area): (() -> Unit) -> Unit {
        var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
        pending?.let { action ->
            val es = spanish()
            NuvioDialog(onDismiss = { pending = null }, title = if (es) "PIN del dueño" else "Owner PIN", width = 520.dp) {
                if (hasPin()) {
                    PinPad(
                        title = (if (es) "Solo el dueño: " else "Owner only: ") + if (es) area.es else area.en,
                        subtitle = null,
                        onCancel = { pending = null },
                        onDone = { pin -> checkPin(pin).also { ok -> if (ok) { pending = null; action() } } },
                    )
                } else {
                    Text(if (es) "Pídele al dueño que abra esto." else "Ask the owner to open this.", color = Color.White)
                }
            }
        }
        return { action -> if (areaOpen()) action() else pending = action }
    }

    /** Four-digit PIN pad for the remote (number keys on screen). [onDone] returns whether it was right. */
    @OptIn(ExperimentalTvMaterial3Api::class)
    @Composable
    fun PinPad(title: String, subtitle: String?, onCancel: () -> Unit, onDone: (String) -> Boolean) {
        val es = spanish()
        var pin by remember { mutableStateOf("") }
        var wrong by remember { mutableStateOf(false) }
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        androidx.activity.compose.BackHandler { onCancel() }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
            Icon(Icons.Default.WorkspacePremium, contentDescription = null, tint = com.nuvio.tv.fenrir.MugiDesign.Gold, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(8.dp))
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            subtitle?.let { Text(it, fontSize = 13.sp, color = com.nuvio.tv.fenrir.MugiDesign.Muted) }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(4) { i ->
                    Box(
                        Modifier.size(18.dp).background(if (i < pin.length) Color.White else Color.White.copy(alpha = 0.18f), CircleShape)
                    )
                }
            }
            Text(
                if (wrong) (if (es) "PIN incorrecto" else "Wrong PIN") else " ",
                fontSize = 13.sp, color = com.nuvio.tv.fenrir.MugiDesign.Danger, modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(8.dp))
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
            keys.chunked(3).forEachIndexed { row, rowKeys ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    rowKeys.forEachIndexed { col, k ->
                        if (k.isEmpty()) { Spacer(Modifier.width(72.dp)); return@forEachIndexed }
                        Surface(
                            onClick = {
                                wrong = false
                                if (k == "⌫") pin = pin.dropLast(1)
                                else if (pin.length < 4) {
                                    pin += k
                                    if (pin.length == 4) {
                                        if (!onDone(pin)) { wrong = true; pin = "" }
                                    }
                                }
                            },
                            modifier = Modifier.width(72.dp).height(52.dp).let { if (row == 0 && col == 0) it.focusRequester(first) else it },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.White.copy(alpha = 0.08f), focusedContainerColor = Color.White,
                                contentColor = Color.White, focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = RoundedCornerShape(12.dp)),
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (k == "⌫") Icon(Icons.Default.Backspace, contentDescription = null, modifier = Modifier.size(22.dp))
                                else Text(k, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Crown next to the owner's name on the profile screen. */
    @Composable
    fun Crown(profileId: Int, modifier: Modifier = Modifier) {
        if (profileId != OWNER_ID) return
        Icon(Icons.Default.WorkspacePremium, contentDescription = "Owner", tint = com.nuvio.tv.fenrir.MugiDesign.Gold, modifier = modifier.size(18.dp))
    }
}
