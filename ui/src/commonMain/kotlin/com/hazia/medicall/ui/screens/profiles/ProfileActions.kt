// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.focusRing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource

object ProfileFieldsText {
    const val name = "Name"
    const val nameMissing = "Enter a name."
    const val birthDate = "Birth date (optional)"
    const val birthDateHint = "As 2014-03-25. Leave it empty for none."
    const val birthDateRefused = "Enter a date from 1900-01-01 to today, as 2014-03-25."
    const val failed = "Couldn't save the change. Nothing was lost. Try again."
}

/**
 * The profile screens' state holder: device calls run on the gate's IO dispatcher, never in a composable, and each
 * change is followed by [Gate.refresh], so the gate moves off a profile hidden or moved to the bin (SPEC:R110). Its
 * state is written on the gate's UI dispatcher ([Gate.ui]), as the screens read it. Its scope is not bound to a screen
 * nor ended with it, so a change started just before the screen closes, or the lock closes, still reaches the device.
 */
internal class ProfileActions(private val gate: Gate) {
    private val scope = CoroutineScope(SupervisorJob() + gate.ui)

    /** Whether the last change failed on the device; shown as words, never a crash. */
    var failed by mutableStateOf(false)
        private set

    /** The folders joined, as of the last [loadFolders]. */
    var folders by mutableStateOf<List<FolderView>>(emptyList())
        private set

    /** One change at a time, in the order tapped, so two quick taps never write the same profile at once. */
    private val changing = Mutex()

    /** Whether a change is still on its way to the device: the screens' buttons wait, so a double tap adds nothing twice. */
    var busy by mutableStateOf(false)
        private set

    /** Changes tapped and not yet answered; read and written on the UI dispatcher only. */
    private var pending = 0

    /** Runs [change] on the device, then [done] if it succeeded, then refreshes the gate. Called on the UI thread. */
    fun change(done: () -> Unit = {}, change: suspend DevicePort.() -> Unit) {
        failed = false
        setPending(+1)
        scope.launch {
            try {
                changing.withLock {
                    try {
                        withContext(gate.io) { gate.device.change() }
                        done()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    }
                }
                gate.refresh()
            } finally {
                setPending(-1)
            }
        }
    }

    /**
     * As [change], but nothing while another change is on its way: for Add, Save and Move to bin, so two taps in one
     * frame, before the button is drawn disabled, still write once. [busy] is set at once by the first.
     */
    fun changeOnce(done: () -> Unit = {}, change: suspend DevicePort.() -> Unit) {
        if (busy) return
        change(done, change)
    }

    private fun setPending(by: Int) {
        pending += by
        busy = pending > 0
    }

    fun loadFolders() {
        scope.launch {
            try {
                folders = withContext(gate.io) { gate.device.folders() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Kept as they were: the list then shows no folder headings.
            }
        }
    }
}

@Composable
internal fun rememberProfileActions(gate: Gate): ProfileActions = remember(gate) { ProfileActions(gate) }

/**
 * The open profile's name for the band once two or more profiles are shown, else null (SPEC:R116). Profile detail and
 * new profile lead with it as Home does: only the profile list itself and device settings show the title alone (owner,
 * 2026-12-03).
 */
@Composable
internal fun bandProfileName(gate: Gate): String? {
    val withName by gate.bandShowsProfileName.collectAsState()
    val open by gate.openProfile.collectAsState()
    val profiles by gate.profiles.collectAsState()
    return if (withName) profiles.firstOrNull { it.ref == open }?.name else null
}

/** What the name and birth date fields hold, and whether each was refused. */
internal class FieldsState(name: String = "", birthDate: String = "") {
    val name = TextFieldState(name)
    val birthDate = TextFieldState(birthDate)
    var nameMissing by mutableStateOf(false)
    var dateRefused by mutableStateOf(false)
}

/** The first day a birth date may be (SPEC:R14). */
internal const val EARLIEST_BIRTH_DATE = "1900-01-01"

/** Today on this device as an ISO date (yyyy-mm-dd), in its own time zone. */
internal expect fun todayIso(): String

private val isoDate = Regex("""(\d{4})-(\d{2})-(\d{2})""")

/**
 * Whether [text] is a birth date SPEC:R14 allows: a real ISO date from [EARLIEST_BIRTH_DATE] to [today]. ISO dates of
 * four-digit years compare as text in date order.
 */
internal fun isBirthDateAllowed(text: String, today: String = todayIso()): Boolean {
    val match = isoDate.matchEntire(text) ?: return false
    val (year, month, day) = match.destructured.toList().map { it.toInt() }
    if (month !in 1..12) return false
    val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
    val days = intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)[month - 1]
    return day in 1..days && text >= EARLIEST_BIRTH_DATE && text <= today
}

/** What a birth date field holds: none (empty), a date allowed, or one refused. */
internal sealed interface BirthDateEntry {
    data object None : BirthDateEntry

    data class Date(val iso: String) : BirthDateEntry

    data object Refused : BirthDateEntry

    companion object {
        fun of(text: String): BirthDateEntry = text.trim().let {
            when {
                it.isEmpty() -> None
                isBirthDateAllowed(it) -> Date(it)
                else -> Refused
            }
        }
    }
}

/** The name and birth date fields a new profile and a profile's detail share, with their refusals in words. */
@Composable
internal fun ProfileFields(fields: FieldsState) {
    val c = MedicAllTheme.colours
    val name = fields.name
    val birthDate = fields.birthDate
    val nameMissing = fields.nameMissing
    val dateRefused = fields.dateRefused
    Column(verticalArrangement = Arrangement.spacedBy(Space.steps(2))) {
        OutlinedTextField(
            state = name,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(ProfileFieldsText.name) },
            isError = nameMissing,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            textStyle = MedicAllTheme.type.body,
            colors = MedicAllComponents.textFieldColours(),
        )
        if (nameMissing) Refusal(ProfileFieldsText.nameMissing)
        OutlinedTextField(
            state = birthDate,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(ProfileFieldsText.birthDate) },
            supportingText = { Text(ProfileFieldsText.birthDateHint, color = c.mutedText) },
            isError = dateRefused,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            textStyle = MedicAllTheme.type.body,
            colors = MedicAllComponents.textFieldColours(),
        )
        if (dateRefused) Refusal(ProfileFieldsText.birthDateRefused)
    }
}

/** A refusal of what the person entered: the error colour with the Info icon and words, a polite live region (SPEC:R122). */
@Composable
internal fun Refusal(words: String) {
    val c = MedicAllTheme.colours
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Space.steps(2)),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(painterResource(MedicAllIcons.Phosphor.Info), contentDescription = null, Modifier.size(Space.icon), tint = c.error)
        Text(words, style = MedicAllTheme.type.body, color = c.error, modifier = Modifier.weight(1f))
    }
}

/** A row that is one switch: its label (and [caption]) merged with the on/off state, a 48 dp target at least. */
@Composable
internal fun SwitchRow(label: String, checked: Boolean, caption: String? = null, onChange: (Boolean) -> Unit) {
    val c = MedicAllTheme.colours
    Row(
        Modifier.fillMaxWidth().focusRing().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = Space.target).padding(vertical = Space.steps(2)),
        horizontalArrangement = Arrangement.spacedBy(Space.steps(3)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MedicAllTheme.type.body, color = c.text)
            if (caption != null) Text(caption, style = MedicAllTheme.type.caption, color = c.mutedText)
        }
        Switch(checked = checked, onCheckedChange = null, colors = MedicAllComponents.switchColours())
    }
}
