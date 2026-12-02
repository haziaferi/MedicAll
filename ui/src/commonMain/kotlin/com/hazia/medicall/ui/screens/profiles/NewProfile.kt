// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.Gate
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
    val actions = rememberProfileActions(gate)
    LaunchedEffect(folderId) { actions.loadFolders() }
    val name = remember(folderId) { TextFieldState() }
    val birthDate = remember(folderId) { TextFieldState() }
    var nameMissing by remember(folderId) { mutableStateOf(false) }
    var dateRefused by remember(folderId) { mutableStateOf(false) }
    val folder = actions.folders.firstOrNull { it.id == folderId }

    Column(Modifier.fillMaxSize().background(c.ground).imePadding().verticalScroll(rememberScrollState())) {
        Band(NewProfileText.title, profileName = null, onBack = { gate.back() }, onSettings = null)
        Column(Modifier.padding(Space.screenMargin), verticalArrangement = Arrangement.spacedBy(Space.steps(4))) {
            if (folder != null && actions.folders.count { it.open } > 1) {
                Text(NewProfileText.inFolder(folder.label), style = MedicAllTheme.type.body, color = c.mutedText)
            }
            if (actions.failed) Refusal(ProfileFieldsText.failed)
            ProfileFields(name, birthDate, nameMissing, dateRefused)
            Text(NewProfileText.modulesOn, style = MedicAllTheme.type.body, color = c.mutedText)
            FocusRingTarget { m ->
                Button(
                    onClick = {
                        val newName = name.text.toString().trim()
                        val date = BirthDateEntry.of(birthDate.text.toString())
                        nameMissing = newName.isEmpty()
                        dateRefused = date == BirthDateEntry.Refused
                        if (!nameMissing && !dateRefused) {
                            val here = Screen.NewProfile(folderId)
                            actions.change(done = { if (gate.stack.lastOrNull() == here) gate.back() }) {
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
}
