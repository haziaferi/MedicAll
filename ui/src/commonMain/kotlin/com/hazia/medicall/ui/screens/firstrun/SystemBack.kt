package com.hazia.medicall.ui.screens.firstrun

import androidx.compose.runtime.Composable

/**
 * The system's Back (gesture or button) while [enabled]: [onBack] runs instead, the same as the step's visible way back
 * (SPEC:R110). On Android the activity's back dispatcher; the desktop has no system Back, so nothing there.
 */
@Composable
internal expect fun SystemBack(enabled: Boolean, onBack: () -> Unit)
