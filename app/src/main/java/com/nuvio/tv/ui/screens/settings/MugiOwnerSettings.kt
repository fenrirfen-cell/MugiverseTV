@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.fenrir.FenrirSpanishMode
import com.nuvio.tv.fenrir.MugiOwner
import com.nuvio.tv.fenrir.SpanishApp
import com.nuvio.tv.ui.components.NuvioDialog
import dagger.hilt.android.EntryPointAccessors

/** MugiVerse: owner PIN and Safe Browse per profile (Settings > Profiles). Only the owner can change them. */
@Composable
internal fun MugiOwnerSettings() {
    val context = LocalContext.current
    MugiOwner.init(context)
    val es = SpanishApp.enabled || FenrirSpanishMode.enabled.value
    val v by MugiOwner.version.collectAsState()
    val profileManager = remember { EntryPointAccessors.fromApplication(context.applicationContext, MugiOwner.Deps::class.java).profiles() }
    val profiles by profileManager.profiles.collectAsState()
    val activeId by profileManager.activeProfileId.collectAsState()
    val owner = activeId == MugiOwner.OWNER_ID
    val hasPin = remember(v) { MugiOwner.hasPin() }
    var pinStep by remember { mutableStateOf(0) } // 1 = new PIN, 2 = confirm
    var firstPin by remember { mutableStateOf("") }

    SettingsGroupCard(
        modifier = Modifier.fillMaxWidth(),
        title = if (es) "Dueño y navegación segura" else "Owner & Safe Browse",
        subtitle = if (owner) {
            if (es) "Eres el dueño (corona). El PIN protege add-ons, plugins, fuentes y actualizaciones en otros perfiles."
            else "You're the owner (crown). The PIN guards add-ons, plugins, sources and updates on other profiles."
        } else {
            if (es) "Solo el dueño puede cambiar esto." else "Only the owner can change this."
        },
    ) {
        if (owner) {
            SettingsActionRow(
                title = if (es) "PIN del dueño" else "Owner PIN",
                subtitle = if (es) "Se guarda solo en esta TV" else "Kept on this TV only",
                value = if (hasPin) (if (es) "Cambiar" else "Change") else (if (es) "Crear" else "Set"),
                onClick = { pinStep = 1 },
            )
            if (hasPin) {
                SettingsActionRow(
                    title = if (es) "Quitar el PIN" else "Remove PIN",
                    subtitle = null,
                    onClick = { MugiOwner.setPin(null) },
                )
            }
        }
        profiles.filter { it.id != MugiOwner.OWNER_ID }.forEach { p ->
            val safe = remember(v, p.id) { MugiOwner.safe(p.id) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(p.name, fontSize = 15.sp, color = Color.White, modifier = Modifier.weight(1f))
                MugiOwner.Safe.entries.forEach { s ->
                    val on = s == safe
                    Surface(
                        onClick = { if (owner) MugiOwner.setSafe(p.id, s) },
                        enabled = owner,
                        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (on) com.nuvio.tv.fenrir.MugiDesign.AccentFill else Color.White.copy(alpha = 0.08f),
                            focusedContainerColor = Color.White,
                            contentColor = Color.White,
                            focusedContentColor = com.nuvio.tv.fenrir.MugiDesign.Ink,
                            disabledContainerColor = if (on) com.nuvio.tv.fenrir.MugiDesign.AccentFill.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.05f),
                            disabledContentColor = Color.White.copy(alpha = 0.6f),
                        ),
                    ) {
                        Text(s.label(es), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
                    }
                }
            }
        }
    }

    if (pinStep > 0) {
        NuvioDialog(onDismiss = { pinStep = 0 }, title = if (es) "PIN del dueño" else "Owner PIN", width = 520.dp) {
            androidx.compose.runtime.key(pinStep) { MugiOwner.PinPad(
                title = if (pinStep == 1) (if (es) "PIN nuevo (4 números)" else "New PIN (4 digits)") else (if (es) "Repítelo" else "Type it again"),
                subtitle = null,
                onCancel = { pinStep = 0 },
                onDone = { pin ->
                    if (pinStep == 1) { firstPin = pin; pinStep = 2; true }
                    else if (pin == firstPin) { MugiOwner.setPin(pin); pinStep = 0; true }
                    else { pinStep = 1; false }
                },
            ) }
        }
    }
}
