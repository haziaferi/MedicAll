package com.hazia.medicall.ui.screens.lock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.ImeOptions
import androidx.compose.ui.text.input.KeyboardType
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.FakeFingerprint
import com.hazia.medicall.ui.app.FingerprintPort
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.Root
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.app.assertNoTextCut
import com.hazia.medicall.ui.app.setLargeFontContent
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.coloursOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The lock screen and Forgot PIN (SPEC:R11, SPEC:R119, SPEC:R122). Invented names only (SPEC:R06). */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class LockScreenTest {

    private val pin = "1234"
    private val profileName = "Profile A"
    private val passphraseA = "folder a passphrase"
    private val passphraseB = "folder b passphrase"

    /** The gate's IO: nothing reaches the device until a test step runs it. */
    private val io = StepDispatcher()

    /** The colours the screen is drawn in, to tell the text colour from the error colour (SPEC:R122). */
    private val colours = coloursOf(Palette.DEFAULT, dark = false)

    /** Counts the times the screen closes the system keyboard. */
    private class FakeKeyboard : SoftwareKeyboardController {
        var hides = 0
        override fun show() = Unit
        override fun hide() {
            hides++
        }
    }

    /** The device [device] made last, whose lock clock [tick] moves. */
    private lateinit var lastDevice: FakeDevice

    /** A device whose lock is on with [pin] (so it starts locked), with two open folders and one shown profile. */
    private fun device(lock: LockState = FakeDevice.pinnedLock(pin)) =
        FakeDevice(lock).also { lastDevice = it }.apply {
            addFolder("folder-a", "Folder A")
            addFolder("folder-b", "Folder B")
            addShownProfile("folder-a", "profile-a", profileName)
            passphrases += passphraseA
            passphrases += passphraseB
        }

    private fun fingerprintOn() = FakeDevice.pinnedLock(pin).copy(fingerprint = true)

    private fun ComposeUiTest.show(gate: Gate, keyboard: FakeKeyboard = FakeKeyboard(), screen: @Composable () -> Unit = { Root(gate) }) =
        setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                MedicAllTheme(Palette.DEFAULT, dark = false) { screen() }
            }
        }

    /** Lets the device answer, then lets the screen catch up. */
    private fun ComposeUiTest.deviceAnswers() {
        waitForIdle()
        io.run()
        waitForIdle()
    }

    /** With the clock held: the device answers and the screen draws, a few rounds over. */
    private fun ComposeUiTest.settle() {
        repeat(3) {
            io.run()
            mainClock.advanceTimeByFrame()
        }
    }

    /** The screen's clock moves [screenMillis] while the lock's own moves [lockMillis], then the screen catches up. */
    private fun ComposeUiTest.tick(screenMillis: Long, lockMillis: Long) {
        lastDevice.clock += lockMillis
        mainClock.advanceTimeBy(screenMillis)
        settle()
    }

    /** The one text field on screen, enabled or not (a disabled one has no SetText action). */
    private fun ComposeUiTest.field(): SemanticsNodeInteraction =
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))

    private fun ComposeUiTest.enterPin(typed: String) {
        field().performTextInput(typed)
        field().performImeAction()
        deviceAnswers()
    }

    /** The colour [text] is drawn in, read from its text layout. */
    private fun ComposeUiTest.colourOf(text: String) =
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().let { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            layouts.single().layoutInput.style.color
        }

    @Test
    fun pinFieldUsesNumberPasswordKeyboard_SPEC_R119() = runComposeUiTest {
        val gate = Gate(device(), io)
        // What the field itself asks of the system keyboard when it starts typing.
        val asked = mutableListOf<ImeOptions>()
        val watch = PlatformTextInputInterceptor { request, next ->
            asked += request.imeOptions
            next.startInputMethod(request)
        }
        show(gate) { InterceptPlatformTextInput(watch) { Root(gate) } }
        deviceAnswers()
        field().assertIsFocused()
        field().performTextInput("1")
        // The system number keyboard, masked, with Done as its action (SPEC:R119; owner's answer 1, 2026-12-02).
        assertTrue(asked.isNotEmpty(), "the focused field opens the keyboard")
        assertEquals(KeyboardType.NumberPassword, asked.last().keyboardType)
        assertEquals(ImeAction.Done, asked.last().imeAction)
        field().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        field().performTextClearance()
        onNodeWithText(LockScreenText.title).assert(isHeading())
        // No keypad of its own: no digit is a button.
        for (digit in 0..9) onAllNodes(hasClickAction() and hasText("$digit")).assertCountEquals(0)
        // Digits only, at most six (SPEC:R11).
        for (typed in listOf("12", "a", "3456", "7")) field().performTextInput(typed)
        assertEquals("123456", field().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test
    fun doneSubmits() = runComposeUiTest {
        val fake = device()
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        assertEquals(GateState.Locked, gate.state.value)
        enterPin(pin)
        assertFalse(fake.lock.isLocked)
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText(profileName).assertExists()
        onNodeWithText(LockScreenText.title).assertDoesNotExist()
    }

    @Test
    fun pinArrayIsClearedAfterUse() = runComposeUiTest {
        val fake = device()
        val gate = Gate(fake, io)
        val passed = mutableListOf<CharArray>()
        show(gate) { LockScreen(gate, unlock = { typed -> passed += typed; fake.lock.unlock(typed) }) }
        deviceAnswers()
        enterPin("9999")
        enterPin(pin)
        assertEquals(2, passed.size)
        assertTrue(passed.all { typed -> typed.all { it == '\u0000' } }, "every PIN array is zeroed after the try")
    }

    // SPEC:R11 a PIN is 4 to 6 digits: fewer never reach the lock, so they cost none of the free tries.
    @Test
    fun shortPinCostsNoTry_SPEC_R11() = runComposeUiTest {
        val fake = device()
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        repeat(AppLock.FREE_TRIES) { enterPin("12") }
        onNodeWithText(LockScreenText.pinDigits).assertExists()
        assertEquals(colours.text, colourOf(LockScreenText.pinDigits))
        assertEquals("", field().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        // Five short tries later, the PIN still opens at once: none of them was counted.
        enterPin(pin)
        assertFalse(fake.lock.isLocked)
    }

    @Test
    fun wrongPinShowsWordsAndIconNoErrorState_SPEC_R119() = runComposeUiTest {
        val fake = device()
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        enterPin("9999")
        assertTrue(fake.lock.isLocked)
        val words = LockScreenText.wrong(4)
        assertEquals("Wrong PIN. 4 tries left before a wait.", words)
        onNodeWithText(words).assertExists()
        onNodeWithTag(LockScreenTags.info, useUnmergedTree = true).assertExists()
        // In the text colour, never the error colour or the field's error state (SPEC:R119, SPEC:R122).
        assertEquals(colours.text, colourOf(words))
        assertNotEquals(colours.error, colourOf(words))
        field().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        // A polite live region, and the field is emptied for the next try.
        onNode(hasText(words) and SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)).assertExists()
        assertEquals("", field().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertEquals("Wrong PIN. 1 try left before a wait.", LockScreenText.wrong(1))
    }

    @Test
    fun waitClosesKeyboardAndCounts_SPEC_R119() = runComposeUiTest {
        // The 5th wrong PIN starts the first wait, 30 seconds (SPEC:R11).
        val fake = device()
        val gate = Gate(fake, io)
        val keyboard = FakeKeyboard()
        show(gate, keyboard)
        deviceAnswers()
        repeat(4) { enterPin("9999") }
        onNodeWithText(LockScreenText.wrong(1)).assertExists()
        assertEquals(0, keyboard.hides)
        mainClock.autoAdvance = false
        enterPin("9999")
        settle()
        onNodeWithText(LockScreenText.wrongNoTries).assertExists()
        assertTrue(keyboard.hides > 0, "the keyboard is closed")
        field().assertIsNotEnabled()
        onNodeWithText("Try again in 0:30").assertExists()
        onNodeWithTag(LockScreenTags.ring).assertExists()
        // The countdown announces itself at the start, not on every tick.
        val announced = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        onNode(announced and SemanticsMatcher("says the start") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Try again in 0:30") == true
        }).assertExists()
        // The lock agrees: a try now meets the wait.
        assertEquals(Verdict.Wait(30_000), fake.lock.unlock(pin.toCharArray()))

        tick(screenMillis = 1_000, lockMillis = 1_000)
        onNodeWithText("Try again in 0:29").assertExists()

        tick(screenMillis = 29_000, lockMillis = 29_000)
        onNodeWithText(LockScreenText.waitOver).assertExists()
        onNodeWithTag(LockScreenTags.ring).assertDoesNotExist()
        field().assertIsEnabled()
        mainClock.autoAdvance = true
        enterPin(pin)
        assertEquals(GateState.Ready, gate.state.value)
    }

    @Test
    fun countdownFollowsTheLocksClock_SPEC_R119() = runComposeUiTest {
        val fake = device()
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        repeat(4) { enterPin("9999") }
        mainClock.autoAdvance = false
        enterPin("9999")
        settle()
        onNodeWithText("Try again in 0:30").assertExists()
        // The phone sleeps through the wait: the lock's clock runs on, the screen's `delay` barely moves.
        tick(screenMillis = 1_000, lockMillis = 30_000)
        onNodeWithText(LockScreenText.waitOver).assertExists()
        field().assertIsEnabled()
        // And a screen clock that runs ahead of the lock does not end the wait early: a 6th wrong PIN waits a minute.
        enterPin("9999")
        settle()
        // That wrong PIN is said in words too, not only by the countdown (SPEC:R119), and not in red.
        onNodeWithText(LockScreenText.wrongWait).assertExists()
        assertEquals(colours.text, colourOf(LockScreenText.wrongWait))
        tick(screenMillis = 30_000, lockMillis = 0)
        onNodeWithText("Try again in 1:00").assertExists()
        field().assertIsNotEnabled()
    }

    @Test
    fun waitRunningAtOpenShows_SPEC_R119() = runComposeUiTest {
        // A wait ran when the app was closed (five wrong PINs, ten seconds ago).
        val fake = device(FakeDevice.pinnedLock(pin).copy(wrongTries = 5, lastWrongAtElapsed = 0L)).apply { clock = 10_000 }
        val gate = Gate(fake, io)
        val keyboard = FakeKeyboard()
        mainClock.autoAdvance = false
        show(gate, keyboard)
        settle()
        onNodeWithText("Try again in 0:20").assertExists()
        field().assertIsNotEnabled()
        assertTrue(keyboard.hides > 0, "the keyboard is closed")
    }

    @Test
    fun waitRunningAcrossARebootCountsDown_SPEC_R119() = runComposeUiTest {
        // Five wrong PINs a day into the phone's uptime; it restarted since, so its elapsed clock is back near zero.
        val day = 86_400_000L
        val fake = device(FakeDevice.pinnedLock(pin).copy(wrongTries = 5, lastWrongAtElapsed = day)).apply { clock = 5_000 }
        val gate = Gate(fake, io)
        mainClock.autoAdvance = false
        show(gate)
        settle()
        // The wait starts again in full, then runs down on the new clock: no day-long "0:30".
        onNodeWithText("Try again in 0:30").assertExists()
        tick(screenMillis = 10_000, lockMillis = 10_000)
        onNodeWithText("Try again in 0:20").assertExists()
        tick(screenMillis = 20_000, lockMillis = 20_000)
        onNodeWithText(LockScreenText.waitOver).assertExists()
        field().assertIsEnabled()
        mainClock.autoAdvance = true
        enterPin(pin)
        assertEquals(GateState.Ready, gate.state.value)
    }

    @Test
    fun checkFailureIsNotRedAndShowsTheWaitItStarted_SPEC_R119() = runComposeUiTest {
        // Four wrong PINs; the 5th check throws, which the lock counts as a wrong try (AppLock) and starts the wait.
        val fake = device(FakeDevice.pinnedLock(pin).copy(wrongTries = 4, lastWrongAtElapsed = 0L))
        val gate = Gate(fake, io)
        show(gate) { LockScreen(gate, unlock = { fake.lock.removeForgottenPinIf { error("the check failed (scripted)") } }) }
        deviceAnswers()
        mainClock.autoAdvance = false
        enterPin("9999")
        settle()
        onNodeWithText(LockScreenText.couldNotCheck).assertExists()
        // No red on the lock screen (SPEC:R119): the text colour, with the Info icon.
        assertEquals(colours.text, colourOf(LockScreenText.couldNotCheck))
        onNodeWithTag(LockScreenTags.info, useUnmergedTree = true).assertExists()
        onNodeWithText("Try again in 0:30").assertExists()
        field().assertIsNotEnabled()
    }

    @Test
    fun fingerprintButtonOnlyWhenOn_SPEC_R11() = runComposeUiTest {
        // Off in the lock: no button and no prompt, though the phone has a fingerprint.
        val off = FakeFingerprint()
        val gateOff = Gate(device(), io).apply { attach(off) { } }
        val onButNotPassed = FakeFingerprint().apply { answer = FakeFingerprint.Answer.NOT_PASSED }
        val fakeOn = device(fingerprintOn())
        val gateOn = Gate(fakeOn, io).apply { attach(onButNotPassed) { } }
        var which by mutableStateOf(0)
        show(gateOff) { if (which == 0) Root(gateOff) else Root(gateOn) }
        deviceAnswers()
        onNodeWithText(LockScreenText.useFingerprint).assertDoesNotExist()
        assertEquals(0, off.asks)

        // On: the prompt opens by itself once, and the button asks again.
        which = 1
        deviceAnswers()
        assertEquals(1, onButNotPassed.asks)
        onNodeWithText(onButNotPassed.notPassedWords).assertExists()
        onNodeWithText(LockScreenText.useFingerprint).assertExists().assertHeightIsAtLeast(Space.target)
        onButNotPassed.answer = FakeFingerprint.Answer.PASSED
        onNodeWithText(LockScreenText.useFingerprint).performClick()
        deviceAnswers()
        assertEquals(2, onButNotPassed.asks)
        assertFalse(fakeOn.lock.isLocked)
        assertEquals(GateState.Ready, gateOn.state.value)
    }

    @Test
    fun fingerprintButtonHiddenWhileDetached_SPEC_R11() = runComposeUiTest {
        val gate = Gate(device(fingerprintOn()), io)
        show(gate)
        deviceAnswers()
        onNodeWithText(LockScreenText.useFingerprint).assertDoesNotExist()
        field().assertExists()
    }

    @Test
    fun lostFingerprintFallsBackToPin() = runComposeUiTest {
        val fake = device(fingerprintOn())
        val fingerprint = FakeFingerprint().apply {
            enroll()
            answer = FakeFingerprint.Answer.LOST
        }
        val gate = Gate(fake, io).apply { attach(fingerprint) { } }
        show(gate)
        deviceAnswers()
        assertEquals(1, fingerprint.asks)
        onNodeWithText(LockScreenText.useFingerprint).assertDoesNotExist()
        onAllNodesWithText(LockScreenText.fingerprintLost).assertCountEquals(1)
        assertFalse(fake.lock.fingerprintOn)
        assertFalse(fingerprint.enrolled)
        assertTrue(fake.lock.isLocked)
        field().assertIsEnabled()
        enterPin(pin)
        assertEquals(GateState.Ready, gate.state.value)
    }

    /** A fingerprint port whose key is gone, and whose key store throws when told to forget it. */
    private class ThrowingForgetFingerprint : FingerprintPort {
        var forgets = 0
        override fun available() = true
        override fun enroll() = Unit
        override fun forget() {
            forgets++
            throw IllegalStateException("the key store failed (scripted)")
        }
        override fun ask(passed: () -> Unit, notPassed: (String) -> Unit, lost: () -> Unit) = lost()
    }

    @Test
    fun lostFingerprintSurvivesAFailingKeyStore() = runComposeUiTest {
        val fake = device(fingerprintOn())
        val fingerprint = ThrowingForgetFingerprint()
        val gate = Gate(fake, io).apply { attach(fingerprint) { } }
        show(gate)
        deviceAnswers()
        assertEquals(1, fingerprint.forgets)
        assertFalse(fake.lock.fingerprintOn)
        onAllNodesWithText(LockScreenText.fingerprintLost).assertCountEquals(1)
        field().assertIsEnabled()
        enterPin(pin)
        assertEquals(GateState.Ready, gate.state.value)
    }

    @Test
    fun forgotPinRemovesPinWithPassphrase_SPEC_R11() = runComposeUiTest {
        val fake = device(fingerprintOn())
        val fingerprint = FakeFingerprint().apply {
            enroll()
            answer = FakeFingerprint.Answer.NOT_PASSED
        }
        val gate = Gate(fake, io).apply { attach(fingerprint) { } }
        show(gate)
        deviceAnswers()
        onNodeWithText(LockScreenText.forgot).assertHeightIsAtLeast(Space.target).performClick()
        waitForIdle()
        onNodeWithText(ForgotPinText.title).assert(isHeading())
        // Any joined folder's passphrase works: here the second folder's.
        field().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        field().performTextInput(passphraseB)
        onNodeWithText(ForgotPinText.remove).performClick()
        deviceAnswers()
        assertFalse(fake.lock.isOn)
        assertFalse(fake.lock.fingerprintOn)
        assertFalse(fingerprint.enrolled, "the fingerprint key is forgotten with the PIN")
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText(profileName).assertExists()
        assertEquals(listOf(passphraseB), fake.passphrasesSeen)
        assertTrue(fake.passphraseArrays.all { typed -> typed.all { it == '\u0000' } }, "the passphrase array is zeroed")
    }

    @Test
    fun forgotPinWrongPassphraseStaysLocked_SPEC_R11() = runComposeUiTest {
        val fake = device()
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        onNodeWithText(LockScreenText.forgot).performClick()
        waitForIdle()
        field().performTextInput("not a passphrase here")
        field().performImeAction()
        deviceAnswers()
        assertTrue(fake.lock.isOn)
        assertTrue(fake.lock.isLocked)
        assertEquals(GateState.Locked, gate.state.value)
        val words = ForgotPinText.wrong(4)
        onNodeWithText(words).assertExists()
        assertEquals(colours.text, colourOf(words))
        field().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        assertTrue(fake.passphraseArrays.single().all { it == '\u0000' }, "the passphrase array is zeroed")
        onNodeWithText(profileName).assertDoesNotExist()
        // Back to the PIN.
        onNodeWithText(ForgotPinText.back).performClick()
        waitForIdle()
        onNodeWithText(LockScreenText.forgot).assertExists()
    }

    @Test
    fun showPassphraseHasLabel() = runComposeUiTest {
        val gate = Gate(device(), io)
        show(gate)
        deviceAnswers()
        onNodeWithText(LockScreenText.forgot).performClick()
        waitForIdle()
        onNodeWithContentDescription(ForgotPinText.show).assertHeightIsAtLeast(Space.target).performClick()
        onNodeWithContentDescription(ForgotPinText.hide).assertExists()
    }

    @Test
    fun noTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        val fake = device(fingerprintOn())
        val fingerprint = FakeFingerprint().apply { answer = FakeFingerprint.Answer.NOT_PASSED }
        val gate = Gate(fake, io).apply { attach(fingerprint) { } }
        setLargeFontContent { Root(gate) }
        deviceAnswers()
        enterPin("9999")
        onNodeWithText(LockScreenText.wrong(4)).assertExists()
        assertNoTextCut()
        onNodeWithText(LockScreenText.forgot).performClick()
        waitForIdle()
        field().performTextInput("not a passphrase here")
        field().performImeAction()
        deviceAnswers()
        onNodeWithText(ForgotPinText.wrong(3)).assertExists()
        assertNoTextCut()
    }

    @Test
    fun noTextCutDuringWait_SPEC_R115() = runComposeUiTest {
        val fake = device(FakeDevice.pinnedLock(pin).copy(wrongTries = 9, lastWrongAtElapsed = 0L))
        val gate = Gate(fake, io)
        mainClock.autoAdvance = false
        setLargeFontContent { Root(gate) }
        settle()
        // Nine wrong tries, the wait running at open: the fourth doubling, eight minutes.
        onNodeWithText("Try again in 8:00").assertExists()
        assertNoTextCut()
    }

    @Test
    fun countdownWordsUseMinutesAndSeconds() {
        assertEquals("Try again in 0:30", LockScreenText.tryAgainIn(30_000))
        assertEquals("Try again in 0:30", LockScreenText.tryAgainIn(29_001))
        assertEquals("Try again in 1:05", LockScreenText.tryAgainIn(65_000))
        assertEquals("Try again in 60:00", LockScreenText.tryAgainIn(3_600_000))
    }
}
