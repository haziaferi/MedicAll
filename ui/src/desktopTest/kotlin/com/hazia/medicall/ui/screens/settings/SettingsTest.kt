package com.hazia.medicall.ui.screens.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.assert
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.BandText
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.app.assertNoTextCut
import com.hazia.medicall.ui.app.setLargeFontContent
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** Settings: a band titled Settings and one row per device setting (owner 2026-12-02, Question 5). */
@OptIn(ExperimentalTestApi::class)
class SettingsTest {

    private val io = StepDispatcher()

    @Test
    fun rowsOpenTheirScreens() = runComposeUiTest {
        val gate = Gate(FakeDevice(), io).apply { push(Screen.Settings) }
        setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Settings(gate) } }
        waitForIdle()
        onNodeWithText(SettingsText.title).assert(isHeading())
        val rows = listOf(
            SettingsText.profiles to Screen.Profiles,
            SettingsText.syncFolders to Screen.SyncFolders,
            SettingsText.appLock to Screen.LockSettings,
            SettingsText.about to Screen.About,
        )
        for ((label, screen) in rows) {
            onNodeWithText(label).performClick()
            waitForIdle()
            assertEquals(screen, gate.stack.last())
            gate.back()
            waitForIdle()
        }
        onNodeWithContentDescription(BandText.back).performClick()
        waitForIdle()
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)
    }

    @Test
    fun doubleTapOpensTheScreenOnce() = runComposeUiTest {
        val gate = Gate(FakeDevice(), io).apply { push(Screen.Settings) }
        setContent { MedicAllTheme(Palette.DEFAULT, dark = false) { Settings(gate) } }
        waitForIdle()
        onNodeWithText(SettingsText.syncFolders).performClick()
        onNodeWithText(SettingsText.syncFolders).performClick()
        waitForIdle()
        assertEquals(listOf(Screen.Home, Screen.Settings, Screen.SyncFolders), gate.stack)
    }

    @Test
    fun noTextCutAt200Percent_SPEC_R115() = runComposeUiTest {
        val gate = Gate(FakeDevice(), io).apply { push(Screen.Settings) }
        setLargeFontContent { Settings(gate) }
        waitForIdle()
        assertNoTextCut()
    }
}
