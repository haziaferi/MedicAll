// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder
import com.hazia.medicall.ui.app.ProfileRef

object ProfileDetailText {
    const val title = "Profile"
}

/** Profile [ref]: its name, birth date, modules and this device's switches. Placeholder until Task 5 fills it in. */
@Composable
fun ProfileDetail(gate: Gate, ref: ProfileRef) {
    Placeholder(ProfileDetailText.title, inBand = true, onBack = { gate.back() })
}
