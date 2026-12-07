// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.firstrun

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.hazia.medicall.core.crypto.MIN_PASSPHRASE
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.theme.FocusRingTarget
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.focusRing
import org.jetbrains.compose.resources.painterResource

object FirstRunText {
    const val title = "Welcome to MedicAll"
    const val passphraseTitle = "Sync folder passphrase"

    fun stepOf(n: Int) = "Step $n of $FIRST_RUN_STEPS"

    /** SPEC:R01's English text, verbatim. */
    const val purpose = "MedicAll is a safe place to gather all medical information, for one or more people. It covers a broad range, " +
        "from keeping track of medicines and doctor's appointments to logging symptoms and test results. All information is " +
        "encrypted on the device and in backups, and MedicAll connects to the internet only when you ask it to update the " +
        "medicine list. Its charts can show several events and symptoms at once, for anyone who wants a visual picture of " +
        "possible correlations and patterns. None of this is medical advice and must not be treated as such. Always consult " +
        "your doctor and seek advice from a professional."

    const val continueLabel = "Continue"
    const val back = "Back"

    const val folderTitle = "Your sync folder"
    const val folderWords = "MedicAll keeps its records in a folder that Syncthing keeps the same on each of your devices."
    const val create = "Create a new sync folder"
    const val join = "Join one you already use"
    fun chosen(name: String) = "Folder: $name"
    const val unnamedFolder = "Sync folder"

    const val passphrase = "Passphrase"
    const val passphraseAgain = "Passphrase again"
    const val show = "Show passphrase"
    const val hide = "Hide passphrase"
    const val keepIt = "Keep it like a recovery code. It can't be recovered."
    val atLeast = "At least $MIN_PASSPHRASE characters"
    const val typeAgain = "Type it again to check it."
    const val mismatch ="The two passphrases don't match."
    const val wrongPassphrase = "This passphrase doesn't open the folder. Check it and try again."
    const val notArrived = "The key from your other device hasn't arrived yet. Let Syncthing finish, then try again."
    const val damaged = "This folder's key file can't be read. Nothing was changed."
    const val noKeyFile = "This folder has no key file. Choose the folder again."
    const val noDataYet = "This folder has no MedicAll data yet. Nothing was written. Wait for Syncthing to bring it from your " +
        "other device and try again, or go back and choose \u201cCreate a new sync folder\u201d."
    const val noDataYetJoin = "This folder has no MedicAll data yet. Nothing was written. Wait for Syncthing to bring it " +
        "from your other device, then try again."
    const val failed = "That didn't work. Nothing was lost; try again."
    const val tryAgain = "Try again"

    const val profileTitle = "Your profile"
    const val name = "Name"
    const val birthDate = "Birth date (optional)"
    const val birthDateHint = "As year-month-day, for example 1990-04-25."
    const val nameNeeded = "Type a name."
    const val dateWrong = "Type a birth date from 1900-01-01 to today, as 1990-04-25."
    const val shownTitle = "Profiles on this device"
    const val shownWords = "This folder already holds profiles. Choose which ones this device shows."

    const val lockTitle = "App lock"
    const val lockWords = "A PIN keeps MedicAll closed when someone else holds your phone. It is optional, and you can set it later in Settings."
    const val pin = "PIN"
    const val pinAgain = "PIN again"
    const val pinDigits = "4 to 6 digits"
    const val pinMismatch = "The two PINs don't match."
    const val setPin = "Set a PIN"
    const val notNow = "Not now"

    const val joinTitle = "Join another folder"
    const val joinWords = "Choose the folder, then type its passphrase."
    const val chooseFolder = "Choose folder"
    fun reopenWords(label: String) = "Type the passphrase of $label. It may have been changed on another device."
    const val notNowWords = "Not now leaves this folder shut. You can open it later from Sync folders."
    const val open = "Open"
}

/** Test tags of first run's fields and its notice icon. */
object FirstRunTags {
    const val passphrase = "firstrun.passphrase"
    const val passphraseAgain = "firstrun.passphraseAgain"
    const val name = "firstrun.name"
    const val birthDate = "firstrun.birthDate"
    const val pin = "firstrun.pin"
    const val pinAgain = "firstrun.pinAgain"
    const val noticeIcon = "firstrun.noticeIcon"
}

/**
 * First run, with no sync folder joined (SPEC:R110), drawn without a band (SPEC:R116): the purpose (SPEC:R01), the
 * folder, its passphrase (SPEC:R109), the profile, then an optional PIN (SPEC:R11), each step titled with
 * "Step n of 5". It ends by refreshing the gate, which then draws the profile.
 */
@Composable
fun FirstRun(gate: Gate) {
    // The holder ends itself once the gate moves past first run (not on a rotation, nor the lock), drawn again or not.
    val state = remember(gate) { firstRunOf(gate) }
    // Once this composition has applied: the holder's answer is never written while the snapshot it was made in is open.
    LaunchedEffect(state) { state.startResume() }
    // Until the device says whether first run resumes, the ground alone: no step to tap and then be overtaken.
    if (state.resuming) return Box(Modifier.fillMaxSize().background(MedicAllTheme.colours.ground))
    // The device failed while first run resumed: never back to its first step, which can't finish with a folder joined.
    if (state.resumeFailed) return ResumeFailed(state)
    when (state.step) {
        FirstRunStep.PURPOSE -> PurposeStep(state)
        FirstRunStep.FOLDER -> FolderStep(gate, state)
        FirstRunStep.PASSPHRASE -> CreateOrJoinPassphrase(state)
        FirstRunStep.PROFILE -> if (state.existing.isEmpty()) NewProfileStep(state) else ShownProfilesStep(state)
        FirstRunStep.APP_LOCK -> AppLockStep(state)
    }
}

/**
 * The passphrase of sync folder [folder], which did not open (SPEC:R109); with no [folder], joining another one
 * (SPEC:R110), where the folder is chosen first and a visible "Back" leaves, since the screen has no band
 * (SPEC:R116). The passphrase is typed once, and a folder joined here never gets a key made from it (SPEC:R109).
 * When the gate asks for [folder]'s passphrase, "Not now" leaves that folder shut and goes on to the others.
 * [onDone] runs once the folder opened, after the gate has been asked to refresh (the refresh may still be running),
 * on the gate's IO dispatcher: it may set snapshot state, nothing bound to the main thread.
 */
@Composable
fun PassphraseStep(gate: Gate, folder: FolderView?, onDone: () -> Unit = {}) {
    // Joining another folder (on the stack as Screen.JoinFolder) picks one: its holder is kept while the screen is on
    // the stack, so a folder picked while the lock closed is answered to it after the unlock (SPEC:R11, SPEC:R16).
    val state = if (folder == null) gate.held(Screen.JoinFolder) { PassphraseState(gate, null) }
    else remember(gate, folder) { PassphraseState(gate, folder) }
    LaunchedEffect(state, gate.picker) { state.pickerIs(gate.picker) }
    val gateState by gate.state.collectAsState()
    // Asked by the gate (not from Sync folders, which has its own way out): "Not now" is offered.
    val asked = folder != null && (gateState as? GateState.NeedsPassphrase)?.folder?.id == folder.id
    val notNow = { if (folder != null && !state.busy) gate.skipPassphrase(folder.id) }
    SystemBack(enabled = asked, onBack = notNow)
    // One field per folder: a passphrase typed for one folder never stays for the next.
    val passphrase = remember(folder?.id) { TextFieldState() }
    val done by rememberUpdatedState(onDone)
    val long = passphrase.text.length >= MIN_PASSPHRASE
    val canSend = state.ready && long && !state.busy
    val send = { if (canSend) state.submit(passphrase.chars()) { done() } }
    StepScreen(
        heading = if (folder == null) FirstRunText.joinTitle else FirstRunText.passphraseTitle,
        step = null,
        back = if (folder == null) ({ gate.back() }) else null,
    ) {
        if (folder != null) {
            Body(FirstRunText.reopenWords(folder.label))
        } else {
            Body(FirstRunText.joinWords)
            SecondaryButton(FirstRunText.chooseFolder, enabled = gate.picker != null && !state.busy && !state.picking) { state.chooseFolder() }
            state.folderName?.let { Body(FirstRunText.chosen(it)) }
        }
        SecretField(passphrase, FirstRunText.passphrase, FirstRunTags.passphrase, digits = false, revealable = true, last = true, onDone = send)
        if (!long) Hint(FirstRunText.atLeast)
        state.notice?.let { NoticeLine(it) }
        PrimaryButton(if (folder != null) FirstRunText.open else FirstRunText.continueLabel, enabled = canSend, onClick = send)
        if (asked) {
            SecondaryButton(FirstRunText.notNow, enabled = !state.busy, onClick = notNow)
            Hint(FirstRunText.notNowWords)
        }
    }
}

/** First run could not resume (SPEC:R110): what went wrong, and Try again, which asks the device again. */
@Composable
private fun ResumeFailed(state: FirstRunState) {
    StepScreen(FirstRunText.title, step = null) {
        state.notice?.let { NoticeLine(it) }
        PrimaryButton(FirstRunText.tryAgain, enabled = true) { state.retryResume() }
    }
}

@Composable
private fun PurposeStep(state: FirstRunState) {
    StepScreen(FirstRunText.title, FirstRunStep.PURPOSE) {
        Body(FirstRunText.purpose)
        PrimaryButton(FirstRunText.continueLabel, enabled = true) { state.toFolder() }
    }
}

@Composable
private fun FolderStep(gate: Gate, state: FirstRunState) {
    LaunchedEffect(state, gate.picker) { state.pickerIs(gate.picker) }
    // The picker comes with the activity: while detached, or while it is open, the buttons wait for it.
    val canPick = gate.picker != null && !state.picking && !state.busy
    StepScreen(FirstRunText.folderTitle, FirstRunStep.FOLDER) {
        Body(FirstRunText.folderWords)
        PrimaryButton(FirstRunText.create, enabled = canPick) { state.chooseFolder(FolderChoice.CREATE) }
        SecondaryButton(FirstRunText.join, enabled = canPick) { state.chooseFolder(FolderChoice.JOIN) }
    }
}

@Composable
private fun CreateOrJoinPassphrase(state: FirstRunState) {
    val creating = state.choice == FolderChoice.CREATE
    val first = remember { TextFieldState() }
    val again = remember { TextFieldState() }
    val long = first.text.length >= MIN_PASSPHRASE
    val canSend = long && (!creating || again.text.isNotEmpty()) && !state.busy
    val send = { if (canSend) state.submitPassphrase(first.chars(), if (creating) again.chars() else null) }
    // Once joined (a retry after a later failure), there is no going back to another folder.
    StepScreen(FirstRunText.passphraseTitle, FirstRunStep.PASSPHRASE, back = if (state.joined) null else ({ state.backToFolder() })) {
        Body(FirstRunText.chosen(state.folderName ?: FirstRunText.unnamedFolder))
        Body(FirstRunText.keepIt)
        SecretField(first, FirstRunText.passphrase, FirstRunTags.passphrase, digits = false, revealable = true, last = !creating, onDone = send)
        if (creating) {
            SecretField(again, FirstRunText.passphraseAgain, FirstRunTags.passphraseAgain, digits = false, revealable = true, last = true, onDone = send)
        }
        if (!long) Hint(FirstRunText.atLeast) else if (creating && again.text.isEmpty()) Hint(FirstRunText.typeAgain)
        state.notice?.let { NoticeLine(it) }
        PrimaryButton(FirstRunText.continueLabel, enabled = canSend, onClick = send)
    }
}

@Composable
private fun NewProfileStep(state: FirstRunState) {
    val name = remember { TextFieldState() }
    val birthDate = remember { TextFieldState() }
    StepScreen(FirstRunText.profileTitle, FirstRunStep.PROFILE) {
        PlainField(name, FirstRunText.name, FirstRunTags.name)
        PlainField(birthDate, FirstRunText.birthDate, FirstRunTags.birthDate)
        Hint(FirstRunText.birthDateHint)
        state.notice?.let { NoticeLine(it) }
        PrimaryButton(FirstRunText.continueLabel, enabled = !state.busy) {
            state.addProfile(name.text.toString(), birthDate.text.toString())
        }
    }
}

/** The folder already holds profiles: this device's "shown" switch for each (SPEC:R110). */
@Composable
private fun ShownProfilesStep(state: FirstRunState) {
    val c = MedicAllTheme.colours
    StepScreen(FirstRunText.shownTitle, FirstRunStep.PROFILE) {
        Body(FirstRunText.shownWords)
        for (p in state.existing) {
            Row(
                Modifier.fillMaxWidth().focusRing()
                    .toggleable(value = p.shown, enabled = !state.busy, role = Role.Switch) { state.setShown(p, it) }
                    .heightIn(min = Space.target),
                horizontalArrangement = Arrangement.spacedBy(Space.steps(4)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(p.name, style = MedicAllTheme.type.body, color = c.text, modifier = Modifier.weight(1f))
                Switch(checked = p.shown, onCheckedChange = null, enabled = !state.busy, colors = MedicAllComponents.switchColours())
            }
        }
        state.notice?.let { NoticeLine(it) }
        PrimaryButton(FirstRunText.continueLabel, enabled = !state.busy) { state.profilesDone() }
    }
}

/** The optional PIN (SPEC:R11): 4 to 6 digits, typed twice, or "Not now". */
@Composable
private fun AppLockStep(state: FirstRunState) {
    val pin = remember { TextFieldState() }
    val again = remember { TextFieldState() }
    val pinOk = pin.text.isPin()
    val set = { if (pinOk && !state.busy) state.setPin(pin.chars(), again.chars()) }
    StepScreen(FirstRunText.lockTitle, FirstRunStep.APP_LOCK) {
        Body(FirstRunText.lockWords)
        SecretField(pin, FirstRunText.pin, FirstRunTags.pin, digits = true, revealable = false, onDone = set)
        SecretField(again, FirstRunText.pinAgain, FirstRunTags.pinAgain, digits = true, revealable = false, last = true, onDone = set)
        if (!pinOk) Hint(FirstRunText.pinDigits)
        state.notice?.let { NoticeLine(it) }
        PrimaryButton(FirstRunText.setPin, enabled = pinOk && !state.busy, onClick = set)
        SecondaryButton(FirstRunText.notNow, enabled = !state.busy) { state.skipPin() }
    }
}

/**
 * A screen without a band (SPEC:R116) on the ground: an optional "Back", then "Step n of 5" in Caption over [heading],
 * then [content]. It scrolls and rises above the keyboard, so the primary button is never under it. The system's Back
 * does what the visible "Back" does, and nothing else here.
 */
@Composable
private fun StepScreen(heading: String, step: FirstRunStep?, back: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = MedicAllTheme.colours
    if (back != null) SystemBack(enabled = true, onBack = back)
    Column(
        Modifier.fillMaxSize().background(c.ground).windowInsetsPadding(WindowInsets.systemBars).imePadding()
            .verticalScroll(rememberScrollState()).padding(Space.screenMargin),
        verticalArrangement = Arrangement.spacedBy(Space.steps(4)),
    ) {
        if (back != null) {
            FocusRingTarget { m ->
                TextButton(onClick = back, modifier = m, shape = MedicAllComponents.buttonShape, colors = MedicAllComponents.secondaryButtonColours()) {
                    Icon(painterResource(MedicAllIcons.Phosphor.ArrowLeft), contentDescription = null, Modifier.size(Space.icon))
                    Text(FirstRunText.back, modifier = Modifier.padding(start = Space.steps(2)))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.steps(1))) {
            if (step != null) Text(FirstRunText.stepOf(step.number), style = MedicAllTheme.type.caption, color = c.mutedText)
            Text(heading, style = MedicAllTheme.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
        }
        content()
    }
}

@Composable
private fun Body(words: String) {
    Text(words, style = MedicAllTheme.type.body, color = MedicAllTheme.colours.text)
}

/** Why a button waits (too short, not digits): muted, not an error. */
@Composable
private fun Hint(words: String) {
    Text(words, style = MedicAllTheme.type.body, color = MedicAllTheme.colours.mutedText)
}

/** A notice with the Info icon and words, a polite live region; the error colour only for an error (SPEC:R122). */
@Composable
private fun NoticeLine(notice: Notice) {
    val c = MedicAllTheme.colours
    val colour = if (notice.isError) c.error else c.text
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Space.steps(2)),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(painterResource(MedicAllIcons.Phosphor.Info), contentDescription = null, Modifier.size(Space.icon).testTag(FirstRunTags.noticeIcon), tint = colour)
        Text(notice.words, style = MedicAllTheme.type.body, color = colour, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PrimaryButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    FocusRingTarget(Modifier.fillMaxWidth()) { m ->
        Button(onClick = onClick, enabled = enabled, modifier = m.fillMaxWidth(), shape = MedicAllComponents.buttonShape, colors = MedicAllComponents.buttonColours()) {
            Text(label)
        }
    }
}

@Composable
private fun SecondaryButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    FocusRingTarget(Modifier.fillMaxWidth()) { m ->
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = m.fillMaxWidth(),
            shape = MedicAllComponents.buttonShape,
            colors = MedicAllComponents.secondaryButtonColours(),
            border = MedicAllComponents.secondaryButtonBorder(enabled),
        ) {
            Text(label)
        }
    }
}

@Composable
private fun PlainField(state: TextFieldState, label: String, tag: String) {
    OutlinedTextField(
        state = state,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) },
        textStyle = MedicAllTheme.type.body,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        shape = MedicAllComponents.buttonShape,
        colors = MedicAllComponents.textFieldColours(),
    )
}

/**
 * A passphrase or PIN field, held by its caller in `remember { TextFieldState() }`, never in saved state. A passphrase
 * can be shown and hidden (Eye, EyeSlash); a PIN opens the system's number keyboard (SPEC:R119).
 */
@Composable
private fun SecretField(
    state: TextFieldState,
    label: String,
    tag: String,
    digits: Boolean,
    revealable: Boolean,
    last: Boolean = false,
    onDone: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    OutlinedSecureTextField(
        state = state,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) },
        textStyle = MedicAllTheme.type.body,
        trailingIcon = if (!revealable) null else {
            {
                IconButton(onClick = { shown = !shown }, modifier = Modifier.focusRing().size(Space.target)) {
                    Icon(
                        painterResource(if (shown) MedicAllIcons.Phosphor.EyeSlash else MedicAllIcons.Phosphor.Eye),
                        contentDescription = if (shown) FirstRunText.hide else FirstRunText.show,
                        modifier = Modifier.size(Space.icon),
                        tint = MedicAllTheme.colours.text,
                    )
                }
            }
        },
        textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (digits) KeyboardType.NumberPassword else KeyboardType.Password,
            imeAction = if (last) ImeAction.Done else ImeAction.Next,
        ),
        onKeyboardAction = if (last) KeyboardActionHandler { onDone() } else null,
        shape = MedicAllComponents.buttonShape,
        colors = MedicAllComponents.textFieldColours(),
    )
}

/** A copy of the field's text for the device; the caller's state holder clears it after use. */
private fun TextFieldState.chars(): CharArray {
    val t = text
    return CharArray(t.length) { t[it] }
}

private fun CharSequence.isPin(): Boolean = length in 4..6 && all { it in '0'..'9' }
