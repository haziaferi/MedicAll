// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.lock

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder

object LockScreenText {
    const val title = "MedicAll is locked"
}

/** The lock screen (SPEC:R11, SPEC:R119), drawn without a band (SPEC:R116). Placeholder until Task 4 fills it in. */
@Composable
fun LockScreen(gate: Gate) {
    Placeholder(LockScreenText.title, inBand = false)
}
