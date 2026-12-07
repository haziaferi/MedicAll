package com.hazia.medicall.ui.screens.settings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.FakeFingerprint
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.app.assertNoTextCut
import com.hazia.medicall.ui.app.setLargeFontContent
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.coloursOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The app lock's settings (SPEC:R11). Every PIN is invented. */
@OptIn(ExperimentalTestApi::class)
class LockSettingsTest {

    private val io = StepDispatcher()
    private val fake = FakeDevice().apply { addFolder("folder-a", "Folder A") }

    /** The lock on with PIN 2468, and open, as after unlocking. */
    private fun lockOn() = fake.lock.setPin("2468".toCharArray())

    private fun gate() = Gate(fake, io).apply {
        push(Screen.Settings)
        push(Screen.LockSettings)
    }

    private fun ComposeUiTest.show(gate: Gate) = setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { LockSettings(gate) } }

    /** Lets the lock answer: each hop between the main thread and the gate's IO takes one round. */
    private fun ComposeUiTest.answer() = repeat(6) {
        io.run()
        waitForIdle()
    }

    private fun ComposeUiTest.type(tag: String, text: String) = onNodeWithTag(tag).performTextInput(text)

    /** Whether [pin] opens a lock made from what the device saved. */
    private fun savedPinIs(pin: String) = AppLock(fake.savedLock, { 0L }) {}.unlock(pin.toCharArray()) == Verdict.Ok

    /** The colour [text] is drawn in, read from its text layout. */
    private fun ComposeUiTest.colourOf(text: String) =
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().let { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            layouts.single().layoutInput.style.color
        }

    // SPEC:R122 SPEC:R119 a wrong current PIN, and the wait it starts, are words in the text colour, not errors.
    @Test
    fun wrongCurrentPinIsNotAnError_SPEC_R122() = runComposeUiTest {
        lockOn()
        show(gate())
        answer()
        val colours = coloursOf(Palette.DEFAULT, dark = false)
        onNodeWithText(LockSettingsText.turnOff).performClick()
        waitForIdle()
        fun wrongTry() {
            type(LockSettingsText.currentPinTag, "1357")
            onNodeWithText(LockSettingsText.turnOffConfirm).performScrollTo().performClick()
            answer()
        }
        wrongTry()
        assertEquals(colours.text, colourOf(LockSettingsText.wrongPin(4)))
        // The free tries used up, the next try meets the wait.
        repeat(AppLock.FREE_TRIES - 1) { wrongTry() }
        wrongTry()
        val wait = LockSettingsText.wait(AppLock.FIRST_WAIT)
        assertEquals(colours.text, colourOf(wait))
        assertTrue(fake.lock.isOn)
    }

    @Test
    fun turnOnAsksPinTwice_SPEC_R11() = runComposeUiTest {
        show(gate())
        answer()
        onNodeWithText(LockSettingsText.off).assertExists()
        onNodeWithText(LockSettingsText.turnOn).performClick()
        waitForIdle()
        type(LockSettingsText.newPinTag, "1357")
        type(LockSettingsText.repeatPinTag, "1358")
        onNodeWithText(LockSettingsText.turnOnConfirm).performClick()
        answer()
        onNodeWithText(LockSettingsText.pinsDiffer).assertExists()
        assertFalse(fake.lock.isOn)
        // Every field is emptied after a try; typed again, matching.
        type(LockSettingsText.newPinTag, "1357")
        type(LockSettingsText.repeatPinTag, "1357")
        onNodeWithText(LockSettingsText.turnOnConfirm).performClick()
        answer()
        assertTrue(fake.lock.isOn)
        assertFalse(fake.lock.isLocked)
        assertTrue(savedPinIs("1357"))
        onNodeWithText(LockSettingsText.on).assertExists()
    }

    @Test
    fun timeoutOffersOnlySpecValues_SPEC_R11() = runComposeUiTest {
        lockOn()
        show(gate())
        answer()
        val offered = onAllNodes(isSelectable()).fetchSemanticsNodes()
        assertEquals(AppLock.TIMEOUTS.size, offered.size)
        for (m in AppLock.TIMEOUTS) onNodeWithText(LockSettingsText.timeout(m)).assertExists()
        onNodeWithText(LockSettingsText.timeout(AppLock.DEFAULT_TIMEOUT)).assertIsSelected()
        onNodeWithText(LockSettingsText.timeout(5)).performClick()
        answer()
        assertEquals(5, fake.lock.timeoutMinutes)
        assertEquals(5, fake.savedLock.timeoutMinutes)
        onNodeWithText(LockSettingsText.timeout(5)).assertIsSelected()
    }

    @Test
    fun changePinNeedsOldPin_SPEC_R11() = runComposeUiTest {
        lockOn()
        show(gate())
        answer()
        onNodeWithText(LockSettingsText.changePin).performClick()
        waitForIdle()
        type(LockSettingsText.currentPinTag, "1357")
        type(LockSettingsText.newPinTag, "1111")
        type(LockSettingsText.repeatPinTag, "1111")
        onNodeWithText(LockSettingsText.saveNewPin).performClick()
        answer()
        onNodeWithText(LockSettingsText.wrongPin(4)).assertExists()
        assertTrue(savedPinIs("2468"))

        type(LockSettingsText.currentPinTag, "2468")
        type(LockSettingsText.newPinTag, "1111")
        type(LockSettingsText.repeatPinTag, "1111")
        onNodeWithText(LockSettingsText.saveNewPin).performClick()
        answer()
        onNodeWithText(LockSettingsText.pinChanged).assertExists()
        assertTrue(savedPinIs("1111"))
    }

    @Test
    fun turnOffNeedsPin_SPEC_R11() = runComposeUiTest {
        lockOn()
        val fingerprint = FakeFingerprint()
        val gate = gate()
        gate.attach(fingerprint, FolderPicker { it(null) })
        fake.lock.setFingerprint(true)
        fingerprint.enroll()
        show(gate)
        answer()
        onNodeWithText(LockSettingsText.turnOff).performClick()
        waitForIdle()
        type(LockSettingsText.currentPinTag, "2468")
        onNodeWithText(LockSettingsText.turnOffConfirm).performClick()
        answer()
        assertFalse(fake.lock.isOn)
        assertFalse(fingerprint.enrolled)
        onNodeWithText(LockSettingsText.off).assertExists()
    }

    @Test
    fun turnOffWithoutFingerprintPortSaysKeyKept_SPEC_R11() = runComposeUiTest {
        lockOn()
        fake.lock.setFingerprint(true)
        // No activity attached: the fingerprint port is gone, so its key can't be removed now.
        val gate = gate()
        show(gate)
        answer()
        onNodeWithText(LockSettingsText.turnOff).performClick()
        waitForIdle()
        type(LockSettingsText.currentPinTag, "2468")
        onNodeWithText(LockSettingsText.turnOffConfirm).performClick()
        answer()
        assertFalse(fake.lock.isOn)
        onNodeWithText(LockSettingsText.fingerprintKeyNotForgotten).assertExists()
    }

    @Test
    fun fingerprintKeyForgottenWhenTurningOnFails_SPEC_R11() = runComposeUiTest {
        var failSave = false
        val lock = AppLock(FakeDevice.pinnedLock("2468"), { 0L }) { if (failSave) error("disk full (scripted)") }
        lock.unlock("2468".toCharArray())
        val device = object : DevicePort by fake {
            override val lock = lock
        }
        val fingerprint = FakeFingerprint()
        val gate = Gate(device, io).apply {
            push(Screen.Settings)
            push(Screen.LockSettings)
            attach(fingerprint, FolderPicker { it(null) })
        }
        show(gate)
        answer()
        failSave = true
        onNodeWithTag(LockSettingsText.fingerprintTag).performClick()
        answer()
        assertFalse(lock.fingerprintOn)
        assertFalse(fingerprint.enrolled)
        onNodeWithText(LockSettingsText.somethingWentWrong).assertExists()
    }

    @Test
    fun fingerprintRowHiddenWhenUnavailable() = runComposeUiTest {
        lockOn()
        val gate = gate()
        gate.attach(FakeFingerprint(isAvailable = false), FolderPicker { it(null) })
        show(gate)
        answer()
        onNodeWithText(LockSettingsText.fingerprint).assertDoesNotExist()

        val fingerprint = FakeFingerprint(isAvailable = true)
        gate.attach(fingerprint, FolderPicker { it(null) })
        answer()
        onNodeWithTag(LockSettingsText.fingerprintTag).assertIsOff()
        onNodeWithTag(LockSettingsText.fingerprintTag).performClick()
        answer()
        assertTrue(fake.lock.fingerprintOn)
        assertTrue(fingerprint.enrolled)
        onNodeWithTag(LockSettingsText.fingerprintTag).assertIsOn()

        // Detached (no activity): hidden again.
        gate.detach()
        answer()
        onNodeWithText(LockSettingsText.fingerprint).assertDoesNotExist()
    }

    @Test
    fun noTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        lockOn()
        val gate = gate()
        gate.attach(FakeFingerprint(), FolderPicker { it(null) })
        setLargeFontContent { LockSettings(gate) }
        answer()
        onNodeWithText(LockSettingsText.changePin).performClick()
        answer()
        type(LockSettingsText.currentPinTag, "1357")
        // At 200% the button is below the window's edge: scrolled to, as a person would.
        onNodeWithText(LockSettingsText.saveNewPin).performScrollTo().performClick()
        answer()
        onNodeWithText(LockSettingsText.badDigits).assertExists()
        assertTrue(onAllNodesWithText(LockSettingsText.timeout(15)).fetchSemanticsNodes().isNotEmpty())
        assertNoTextCut()
    }
}
