// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.ui.theme.FocusRingTarget
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import org.jetbrains.compose.resources.painterResource

object FailedText {
    const val title = "Couldn't open"
    const val words = "MedicAll couldn't open its data. Nothing was lost."
    const val tryAgain = "Try again"
}

/**
 * The device failed before any good state ([GateState.Failed]): a title, the words with the Info icon as a polite live
 * region, and "Try again". Drawn without a band, on the ground, in the device palette the caller sets.
 */
@Composable
fun Failed(gate: Gate) {
    val c = MedicAllTheme.colours
    Column(
        Modifier.fillMaxSize().background(c.ground).imePadding().verticalScroll(rememberScrollState())
            .padding(Space.screenMargin),
        verticalArrangement = Arrangement.spacedBy(Space.steps(4)),
    ) {
        Text(FailedText.title, style = MedicAllTheme.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
        Row(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(Space.steps(2)),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(painterResource(MedicAllIcons.Phosphor.Info), contentDescription = null, Modifier.size(Space.icon), tint = c.error)
            Text(FailedText.words, style = MedicAllTheme.type.body, color = c.error, modifier = Modifier.weight(1f))
        }
        FocusRingTarget { m ->
            Button(onClick = { gate.refresh() }, modifier = m, shape = MedicAllComponents.buttonShape, colors = MedicAllComponents.buttonColours()) {
                Text(FailedText.tryAgain)
            }
        }
    }
}
