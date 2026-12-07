// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.ui.app.FingerprintPort
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.focusRing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object LockSettingsText {
    const val title = "App lock"
    const val on = "The app lock is on. MedicAll asks for the PIN when you come back to it."
    const val off = "The app lock is off."
    const val turnOn = "Turn on the app lock"
    const val turnOnConfirm = "Turn on"
    const val changePin = "Change PIN"
    const val saveNewPin = "Save new PIN"
    const val turnOff = "Turn off the app lock"
    const val turnOffConfirm = "Turn off"
    const val cancel = "Cancel"
    const val currentPin = "Current PIN"
    const val newPin = "New PIN, 4 to 6 digits"
    const val repeatPin = "New PIN again"
    const val lockAfter = "Lock after"
    const val fingerprint = "Fingerprint"
    const val fingerprintWords = "Unlock with a fingerprint as well as the PIN."
    const val pinsDiffer = "The two new PINs differ. Type them again."
    const val badDigits = "A PIN is 4 to 6 digits."
    const val lockTurnedOn = "App lock turned on."
    const val pinChanged = "PIN changed."
    const val lockTurnedOff = "App lock turned off."
    const val somethingWentWrong = "Something went wrong. Nothing was changed."

    const val currentPinTag = "lock.currentPin"
    const val newPinTag = "lock.newPin"
    const val repeatPinTag = "lock.repeatPin"
    const val fingerprintTag = "lock.fingerprint"

    /** A choice of [AppLock.TIMEOUTS]. */
    fun timeout(minutes: Int): String = when (minutes) {
        0 -> "Right away"
        1 -> "After 1 minute"
        else -> "After $minutes minutes"
    }

    fun wrongPin(triesLeft: Int): String = when (triesLeft) {
        0 -> "That PIN isn't right. The next wrong PIN starts a wait."
        1 -> "That PIN isn't right. 1 try left before a wait."
        else -> "That PIN isn't right. $triesLeft tries left before a wait."
    }

    const val fingerprintKeyNotForgotten = "The app lock is off, but the fingerprint key could not be removed."
    const val fingerprintKeyKept = "The fingerprint is off, but its key could not be removed."

    fun wait(millis: Long): String {
        val seconds = (millis + 999) / 1000
        return "Too many wrong PINs. Try again in ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}."
    }
}

/**
 * The app lock's settings (SPEC:R11): the lock on or off (turning it on asks for a new PIN twice; turning it off asks
 * for the current one), "Change PIN" (the current PIN, then the new one twice), "Lock after" one of [AppLock.TIMEOUTS],
 * and "Fingerprint" while the lock is on and the device has a strong fingerprint. A wrong current PIN counts as a
 * wrong try, as on the lock screen.
 */
@Composable
fun LockSettings(gate: Gate) {
    val scope = rememberCoroutineScope()
    val holder = remember(gate) { LockSettingsHolder(gate, scope) }
    LaunchedEffect(holder) { holder.load() }
    val c = MedicAllTheme.colours

    // Secret fields: plain remember, never saved state; emptied after every try and when the screen goes.
    val current = remember { TextFieldState() }
    val new = remember { TextFieldState() }
    val repeat = remember { TextFieldState() }
    DisposableEffect(Unit) {
        onDispose { listOf(current, new, repeat).forEach { it.clearText() } }
    }

    SettingsScreen(gate, LockSettingsText.title) {
        // Nothing to act on until the lock's state is read, so no action starts from a wrong guess of it.
        if (!holder.loaded) return@SettingsScreen
        Column(
            Modifier.padding(horizontal = Space.screenMargin),
            verticalArrangement = Arrangement.spacedBy(Space.steps(4)),
        ) {
            IconLine(
                if (holder.on) MedicAllIcons.Phosphor.Lock else MedicAllIcons.Phosphor.LockOpen,
                if (holder.on) LockSettingsText.on else LockSettingsText.off,
                c.text,
            )
            holder.message?.let { m ->
                IconLine(
                    if (m.done) MedicAllIcons.Phosphor.Check else MedicAllIcons.Phosphor.Info,
                    m.words,
                    if (m.error) c.error else c.text,
                    live = true,
                )
            }
            when (val form = holder.form) {
                null -> if (holder.on) {
                    PrimaryButton(LockSettingsText.changePin, enabled = !holder.busy) { holder.open(Form.CHANGE) }
                    SecondaryButton(LockSettingsText.turnOff, enabled = !holder.busy) { holder.open(Form.TURN_OFF) }
                } else {
                    PrimaryButton(LockSettingsText.turnOn, enabled = !holder.busy) { holder.open(Form.TURN_ON) }
                }
                else -> {
                    if (form != Form.TURN_ON) PinField(current, LockSettingsText.currentPin, LockSettingsText.currentPinTag)
                    if (form != Form.TURN_OFF) {
                        PinField(new, LockSettingsText.newPin, LockSettingsText.newPinTag)
                        PinField(repeat, LockSettingsText.repeatPin, LockSettingsText.repeatPinTag)
                    }
                    val confirm = when (form) {
                        Form.TURN_ON -> LockSettingsText.turnOnConfirm
                        Form.CHANGE -> LockSettingsText.saveNewPin
                        Form.TURN_OFF -> LockSettingsText.turnOffConfirm
                    }
                    PrimaryButton(confirm, enabled = !holder.busy) { holder.submit(form, current, new, repeat) }
                    SecondaryButton(LockSettingsText.cancel, enabled = !holder.busy) {
                        listOf(current, new, repeat).forEach { it.clearText() }
                        holder.close()
                    }
                }
            }
        }
        if (holder.on) {
            TimeoutChoice(holder)
            val fingerprint = gate.fingerprint
            if (fingerprint != null && fingerprint.available()) FingerprintRow(holder)
        }
    }
}

/** A PIN field: masked, the system number keyboard (SPEC:R119), its [label] above the digits. */
@Composable
private fun PinField(state: TextFieldState, label: String, tag: String) {
    OutlinedSecureTextField(
        state = state,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        colors = MedicAllComponents.textFieldColours(),
    )
}

/** "Lock after": one row per choice of [AppLock.TIMEOUTS], and nothing else (SPEC:R11). */
@Composable
private fun TimeoutChoice(holder: LockSettingsHolder) {
    val c = MedicAllTheme.colours
    Column(Modifier.fillMaxWidth()) {
        Text(
            LockSettingsText.lockAfter,
            style = MedicAllTheme.type.heading,
            color = c.text,
            modifier = Modifier.padding(horizontal = Space.screenMargin).semantics { heading() },
        )
        Column(Modifier.selectableGroup()) {
            for (minutes in AppLock.TIMEOUTS) {
                val selected = holder.timeout == minutes
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Space.target).focusRing()
                        .selectable(selected, enabled = !holder.busy, role = Role.RadioButton) { holder.chooseTimeout(minutes) }
                        .padding(horizontal = Space.screenMargin),
                    horizontalArrangement = Arrangement.spacedBy(Space.steps(3)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(LockSettingsText.timeout(minutes), style = MedicAllTheme.type.body, color = c.text, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** "Fingerprint": a switch row, shown only while the lock is on and a strong fingerprint is enrolled. */
@Composable
private fun FingerprintRow(holder: LockSettingsHolder) {
    val c = MedicAllTheme.colours
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.target).focusRing().testTag(LockSettingsText.fingerprintTag)
            .toggleable(holder.fingerprintOn, enabled = !holder.busy, role = Role.Switch) { holder.chooseFingerprint(it) }
            .padding(horizontal = Space.screenMargin, vertical = Space.steps(2)),
        horizontalArrangement = Arrangement.spacedBy(Space.steps(3)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(LockSettingsText.fingerprint, style = MedicAllTheme.type.body, color = c.text)
            Text(LockSettingsText.fingerprintWords, style = MedicAllTheme.type.caption, color = c.mutedText)
        }
        Switch(checked = holder.fingerprintOn, onCheckedChange = null, colors = MedicAllComponents.switchColours())
    }
}

internal enum class Form { TURN_ON, CHANGE, TURN_OFF }

/**
 * A line under the lock settings: in the error colour only when [error] (what went wrong, SPEC:R122); [done] (a change
 * made) takes the Check icon, anything else the Info icon, as a wrong current PIN and its wait do, in the text colour.
 */
internal data class Message(val words: String, val error: Boolean, val done: Boolean = !error)

/**
 * The lock settings' state, read from [AppLock] on the gate's IO dispatcher. Each change runs there too, then the gate
 * refreshes (SPEC:R11). PINs leave their fields as char arrays, which are zeroed once the lock has them.
 */
internal class LockSettingsHolder(private val gate: Gate, private val scope: CoroutineScope) {
    var on: Boolean by mutableStateOf(false)
        private set
    var timeout: Int by mutableIntStateOf(AppLock.DEFAULT_TIMEOUT)
        private set
    var fingerprintOn: Boolean by mutableStateOf(false)
        private set
    var form: Form? by mutableStateOf(null)
        private set
    var message: Message? by mutableStateOf(null)
        private set
    var busy: Boolean by mutableStateOf(false)
        private set

    /** Whether the lock's state has been read once; until then the screen offers nothing to act on. */
    var loaded: Boolean by mutableStateOf(false)
        private set

    private val lock get() = gate.device.lock

    suspend fun load() {
        val (isOn, minutes, finger) = withContext(gate.io) { Triple(lock.isOn, lock.timeoutMinutes, lock.fingerprintOn) }
        on = isOn
        timeout = minutes
        fingerprintOn = finger
        loaded = true
    }

    fun open(f: Form) {
        form = f
        message = null
    }

    fun close() {
        form = null
    }

    /** Tries [form] with what the fields hold, then empties them. */
    fun submit(form: Form, current: TextFieldState, new: TextFieldState, repeat: TextFieldState) {
        if (busy) {
            // A second tap before the first try ends: nothing is copied out of the fields.
            listOf(current, new, repeat).forEach { it.clearText() }
            return
        }
        val old = current.chars()
        val pin = new.chars()
        val again = repeat.chars()
        listOf(current, new, repeat).forEach { it.clearText() }
        val problem = when {
            form != Form.TURN_OFF && !pin.contentEquals(again) -> LockSettingsText.pinsDiffer
            form != Form.TURN_OFF && !pin.isPin() -> LockSettingsText.badDigits
            // A current PIN of any shape goes to the lock, which counts a wrong one as a try (SPEC:R11).
            else -> null
        }
        again.fill(ZERO)
        if (problem != null) {
            old.fill(ZERO)
            pin.fill(ZERO)
            message = Message(problem, error = true)
            return
        }
        val fingerprint = gate.fingerprint
        val fingerprintWasOn = fingerprintOn
        act {
            val verdict = try {
                withContext(gate.io) {
                    when (form) {
                        Form.TURN_ON -> {
                            lock.setPin(pin)
                            Verdict.Ok
                        }
                        Form.CHANGE -> lock.changePin(old, pin)
                        Form.TURN_OFF -> lock.turnOff(old)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } finally {
                old.fill(ZERO)
                pin.fill(ZERO)
            }
            // Turning the lock off turns its fingerprint off too: the key goes with it, apart from the verdict, so a
            // key that stays is said as such and never as "nothing was changed". With no fingerprint port at hand (no
            // activity attached) a key made while the fingerprint was on can't be removed now: that is said too.
            val keyKept = form == Form.TURN_OFF && verdict == Verdict.Ok &&
                if (fingerprint != null) !forgetKey(fingerprint) else fingerprintWasOn
            message = when (verdict) {
                null -> Message(LockSettingsText.somethingWentWrong, error = true)
                Verdict.Ok -> {
                    this.form = null
                    if (keyKept) {
                        Message(LockSettingsText.fingerprintKeyNotForgotten, error = true)
                    } else {
                        Message(
                            when (form) {
                                Form.TURN_ON -> LockSettingsText.lockTurnedOn
                                Form.CHANGE -> LockSettingsText.pinChanged
                                Form.TURN_OFF -> LockSettingsText.lockTurnedOff
                            },
                            error = false,
                        )
                    }
                }
                // A wrong PIN is not an error (SPEC:R122, SPEC:R119): words and the Info icon, in the text colour.
                is Verdict.Wrong -> Message(LockSettingsText.wrongPin(verdict.triesLeft), error = false, done = false)
                is Verdict.Wait -> Message(LockSettingsText.wait(verdict.millis), error = false, done = false)
            }
        }
    }

    fun chooseTimeout(minutes: Int) = act {
        if (attempt { lock.setTimeout(minutes) }) message = null
    }

    fun chooseFingerprint(on: Boolean) = act {
        val port = gate.fingerprint ?: return@act
        if (on) {
            if (!attempt { port.enroll() }) return@act
            // The key is made: when the lock can't keep the fingerprint on, the key goes again, so none is left unused.
            if (attempt { lock.setFingerprint(true) }) message = null else forgetKey(port)
        } else if (attempt { lock.setFingerprint(false) }) {
            message = if (forgetKey(port)) null else Message(LockSettingsText.fingerprintKeyKept, error = true)
        }
    }

    /** Forgets the fingerprint's key on the IO dispatcher; false when that failed. */
    private suspend fun forgetKey(port: FingerprintPort): Boolean = try {
        withContext(gate.io) { port.forget() }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** [change] on the IO dispatcher; false (and words shown) when it failed. */
    private suspend fun attempt(change: () -> Unit): Boolean = try {
        withContext(gate.io) { change() }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        message = Message(LockSettingsText.somethingWentWrong, error = true)
        false
    }

    /** Runs [action] unless another is running, then reads the lock again and refreshes the gate. */
    private fun act(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
                load()
            } finally {
                busy = false
                gate.refresh()
            }
        }
    }

    private fun TextFieldState.chars(): CharArray = text.let { t -> CharArray(t.length) { t[it] } }

    private fun CharArray.isPin(): Boolean = size in AppLock.PIN_DIGITS && all { it in '0'..'9' }

    private companion object {
        const val ZERO = '\u0000'
    }
}
