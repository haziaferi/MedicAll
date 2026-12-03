package com.hazia.medicall.ui.screens.profiles

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.ModuleView
import com.hazia.medicall.ui.app.ProfileRef
import com.hazia.medicall.ui.app.Root
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.app.assertNoTextCut
import com.hazia.medicall.ui.app.setLargeFontContent
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Draws [gate]'s screens in the theme, as the app does. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.showRoot(gate: Gate) = setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) } }

/**
 * Lets the device answer and the screens catch up, including what an answer starts in turn: each hop between the UI
 * dispatcher and the gate's IO takes one round (a tap's launch, the device call, the state written, the refresh).
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.settle(io: StepDispatcher, ui: StepDispatcher) = repeat(6) {
    io.run()
    ui.run()
    waitForIdle()
}

internal const val TEST_PIN = "1234"

/** The app went to the background past the lock's timeout: back to a closed lock, every screen out of composition. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.lockWhileAway(fake: FakeDevice, gate: Gate, io: StepDispatcher, ui: StepDispatcher) {
    fake.lock.onBackground()
    fake.clock += 60_000L
    fake.lock.onForeground()
    gate.refresh()
    settle(io, ui)
    assertEquals(GateState.Locked, gate.state.value)
}

/** The PIN opens the lock and the gate refreshes: the screens are drawn again. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.unlock(fake: FakeDevice, gate: Gate, io: StepDispatcher, ui: StepDispatcher) {
    assertEquals(Verdict.Ok, fake.lock.unlock(TEST_PIN.toCharArray()))
    gate.refresh()
    settle(io, ui)
    assertEquals(GateState.Ready, gate.state.value)
}

/** The calls that changed the device, without the reads of a refresh. */
internal fun FakeDevice.changes(): List<String> = calls.filter { it != "start" && it != "folders" && it != "profiles" }

/** Home, the profile list and the new profile screen (SPEC:R14, SPEC:R110, SPEC:R116). Invented names only (SPEC:R06). */
@OptIn(ExperimentalTestApi::class)
class ProfilesTest {
    private val io = StepDispatcher()

    /** The UI thread of the screens' held state (Gate.ui): written only when it runs. */
    private val ui = StepDispatcher()
    private val a = ProfileRef("folder-a", "profile-a")
    private val b = ProfileRef("folder-a", "profile-b")

    private fun twoProfiles() = FakeDevice().apply {
        addFolder("folder-a", "Folder A")
        addShownProfile("folder-a", "profile-a", "Profile A")
        addShownProfile("folder-a", "profile-b", "Profile B")
    }

    @Test
    fun homeSaysTheProfileIsReady() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        onNodeWithText(HomeText.title).assert(isHeading())
        onNodeWithText("Profile A").assertExists()
        onNodeWithText(HomeText.ready).assertExists()
        onNodeWithContentDescription(com.hazia.medicall.ui.app.BandText.settings).performClick()
        waitForIdle()
        assertEquals(listOf(Screen.Home, Screen.Settings), gate.stack)
    }

    @Test
    fun tapOpensProfile() = runComposeUiTest {
        val fake = twoProfiles()
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        assertEquals(a, gate.openProfile.value)
        gate.push(Screen.Settings)
        gate.push(Screen.Profiles)
        waitForIdle()
        onNodeWithText(ProfileListText.title).assert(isHeading())

        onNodeWithText("Profile B").performClick()
        settle(io, ui)
        assertEquals(b, gate.openProfile.value)
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)
        // Two shown profiles: Home's band leads with the open one's name (SPEC:R116).
        onNodeWithText("Profile B").assertExists()
        onNodeWithText("Profile A").assertDoesNotExist()
    }

    @Test
    fun openProfileIsMarkedAndGearOpensDetail() = runComposeUiTest {
        val gate = Gate(twoProfiles(), io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        waitForIdle()
        onNodeWithContentDescription(ProfileListText.isOpen).assertExists()
        onNodeWithContentDescription(ProfileListText.settingsOf("Profile B")).performClick()
        waitForIdle()
        assertEquals(Screen.ProfileDetail(b), gate.stack.last())
    }

    @Test
    fun groupedByFolderWhenTwo_SPEC_R110() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addFolder("folder-b", "Folder B")
            addShownProfile("folder-a", "profile-a", "Profile A")
            addShownProfile("folder-b", "profile-b", "Profile B")
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        settle(io, ui)
        onNodeWithText("Folder A").assert(isHeading())
        onNodeWithText("Folder B").assert(isHeading())

        // Adding a profile asks which folder.
        onNodeWithText(ProfileListText.addProfile).performScrollTo().performClick()
        waitForIdle()
        onNodeWithText(ProfileListText.addTo("Folder B")).performScrollTo().performClick()
        waitForIdle()
        assertEquals(Screen.NewProfile("folder-b"), gate.stack.last())
    }

    @Test
    fun oneFolderHasNoFolderHeadings_SPEC_R110() = runComposeUiTest {
        val gate = Gate(twoProfiles(), io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        settle(io, ui)
        onNodeWithText("Folder A").assertDoesNotExist()
        // One folder: Add profile goes straight to it.
        onNodeWithText(ProfileListText.addProfile).performScrollTo().performClick()
        waitForIdle()
        assertEquals(Screen.NewProfile("folder-a"), gate.stack.last())
    }

    @Test
    fun binningOpenProfileMovesOn_SPEC_R110() = runComposeUiTest {
        val fake = twoProfiles()
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        assertEquals(a, gate.openProfile.value)

        gate.push(Screen.Profiles)
        gate.push(Screen.ProfileDetail(a))
        waitForIdle()
        // One tap, no typed confirmation: the bin can be emptied later (SPEC:R19).
        onNodeWithText(ProfileDetailText.moveToBin).performScrollTo().performClick()
        settle(io, ui)
        assertEquals(listOf("moveToBin profile-a"), fake.changes())
        assertEquals(b, gate.openProfile.value)
        assertEquals(Screen.Profiles, gate.stack.last())
        onNodeWithText("Profile A").assertDoesNotExist()

        // The last shown profile to the bin: the profile list is all that is left.
        gate.push(Screen.ProfileDetail(b))
        waitForIdle()
        onNodeWithText(ProfileDetailText.moveToBin).performScrollTo().performClick()
        settle(io, ui)
        assertEquals(null, gate.openProfile.value)
        assertEquals(listOf<Screen>(Screen.Profiles), gate.stack)
        onNodeWithText(ProfileListText.addProfile).assertExists()
        // The detail screens left the stack, and their held state with them: none comes back.
        val fresh = ProfileDetailState(gate)
        assertSame(fresh, gate.held(Screen.ProfileDetail(a)) { fresh })
    }

    /**
     * The screens show the modules the device gives a new profile: every one (SPEC:R14). The fake gives every one, as
     * `DevicePort.addProfile` says the device must; the real device's default is tested in :data's ProfileTest.
     */
    @Test
    fun newProfileHasEveryModuleOn_SPEC_R14() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.NewProfile("folder-a"))
        waitForIdle()
        onNodeWithText(NewProfileText.title).assert(isHeading())
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile B")
        onNodeWithText(NewProfileText.add).performScrollTo().performClick()
        settle(io, ui)
        assertEquals(listOf("addProfile folder-a Profile B null"), fake.changes())
        assertEquals(Screen.Profiles, gate.stack.last())

        val added = fake.profileList.single { it.name == "Profile B" }
        gate.push(Screen.ProfileDetail(added.ref))
        waitForIdle()
        for (module in listOf(ProfileDetailText.medicines, ProfileDetailText.log, ProfileDetailText.results, ProfileDetailText.calendar)) {
            onNode(hasText(module) and isToggleable()).performScrollTo().assertIsOn()
        }
        assertEquals(ModuleView.entries.toSet(), added.modules)
    }

    @Test
    fun doubleTapAddsOneProfile_SPEC_R14() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.NewProfile("folder-a"))
        waitForIdle()
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile B")
        // The second tap comes before the device has answered the first.
        onNodeWithText(NewProfileText.add).performScrollTo().performClick()
        onNodeWithText(NewProfileText.add).performClick()
        settle(io, ui)
        assertEquals(listOf("addProfile folder-a Profile B null"), fake.changes())
    }

    @Test
    fun newProfileBandLeadsWithTheOpenProfile_SPEC_R116() = runComposeUiTest {
        val gate = Gate(twoProfiles(), io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.NewProfile("folder-a"))
        waitForIdle()
        onNodeWithText("Profile A").assertExists()
    }

    @Test
    fun twoTapsInOneFrameAddOnce_SPEC_R14() {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = Gate(fake, io, ui)
        val actions = ProfileActions(gate)
        // Both taps arrive before the screen draws again, so the button is still enabled for the second.
        actions.changeOnce { addProfile("folder-a", "Profile B", null) }
        actions.changeOnce { addProfile("folder-a", "Profile B", null) }
        repeat(6) {
            io.run()
            ui.run()
        }
        assertEquals(listOf("addProfile folder-a Profile B null"), fake.changes())
    }

    @Test
    fun initialIsAWholeCharacter() {
        assertEquals("P", initialOf("  profile a"))
        assertEquals("?", initialOf("   "))
        // A character outside the Basic Multilingual Plane takes two UTF-16 units: both, never half of it.
        val outside = "𝒜" // MATHEMATICAL SCRIPT CAPITAL A
        assertEquals(outside, initialOf("${outside}lpha"))
    }

    @Test
    fun typedNameOutlastsTheLock_SPEC_R11() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
            lock.setPin(TEST_PIN.toCharArray())
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.NewProfile("folder-a"))
        waitForIdle()
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile B")

        lockWhileAway(fake, gate, io, ui)
        onNodeWithText("Profile B").assertDoesNotExist()
        unlock(fake, gate, io, ui)

        // The lock took the screen out of composition, not what was typed on it.
        onNode(hasSetTextAction() and hasText("Profile B")).assertExists()
        onNodeWithText(NewProfileText.add).performScrollTo().performClick()
        settle(io, ui)
        assertEquals(listOf("addProfile folder-a Profile B null"), fake.changes())
    }

    @Test
    fun addAnsweredBehindTheLockAddsOnce_SPEC_R11() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
            lock.setPin(TEST_PIN.toCharArray())
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.NewProfile("folder-a"))
        waitForIdle()
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile B")
        onNodeWithText(NewProfileText.add).performScrollTo().performClick()
        // The lock closes before the tap's change has reached the device.
        lockWhileAway(fake, gate, io, ui)
        unlock(fake, gate, io, ui)

        assertEquals(listOf("addProfile folder-a Profile B null"), fake.changes())
        assertEquals(Screen.Profiles, gate.stack.last())
    }

    @Test
    fun newProfileNeedsAName_SPEC_R14() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.NewProfile("folder-a"))
        waitForIdle()
        onNodeWithText(NewProfileText.add).performScrollTo().performClick()
        settle(io, ui)
        onNodeWithText(ProfileFieldsText.nameMissing).assertExists()
        assertTrue(fake.changes().isEmpty())
    }

    @Test
    fun noTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A with a long label for its sync folder")
            addFolder("folder-b", "Folder B")
            addShownProfile("folder-a", "profile-a", "Profile A with a rather long name")
            addShownProfile("folder-b", "profile-b", "Profile B")
        }
        val gate = Gate(fake, io, ui)
        setLargeFontContent { Root(gate) }
        settle(io, ui)
        assertNoTextCut()
        gate.push(Screen.Profiles)
        settle(io, ui)
        assertNoTextCut()
        // The folder chooser's rows, with the long folder label.
        onNodeWithText(ProfileListText.addProfile).performScrollTo().performClick()
        waitForIdle()
        onNodeWithText(ProfileListText.chooseFolder).assertExists()
        assertNoTextCut()
        gate.push(Screen.NewProfile("folder-a"))
        settle(io, ui)
        assertNoTextCut()
    }

    @Test
    fun reenteredNewProfileIsNotClosedByAnEarlierAdd_SPEC_R14() = runComposeUiTest {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.NewProfile("folder-a"))
        waitForIdle()
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile B")
        onNodeWithText(NewProfileText.add).performScrollTo().performClick()
        // Back to the profile list, and in again, before the device has answered the Add.
        gate.back()
        waitForIdle()
        onNodeWithText(ProfileListText.title).assertExists()
        gate.push(Screen.NewProfile("folder-a"))
        waitForIdle()
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile C")
        settle(io, ui)
        assertEquals(listOf("addProfile folder-a Profile B null"), fake.changes())
        assertEquals(Screen.NewProfile("folder-a"), gate.stack.last())
        onNode(hasSetTextAction() and hasText("Profile C")).assertExists()
    }

    @Test
    fun addProfileReadsTheFoldersAgainAfterAFailure() = runComposeUiTest {
        // Every profile in the bin, and the first read of the folders fails: the list says so.
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            foldersFailures = 1
        }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        assertEquals(listOf<Screen>(Screen.Profiles), gate.stack)
        onNodeWithText(ProfileListText.foldersUnread).assertExists()

        // Add profile reads them again, then goes on to the one folder; a second tap meanwhile adds nothing.
        onNodeWithText(ProfileListText.addProfile).performScrollTo().performClick()
        onNodeWithText(ProfileListText.addProfile).performClick()
        settle(io, ui)
        assertEquals(listOf(Screen.Profiles, Screen.NewProfile("folder-a")), gate.stack)
    }

    @Test
    fun foldersReadAfterLeavingTheListOpenNothing() = runComposeUiTest {
        val fake = twoProfiles().apply { foldersFailures = 1 }
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        settle(io, ui)
        onNodeWithText(ProfileListText.foldersUnread).assertExists()
        // Add profile, then a profile opened before the folders are read: the read lands on Home and opens nothing.
        onNodeWithText(ProfileListText.addProfile).performScrollTo().performClick()
        onNodeWithText("Profile B").performClick()
        settle(io, ui)
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)
    }

    @Test
    fun aFailedTapKeepsALaterOneOnItsWay() {
        val intended = Intended()
        intended.tapped("palette", Palette.MURANO)
        intended.tapped("palette", Palette.CAPSULE)
        // The first fails while the second is still on its way: the second stays shown.
        intended.answered("palette", ok = false)
        assertEquals(Palette.CAPSULE, intended.shown("palette", Palette.ALBARELLO))
        intended.answered("palette", ok = true)
        assertEquals(Palette.CAPSULE, intended.shown("palette", Palette.ALBARELLO))
        // Every tap answered: the next profiles the gate reads are shown.
        intended.settled()
        assertEquals(Palette.ALBARELLO, intended.shown("palette", Palette.ALBARELLO))
        // A failure with nothing else on its way shows the device's value at once.
        intended.tapped("palette", Palette.MURANO)
        intended.answered("palette", ok = false)
        assertEquals(Palette.ALBARELLO, intended.shown("palette", Palette.ALBARELLO))
    }

    @Test
    fun birthDateRangeEndsToday_SPEC_R14() {
        assertTrue(isBirthDateAllowed("2026-12-03", today = "2026-12-03"))
        assertFalse(isBirthDateAllowed("2026-12-04", today = "2026-12-03"))
        assertTrue(isBirthDateAllowed("1900-01-01", today = "2026-12-03"))
        assertFalse(isBirthDateAllowed("1899-12-31", today = "2026-12-03"))
        assertTrue(isBirthDateAllowed("2024-02-29", today = "2026-12-03"))
        assertFalse(isBirthDateAllowed("2023-02-29", today = "2026-12-03"))
        assertFalse(isBirthDateAllowed("1900-02-29", today = "2026-12-03"))
    }
}
