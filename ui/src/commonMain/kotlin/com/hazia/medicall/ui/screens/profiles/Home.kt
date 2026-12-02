// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space

object HomeText {
    const val title = "Home"
    const val ready = "This profile is ready. Medicines arrive in the next update."
}

/**
 * The open profile's own screen, in that profile's palette (SPEC:R114): the band, which leads with the profile's name
 * once two profiles are shown (SPEC:R116), the gear to Settings, and one line saying the profile is ready. With one
 * shown profile the band reads "Home", so the name stands as a heading under it.
 */
@Composable
fun Home(gate: Gate) {
    val open by gate.openProfile.collectAsState()
    val profiles by gate.profiles.collectAsState()
    val withName by gate.bandShowsProfileName.collectAsState()
    val profile = profiles.firstOrNull { it.ref == open }
    val palette = profile?.palette ?: MedicAllTheme.colours.palette
    MedicAllTheme(palette, MedicAllTheme.colours.dark) {
        val c = MedicAllTheme.colours
        Column(Modifier.fillMaxSize().background(c.ground).imePadding().verticalScroll(rememberScrollState())) {
            Band(
                HomeText.title,
                profileName = profile?.name?.takeIf { withName },
                onBack = null,
                onSettings = { gate.push(Screen.Settings) },
            )
            Column(Modifier.padding(Space.screenMargin), verticalArrangement = Arrangement.spacedBy(Space.steps(3))) {
                if (profile != null && !withName) {
                    Text(profile.name, style = MedicAllTheme.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
                }
                Text(HomeText.ready, style = MedicAllTheme.type.body, color = c.text)
            }
        }
    }
}
