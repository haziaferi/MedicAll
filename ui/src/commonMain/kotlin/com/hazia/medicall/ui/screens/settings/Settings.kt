// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.settings

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder

object SettingsText {
    const val title = "Settings"
}

/** The device's settings: profiles, sync folders, the app lock and About. Placeholder until Task 6 fills it in. */
@Composable
fun Settings(gate: Gate) {
    Placeholder(SettingsText.title, inBand = true, onBack = { gate.back() })
}
