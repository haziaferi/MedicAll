package com.hazia.medicall.ui.screens.firstrun

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.crypto.Unlock
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.BandText
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.FakeFingerprint
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.Opening
import com.hazia.medicall.ui.app.Root
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.app.assertNoTextCut
import com.hazia.medicall.ui.app.setLargeFontContent
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.ROOT
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** First run (SPEC:R110), its passphrase step (SPEC:R109) and its optional PIN (SPEC:R11). Invented names only (SPEC:R06). */
@OptIn(ExperimentalTestApi::class)
class FirstRunTest {

    /** The gate's IO: nothing reaches the device until a test step runs it. */
    private val io = StepDispatcher()

    private val folderUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FFolder%20A"
    private val passphrase = "correct horse battery"
    private val otherPassphrase = "another long phrase"

    private fun gate(device: FakeDevice): Gate =
        Gate(device, io).also { it.attach(FakeFingerprint(), FolderPicker { done -> done(folderUri) }) }

    /** Draws Root for a new gate on [device] and lets the device answer its start, then first run's resume check. */
    private fun ComposeUiTest.start(device: FakeDevice = FakeDevice(), large: Boolean = false): Gate {
        val gate = gate(device)
        if (large) setLargeFontContent { Root(gate) } else setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) } }
        deviceAnswers()
        deviceAnswers()
        return gate
    }

    private fun ComposeUiTest.deviceAnswers() {
        io.run()
        waitForIdle()
    }

    private fun ComposeUiTest.tap(text: String) {
        onNodeWithText(text).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.type(tag: String, text: String) {
        onNodeWithTag(tag).performTextInput(text)
        waitForIdle()
    }

    /** From the purpose step to the passphrase step, with [choice]'s button. */
    private fun ComposeUiTest.toPassphrase(choice: String) {
        tap(FirstRunText.continueLabel)
        tap(choice)
    }

    /** Creates the folder with [passphrase] and lets the device answer: the profile step. */
    private fun ComposeUiTest.createFolder() {
        toPassphrase(FirstRunText.create)
        type(FirstRunTags.passphrase, passphrase)
        type(FirstRunTags.passphraseAgain, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
    }

    private fun FakeDevice.joinsAndAdds(): List<String> = calls.filter { it.startsWith("join") || it.startsWith("addProfile") }

    @Test
    fun purposeTextIsVerbatim_SPEC_R01() = runComposeUiTest {
        val spec = File(ROOT, "SPEC.md").readLines()
            .dropWhile { !it.startsWith("### O-R01") }
            .first { it.startsWith("| English |") }
            .substringAfter("\"").substringBeforeLast("\"")
        assertEquals(spec, FirstRunText.purpose)
        start()
        onNodeWithText(FirstRunText.title).assert(isHeading())
        onNodeWithText(FirstRunText.stepOf(1)).assertExists()
        onNodeWithText(spec).assertExists()
        onNodeWithContentDescription(BandText.back).assertDoesNotExist()
    }

    @Test
    fun orderIsFolderThenPassphraseThenProfile_SPEC_R110() = runComposeUiTest {
        val device = FakeDevice()
        val gate = start(device)
        tap(FirstRunText.continueLabel)
        onNodeWithText(FirstRunText.stepOf(2)).assertExists()
        onNodeWithText(FirstRunText.folderTitle).assert(isHeading())
        tap(FirstRunText.create)
        // The picked folder is named on the passphrase step; nothing is written before the passphrase.
        onNodeWithText(FirstRunText.stepOf(3)).assertExists()
        onNodeWithText(FirstRunText.chosen("Folder A")).assertExists()
        onNodeWithText(FirstRunText.keepIt).assertExists()
        assertEquals(emptyList(), device.joinsAndAdds())

        type(FirstRunTags.passphrase, passphrase)
        type(FirstRunTags.passphraseAgain, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
        // The passphrase reached the device as typed, and its copy was cleared after the call.
        assertEquals(listOf(passphrase), device.passphrasesSeen)
        assertTrue(device.passphraseArrays.single().all { it == '\u0000' })

        type(FirstRunTags.name, "Profile A")
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(5)).assertExists()
        assertEquals(GateState.NeedsFolder, gate.state.value)

        tap(FirstRunText.notNow)
        deviceAnswers()
        assertEquals(listOf("join Folder A $folderUri", "addProfile folder-1 Profile A null"), device.joinsAndAdds())
        // Only a new folder, its passphrase typed twice, may have its key made (SPEC:R109).
        assertEquals(listOf(true), device.joinCreates)
        // First run was kept as under way from before the join until its last step.
        assertEquals(listOf("setFirstRunPending true", "setFirstRunPending false"), device.calls.filter { it.startsWith("setFirstRun") })
        assertTrue(device.calls.indexOf("setFirstRunPending true") < device.calls.indexOf("join Folder A $folderUri"))
        assertFalse(device.firstRunPendingKept)
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText("Profile A").assertExists()
        onNodeWithText(FirstRunText.title).assertDoesNotExist()
    }

    @Test
    fun shortPassphraseIsRefused() = runComposeUiTest {
        val device = FakeDevice()
        start(device)
        toPassphrase(FirstRunText.join)
        type(FirstRunTags.passphrase, "a".repeat(11))
        onNodeWithText(FirstRunText.continueLabel).assertIsNotEnabled()
        onNodeWithText(FirstRunText.atLeast).assertExists()
        type(FirstRunTags.passphrase, "a")
        onNodeWithText(FirstRunText.continueLabel).assertIsEnabled()
        onNodeWithText(FirstRunText.atLeast).assertDoesNotExist()
        assertEquals(emptyList(), device.joinsAndAdds())
    }

    @Test
    fun mismatchedPassphraseShowsErrorWithIcon_SPEC_R122() = runComposeUiTest {
        val device = FakeDevice()
        val gate = start(device)
        toPassphrase(FirstRunText.create)
        type(FirstRunTags.passphrase, passphrase)
        type(FirstRunTags.passphraseAgain, otherPassphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.mismatch).assertExists()
        onNodeWithTag(FirstRunTags.noticeIcon, useUnmergedTree = true).assertExists()
        // What the person entered went wrong: the error colour (SPEC:R122, owner's answer 4).
        assertEquals(Notice(FirstRunText.mismatch, isError = true), firstRunOf(gate).notice)
        assertEquals(emptyList(), device.joinsAndAdds())
        onNodeWithText(FirstRunText.stepOf(3)).assertExists()
    }

    @Test
    fun wrongPassphraseExplains() = runComposeUiTest {
        val device = FakeDevice().apply { joinResult = Opening.Refused(Unlock.WrongPassphrase) }
        val gate = start(device)
        toPassphrase(FirstRunText.join)
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.wrongPassphrase).assertExists()
        onNodeWithTag(FirstRunTags.noticeIcon, useUnmergedTree = true).assertExists()
        assertEquals(true, firstRunOf(gate).notice?.isError)
        // The field is kept (Continue still has its 12 characters), and nothing is written.
        onNodeWithText(FirstRunText.continueLabel).assertIsEnabled()
        onNodeWithText(FirstRunText.stepOf(3)).assertExists()
        assertTrue(device.folderList.isEmpty())
        assertEquals(listOf("join Folder A $folderUri"), device.joinsAndAdds())
        assertEquals(GateState.NeedsFolder, gate.state.value)
    }

    @Test
    fun keyNotArrivedExplains() = runComposeUiTest {
        val device = FakeDevice().apply { joinResult = Opening.Refused(Unlock.KeyFileNotArrived) }
        val gate = start(device)
        toPassphrase(FirstRunText.join)
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText("The key from your other device hasn't arrived yet. Let Syncthing finish, then try again.").assertExists()
        onNodeWithTag(FirstRunTags.noticeIcon, useUnmergedTree = true).assertExists()
        // A wait, not a mistake: not the error colour (SPEC:R122).
        assertEquals(false, firstRunOf(gate).notice?.isError)
        assertTrue(device.folderList.isEmpty())
        assertEquals(GateState.NeedsFolder, gate.state.value)
    }

    @Test
    fun joinShowsExistingProfilesAsSwitches_SPEC_R110() = runComposeUiTest {
        // Profiles already in the folder the device joins (it becomes folder-1); none of them can be seen before.
        val device = FakeDevice().apply {
            addShownProfile("folder-1", "profile-a", "Profile A")
            addShownProfile("folder-1", "profile-b", "Profile B", shown = false)
        }
        val gate = start(device)
        toPassphrase(FirstRunText.join)
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
        onNodeWithText(FirstRunText.shownTitle).assert(isHeading())
        onNodeWithTag(FirstRunTags.name).assertDoesNotExist()
        onNode(hasText("Profile A") and isToggleable()).assertIsOn()
        onNode(hasText("Profile B") and isToggleable()).assertIsOff().performClick()
        deviceAnswers()
        onNode(hasText("Profile B") and isToggleable()).assertIsOn()
        assertTrue("setShownHere profile-b true" in device.calls)

        tap(FirstRunText.continueLabel)
        deviceAnswers()
        tap(FirstRunText.notNow)
        deviceAnswers()
        assertFalse(device.calls.any { it.startsWith("addProfile") })
        assertEquals(GateState.Ready, gate.state.value)
    }

    @Test
    fun birthDateOutOfRangeRefused_SPEC_R14() = runComposeUiTest {
        val device = FakeDevice()
        start(device)
        createFolder()
        type(FirstRunTags.name, "Profile A")
        for (date in listOf("2999-01-01", "1899-12-31", "2001-02-29", "25/04/1990")) {
            onNodeWithTag(FirstRunTags.birthDate).performTextClearance()
            type(FirstRunTags.birthDate, date)
            tap(FirstRunText.continueLabel)
            deviceAnswers()
            onNodeWithText(FirstRunText.dateWrong).assertExists()
        }
        assertFalse(device.calls.any { it.startsWith("addProfile") })
        onNodeWithTag(FirstRunTags.birthDate).performTextClearance()
        type(FirstRunTags.birthDate, "1990-04-25")
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        assertTrue("addProfile folder-1 Profile A 1990-04-25" in device.calls)
    }

    @Test
    fun birthDateRange_SPEC_R14() {
        val today = "2026-12-02"
        assertTrue(birthDateOk("1900-01-01", today))
        assertTrue(birthDateOk("2026-12-02", today))
        assertTrue(birthDateOk("2000-02-29", today))
        assertFalse(birthDateOk("2026-12-03", today))
        assertFalse(birthDateOk("1899-12-31", today))
        assertFalse(birthDateOk("1900-02-29", today))
        assertFalse(birthDateOk("1990-13-01", today))
        assertFalse(birthDateOk("1990-4-25", today))
    }

    @Test
    fun folderNameFromPickedUri() {
        assertEquals("Folder A", folderName(folderUri))
        assertEquals("FolderA", folderName("content://com.android.externalstorage.documents/tree/primary%3AFolderA"))
        assertEquals("Café", folderName("content://x/tree/primary%3ACaf%C3%A9"))
        assertEquals(FirstRunText.unnamedFolder, folderName("content://x/tree/primary%3A"))
    }

    @Test
    fun pinStepIsSkippable_SPEC_R11() = runComposeUiTest {
        val device = FakeDevice()
        val gate = start(device)
        createFolder()
        type(FirstRunTags.name, "Profile A")
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.lockTitle).assert(isHeading())
        onNodeWithText(FirstRunText.notNow).assertHasClickAction()
        tap(FirstRunText.notNow)
        deviceAnswers()
        assertFalse(device.lock.isOn)
        assertEquals(GateState.Ready, gate.state.value)
    }

    @Test
    fun pinTypedTwiceTurnsLockOn_SPEC_R11() = runComposeUiTest {
        val device = FakeDevice()
        val gate = start(device)
        createFolder()
        type(FirstRunTags.name, "Profile A")
        tap(FirstRunText.continueLabel)
        deviceAnswers()

        type(FirstRunTags.pin, "123")
        onNodeWithText(FirstRunText.setPin).assertIsNotEnabled()
        onNodeWithText(FirstRunText.pinDigits).assertExists()
        type(FirstRunTags.pin, "4")
        type(FirstRunTags.pinAgain, "4321")
        tap(FirstRunText.setPin)
        deviceAnswers()
        onNodeWithText(FirstRunText.pinMismatch).assertExists()
        assertFalse(device.lock.isOn)

        onNodeWithTag(FirstRunTags.pinAgain).performTextClearance()
        type(FirstRunTags.pinAgain, "1234")
        tap(FirstRunText.setPin)
        deviceAnswers()
        assertTrue(device.lock.isOn)
        // Set during first run, the lock is open: the app goes on to the profile.
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText("Profile A").assertExists()
    }

    @Test
    fun needsPassphraseReopens_SPEC_R109() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-a", "Folder A", open = false)
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = start(device)
        assertEquals(GateState.NeedsPassphrase(device.folderList.single()), gate.state.value)
        onNodeWithText(FirstRunText.passphraseTitle).assert(isHeading())
        onNodeWithText(FirstRunText.reopenWords("Folder A")).assertExists()
        onNodeWithText(FirstRunText.back).assertDoesNotExist()
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.open)
        deviceAnswers()
        deviceAnswers()
        assertTrue("reopen folder-a" in device.calls)
        assertTrue(device.passphraseArrays.single().all { it == '\u0000' })
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText("Profile A").assertExists()
    }

    @Test
    fun refreshMidwayKeepsFirstRunAtItsStep_SPEC_R110() = runComposeUiTest {
        val device = FakeDevice()
        val gate = start(device)
        createFolder()
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
        // The app returns from the background: the folder is joined, but first run is not finished, so it stays.
        gate.refresh()
        deviceAnswers()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
        type(FirstRunTags.name, "Profile A")
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        gate.refresh()
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(5)).assertExists()
        tap(FirstRunText.notNow)
        deviceAnswers()
        assertEquals(GateState.Ready, gate.state.value)

        // Every folder left later: first run starts at the purpose again, not at a stale step.
        device.folderList.clear()
        gate.refresh()
        deviceAnswers()
        deviceAnswers()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        onNodeWithText(FirstRunText.stepOf(1)).assertExists()
    }

    // SPEC:R110 the app closed after the folder was joined (system Back, another app, the process ended): the next
    // start resumes first run at the profile step of that folder, then the PIN step, instead of skipping them.
    @Test
    fun unfinishedFirstRunResumesAtTheProfileStep_SPEC_R110() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-1", "Folder A")
            firstRunPendingKept = true
        }
        val gate = start(device)
        deviceAnswers()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
        type(FirstRunTags.name, "Profile A")
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(5)).assertExists()
        tap(FirstRunText.notNow)
        deviceAnswers()
        assertEquals(listOf("addProfile folder-1 Profile A null"), device.joinsAndAdds())
        assertFalse(device.firstRunPendingKept)
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText("Profile A").assertExists()
    }

    // SPEC:R110 a resume that fails (a device read, once) shows what went wrong and Try again, never the purpose step:
    // from there first run could not finish, its folder already joined. Try again resumes at the profile step.
    @Test
    fun failedResumeOffersTryAgain_SPEC_R110() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-1", "Folder A")
            firstRunPendingKept = true
        }
        val gate = gate(device)
        setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) } }
        // The gate's start: first run is drawn, and its resume check waits on the device.
        deviceAnswers()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        device.profilesFailures = 1
        deviceAnswers()
        deviceAnswers()
        onNodeWithText(FirstRunText.failed).assertExists()
        onNodeWithText(FirstRunText.stepOf(1)).assertDoesNotExist()
        onNodeWithText(FirstRunText.purpose).assertDoesNotExist()

        tap(FirstRunText.tryAgain)
        deviceAnswers()
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
        onNodeWithText(FirstRunText.failed).assertDoesNotExist()
        assertTrue(device.joinsAndAdds().isEmpty())
    }

    // SPEC:R110 until the device has said whether first run resumes, no step is drawn: the purpose step's "Continue"
    // can't be tapped and then be overtaken by the resume.
    @Test
    fun noStepUntilTheResumeCheckAnswers_SPEC_R110() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-1", "Folder A")
            firstRunPendingKept = true
        }
        val gate = gate(device)
        setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) } }
        // The gate's start is answered; first run's resume check is not yet.
        deviceAnswers()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        onNodeWithText(FirstRunText.continueLabel).assertDoesNotExist()
        onNodeWithText(FirstRunText.stepOf(1)).assertDoesNotExist()
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
    }

    // SPEC:R11 a PIN already set (first run again after every folder was left, or resumed after the PIN was set): the
    // PIN step is passed over, since a second PIN can't be set over it; it is changed in Settings.
    @Test
    fun pinAlreadySetSkipsThePinStep_SPEC_R11() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-1", "Folder A")
            firstRunPendingKept = true
            lock.setPin("4321".toCharArray())
        }
        val gate = start(device)
        assertEquals(GateState.NeedsFolder, gate.state.value)
        type(FirstRunTags.name, "Profile A")
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.lockTitle).assertDoesNotExist()
        assertFalse(device.firstRunPendingKept)
        assertTrue(device.lock.isOn)
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText("Profile A").assertExists()
    }

    // SPEC:R109 SPEC:R110 "Join one you already use" never makes the folder's key from a passphrase typed once: a folder
    // with no key file is refused, nothing is written, and the way to wait or start a new folder is said.
    @Test
    fun joinNeverMakesTheKey_SPEC_R109() = runComposeUiTest {
        val device = FakeDevice().apply { keyless += folderUri }
        val gate = start(device)
        toPassphrase(FirstRunText.join)
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        assertEquals(listOf(false), device.joinCreates)
        assertTrue(device.folderList.isEmpty(), "nothing joined")
        onNodeWithText(FirstRunText.noDataYet).assertExists()
        // A wait (or the wrong folder), not a typing mistake: the text colour (SPEC:R122).
        assertEquals(Notice(FirstRunText.noDataYet, isError = false), firstRunOf(gate).notice)
        onNodeWithText(FirstRunText.stepOf(3)).assertExists()
        assertEquals(GateState.NeedsFolder, gate.state.value)

        // Back to the folder step, "Create a new sync folder": typed twice, the key may be made.
        tap(FirstRunText.back)
        tap(FirstRunText.create)
        type(FirstRunTags.passphrase, passphrase)
        type(FirstRunTags.passphraseAgain, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        assertEquals(listOf(false, true), device.joinCreates)
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
    }

    // SPEC:R109 joining another folder from Sync folders never makes a key either.
    @Test
    fun joinAnotherFolderNeverMakesTheKey_SPEC_R109() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
            keyless += folderUri
        }
        val gate = start(device)
        gate.push(Screen.Settings)
        gate.push(Screen.JoinFolder)
        waitForIdle()
        tap(FirstRunText.chooseFolder)
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        assertEquals(listOf(false), device.joinCreates)
        onNodeWithText(FirstRunText.noDataYetJoin).assertExists()
        assertEquals(1, device.folderList.size)
        assertEquals(listOf<Screen>(Screen.Home, Screen.Settings, Screen.JoinFolder), gate.stack)
    }

    // A second tap while the picker is open opens no second picker, whose answer would replace the first's.
    @Test
    fun createAndJoinWaitWhileThePickerIsOpen() = runComposeUiTest {
        val device = FakeDevice()
        val answers = mutableListOf<(String?) -> Unit>()
        val gate = Gate(device, io).also { it.attach(FakeFingerprint(), FolderPicker { done -> answers += done }) }
        setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) } }
        deviceAnswers()
        deviceAnswers()
        tap(FirstRunText.continueLabel)
        tap(FirstRunText.create)
        onNodeWithText(FirstRunText.create).assertIsNotEnabled()
        onNodeWithText(FirstRunText.join).assertIsNotEnabled()
        // Even a call that gets past the buttons opens no second picker.
        firstRunOf(gate).chooseFolder(FolderChoice.JOIN)
        assertEquals(1, answers.size)
        answers.single()(folderUri)
        waitForIdle()
        onNodeWithText(FirstRunText.stepOf(3)).assertExists()
        assertEquals(FolderChoice.CREATE, firstRunOf(gate).choice)
        onNodeWithTag(FirstRunTags.passphraseAgain).assertExists()

        // A picker closed with no folder: the buttons are back.
        tap(FirstRunText.back)
        tap(FirstRunText.join)
        answers.last()(null)
        waitForIdle()
        onNodeWithText(FirstRunText.join).assertIsEnabled()
    }

    // SPEC:R110 a failure after the device joined the folder: the retry goes on to the profile step without joining
    // again (which the device would refuse as already joined), and the folder step is no longer offered.
    @Test
    fun retryAfterJoinGoesOnWithoutJoiningAgain_SPEC_R110() = runComposeUiTest {
        val device = FakeDevice().apply { profilesFailures = 1 }
        val gate = start(device)
        toPassphrase(FirstRunText.create)
        type(FirstRunTags.passphrase, passphrase)
        type(FirstRunTags.passphraseAgain, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.failed).assertExists()
        onNodeWithText(FirstRunText.stepOf(3)).assertExists()
        onNodeWithText(FirstRunText.back).assertDoesNotExist()
        assertEquals(1, device.folderList.size)

        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
        assertEquals(listOf("join Folder A $folderUri"), device.joinsAndAdds())
        assertEquals(GateState.NeedsFolder, gate.state.value)
    }

    // SPEC:R109 a folder whose passphrase the person does not know can be put off: it stays shut, and the gate goes on.
    @Test
    fun reopenCanBePutOff_SPEC_R109() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-a", "Folder A", open = false)
            addFolder("folder-b", "Folder B")
            addShownProfile("folder-b", "profile-b", "Profile B")
        }
        val gate = start(device)
        onNodeWithText(FirstRunText.reopenWords("Folder A")).assertExists()
        onNodeWithText(FirstRunText.notNowWords).assertExists()
        tap(FirstRunText.notNow)
        deviceAnswers()
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText("Profile B").assertExists()
        assertFalse(device.calls.any { it.startsWith("reopen") })
    }

    @Test
    fun passphraseStepCallsOnDoneOnlyWhenOpened_SPEC_R109() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-a", "Folder A", open = false, reachable = false)
            addFolder("folder-b", "Folder B")
            reopenResult = Opening.Refused(Unlock.WrongPassphrase)
        }
        val gate = gate(device)
        var done = 0
        // As Sync folders draws it inline after "Check folder now" said UnlockAgain.
        setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { PassphraseStep(gate, device.folderList.first()) { done++ } } }
        deviceAnswers()
        // Not asked by the gate (Ready): Sync folders has its own way out, so no "Not now" here.
        assertEquals(GateState.Ready, gate.state.value)
        onNodeWithText(FirstRunText.notNow).assertDoesNotExist()
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.open)
        deviceAnswers()
        assertEquals(0, done)
        device.reopenResult = Opening.Ready
        tap(FirstRunText.open)
        deviceAnswers()
        assertEquals(1, done)
    }

    @Test
    fun joinAnotherFolderHasBackAndNoBand_SPEC_R116() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = start(device)
        gate.push(Screen.Settings)
        gate.push(Screen.JoinFolder)
        waitForIdle()
        onNodeWithText(FirstRunText.joinTitle).assert(isHeading())
        onNodeWithContentDescription(BandText.back).assertDoesNotExist()
        onNodeWithText(FirstRunText.back).assertHasClickAction()
        tap(FirstRunText.back)
        assertEquals(listOf<Screen>(Screen.Home, Screen.Settings), gate.stack)
    }

    @Test
    fun joinAnotherFolderJoinsThenGoesBack_SPEC_R110() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = start(device)
        gate.push(Screen.Settings)
        gate.push(Screen.JoinFolder)
        waitForIdle()
        // No folder chosen yet: the passphrase cannot be sent.
        onNodeWithText(FirstRunText.continueLabel).assertIsNotEnabled()
        tap(FirstRunText.chooseFolder)
        onNodeWithText(FirstRunText.chosen("Folder A")).assertExists()
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        deviceAnswers()
        assertTrue("join Folder A $folderUri" in device.calls)
        assertEquals(listOf<Screen>(Screen.Home, Screen.Settings), gate.stack)
    }

    @Test
    fun noTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        val device = FakeDevice().apply { joinResult = Opening.Refused(Unlock.KeyFileNotArrived) }
        start(device, large = true)
        assertNoTextCut()
        tap(FirstRunText.continueLabel)
        assertNoTextCut()
        tap(FirstRunText.join)
        // Empty, the field leaves the line "At least 12 characters" and the disabled Continue to check.
        assertNoTextCut()
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.notArrived).assertExists()
        noTextCutBesideSecret()

        device.joinResult = Opening.Ready
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(4)).assertExists()
        type(FirstRunTags.birthDate, "2999-01-01")
        tap(FirstRunText.continueLabel)
        assertNoTextCut()
        onNodeWithTag(FirstRunTags.birthDate).performTextClearance()
        type(FirstRunTags.name, "Profile A")
        tap(FirstRunText.continueLabel)
        deviceAnswers()
        onNodeWithText(FirstRunText.stepOf(5)).assertExists()
        onNodeWithText(FirstRunText.pinDigits).assertExists()
        assertNoTextCut()
    }

    @Test
    fun passphraseScreensNoTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        val device = FakeDevice().apply {
            addFolder("folder-a", "Folder A", open = false)
            reopenResult = Opening.Refused(Unlock.WrongPassphrase)
        }
        start(device, large = true)
        onNodeWithText(FirstRunText.passphraseTitle).assertExists()
        type(FirstRunTags.passphrase, passphrase)
        tap(FirstRunText.open)
        deviceAnswers()
        onNodeWithText(FirstRunText.wrongPassphrase).assertExists()
        noTextCutBesideSecret()
    }

    /**
     * [assertNoTextCut] with the passphrase field emptied first: a secure field is one line that scrolls sideways, and
     * the helper counts its masked text as cut at 200% (logged for refinement); every other text is checked.
     */
    private fun ComposeUiTest.noTextCutBesideSecret() {
        onNodeWithTag(FirstRunTags.passphrase).performTextClearance()
        waitForIdle()
        assertNoTextCut()
    }
}
