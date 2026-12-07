package com.hazia.medicall.ui.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.screens.firstrun.FirstRunStep
import com.hazia.medicall.ui.screens.firstrun.FirstRunText
import com.hazia.medicall.ui.screens.firstrun.firstRunOf
import com.hazia.medicall.ui.screens.lock.LockScreenText
import com.hazia.medicall.ui.screens.settings.LocalTimeNow
import com.hazia.medicall.ui.screens.settings.SyncFoldersText
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A folder picked while the app went to the background and locked reaches the screen that asked, once the lock opens
 * (SPEC:R11, SPEC:R16, SPEC:R22, SPEC:R110). The lock takes every screen out of composition; the app (MedicAllApp)
 * holds the picker's answer until the gate is past the lock, then calls the screen's `done`: the screen's state must
 * still be there.
 */
@OptIn(ExperimentalTestApi::class)
class PickAcrossLockTest {

    private val io = StepDispatcher()

    /** The UI thread of the screens' held holders (Gate.ui): their state is written only when it runs. */
    private val ui = StepDispatcher()

    /** The picker's answer, held as the app holds it while the lock is closed. */
    private var held: ((String?) -> Unit)? = null

    private val holdingPicker = FolderPicker { done -> held = done }

    private fun ComposeUiTest.show(gate: Gate) = setContent {
        CompositionLocalProvider(LocalTimeNow provides { "10:42" }) {
            MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) }
        }
    }

    /** Lets the device answer, and the screens what follows, hop by hop. */
    private fun ComposeUiTest.answer() = repeat(6) {
        io.run()
        ui.run()
        waitForIdle()
    }

    /** The picker trip outlasted the lock's timeout (one minute): back to a closed lock, the screens gone. */
    private fun ComposeUiTest.lockWhileAway(fake: FakeDevice, gate: Gate) {
        fake.lock.onBackground()
        fake.clock += 60_000L
        fake.lock.onForeground()
        gate.refresh()
        answer()
        assertEquals(GateState.Locked, gate.state.value)
        onNodeWithText(LockScreenText.title).assertExists()
    }

    /** The PIN opens the lock, the gate refreshes, and then the app hands the held folder to the screen. */
    private fun ComposeUiTest.unlockThenAnswer(fake: FakeDevice, gate: Gate, uri: String) {
        assertEquals(Verdict.Ok, fake.lock.unlock(PIN.toCharArray()))
        gate.refresh()
        answer()
        assertTrue(gate.state.value != GateState.Locked)
        assertNotNull(held, "the picker was asked").invoke(uri)
        answer()
    }

    private fun lockedDevice() = FakeDevice().apply {
        addFolder("folder-a", "Folder A")
        addShownProfile("folder-a", "profile-a", "Profile A")
        lock.setPin(PIN.toCharArray())
    }

    @Test
    fun backupFolderPickedBehindTheLockIsSet_SPEC_R22() = runComposeUiTest {
        val fake = lockedDevice()
        val gate = Gate(fake, io, ui).apply { attach(FakeFingerprint(), holdingPicker) }
        show(gate)
        answer()
        gate.push(Screen.Settings)
        gate.push(Screen.SyncFolders)
        answer()
        onNodeWithText(SyncFoldersText.chooseBackup).performScrollTo().performClick()
        waitForIdle()

        lockWhileAway(fake, gate)
        unlockThenAnswer(fake, gate, "content://backup-a")

        assertTrue("setBackupFolder folder-a content://backup-a" in fake.calls, fake.calls.toString())
        onNodeWithText(SyncFoldersText.backupChosen).assertExists()
    }

    @Test
    fun joinFolderPickedBehindTheLockIsKept_SPEC_R110() = runComposeUiTest {
        val fake = lockedDevice()
        val gate = Gate(fake, io, ui).apply { attach(FakeFingerprint(), holdingPicker) }
        show(gate)
        answer()
        gate.push(Screen.Settings)
        gate.push(Screen.SyncFolders)
        answer()
        onNodeWithText(SyncFoldersText.join).performScrollTo().performClick()
        waitForIdle()
        onNodeWithText(FirstRunText.chooseFolder).performClick()
        waitForIdle()

        lockWhileAway(fake, gate)
        unlockThenAnswer(fake, gate, FOLDER_B)

        assertEquals(Screen.JoinFolder, gate.stack.last())
        onNodeWithText(FirstRunText.chosen("Folder B")).assertExists()
    }

    @Test
    fun folderChosenAgainBehindTheLockIsKept_SPEC_R16() = runComposeUiTest {
        val fake = lockedDevice().apply { addFolder("folder-c", "Folder C", open = false, reachable = false) }
        val gate = Gate(fake, io, ui).apply { attach(FakeFingerprint(), holdingPicker) }
        show(gate)
        answer()
        gate.push(Screen.Settings)
        gate.push(Screen.SyncFolders)
        answer()
        onNodeWithText(SyncFoldersText.chooseAgain).performScrollTo().performClick()
        waitForIdle()

        lockWhileAway(fake, gate)
        // Folder C's own tree, picked again behind the lock: answered to Sync folders after the unlock, and kept.
        unlockThenAnswer(fake, gate, "content://tree/folder-c")

        assertTrue("regrantFolder folder-c content://tree/folder-c" in fake.calls, fake.calls.toString())
        assertEquals(Screen.SyncFolders, gate.stack.last())
        assertTrue(fake.folderList.single { it.id == "folder-c" }.reachable)
        onNodeWithText(SyncFoldersText.unreachable).assertDoesNotExist()
    }

    @Test
    fun lockDoesNotEndFirstRun_SPEC_R110() = runComposeUiTest {
        // Every folder was left after an earlier first run set the PIN: first run again, with the lock on.
        val fake = FakeDevice().apply { lock.setPin(PIN.toCharArray()) }
        val gate = Gate(fake, io, ui).apply { attach(FakeFingerprint(), holdingPicker) }
        show(gate)
        answer()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        onNodeWithText(FirstRunText.continueLabel).performScrollTo().performClick()
        waitForIdle()
        onNodeWithText(FirstRunText.join).performScrollTo().performClick()
        waitForIdle()

        lockWhileAway(fake, gate)
        unlockThenAnswer(fake, gate, FOLDER_B)

        assertEquals(GateState.NeedsFolder, gate.state.value)
        onNodeWithText(FirstRunText.chosen("Folder B")).assertExists()
    }

    @Test
    fun firstRunEndsWhenTheGateMovesPastItBehindTheLock_SPEC_R110() = runComposeUiTest {
        val fake = FakeDevice().apply { lock.setPin(PIN.toCharArray()) }
        val gate = Gate(fake, io, ui).apply { attach(FakeFingerprint(), holdingPicker) }
        show(gate)
        answer()
        onNodeWithText(FirstRunText.continueLabel).performScrollTo().performClick()
        waitForIdle()
        val first = firstRunOf(gate)
        assertEquals(FirstRunStep.FOLDER, first.step)

        lockWhileAway(fake, gate)
        // A folder joined elsewhere meanwhile: after the unlock the gate goes straight past first run, never drawn again.
        fake.addFolder("folder-a", "Folder A")
        fake.addShownProfile("folder-a", "profile-a", "Profile A")
        assertEquals(Verdict.Ok, fake.lock.unlock(PIN.toCharArray()))
        gate.refresh()
        answer()
        assertEquals(GateState.Ready, gate.state.value)
        assertTrue(first.finished, "first run let go once the gate moved past it")

        // Every folder left again: a new first run, from its start, not the old one's folder step.
        fake.folderList.clear()
        gate.refresh()
        answer()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        onNodeWithText(FirstRunText.continueLabel).assertExists()
    }

    private companion object {
        const val PIN = "1234"
        const val FOLDER_B = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FFolder%20B"
    }
}
