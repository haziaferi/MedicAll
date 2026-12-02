package com.hazia.medicall.ui.screens.lock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.FakeFingerprint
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
@OptIn(ExperimentalTestApi::class)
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

    /** A device whose lock is on with [pin] (so it starts locked), with two open folders and one shown profile. */
    private fun device(lock: LockState = FakeDevice.pinnedLock(pin)) =
        FakeDevice(lock).apply {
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
        show(gate)
        deviceAnswers()
        // The system number keyboard, masked, with Done as its action (SPEC:R119; owner's answer 1, 2026-12-02).
        assertEquals(KeyboardType.NumberPassword, PinKeyboard.keyboardType)
        assertEquals(ImeAction.Done, PinKeyboard.imeAction)
        field().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        field().assertIsFocused()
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
        // Five wrong PINs already: the 6th try meets a 30-second wait (SPEC:R11).
        val fake = device(FakeDevice.pinnedLock(pin).copy(wrongTries = 5, lastWrongAtElapsed = 0L))
        val gate = Gate(fake, io)
        val keyboard = FakeKeyboard()
        show(gate, keyboard)
        deviceAnswers()
        mainClock.autoAdvance = false
        enterPin("9999")
        mainClock.advanceTimeByFrame()
        assertTrue(keyboard.hides > 0, "the keyboard is closed")
        field().assertIsNotEnabled()
        onNodeWithText("Try again in 0:30").assertExists()
        onNodeWithTag(LockScreenTags.ring).assertExists()
        // The countdown announces itself at the start, not on every tick.
        val announced = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        onNode(announced and SemanticsMatcher("says the start") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Try again in 0:30") == true
        }).assertExists()

        mainClock.advanceTimeBy(1_000)
        onNodeWithText("Try again in 0:29").assertExists()

        fake.clock += 30_000
        mainClock.advanceTimeBy(29_000)
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithText(LockScreenText.waitOver).assertExists()
        onNodeWithTag(LockScreenTags.ring).assertDoesNotExist()
        field().assertIsEnabled()
        enterPin(pin)
        assertEquals(GateState.Ready, gate.state.value)
    }

    @Test
    fun fifthWrongPinStartsTheWait_SPEC_R11() = runComposeUiTest {
        val fake = device()
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        repeat(4) { enterPin("9999") }
        onNodeWithText(LockScreenText.wrong(1)).assertExists()
        mainClock.autoAdvance = false
        enterPin("9999")
        mainClock.advanceTimeByFrame()
        onNodeWithText(LockScreenText.wrongNoTries).assertExists()
        onNodeWithText("Try again in 0:30").assertExists()
        field().assertIsNotEnabled()
        // The lock agrees: a try now meets the wait.
        assertEquals(Verdict.Wait(30_000), fake.lock.unlock(pin.toCharArray()))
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
        setLargeFontContent { Root(gate) }
        deviceAnswers()
        mainClock.autoAdvance = false
        enterPin("9999")
        mainClock.advanceTimeByFrame()
        // Nine wrong tries: the fourth doubling, eight minutes.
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
