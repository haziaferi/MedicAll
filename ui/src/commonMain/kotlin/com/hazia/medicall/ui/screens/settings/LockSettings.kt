// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.settings

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder

object LockSettingsText {
    const val title = "App lock"
}

/** The app lock's settings (SPEC:R11). Placeholder until Task 6 fills it in. */
@Composable
fun LockSettings(gate: Gate) {
    Placeholder(LockSettingsText.title, inBand = true, onBack = { gate.back() })
}
