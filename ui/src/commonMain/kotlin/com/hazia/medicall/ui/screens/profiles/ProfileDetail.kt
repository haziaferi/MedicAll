// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Held
import com.hazia.medicall.ui.app.ModuleView
import com.hazia.medicall.ui.app.ProfileRef
import com.hazia.medicall.ui.app.ProfileView
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.theme.FocusRingTarget
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.PillShape
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.coloursOf
import com.hazia.medicall.ui.theme.focusRing
import kotlin.concurrent.Volatile
import org.jetbrains.compose.resources.painterResource

object ProfileDetailText {
    const val title = "Profile"
    const val save = "Save name and birth date"
    const val modules = "Modules"
    const val medicines = "Medicines"
    const val log = "Daily log and trackers"
    const val results = "Results"
    const val calendar = "Calendar"
    const val thisDevice = "On this device"
    const val thisDeviceOnly = "These stay on this device and are never synced."
    const val shown = "Shown on this device"
    const val reminders = "Reminders on this device"
    const val palette = "Colours on this device"
    const val moveToBin = "Move to bin"
    const val binNote = "It goes to the bin, where it can be taken out again."
    const val gone = "This profile is no longer on this device."
    const val fixFieldsFirst = "Correct the name or birth date above first: they are saved before this."

    fun module(m: ModuleView) = when (m) {
        ModuleView.MEDICINES -> medicines
        ModuleView.LOG -> log
        ModuleView.RESULTS -> results
        ModuleView.CALENDAR -> calendar
    }

    fun paletteName(p: Palette) = when (p) {
        Palette.ALBARELLO -> "Albarello"
        Palette.PLUM_AND_OLIVE -> "Plum and olive"
        Palette.CAPSULE -> "Capsule"
        Palette.MURANO -> "Murano"
    }
}

/**
 * Profile [ref]: its name and birth date (SPEC:R14), its modules, each on or off for this profile alone (SPEC:R14),
 * this device's "shown" and "reminders" switches (SPEC:R110), its palette here (SPEC:R114), and last "Move to bin",
 * which asks for no typing: the bin keeps it (SPEC:R19). In the device palette; with two or more profiles shown the band
 * leads with the open profile's name, which may not be [ref]'s (SPEC:R116). Every change refreshes the gate, which moves off a profile hidden or
 * moved to the bin (SPEC:R110).
 */
@Composable
fun ProfileDetail(gate: Gate, ref: ProfileRef) {
    val c = MedicAllTheme.colours
    // Kept while the screen is on the stack, not only while drawn: the lock takes it out of composition (SPEC:R11),
    // and an edit not yet saved is there again after the unlock.
    val state = gate.held(Screen.ProfileDetail(ref)) { ProfileDetailState(gate) }
    val actions = state.actions
    val profiles by gate.profiles.collectAsState()
    val profile = profiles.firstOrNull { it.ref == ref }
    LaunchedEffect(state, profile) { state.intended.settled() }
    Column(Modifier.fillMaxSize().background(c.ground).imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Band(ProfileDetailText.title, profileName = bandProfileName(gate), onBack = { gate.back() }, onSettings = null)
            Column(Modifier.padding(Space.screenMargin), verticalArrangement = Arrangement.spacedBy(Space.steps(4))) {
                if (profile == null) {
                    Text(ProfileDetailText.gone, style = MedicAllTheme.type.body, color = c.text)
                } else {
                    Details(gate, state, state.fieldsOf(profile), profile)
                }
            }
        }
        FailureBar(actions, refusal = ProfileDetailText.fixFieldsFirst.takeIf { state.blocked })
    }
}

/** A profile's detail screen state, kept by [Gate.held] while the screen is on the stack. */
internal class ProfileDetailState(gate: Gate) : Held {
    val actions = ProfileActions(gate)
    val intended = Intended()
    private var fields: DetailFields? = null

    /** The Shown switch was stopped by a refused name or birth date: said in the bar, in view. */
    var blocked by mutableStateOf(false)

    /** The fields, filled from [p] the first time the profile is known. */
    fun fieldsOf(p: ProfileView): DetailFields = fields ?: DetailFields(p).also { fields = it }

    override fun ended() {
        actions.ended = true
    }
}

/** What the name and birth date fields would write: refused (the refusal shown), nothing, or [write]. */
internal sealed interface Edits {
    data object Refused : Edits

    data object None : Edits

    class Write(val write: suspend DevicePort.() -> Unit) : Edits
}

/**
 * The detail's fields, and what they held when filled or last saved: only a field the person changed is written, so a
 * rename synced from another device meanwhile is not written back over.
 */
internal class DetailFields(p: ProfileView) {
    val fields = FieldsState(p.name, p.birthDate.orEmpty())

    // Written by a Save on the gate's IO once the device has the change, read on the UI thread.
    @Volatile
    var savedName = p.name.trim()

    @Volatile
    var savedDate = p.birthDate.orEmpty().trim()

    /** [p] as the device now has it, changed on another device perhaps: a field not edited here shows it. */
    fun follow(p: ProfileView) {
        val name = p.name.trim()
        if (name != savedName && fields.name.text.toString().trim() == savedName) {
            fields.name.setTextAndPlaceCursorAtEnd(p.name)
            savedName = name
        }
        val date = p.birthDate.orEmpty().trim()
        if (date != savedDate && fields.birthDate.text.toString().trim() == savedDate) {
            fields.birthDate.setTextAndPlaceCursorAtEnd(date)
            savedDate = date
        }
    }

    /**
     * Checks the fields of profile [ref], showing a refusal, and gives the writes of the fields the person changed. Each
     * field is marked saved once the device has it, on its own: after a failure what failed is still unsaved and is
     * tried again, while what went through is known as what the device has. Called on the UI thread.
     */
    fun edits(ref: ProfileRef): Edits {
        val newName = fields.name.text.toString().trim()
        val dateText = fields.birthDate.text.toString().trim()
        val nameChanged = newName != savedName
        val dateChanged = dateText != savedDate
        val date = BirthDateEntry.of(dateText)
        fields.nameMissing = nameChanged && newName.isEmpty()
        fields.dateRefused = dateChanged && date == BirthDateEntry.Refused
        return when {
            fields.nameMissing || fields.dateRefused -> Edits.Refused
            !nameChanged && !dateChanged -> Edits.None
            else -> Edits.Write {
                if (nameChanged) {
                    rename(ref, newName)
                    savedName = newName
                }
                if (dateChanged) {
                    setBirthDate(ref, (date as? BirthDateEntry.Date)?.iso)
                    savedDate = dateText
                }
            }
        }
    }
}

@Composable
private fun Details(gate: Gate, state: ProfileDetailState, d: DetailFields, p: ProfileView) {
    val c = MedicAllTheme.colours
    val actions = state.actions
    val intended = state.intended
    val ref = p.ref
    val fields = d.fields
    LaunchedEffect(d, p.name, p.birthDate) { d.follow(p) }

    /** A tap on control [key]: shown at once as [value], written by [write], and back to the device's value if it fails. */
    fun tap(key: String, value: Any, write: suspend DevicePort.() -> Unit) {
        intended.tapped(key, value)
        actions.change(done = { intended.answered(key, ok = true) }, undone = { intended.answered(key, ok = false) }, change = write)
    }

    ProfileFields(fields)
    FocusRingTarget { m ->
        Button(
            onClick = {
                val e = d.edits(ref)
                if (e != Edits.Refused) state.blocked = false
                (e as? Edits.Write)?.let { actions.changeOnce(change = it.write) }
            },
            enabled = !actions.busy,
            modifier = m,
            shape = MedicAllComponents.buttonShape,
            colors = MedicAllComponents.buttonColours(),
        ) { Text(ProfileDetailText.save) }
    }

    Section(ProfileDetailText.modules)
    Column {
        for (m in ModuleView.entries) {
            val key = "module:${m.name}"
            SwitchRow(ProfileDetailText.module(m), checked = intended.shown(key, m in p.modules)) { on ->
                tap(key, on) { setModule(ref, m, on) }
            }
        }
    }

    Section(ProfileDetailText.thisDevice)
    Text(ProfileDetailText.thisDeviceOnly, style = MedicAllTheme.type.body, color = c.mutedText)
    Column {
        SwitchRow(ProfileDetailText.shown, checked = intended.shown("shown", p.shown)) { on ->
            // Hiding or showing can move the gate off this profile and close this screen (SPEC:R110): an edit of the
            // name or birth date is written first, so it is not lost with it; one that would be refused stops the tap.
            val e = d.edits(ref)
            // Refused: said in view too, as the refusal stands under its field, far above this switch.
            state.blocked = e == Edits.Refused
            when (e) {
                Edits.Refused -> Unit
                Edits.None -> tap("shown", on) { setShownHere(ref, on) }
                // While a Save of the same edit is on its way, it is not written a second time: the tap waits as a
                // button does.
                is Edits.Write -> if (!actions.busy) {
                    tap("shown", on) {
                        e.write(this)
                        setShownHere(ref, on)
                    }
                }
            }
        }
        SwitchRow(ProfileDetailText.reminders, checked = intended.shown("reminders", p.remindersHere)) { on ->
            tap("reminders", on) { setRemindersHere(ref, on) }
        }
    }

    Section(ProfileDetailText.palette)
    // One group of choices, so a screen reader says "1 of 4".
    Column(Modifier.selectableGroup()) {
        val chosen = intended.shown("palette", p.palette)
        for (palette in Palette.entries) {
            PaletteRow(palette, selected = palette == chosen) { tap("palette", palette) { setPaletteHere(ref, palette) } }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(Space.steps(2))) {
        FocusRingTarget { m ->
            OutlinedButton(
                onClick = {
                    val here = Screen.ProfileDetail(ref)
                    // Back to the list once it is in the bin, unless the person has already moved on.
                    actions.changeOnce(done = { if (gate.stack.lastOrNull() == here) gate.back() }) { moveToBin(ref) }
                },
                enabled = !actions.busy,
                modifier = m,
                shape = MedicAllComponents.buttonShape,
                colors = MedicAllComponents.secondaryButtonColours(),
                border = MedicAllComponents.secondaryButtonBorder(true),
            ) {
                Icon(painterResource(MedicAllIcons.Phosphor.Trash), contentDescription = null, Modifier.size(Space.icon))
                Text(ProfileDetailText.moveToBin, Modifier.padding(start = Space.steps(2)))
            }
        }
        Text(ProfileDetailText.binNote, style = MedicAllTheme.type.caption, color = c.mutedText)
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MedicAllTheme.type.heading,
        color = MedicAllTheme.colours.text,
        modifier = Modifier.padding(top = Space.steps(2)).semantics { heading() },
    )
}

/** One palette to choose: a radio button, a swatch of its main colour and its name, merged into one target. */
@Composable
private fun PaletteRow(palette: Palette, selected: Boolean, onSelect: () -> Unit) {
    val c = MedicAllTheme.colours
    Row(
        Modifier.fillMaxWidth().focusRing().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = Space.target).padding(vertical = Space.steps(1)),
        horizontalArrangement = Arrangement.spacedBy(Space.steps(3)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Box(Modifier.size(Space.icon).clip(PillShape).background(coloursOf(palette, c.dark).main))
        Text(ProfileDetailText.paletteName(palette), style = MedicAllTheme.type.body, color = c.text, modifier = Modifier.weight(1f))
    }
}
