// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.ui.app.FingerprintPort
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.theme.FocusRingTarget
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource

object LockScreenText {
    /** The wordmark, the screen's heading (SPEC:R119). */
    const val title = "MedicAll"
    const val pin = "PIN"
    const val useFingerprint = "Use fingerprint"
    const val forgot = "Forgot your PIN?"

    /** A wrong PIN with [triesLeft] tries before a wait (SPEC:R11). */
    fun wrong(triesLeft: Int) = "Wrong PIN. $triesLeft ${if (triesLeft == 1) "try" else "tries"} left before a wait."

    const val wrongNoTries = "Wrong PIN. That was the last free try, so there is a wait."

    /** A wrong PIN after the free tries: each starts a longer wait (SPEC:R11). */
    const val wrongWait = "Wrong PIN. There is a wait before the next try."

    /** The wait in words, as m:ss rounded up (SPEC:R119). */
    fun tryAgainIn(millis: Long): String {
        val seconds = (millis + 999) / 1000
        return "Try again in ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    const val waitOver = "You can try again."
    const val fingerprintLost =
        "Fingerprint unlock is off because the phone's fingerprints changed. Use your PIN. You can turn fingerprint on again in Settings."
    const val couldNotCheck = "Couldn't check that. Try again."

    /** A PIN of the wrong length, which is not tried (SPEC:R11). */
    val pinDigits = "A PIN has ${AppLock.PIN_DIGITS.first} to ${AppLock.PIN_DIGITS.last} digits. Nothing was tried."
}

/** Test tags of the lock screen's marks. */
object LockScreenTags {
    const val info = "lock-info-icon"
    const val ring = "lock-countdown-ring"
}

/** The PIN's keyboard: the system number keyboard, masked, with Done submitting (SPEC:R119, owner's answer 1). */
internal val PinKeyboard = KeyboardOptions(
    keyboardType = KeyboardType.NumberPassword,
    imeAction = ImeAction.Done,
    autoCorrectEnabled = false,
)

/** What the PIN field takes: digits only, at most the longest PIN (SPEC:R11). */
private val PinInput = InputTransformation.maxLength(AppLock.PIN_DIGITS.last).then(
    InputTransformation { if (!asCharSequence().all { it in '0'..'9' }) revertAllChanges() },
)

/**
 * The lock screen (SPEC:R11, SPEC:R119), drawn without a band (SPEC:R116): the wordmark, the PIN field on the system
 * number keyboard, "Use fingerprint" when it is on, and "Forgot your PIN?". It has no keypad of its own.
 */
@Composable
fun LockScreen(gate: Gate) {
    LockScreen(gate, unlock = { pin -> gate.device.lock.unlock(pin) })
}

/** [LockScreen], with the PIN check [unlock] given (tests watch the arrays it is passed). */
@Composable
internal fun LockScreen(gate: Gate, unlock: (CharArray) -> Verdict) {
    val scope = rememberCoroutineScope()
    val model = remember(gate) { LockModel(gate, scope, unlock) }
    val port = gate.fingerprint
    var forgot by remember { mutableStateOf(false) }

    LaunchedEffect(model) { model.readRunningWait() }
    WaitTicker(model)
    if (forgot) {
        ForgotPin(model, port, onBack = { forgot = false; model.clearMessage() })
    } else {
        PinEntry(model, port, onForgot = { forgot = true; model.clearMessage() })
    }
}

/** The lock screen's own content: the PIN, the fingerprint and the link to Forgot PIN. */
@Composable
private fun PinEntry(model: LockModel, port: FingerprintPort?, onForgot: () -> Unit) {
    val c = MedicAllTheme.colours
    val pin = remember { TextFieldState() }
    val focus = remember { FocusRequester() }
    val fingerprintShown = model.fingerprintShown(port)

    LaunchedEffect(Unit) { if (!model.waiting) focus.requestFocus() }
    LaunchedEffect(model.waitEnds) { if (model.waitEnds > 0 && !model.waiting) focus.requestFocus() }
    // The prompt opens by itself when the screen opens, or when the activity's port arrives.
    LaunchedEffect(port) { if (port != null && fingerprintShown) model.askFingerprint(port) }

    LockColumn {
        Text(
            LockScreenText.title,
            style = MedicAllTheme.type.display,
            color = c.text,
            modifier = Modifier.semantics { heading() },
        )
        OutlinedSecureTextField(
            state = pin,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            enabled = !model.waiting,
            textStyle = MedicAllTheme.type.body.tabular(),
            label = { Text(LockScreenText.pin) },
            inputTransformation = PinInput,
            keyboardOptions = PinKeyboard,
            onKeyboardAction = { model.submitPin(pin) },
            colors = MedicAllComponents.textFieldColours(),
        )
        LockMessages(model)
        if (fingerprintShown && port != null) {
            FocusRingTarget { m ->
                OutlinedButton(
                    onClick = { model.askFingerprint(port) },
                    modifier = m.fillMaxWidth().heightIn(min = Space.target),
                    shape = MedicAllComponents.buttonShape,
                    colors = MedicAllComponents.secondaryButtonColours(),
                    border = MedicAllComponents.secondaryButtonBorder(enabled = true),
                ) {
                    Icon(painterResource(MedicAllIcons.Phosphor.Fingerprint), contentDescription = null, Modifier.size(Space.icon))
                    Spacer(Modifier.width(Space.steps(2)))
                    Text(LockScreenText.useFingerprint)
                }
            }
        }
        FocusRingTarget { m ->
            TextButton(onClick = onForgot, modifier = m.heightIn(min = Space.target)) {
                Text(LockScreenText.forgot, style = MedicAllTheme.type.body, color = c.link)
            }
        }
    }
}

/** The lock screens' column: on the ground, scrolling, above the keyboard and the system bars. */
@Composable
internal fun LockColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MedicAllTheme.colours.ground)
            .windowInsetsPadding(WindowInsets.systemBars).imePadding()
            .verticalScroll(rememberScrollState())
            .padding(Space.screenMargin),
        verticalArrangement = Arrangement.spacedBy(Space.steps(4)),
    ) { content() }
}

/** The message under the field, the wait and the end of the wait, each a polite live region. */
@Composable
internal fun LockMessages(model: LockModel) {
    val c = MedicAllTheme.colours
    model.message?.let { message ->
        // The lock screen uses no red (SPEC:R119): a wrong PIN or passphrase, and a check that failed, in the text colour.
        InfoLine(message.words)
    }
    if (model.waiting) {
        val announced = remember(model.waitStarts) { LockScreenText.tryAgainIn(model.waitTotal) }
        Row(
            Modifier.semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                // Announced once, at the start; the ticking words are read only when visited.
                contentDescription = announced
            },
            horizontalArrangement = Arrangement.spacedBy(Space.steps(3)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The ring in the accent (SPEC:R119); the words carry the time too, so the ring is ornament.
            CircularProgressIndicator(
                progress = { (model.waitLeft.toFloat() / model.waitTotal).coerceIn(0f, 1f) },
                modifier = Modifier.size(Space.target).testTag(LockScreenTags.ring),
                color = c.accent,
                trackColor = c.line,
            )
            Text(
                LockScreenText.tryAgainIn(model.waitLeft),
                style = MedicAllTheme.type.body.tabular(),
                color = c.text,
                modifier = Modifier.weight(1f),
            )
        }
    } else if (model.waitEnds > 0) {
        InfoLine(LockScreenText.waitOver)
    }
    if (model.fingerprintLost) InfoLine(LockScreenText.fingerprintLost)
}

/** [words] with the Info icon, in the text colour, as a polite live region. */
@Composable
private fun InfoLine(words: String) {
    val colour = MedicAllTheme.colours.text
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Space.steps(2)),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painterResource(MedicAllIcons.Phosphor.Info),
            contentDescription = null,
            modifier = Modifier.size(Space.icon).testTag(LockScreenTags.info),
            tint = colour,
        )
        Text(words, style = MedicAllTheme.type.body, color = colour, modifier = Modifier.weight(1f))
    }
}

/** Counts a wait down; at its start the keyboard closes and the focus leaves the field (SPEC:R119). */
@Composable
private fun WaitTicker(model: LockModel) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(model.waitStarts) {
        if (!model.waiting) return@LaunchedEffect
        keyboard?.hide()
        focusManager.clearFocus(force = true)
        model.countDown()
    }
}

/** What the screen says under the field. */
internal class LockMessage(val words: String)

/**
 * The lock screen's state and its calls to the lock: each try runs on the gate's IO dispatcher, never in a composable.
 * The typed secret is copied into a [CharArray] that is cleared once the try is over, and the field is emptied at once.
 * Compose's [TextFieldState] itself keeps the typed text in Strings, which cannot be zeroed: they stay in memory until
 * the garbage collector reclaims them. A wait is read from the lock's own clock ([AppLock.waitLeft]), at open and on
 * each tick, so time the phone slept through counts.
 * After an unlock or a removed PIN the gate is refreshed, which takes the lock screen away (SPEC:R11).
 */
internal class LockModel(
    private val gate: Gate,
    private val scope: CoroutineScope,
    private val unlock: (CharArray) -> Verdict,
) {
    private val lock get() = gate.device.lock

    var message: LockMessage? by mutableStateOf(null)
        private set

    /** A try is with the lock: further submits wait for it. */
    var busy by mutableStateOf(false)
        private set

    var waitTotal by mutableLongStateOf(0L)
        private set
    var waitLeft by mutableLongStateOf(0L)
        private set

    /** Counts the waits started, and those ended, so the screen reacts to each. */
    var waitStarts by mutableIntStateOf(0)
        private set
    var waitEnds by mutableIntStateOf(0)
        private set

    val waiting: Boolean get() = waitLeft > 0

    /** The fingerprint's key was lost on this screen (a new fingerprint enrolled): it is off, and said once. */
    var fingerprintLost by mutableStateOf(false)
        private set

    fun clearMessage() {
        message = null
    }

    fun fingerprintShown(port: FingerprintPort?): Boolean =
        port != null && !fingerprintLost && lock.fingerprintOn && port.available()

    /**
     * Tries the PIN typed in [field] (the keyboard's Done). Fewer or more digits than a PIN has (SPEC:R11: 4 to 6) never
     * reach the lock, so they cost no try: the field empties and the length is said.
     */
    fun submitPin(field: TextFieldState) {
        if (!busy && !waiting && field.text.isNotEmpty() && field.text.length !in AppLock.PIN_DIGITS) {
            field.clearText()
            message = LockMessage(LockScreenText.pinDigits)
            return
        }
        submit(field, forgotten = false, check = { unlock(it) })
    }

    /**
     * Removes a forgotten PIN with the passphrase typed in [field]; on success the fingerprint's key goes too, after the
     * gate is refreshed, so a key store that fails cannot hide a PIN already removed.
     */
    fun removePin(field: TextFieldState, port: FingerprintPort?) = submit(
        field,
        forgotten = true,
        check = { gate.device.removeForgottenPin(it) },
        afterOk = { port?.let { runCatching { it.forget() } } },
    )

    private fun submit(field: TextFieldState, forgotten: Boolean, check: (CharArray) -> Verdict, afterOk: () -> Unit = {}) {
        if (busy || waiting || field.text.isEmpty()) return
        busy = true
        val typed = field.text.let { text -> CharArray(text.length) { text[it] } }
        field.clearText()
        scope.launch(gate.io) {
            try {
                val verdict = try {
                    check(typed)
                } finally {
                    typed.fill('\u0000')
                }
                answer(verdict, forgotten)
                if (verdict == Verdict.Ok) afterOk()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = LockMessage(LockScreenText.couldNotCheck)
                // A check that throws counts as a wrong try (AppLock), so it may have started a wait: show it.
                val left = runCatching { lock.waitLeft() }.getOrDefault(0L)
                if (left > 0) startWait(left)
            } finally {
                busy = false
            }
        }.invokeOnCompletion {
            // Also when the screen's scope is cancelled before the try starts: the copy never outlives it.
            typed.fill('\u0000')
        }
    }

    private fun answer(verdict: Verdict, forgotten: Boolean) {
        when (verdict) {
            Verdict.Ok -> {
                message = null
                gate.refresh()
            }
            is Verdict.Wrong -> if (verdict.triesLeft > 0) {
                message = LockMessage(if (forgotten) ForgotPinText.wrong(verdict.triesLeft) else LockScreenText.wrong(verdict.triesLeft))
            } else {
                // The last free try: the lock's first wait has just started (SPEC:R11).
                message = LockMessage(if (forgotten) ForgotPinText.wrongNoTries else LockScreenText.wrongNoTries)
                startWait(lock.waitLeft().takeIf { it > 0 } ?: AppLock.FIRST_WAIT)
            }
            is Verdict.Wait -> {
                // Usually this wrong try starting the next, longer wait: the screen follows any running wait (read at
                // open, then on the lock's clock) and takes no try during it. A try sent before the screen has read a
                // wait already running is answered Wait untried, and these words then call it wrong (refinement W1).
                message = LockMessage(if (forgotten) ForgotPinText.wrongWait else LockScreenText.wrongWait)
                startWait(verdict.millis)
            }
        }
    }

    private fun startWait(millis: Long) {
        waitTotal = millis
        waitLeft = millis
        waitStarts++
    }

    /** Shows a wait already running when the screen opens (after a restart or a rotation), read from the lock. */
    suspend fun readRunningWait() {
        val left = lockWaitLeft() ?: return
        if (left > 0 && !waiting) startWait(left)
    }

    /**
     * Runs the wait down to the displayed whole seconds, reading the time left from the lock's clock after each step:
     * `delay` stops while the phone sleeps, the lock's clock does not (SPEC:R119).
     */
    suspend fun countDown() {
        while (waitLeft > 0) {
            val step = (waitLeft % 1000).let { if (it == 0L) 1000L else it }
            delay(step)
            waitLeft = lockWaitLeft() ?: (waitLeft - step).coerceAtLeast(0)
        }
        waitEnds++
    }

    /** The lock's wait left, read on the gate's IO dispatcher; null when it could not be read. */
    private suspend fun lockWaitLeft(): Long? = try {
        withContext(gate.io) { lock.waitLeft() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Shows the system prompt: a pass unlocks; a lost key turns the fingerprint off and falls back to the PIN. */
    fun askFingerprint(port: FingerprintPort) {
        port.ask(
            passed = {
                scope.launch(gate.io) {
                    try {
                        lock.unlockedByFingerprint()
                        message = null
                        gate.refresh()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        message = LockMessage(LockScreenText.couldNotCheck)
                    }
                }
            },
            notPassed = { words -> message = LockMessage(words) },
            lost = {
                fingerprintLost = true
                scope.launch(gate.io) {
                    try {
                        lock.setFingerprint(false)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // The key is gone either way; the switch is set again from Settings.
                    }
                    // A key store that throws here must not end the app: the key is unusable either way.
                    runCatching { port.forget() }
                }
            },
        )
    }
}
