// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.settings

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder

object AboutText {
    const val title = "About"
}

/** What MedicAll is (SPEC:R01), its version and licences. Placeholder until Task 6 fills it in. */
@Composable
fun About(gate: Gate) {
    Placeholder(AboutText.title, inBand = true, onBack = { gate.back() })
}
