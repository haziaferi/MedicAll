// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.settings

import androidx.compose.runtime.Composable
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Placeholder

object SyncFoldersText {
    const val title = "Sync folders"
}

/** Each joined sync folder: its state, its backup folder, and checking it now. Placeholder until Task 6 fills it in. */
@Composable
fun SyncFolders(gate: Gate) {
    Placeholder(SyncFoldersText.title, inBand = true, onBack = { gate.back() })
}
