// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder

object NewProfileText {
    const val title = "New profile"
}

/** A new profile in folder [folderId]. Placeholder until Task 5 fills it in. */
@Composable
fun NewProfile(gate: Gate, folderId: String) {
    Placeholder(NewProfileText.title, inBand = true, onBack = { gate.back() })
}
