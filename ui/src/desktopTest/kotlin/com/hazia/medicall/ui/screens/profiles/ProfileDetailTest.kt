package com.hazia.medicall.ui.screens.profiles

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.ModuleView
import com.hazia.medicall.ui.app.ProfileRef
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.app.assertNoTextCut
import com.hazia.medicall.ui.app.setLargeFontContent
import com.hazia.medicall.ui.app.Root
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A profile's detail: name, birth date, modules and this device's switches (SPEC:R14, SPEC:R110). Invented names only. */
@OptIn(ExperimentalTestApi::class)
class ProfileDetailTest {
    private val io = StepDispatcher()

    /** The UI thread of the screens' held state (Gate.ui): written only when it runs. */
    private val ui = StepDispatcher()
    private val a = ProfileRef("folder-a", "profile-a")

    private val fake = FakeDevice().apply {
        addFolder("folder-a", "Folder A")
        addShownProfile("folder-a", "profile-a", "Profile A")
        addShownProfile("folder-a", "profile-b", "Profile B")
    }

    /** The app on profile A's detail, reached from the profile list. */
    private fun ComposeUiTest.onDetailOfA(device: DevicePort = fake): Gate {
        val gate = Gate(device, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.ProfileDetail(a))
        waitForIdle()
        return gate
    }

    private fun ComposeUiTest.switch(label: String) = onNode(hasText(label) and isToggleable()).performScrollTo()

    private fun ComposeUiTest.birthDate(text: String) {
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.birthDate)).performScrollTo().performTextReplacement(text)
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io, ui)
    }

    @Test
    fun showsTheProfile() = runComposeUiTest {
        onDetailOfA()
        onNodeWithText(ProfileDetailText.title).assert(isHeading())
        onNode(hasSetTextAction() and hasText("Profile A")).assertExists()
        switch(ProfileDetailText.shown).assertIsOn()
        switch(ProfileDetailText.reminders).assertIsOn()
        onNodeWithText(ProfileDetailText.paletteName(Palette.ALBARELLO)).assertExists()
    }

    @Test
    fun moduleSwitchAffectsOnlyThatProfile_SPEC_R14() = runComposeUiTest {
        onDetailOfA()
        switch(ProfileDetailText.results).performClick()
        settle(io, ui)
        assertEquals(listOf("setModule profile-a RESULTS false"), fake.changes())
        switch(ProfileDetailText.results).assertIsOff()
        switch(ProfileDetailText.medicines).assertIsOn()
        assertEquals(ModuleView.entries.toSet() - ModuleView.RESULTS, fake.profileList.single { it.ref == a }.modules)
        assertEquals(ModuleView.entries.toSet(), fake.profileList.single { it.name == "Profile B" }.modules)
    }

    @Test
    fun birthDateOutOfRangeRefused_SPEC_R14() = runComposeUiTest {
        onDetailOfA()
        for (refused in listOf("2999-01-01", "1899-12-31", "2014-02-30", "25/03/2014", "an age")) {
            birthDate(refused)
            onNodeWithText(ProfileFieldsText.birthDateRefused).assertExists()
        }
        assertEquals(emptyList(), fake.changes())
        assertNull(fake.profileList.single { it.ref == a }.birthDate)

        birthDate("2014-03-25")
        onNodeWithText(ProfileFieldsText.birthDateRefused).assertDoesNotExist()
        assertEquals(listOf("setBirthDate profile-a 2014-03-25"), fake.changes())
        // The first day the range allows is allowed, and an empty field takes the date away.
        birthDate("1900-01-01")
        birthDate("")
        assertEquals(
            listOf("setBirthDate profile-a 2014-03-25", "setBirthDate profile-a 1900-01-01", "setBirthDate profile-a null"),
            fake.changes(),
        )
    }

    @Test
    fun renameSavesTheName_SPEC_R14() = runComposeUiTest {
        onDetailOfA()
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile C")
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io, ui)
        assertEquals(listOf("rename profile-a Profile C"), fake.changes())

        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("  ")
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io, ui)
        onNodeWithText(ProfileFieldsText.nameMissing).assertExists()
        assertEquals(listOf("rename profile-a Profile C"), fake.changes())
    }

    @Test
    fun saveKeepsARenameFromAnotherDevice_SPEC_R14() = runComposeUiTest {
        val gate = onDetailOfA()
        // Another device renames the profile while its detail is open here.
        fake.profileList[0] = fake.profileList[0].copy(name = "Profile A renamed")
        gate.refresh()
        settle(io, ui)
        // Here only the birth date changes: the name is not written back.
        birthDate("2014-03-25")
        assertEquals(listOf("setBirthDate profile-a 2014-03-25"), fake.changes())
        assertEquals("Profile A renamed", fake.profileList[0].name)
    }

    @Test
    fun failedSaveSaysSoAndCanBeTriedAgain_SPEC_R14() = runComposeUiTest {
        var failing = true
        val flaky = object : DevicePort by fake {
            override suspend fun rename(ref: ProfileRef, name: String) {
                if (failing) error("rename failed (scripted)")
                fake.rename(ref, name)
            }
        }
        onDetailOfA(flaky)
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile C")
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io, ui)
        // Words, not a crash, and the edit is still in its field.
        onNodeWithText(ProfileFieldsText.failed).assertExists()
        onNode(hasSetTextAction() and hasText("Profile C")).assertExists()
        assertEquals(emptyList(), fake.changes())

        // Save again: the edit is still unsaved, so it is written.
        failing = false
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io, ui)
        onNodeWithText(ProfileFieldsText.failed).assertDoesNotExist()
        assertEquals(listOf("rename profile-a Profile C"), fake.changes())
    }

    @Test
    fun bandLeadsWithTheOpenProfile_SPEC_R116() = runComposeUiTest {
        // Two shown profiles, A open: the detail of B leads with A's name, the open one (owner, 2026-12-03).
        val gate = Gate(fake, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.ProfileDetail(ProfileRef("folder-a", "profile-b")))
        waitForIdle()
        onNode(hasText("Profile A") and !hasSetTextAction()).assertExists()

        // One shown profile: the band has its title only.
        switch(ProfileDetailText.shown).performClick()
        settle(io, ui)
        onNode(hasText("Profile A") and !hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun halfSavedEditKeepsWhatTheDeviceHas_SPEC_R14() = runComposeUiTest {
        var dateFails = true
        val flaky = object : DevicePort by fake {
            override suspend fun setBirthDate(ref: ProfileRef, date: String?) {
                if (dateFails) error("setBirthDate failed (scripted)")
                fake.setBirthDate(ref, date)
            }
        }
        onDetailOfA(flaky)
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile C")
        birthDate("2014-03-25")
        // The rename reached the device; the birth date did not.
        onNodeWithText(ProfileFieldsText.failed).assertExists()
        assertEquals(listOf("rename profile-a Profile C"), fake.changes())

        // The name typed back to what it was is a change from what the device has now: it is written.
        dateFails = false
        onNode(hasSetTextAction() and hasText("Profile C")).performTextReplacement("Profile A")
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io, ui)
        assertEquals(
            listOf("rename profile-a Profile C", "rename profile-a Profile A", "setBirthDate profile-a 2014-03-25"),
            fake.changes(),
        )
        assertEquals("Profile A", fake.profileList.single { it.ref == a }.name)
    }

    @Test
    fun syncedRenameShowsInAFieldNotEdited_SPEC_R14() = runComposeUiTest {
        val gate = onDetailOfA()
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.birthDate)).performTextReplacement("2014-03-25")
        // Another device renames the profile and sets a birth date while its detail is open here.
        fake.profileList[0] = fake.profileList[0].copy(name = "Profile A renamed", birthDate = "2010-01-01")
        gate.refresh()
        settle(io, ui)
        // The name was not touched here: it follows. The birth date was: the edit stays.
        onNode(hasSetTextAction() and hasText("Profile A renamed")).assertExists()
        onNode(hasSetTextAction() and hasText("2014-03-25")).assertExists()
        assertEquals(emptyList(), fake.changes())
    }

    @Test
    fun editsOutlastTheLock_SPEC_R11() = runComposeUiTest {
        fake.lock.setPin(TEST_PIN.toCharArray())
        val gate = onDetailOfA()
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile C")

        lockWhileAway(fake, gate, io, ui)
        unlock(fake, gate, io, ui)

        // Still the edit, not the saved name: Save writes it.
        onNode(hasSetTextAction() and hasText("Profile C")).assertExists()
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io, ui)
        assertEquals(listOf("rename profile-a Profile C"), fake.changes())
    }

    @Test
    fun switchMovesWhenTapped_SPEC_R14() = runComposeUiTest {
        onDetailOfA()
        // The device has not answered yet: the switch shows what was tapped all the same.
        switch(ProfileDetailText.results).performClick()
        waitForIdle()
        switch(ProfileDetailText.results).assertIsOff()
        // A second tap before the answer turns it back: two writes, never the same value twice.
        switch(ProfileDetailText.results).performClick()
        waitForIdle()
        switch(ProfileDetailText.results).assertIsOn()
        settle(io, ui)
        assertEquals(listOf("setModule profile-a RESULTS false", "setModule profile-a RESULTS true"), fake.changes())
        switch(ProfileDetailText.results).assertIsOn()
    }

    @Test
    fun failedSwitchGoesBackAndSaysSoInView_SPEC_R14() = runComposeUiTest {
        var failing = true
        val flaky = object : DevicePort by fake {
            override suspend fun setPaletteHere(ref: ProfileRef, palette: Palette) {
                if (failing) error("setPaletteHere failed (scripted)")
                fake.setPaletteHere(ref, palette)
            }
        }
        onDetailOfA(flaky)
        // A choice low on the screen: the words that it failed are in view, not only at the top.
        onNodeWithText(ProfileDetailText.paletteName(Palette.MURANO)).performScrollTo().performClick()
        waitForIdle()
        // Shown at once, before the device answers.
        onNode(hasText(ProfileDetailText.paletteName(Palette.MURANO)) and isSelectable()).assertIsSelected()
        settle(io, ui)
        onNode(hasText(ProfileDetailText.paletteName(Palette.ALBARELLO)) and isSelectable()).assertIsSelected()
        // The screen is scrolled: the top, where the words once were, is out of view.
        onNodeWithText(ProfileDetailText.save).assertIsNotDisplayed()
        onNodeWithText(ProfileFieldsText.failed).assertIsDisplayed()

        // A later tap clears them only once it has gone through.
        failing = false
        onNodeWithText(ProfileDetailText.paletteName(Palette.CAPSULE)).performScrollTo().performClick()
        waitForIdle()
        onNodeWithText(ProfileFieldsText.failed).assertIsDisplayed()
        settle(io, ui)
        onNodeWithText(ProfileFieldsText.failed).assertDoesNotExist()
        assertEquals(listOf("setPaletteHere profile-a CAPSULE"), fake.changes())
    }

    @Test
    fun hidingWritesAnEditFirst_SPEC_R110() = runComposeUiTest {
        // One shown profile: hiding it moves off to the profile list, which closes this screen.
        val one = FakeDevice().apply {
            addFolder("folder-a", "Folder A")
            addShownProfile("folder-a", "profile-a", "Profile A")
        }
        val gate = Gate(one, io, ui)
        showRoot(gate)
        settle(io, ui)
        gate.push(Screen.Profiles)
        gate.push(Screen.ProfileDetail(a))
        waitForIdle()

        // An edit that would be refused stops the switch, and says why.
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("  ")
        switch(ProfileDetailText.shown).performClick()
        settle(io, ui)
        onNodeWithText(ProfileFieldsText.nameMissing).assertExists()
        // Far below the field: why the switch did not move is said in view too.
        onNodeWithText(ProfileDetailText.fixFieldsFirst).assertIsDisplayed()
        switch(ProfileDetailText.shown).assertIsOn()
        assertEquals(emptyList(), one.changes())

        // A good edit is written before the profile is hidden, so it is not lost with the screen.
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("Profile C")
        switch(ProfileDetailText.shown).performClick()
        settle(io, ui)
        assertEquals(listOf("rename profile-a Profile C", "setShownHere profile-a false"), one.changes())
        assertEquals(listOf<Screen>(Screen.Profiles), gate.stack)
    }

    @Test
    fun remindersSwitchIsPerDevice_SPEC_R110() = runComposeUiTest {
        // Here: the switch writes this device's own setting (setRemindersHere) for this profile alone. That the
        // setting stays on this device, unsynced, is tested across two devices in :data's ProfileOnDeviceTest.
        onDetailOfA()
        onNodeWithText(ProfileDetailText.thisDeviceOnly).assertExists()
        switch(ProfileDetailText.reminders).performClick()
        settle(io, ui)
        assertEquals(listOf("setRemindersHere profile-a false"), fake.changes())
        switch(ProfileDetailText.reminders).assertIsOff()
        switch(ProfileDetailText.shown).assertIsOn()
        assertEquals(true, fake.profileList.single { it.name == "Profile B" }.remindersHere)
    }

    @Test
    fun paletteChoiceIsPerDevice_SPEC_R110() = runComposeUiTest {
        onDetailOfA()
        onNodeWithText(ProfileDetailText.paletteName(Palette.MURANO)).performScrollTo().performClick()
        settle(io, ui)
        assertEquals(listOf("setPaletteHere profile-a MURANO"), fake.changes())
    }

    @Test
    fun hidingTheOpenProfileMovesOn_SPEC_R110() = runComposeUiTest {
        val gate = onDetailOfA()
        switch(ProfileDetailText.shown).performClick()
        settle(io, ui)
        assertEquals(listOf("setShownHere profile-a false"), fake.changes())
        assertEquals(ProfileRef("folder-a", "profile-b"), gate.openProfile.value)
        // A hidden profile stays in the list and its detail, to be shown again.
        switch(ProfileDetailText.shown).assertIsOff()
    }

    @Test
    fun switchRowsAreMergedToggles() = runComposeUiTest {
        onDetailOfA()
        val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        val labels = listOf(
            ProfileDetailText.medicines, ProfileDetailText.log, ProfileDetailText.results, ProfileDetailText.calendar,
            ProfileDetailText.shown, ProfileDetailText.reminders,
        )
        for (label in labels) {
            // One node holds the label, the on/off state and the switch role, so the whole row is one target.
            onNode(hasText(label) and isToggleable() and isSwitch).assertExists()
        }
    }

    @Test
    fun noTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        val gate = Gate(fake, io, ui)
        setLargeFontContent { Root(gate) }
        settle(io, ui)
        gate.push(Screen.ProfileDetail(a))
        settle(io, ui)
        assertNoTextCut()
    }
}
