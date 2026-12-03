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
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Held
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.theme.FocusRingTarget
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space

object NewProfileText {
    const val title = "New profile"
    const val add = "Add profile"
    const val modulesOn = "Every module starts on. You can switch them off in the profile's settings."
    fun inFolder(folder: String) = "In $folder"
}

/**
 * A new profile in folder [folderId]: a name and an optional birth date (SPEC:R14). The device starts it with every
 * module on (SPEC:R14) and shown here (SPEC:R110). Once added, back to the profile list, and the gate refreshes.
 */
@Composable
fun NewProfile(gate: Gate, folderId: String) {
    val c = MedicAllTheme.colours
    val here = Screen.NewProfile(folderId)
    // Kept while the screen is on the stack, not only while drawn: the lock takes it out of composition (SPEC:R11),
    // and what was typed, or an Add still on its way, is there again after the unlock.
    val state = gate.held(here) { NewProfileState(gate) }
    val actions = state.actions
    val fields = state.fields
    LaunchedEffect(state) { actions.loadFolders() }
    val folder = actions.folders.firstOrNull { it.id == folderId }

    Column(Modifier.fillMaxSize().background(c.ground).imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Band(NewProfileText.title, profileName = bandProfileName(gate), onBack = { gate.back() }, onSettings = null)
            Column(Modifier.padding(Space.screenMargin), verticalArrangement = Arrangement.spacedBy(Space.steps(4))) {
                if (folder != null && actions.folders.count { it.open } > 1) {
                    Text(NewProfileText.inFolder(folder.label), style = MedicAllTheme.type.body, color = c.mutedText)
                }
                ProfileFields(fields)
                Text(NewProfileText.modulesOn, style = MedicAllTheme.type.body, color = c.mutedText)
                FocusRingTarget { m ->
                    Button(
                        onClick = {
                            val newName = fields.name.text.toString().trim()
                            val date = BirthDateEntry.of(fields.birthDate.text.toString())
                            fields.nameMissing = newName.isEmpty()
                            fields.dateRefused = date == BirthDateEntry.Refused
                            if (!fields.nameMissing && !fields.dateRefused) {
                                actions.changeOnce(done = { if (gate.stack.lastOrNull() == here) gate.back() }) {
                                    addProfile(folderId, newName, (date as? BirthDateEntry.Date)?.iso)
                                }
                            }
                        },
                        enabled = !actions.busy,
                        modifier = m,
                        shape = MedicAllComponents.buttonShape,
                        colors = MedicAllComponents.buttonColours(),
                    ) { Text(NewProfileText.add) }
                }
            }
        }
        FailureBar(actions)
    }
}

/**
 * The new profile screen's state, kept by [Gate.held] while the screen is on the stack. Once it leaves, an Add still on
 * its way reaches the device but closes nothing: the screen may have been opened again since.
 */
internal class NewProfileState(gate: Gate) : Held {
    val actions = ProfileActions(gate)
    val fields = FieldsState()

    override fun ended() {
        actions.ended = true
    }
}
