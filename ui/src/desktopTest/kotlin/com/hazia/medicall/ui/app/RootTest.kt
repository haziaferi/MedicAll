package com.hazia.medicall.ui.app

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.screens.firstrun.FirstRunText
import com.hazia.medicall.ui.screens.lock.LockScreenText
import com.hazia.medicall.ui.screens.settings.AboutText
import com.hazia.medicall.ui.screens.settings.SettingsText
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What Root draws for each state of the gate: the lock and first run alone (SPEC:R11, SPEC:R110), else the stack. */
@OptIn(ExperimentalTestApi::class)
class RootTest {

    private val profileName = "Profile A"

    /** The gate's IO: nothing reaches the device until a test step runs it. */
    private val io = StepDispatcher()

    /** A device with one open folder holding one shown profile. */
    private fun device(lock: LockState = LockState.OFF) =
        FakeDevice(lock).apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", profileName)
        }

    private fun ComposeUiTest.show(gate: Gate) = setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) } }

    /** Lets the device answer, then lets the screens catch up. */
    private fun ComposeUiTest.deviceAnswers() {
        io.run()
        waitForIdle()
    }

    /** The app comes back after the lock's timeout (the default, one minute) and refreshes the gate. */
    private fun FakeDevice.returnPastTimeout(gate: Gate) {
        lock.onBackground()
        clock += 60_000L
        lock.onForeground()
        gate.refresh()
    }

    @Test
    fun lockedShowsOnlyLock_SPEC_R11() = runComposeUiTest {
        // A lock that is on starts locked: the device file holds a PIN.
        val fake = device(FakeDevice.pinnedLock("1234"))
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        assertEquals(GateState.Locked, gate.state.value)
        gate.push(Screen.Settings)
        waitForIdle()
        onNodeWithText(LockScreenText.title).assertExists()
        onNodeWithText(profileName).assertDoesNotExist()
        onNodeWithText(SettingsText.title).assertDoesNotExist()
        onNodeWithContentDescription(BandText.back).assertDoesNotExist()
    }

    @Test
    fun relockRemovesProfileContent_SPEC_R11() = runComposeUiTest {
        val fake = device()
        fake.lock.setPin("1234".toCharArray())
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        onNodeWithText(profileName).assertExists()
        assertEquals(GateState.Ready, gate.state.value)
        assertEquals(ProfileRef("folder-a", "profile-a"), gate.openProfile.value)

        fake.returnPastTimeout(gate)
        deviceAnswers()

        assertEquals(GateState.Locked, gate.state.value)
        onNodeWithText(LockScreenText.title).assertExists()
        onNodeWithText(profileName).assertDoesNotExist()
    }

    @Test
    fun relockHidesProfileImmediately_SPEC_R11() = runComposeUiTest {
        val fake = device()
        fake.lock.setPin("1234".toCharArray())
        val gate = Gate(fake, io)
        show(gate)
        deviceAnswers()
        onNodeWithText(profileName).assertExists()

        fake.returnPastTimeout(gate)
        // The device has not answered yet (its folders() is still queued): the profile is already gone.
        waitForIdle()
        assertEquals(GateState.Locked, gate.state.value)
        onNodeWithText(LockScreenText.title).assertExists()
        onNodeWithText(profileName).assertDoesNotExist()
        // And it stays gone once the device answers.
        deviceAnswers()
        onNodeWithText(profileName).assertDoesNotExist()
    }

    @Test
    fun failedShowsWordsAndTryAgain() = runComposeUiTest {
        val fake = device().apply { startFailures = 1 }
        val gate = Gate(fake, io)
        setLargeFontContent { Root(gate) }
        deviceAnswers()
        assertEquals(GateState.Failed, gate.state.value)
        onNodeWithText(FailedText.title).assert(isHeading())
        onNodeWithText(FailedText.words).assertExists()
        assertNoTextCut()
        onNodeWithText(profileName).assertDoesNotExist()

        onNodeWithText(FailedText.tryAgain).assertHasClickAction().performClick()
        deviceAnswers()
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText(profileName).assertExists()
        onNodeWithText(FailedText.words).assertDoesNotExist()
    }

    @Test
    fun noFolderShowsFirstRun_SPEC_R110() = runComposeUiTest {
        val gate = Gate(FakeDevice(), io)
        show(gate)
        deviceAnswers()
        // First run's resume check.
        deviceAnswers()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        assertEquals(null, gate.openProfile.value)
        onNodeWithText(FirstRunText.title).assertExists()
        onNodeWithText(LockScreenText.title).assertDoesNotExist()
    }

    @Test
    fun backPopsStackButNotPastHome() = runComposeUiTest {
        val gate = Gate(device(), io)
        show(gate)
        deviceAnswers()
        onNodeWithText(profileName).assertExists()
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)

        gate.push(Screen.Settings)
        gate.push(Screen.About)
        waitForIdle()
        onNodeWithText(AboutText.title).assertExists()
        onNodeWithText(SettingsText.title).assertDoesNotExist()

        // The band's back arrow pops one screen.
        onNodeWithContentDescription(BandText.back).performClick()
        waitForIdle()
        onNodeWithText(SettingsText.title).assertExists()
        onNodeWithText(AboutText.title).assertDoesNotExist()

        assertTrue(gate.back())
        waitForIdle()
        onNodeWithText(profileName).assertExists()
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)
        // Home is the bottom of the stack: back leaves it to the system, which closes the app.
        assertFalse(gate.back())
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)
        waitForIdle()
        onNodeWithText(profileName).assertExists()
        onNodeWithContentDescription(BandText.back).assertDoesNotExist()
    }
}
