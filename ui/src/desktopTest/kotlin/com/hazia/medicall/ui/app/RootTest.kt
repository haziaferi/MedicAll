package com.hazia.medicall.ui.app

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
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
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What Root draws for each state of the gate: the lock and first run alone (SPEC:R11, SPEC:R110), else the stack. */
@OptIn(ExperimentalTestApi::class)
class RootTest {

    private val profileName = "Profile A"

    /** A device with one open folder holding one shown profile. */
    private fun device(lock: LockState = LockState.OFF) =
        FakeDevice(lock).apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", profileName)
        }

    private fun ComposeUiTest.show(gate: Gate) = setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) } }

    private fun ComposeUiTest.waitFor(text: String) = waitUntil("\"$text\" is shown", TIMEOUT) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun lockedShowsOnlyLock_SPEC_R11() = runComposeUiTest {
        // A lock that is on starts locked: the device file holds a PIN.
        val fake = device(FakeDevice.pinnedLock("1234"))
        val gate = Gate(fake, Dispatchers.IO)
        show(gate)
        waitFor(LockScreenText.title)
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
        val gate = Gate(fake, Dispatchers.IO)
        show(gate)
        waitFor(profileName)
        assertEquals(GateState.Ready, gate.state.value)
        assertEquals(ProfileRef("folder-a", "profile-a"), gate.openProfile.value)

        fake.lock.onBackground()
        fake.clock += 60_000L // the default timeout, one minute
        fake.lock.onForeground()
        gate.refresh()

        waitFor(LockScreenText.title)
        onNodeWithText(profileName).assertDoesNotExist()
    }

    @Test
    fun noFolderShowsFirstRun_SPEC_R110() = runComposeUiTest {
        val gate = Gate(FakeDevice(), Dispatchers.IO)
        show(gate)
        waitFor(FirstRunText.title)
        assertEquals(GateState.NeedsFolder, gate.state.value)
        assertEquals(null, gate.openProfile.value)
        onNodeWithText(LockScreenText.title).assertDoesNotExist()
    }

    @Test
    fun backPopsStackButNotPastHome() = runComposeUiTest {
        val gate = Gate(device(), Dispatchers.IO)
        show(gate)
        waitFor(profileName)
        assertEquals(listOf<Screen>(Screen.Home), gate.stack.toList())

        gate.push(Screen.Settings)
        gate.push(Screen.About)
        waitFor(AboutText.title)
        onNodeWithText(SettingsText.title).assertDoesNotExist()

        // The band's back arrow pops one screen.
        onNodeWithContentDescription(BandText.back).performClick()
        waitFor(SettingsText.title)
        onNodeWithText(AboutText.title).assertDoesNotExist()

        assertTrue(gate.back())
        waitFor(profileName)
        assertEquals(listOf<Screen>(Screen.Home), gate.stack.toList())
        // Home is the bottom of the stack: back leaves it to the system, which closes the app.
        assertFalse(gate.back())
        assertEquals(listOf<Screen>(Screen.Home), gate.stack.toList())
        waitForIdle()
        onNodeWithText(profileName).assertExists()
        onNodeWithContentDescription(BandText.back).assertDoesNotExist()
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
