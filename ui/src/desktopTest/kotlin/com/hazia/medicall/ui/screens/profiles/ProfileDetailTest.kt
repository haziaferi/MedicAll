package com.hazia.medicall.ui.screens.profiles

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.look.Palette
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
    private val a = ProfileRef("folder-a", "profile-a")

    private val fake = FakeDevice().apply {
        addFolder("folder-a", "Folder A")
        addShownProfile("folder-a", "profile-a", "Profile A")
        addShownProfile("folder-a", "profile-b", "Profile B")
    }

    /** The app on profile A's detail, reached from the profile list. */
    private fun ComposeUiTest.onDetailOfA(): Gate {
        val gate = Gate(fake, io)
        showRoot(gate)
        settle(io)
        gate.push(Screen.Profiles)
        gate.push(Screen.ProfileDetail(a))
        waitForIdle()
        return gate
    }

    private fun ComposeUiTest.switch(label: String) = onNode(hasText(label) and isToggleable()).performScrollTo()

    private fun ComposeUiTest.birthDate(text: String) {
        onNode(hasSetTextAction() and hasText(ProfileFieldsText.birthDate)).performScrollTo().performTextReplacement(text)
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io)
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
        settle(io)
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
        settle(io)
        assertEquals(listOf("rename profile-a Profile C"), fake.changes())

        onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performTextReplacement("  ")
        onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
        settle(io)
        onNodeWithText(ProfileFieldsText.nameMissing).assertExists()
        assertEquals(listOf("rename profile-a Profile C"), fake.changes())
    }

    @Test
    fun saveKeepsARenameFromAnotherDevice_SPEC_R14() = runComposeUiTest {
        val gate = onDetailOfA()
        // Another device renames the profile while its detail is open here.
        fake.profileList[0] = fake.profileList[0].copy(name = "Profile A renamed")
        gate.refresh()
        settle(io)
        // Here only the birth date changes: the name is not written back.
        birthDate("2014-03-25")
        assertEquals(listOf("setBirthDate profile-a 2014-03-25"), fake.changes())
        assertEquals("Profile A renamed", fake.profileList[0].name)
    }

    @Test
    fun remindersSwitchIsPerDevice_SPEC_R110() = runComposeUiTest {
        onDetailOfA()
        onNodeWithText(ProfileDetailText.thisDeviceOnly).assertExists()
        switch(ProfileDetailText.reminders).performClick()
        settle(io)
        assertEquals(listOf("setRemindersHere profile-a false"), fake.changes())
        switch(ProfileDetailText.reminders).assertIsOff()
        switch(ProfileDetailText.shown).assertIsOn()
        assertEquals(true, fake.profileList.single { it.name == "Profile B" }.remindersHere)
    }

    @Test
    fun paletteChoiceIsPerDevice_SPEC_R110() = runComposeUiTest {
        onDetailOfA()
        onNodeWithText(ProfileDetailText.paletteName(Palette.MURANO)).performScrollTo().performClick()
        settle(io)
        assertEquals(listOf("setPaletteHere profile-a MURANO"), fake.changes())
    }

    @Test
    fun hidingTheOpenProfileMovesOn_SPEC_R110() = runComposeUiTest {
        val gate = onDetailOfA()
        switch(ProfileDetailText.shown).performClick()
        settle(io)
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
        val gate = Gate(fake, io)
        setLargeFontContent { Root(gate) }
        settle(io)
        gate.push(Screen.ProfileDetail(a))
        settle(io)
        assertNoTextCut()
    }
}
