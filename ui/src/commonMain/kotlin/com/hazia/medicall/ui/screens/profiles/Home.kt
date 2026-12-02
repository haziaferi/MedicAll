// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlinx.coroutines.withContext

object HomeText {
    const val title = "Home"
}

/**
 * The open profile's own screen: the band with its name, and the gear to Settings. Placeholder until Task 5 fills it
 * in; the name is read on the gate's IO dispatcher.
 */
@Composable
fun Home(gate: Gate) {
    val open by gate.openProfile.collectAsState()
    val name by produceState<String?>(null, open) {
        value = open?.let { ref -> withContext(gate.io) { gate.device.profiles().firstOrNull { it.ref == ref }?.name } }
    }
    Column(Modifier.fillMaxSize().background(MedicAllTheme.colours.ground).imePadding().verticalScroll(rememberScrollState())) {
        Band(name ?: HomeText.title, profileName = null, onBack = null, onSettings = { gate.push(Screen.Settings) })
    }
}
