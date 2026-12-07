package com.hazia.medicall.ui.screens.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.BandText
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.FakeFingerprint
import com.hazia.medicall.ui.app.FolderCheck
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.app.assertNoTextCut
import com.hazia.medicall.ui.app.setLargeFontContent
import com.hazia.medicall.ui.screens.firstrun.FirstRunTags
import com.hazia.medicall.ui.screens.firstrun.FirstRunText
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Sync folders: each folder's state in words, reading it now, its backup folder (SPEC:R16, SPEC:R22, SPEC:R109). */
@OptIn(ExperimentalTestApi::class)
class SyncFoldersTest {

    private val io = StepDispatcher()

    /** The UI thread of the screens' held holders (Gate.ui): their state is written only when it runs. */
    private val ui = StepDispatcher()
    /** One open folder with a shown profile, so the gate keeps Home at the stack's base. */
    private val fake = FakeDevice().apply {
        addFolder("folder-a", "Folder A")
        addShownProfile("folder-a", "profile-a", "Profile A")
    }

    /** A gate on [device], with Sync folders pushed above Home as Settings opens it. */
    private fun gate(device: DevicePort = fake) = Gate(device, io, ui).apply {
        push(Screen.Settings)
        push(Screen.SyncFolders)
    }

    private fun ComposeUiTest.show(gate: Gate) = setContent {
        CompositionLocalProvider(LocalTimeNow provides { "10:42" }) {
            MedicAllTheme(Palette.DEFAULT, dark = false) { SyncFolders(gate) }
        }
    }

    /**
     * Lets the device answer, and the screen what follows from that: each hop between the main thread and the gate's
     * IO takes one round (a tap's launch, the device call, reading the folders again, the gate's refresh).
     */
    private fun ComposeUiTest.answer() = repeat(6) {
        io.run()
        ui.run()
        waitForIdle()
    }

    @Test
    fun stateIsWrittenOnTheUiDispatcher() = runComposeUiTest {
        fake.checkResult = FolderCheck.Read(changed = 3, waiting = 0)
        show(gate())
        answer()
        onNodeWithText(SyncFoldersText.checkNow).performClick()
        // The tap's action starts on the UI dispatcher and hands the device call to IO.
        ui.run()
        io.run()
        waitForIdle()
        assertTrue("checkFolder folder-a" in fake.calls)
        // The device has answered on IO, but what it found is written only on the UI dispatcher.
        onNodeWithText("Read 10:42, 3 changes").assertDoesNotExist()
        answer()
        onNodeWithText("Read 10:42, 3 changes").assertExists()
    }

    @Test
    fun checkShowsReadCounts_SPEC_R16() = runComposeUiTest {
        fake.checkResult = FolderCheck.Read(changed = 3, waiting = 2)
        show(gate())
        answer()
        onNodeWithText("Folder A").assertExists()
        onNodeWithText(SyncFoldersText.notChecked).assertExists()
        val foldersBefore = fake.calls.count { it == "folders" }
        val profilesBefore = fake.calls.count { it == "profiles" }
        onNodeWithText(SyncFoldersText.checkNow).performClick()
        answer()
        assertTrue("checkFolder folder-a" in fake.calls)
        onNodeWithText("Read 10:42, 3 changes").assertExists()
        onNodeWithText("Waiting for 2 lines from a device ahead in time").assertExists()
        // The screen and the gate read the device again after the folder was read (the gate refreshed: profiles).
        assertTrue(fake.calls.count { it == "folders" } > foldersBefore)
        assertTrue(fake.calls.count { it == "profiles" } > profilesBefore)
    }

    @Test
    fun unreachableFolderPickedAgainIsReadAgain_SPEC_R16() = runComposeUiTest {
        fake.folderList[0] = fake.folderList[0].copy(open = false, reachable = false)
        fake.checkResult = FolderCheck.Read(changed = 2, waiting = 0)
        val gate = gate()
        // The person picks the same folder: its grant is taken again.
        gate.attach(FakeFingerprint(), FolderPicker { done -> done("content://tree/folder-a") })
        show(gate)
        answer()
        onNodeWithText(SyncFoldersText.unreachable).assertExists()
        onNodeWithText(SyncFoldersText.checkNow).assertDoesNotExist()
        onNodeWithText(SyncFoldersText.chooseAgain).performClick()
        answer()
        // Not a join, which the device refuses for a folder it already has: the folder is picked again and read.
        assertTrue("regrantFolder folder-a content://tree/folder-a" in fake.calls)
        assertTrue(fake.calls.none { it.startsWith("join") })
        assertTrue(Screen.JoinFolder !in gate.stack)
        onNodeWithText(SyncFoldersText.unreachable).assertDoesNotExist()
        onNodeWithText("Read 10:42, 2 changes").assertExists()
        onNodeWithText(SyncFoldersText.checkNow).assertExists()
    }

    @Test
    fun anotherFolderPickedAgainChangesNothing_SPEC_R16() = runComposeUiTest {
        fake.folderList[0] = fake.folderList[0].copy(open = false, reachable = false)
        fake.otherTrees += "content://tree/someone-else"
        val gate = gate()
        gate.attach(FakeFingerprint(), FolderPicker { done -> done("content://tree/someone-else") })
        show(gate)
        answer()
        onNodeWithText(SyncFoldersText.chooseAgain).performClick()
        answer()
        assertTrue("regrantFolder folder-a content://tree/someone-else" in fake.calls)
        assertEquals("content://tree/folder-a", fake.uris["folder-a"])
        onNodeWithText(SyncFoldersText.unreachable).assertExists()
        onNodeWithText(SyncFoldersText.notThisFolder).assertExists()
        onNodeWithText(SyncFoldersText.chooseAgain).assertIsEnabled()
    }

    @Test
    fun checkFindingFolderUnreachableOffersRepick_SPEC_R16() = runComposeUiTest {
        fake.checkResult = FolderCheck.Unreachable
        show(gate())
        answer()
        onNodeWithText(SyncFoldersText.checkNow).performClick()
        answer()
        onNodeWithText(SyncFoldersText.unreachable).assertExists()
        onNodeWithText(SyncFoldersText.chooseAgain).assertExists()
    }

    @Test
    fun unlockAgainAsksPassphrase_SPEC_R109() = runComposeUiTest {
        fake.checkResult = FolderCheck.UnlockAgain
        val gate = gate()
        show(gate)
        answer()
        onNodeWithTag(SyncFoldersText.unlockAgainTag).assertDoesNotExist()
        onNodeWithText(SyncFoldersText.checkNow).performClick()
        answer()
        // The folder's passphrase step (first run's) is drawn in its place.
        onNodeWithTag(SyncFoldersText.unlockAgainTag).assertExists()
        onNodeWithText(SyncFoldersText.checkNow).assertDoesNotExist()
        // Back leaves the step even though the passphrase is still asked for: no re-check traps the person in it.
        onNodeWithContentDescription(BandText.back).performClick()
        answer()
        onNodeWithTag(SyncFoldersText.unlockAgainTag).assertDoesNotExist()
        onNodeWithText(SyncFoldersText.needsPassphrase).assertExists()
        assertEquals(1, fake.calls.count { it == "checkFolder folder-a" })
        assertEquals(Screen.SyncFolders, gate.stack.last())
        // Checking again once it has opened (as after the step's reopen) reads it.
        fake.checkResult = FolderCheck.Read(changed = 1, waiting = 0)
        onNodeWithText(SyncFoldersText.checkNow).performClick()
        answer()
        onNodeWithText("Read 10:42, 1 change").assertExists()
    }

    // SPEC:R109 the new passphrase opens the folder: the step gives way to the list, and the folder is read at once.
    @Test
    fun unlockAgainThenTheFolderIsRead_SPEC_R109() = runComposeUiTest {
        fake.checkResult = FolderCheck.UnlockAgain
        val gate = gate()
        show(gate)
        answer()
        onNodeWithText(SyncFoldersText.checkNow).performClick()
        answer()
        onNodeWithTag(SyncFoldersText.unlockAgainTag).assertExists()
        fake.checkResult = FolderCheck.Read(changed = 1, waiting = 0)
        onNodeWithTag(FirstRunTags.passphrase).performTextInput("correct horse battery")
        onNodeWithText(FirstRunText.open).performClick()
        answer()
        assertTrue("reopen folder-a" in fake.calls)
        onNodeWithTag(SyncFoldersText.unlockAgainTag).assertDoesNotExist()
        assertEquals(2, fake.calls.count { it == "checkFolder folder-a" })
        onNodeWithText("Read 10:42, 1 change").assertExists()
        assertEquals(Screen.SyncFolders, gate.stack.last())
    }

    @Test
    fun backupFolderChoiceIsKept_SPEC_R22() = runComposeUiTest {
        val gate = gate()
        gate.attach(FakeFingerprint(), FolderPicker { done -> done("content://backup-a") })
        show(gate)
        answer()
        onNodeWithText(SyncFoldersText.noBackup).assertExists()
        onNodeWithText(SyncFoldersText.backUpNow).assertIsNotEnabled()
        onNodeWithText(SyncFoldersText.chooseBackup).performClick()
        answer()
        assertTrue("setBackupFolder folder-a content://backup-a" in fake.calls)
        onNodeWithText(SyncFoldersText.backupChosen).assertExists()
        onNodeWithText(SyncFoldersText.backUpNow).assertIsEnabled()
    }

    @Test
    fun doubleTapsOpenOnce() = runComposeUiTest {
        var picks = 0
        val gate = gate()
        // The system picker is still in front: it has not answered.
        gate.attach(FakeFingerprint(), FolderPicker { picks++ })
        show(gate)
        answer()
        onNodeWithText(SyncFoldersText.chooseBackup).performClick()
        onNodeWithText(SyncFoldersText.chooseBackup).performClick()
        waitForIdle()
        assertEquals(1, picks)
        onNodeWithText(SyncFoldersText.join).performClick()
        onNodeWithText(SyncFoldersText.join).performClick()
        waitForIdle()
        assertEquals(listOf(Screen.Home, Screen.Settings, Screen.SyncFolders, Screen.JoinFolder), gate.stack)
    }

    @Test
    fun backupFolderHiddenWithoutPicker() = runComposeUiTest {
        show(gate())
        answer()
        onNodeWithText(SyncFoldersText.chooseBackup).assertDoesNotExist()
    }

    @Test
    fun backupFailureIsWordsNotCrash_SPEC_R22() = runComposeUiTest {
        fake.folderList[0] = fake.folderList[0].copy(backupChosen = true)
        fake.backupResult = "The backup folder is full."
        show(gate())
        answer()
        onNodeWithText(SyncFoldersText.backUpNow).performClick()
        answer()
        onNodeWithText(SyncFoldersText.backupFailed("The backup folder is full.")).assertExists()
        // Written the second time.
        fake.backupResult = null
        onNodeWithText(SyncFoldersText.backUpNow).performClick()
        answer()
        onNodeWithText(SyncFoldersText.backupWritten).assertExists()
    }

    @Test
    fun backupThatThrowsIsWordsNotCrash_SPEC_R22() = runComposeUiTest {
        fake.folderList[0] = fake.folderList[0].copy(backupChosen = true)
        val throwing = object : DevicePort by fake {
            override suspend fun backUpNow(folderId: String): String? = throw IllegalStateException("disk gone (scripted)")
            override suspend fun checkFolder(folderId: String): FolderCheck = throw IllegalStateException("gone (scripted)")
        }
        show(gate(throwing))
        answer()
        onNodeWithText(SyncFoldersText.backUpNow).performClick()
        answer()
        onNodeWithText(SyncFoldersText.backupFailed(SyncFoldersText.somethingWentWrong)).assertExists()
        onNodeWithText(SyncFoldersText.checkNow).performClick()
        answer()
        onNodeWithText(SyncFoldersText.checkFailed).assertExists()
    }

    @Test
    fun joinAnotherFolderOpensJoin_SPEC_R110() = runComposeUiTest {
        val gate = gate()
        show(gate)
        answer()
        onNodeWithText(SyncFoldersText.join).performClick()
        waitForIdle()
        assertEquals(Screen.JoinFolder, gate.stack.last())
    }

    @Test
    fun noTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        fake.addFolder("folder-b", "Folder B with a long label for a narrow phone", open = false, reachable = false)
        fake.checkResult = FolderCheck.Read(changed = 12, waiting = 3)
        val gate = gate()
        gate.attach(FakeFingerprint(), FolderPicker { done -> done(null) })
        setLargeFontContent { CompositionLocalProvider(LocalTimeNow provides { "10:42" }) { SyncFolders(gate) } }
        answer()
        onNodeWithText(SyncFoldersText.checkNow).performScrollTo().performClick()
        answer()
        onNodeWithText(SyncFoldersText.read("10:42", 12)).assertExists()
        assertNoTextCut()
    }
}
