// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.ui.screens.firstrun.FirstRun
import com.hazia.medicall.ui.screens.firstrun.PassphraseStep
import com.hazia.medicall.ui.screens.lock.LockScreen
import com.hazia.medicall.ui.screens.profiles.Home
import com.hazia.medicall.ui.screens.profiles.NewProfile
import com.hazia.medicall.ui.screens.profiles.ProfileDetail
import com.hazia.medicall.ui.screens.profiles.ProfileList
import com.hazia.medicall.ui.screens.settings.About
import com.hazia.medicall.ui.screens.settings.LockSettings
import com.hazia.medicall.ui.screens.settings.Settings
import com.hazia.medicall.ui.screens.settings.SyncFolders
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space

/**
 * The app's screens, as [gate] allows them: while the lock is closed only the lock screen is drawn, so no profile's
 * screen stays in composition behind it (SPEC:R11); with no folder joined, first run (SPEC:R110); with a folder that
 * did not open, its passphrase screen. Otherwise the top of [Gate.stack].
 */
@Composable
fun Root(gate: Gate) {
    val state by gate.state.collectAsState()
    when (val s = state) {
        GateState.Starting -> Box(Modifier.fillMaxSize().background(MedicAllTheme.colours.ground))
        GateState.Failed -> Failed(gate)
        GateState.Locked -> LockScreen(gate)
        GateState.NeedsFolder -> FirstRun(gate)
        is GateState.NeedsPassphrase -> PassphraseStep(gate, s.folder)
        GateState.Ready -> when (val top = gate.stack.lastOrNull() ?: Screen.Home) {
            Screen.Home -> Home(gate)
            Screen.Settings -> Settings(gate)
            Screen.Profiles -> ProfileList(gate)
            is Screen.ProfileDetail -> ProfileDetail(gate, top.ref)
            is Screen.NewProfile -> NewProfile(gate, top.folderId)
            Screen.SyncFolders -> SyncFolders(gate)
            Screen.JoinFolder -> PassphraseStep(gate, folder = null)
            Screen.LockSettings -> LockSettings(gate)
            Screen.About -> About(gate)
        }
    }
}

/**
 * A screen a later task fills in: its [title], in the band when [inBand], otherwise as a heading on the ground. In the
 * band, a screen above the base of [gate]'s stack has a back arrow, and the base has the gear to Settings.
 * Provisional: it goes with the last placeholder.
 */
@Composable
internal fun Placeholder(title: String, inBand: Boolean, gate: Gate? = null) {
    val c = MedicAllTheme.colours
    val atBase = gate == null || gate.stack.size <= 1
    Column(Modifier.fillMaxSize().background(c.ground).imePadding().verticalScroll(rememberScrollState())) {
        if (inBand) {
            Band(
                title,
                profileName = null,
                onBack = if (gate != null && !atBase) ({ gate.back() }) else null,
                onSettings = if (gate != null && atBase) ({ gate.push(Screen.Settings) }) else null,
            )
        } else {
            Text(
                title,
                style = MedicAllTheme.type.heading,
                color = c.text,
                modifier = Modifier.padding(Space.screenMargin).semantics { heading() },
            )
        }
    }
}
