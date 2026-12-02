// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder

object ProfileListText {
    const val title = "Profiles"
}

/** The profiles on this device (SPEC:R110). Placeholder until Task 5 fills it in. */
@Composable
fun ProfileList(gate: Gate) {
    Placeholder(ProfileListText.title, inBand = true, onBack = { gate.back() })
}
