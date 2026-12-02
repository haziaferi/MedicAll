// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.firstrun

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder

object FirstRunText {
    const val title = "Welcome to MedicAll"
    const val passphraseTitle = "Sync folder passphrase"
}

/** First run, with no sync folder joined (SPEC:R110), drawn without a band (SPEC:R116). Placeholder until Task 3 fills it in. */
@Composable
fun FirstRun(gate: Gate) {
    Placeholder(FirstRunText.title, inBand = false)
}

/**
 * The passphrase of sync folder [folder], which did not open (SPEC:R109); with no [folder], joining another one
 * (SPEC:R110). Drawn without a band (SPEC:R116). Placeholder until Task 3 fills it in.
 */
@Composable
fun PassphraseStep(gate: Gate, folder: FolderView?) {
    Placeholder(FirstRunText.passphraseTitle, inBand = false)
}
