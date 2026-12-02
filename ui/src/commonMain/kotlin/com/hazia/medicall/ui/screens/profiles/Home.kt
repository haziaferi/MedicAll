// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space

object HomeText {
    const val title = "Home"
}

/**
 * The open profile's own screen: the band, which leads with the profile's name once two profiles are shown
 * (SPEC:R116), the gear to Settings, and the profile's name. Placeholder until Task 5 fills it in.
 */
@Composable
fun Home(gate: Gate) {
    val c = MedicAllTheme.colours
    val open by gate.openProfile.collectAsState()
    val profiles by gate.profiles.collectAsState()
    val withName by gate.bandShowsProfileName.collectAsState()
    val name = profiles.firstOrNull { it.ref == open }?.name
    Column(Modifier.fillMaxSize().background(c.ground).imePadding().verticalScroll(rememberScrollState())) {
        Band(HomeText.title, profileName = name?.takeIf { withName }, onBack = null, onSettings = { gate.push(Screen.Settings) })
        if (name != null) Text(name, style = MedicAllTheme.type.body, color = c.text, modifier = Modifier.padding(Space.screenMargin))
    }
}
