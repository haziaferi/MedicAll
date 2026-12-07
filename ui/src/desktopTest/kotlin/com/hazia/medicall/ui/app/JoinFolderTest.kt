package com.hazia.medicall.ui.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.screens.firstrun.FirstRunTags
import com.hazia.medicall.ui.screens.firstrun.FirstRunText
import com.hazia.medicall.ui.screens.settings.LocalTimeNow
import com.hazia.medicall.ui.theme.MedicAllTheme
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Joining another folder from Sync folders (SPEC:R110): Back stays live while the join runs (the key derivation takes
 * seconds on a phone), and a join that finishes after the person left Join pops nothing else. Invented names only.
 */
@OptIn(ExperimentalTestApi::class)
class JoinFolderTest {

    private val io = StepDispatcher()
    private val ui = StepDispatcher()
    private val hold = CompletableDeferred<Unit>()
    private val fake = FakeDevice().apply {
        addFolder("folder-a", "Folder A")
        addShownProfile("folder-a", "profile-a", "Profile A")
        joinHold = hold
    }

    private fun ComposeUiTest.answer() = repeat(6) {
        io.run()
        ui.run()
        waitForIdle()
    }

    /** Root on a gate at Sync folders, Join pushed, the folder picked and its passphrase sent: the join is running. */
    private fun ComposeUiTest.joinRunning(): Gate {
        val gate = Gate(fake, io, ui).apply { attach(FakeFingerprint(), FolderPicker { done -> done("content://tree/folder-b") }) }
        setContent {
            CompositionLocalProvider(LocalTimeNow provides { "10:42" }) {
                MedicAllTheme(Palette.DEFAULT, dark = false) { Root(gate) }
            }
        }
        answer()
        gate.push(Screen.Settings)
        gate.push(Screen.SyncFolders)
        gate.push(Screen.JoinFolder)
        answer()
        onNodeWithText(FirstRunText.chooseFolder).performClick()
        waitForIdle()
        onNodeWithTag(FirstRunTags.passphrase).performTextInput("invented passphrase b")
        onNodeWithText(FirstRunText.continueLabel).performScrollTo().performClick()
        answer()
        assertTrue(fake.calls.any { it.startsWith("join") }, fake.calls.toString())
        return gate
    }

    @Test
    fun joinFinishingAfterBackPopsNothingElse_SPEC_R110() = runComposeUiTest {
        val gate = joinRunning()
        // Back while the join runs: Join goes at once.
        onNodeWithText(FirstRunText.back).performClick()
        waitForIdle()
        assertEquals(listOf(Screen.Home, Screen.Settings, Screen.SyncFolders), gate.stack)

        hold.complete(Unit)
        answer()
        assertEquals(listOf(Screen.Home, Screen.Settings, Screen.SyncFolders), gate.stack)
    }

    @Test
    fun joinFinishingAfterJoinOpenedAgainLeavesTheNewOne_SPEC_R110() = runComposeUiTest {
        val gate = joinRunning()
        onNodeWithText(FirstRunText.back).performClick()
        waitForIdle()
        gate.push(Screen.JoinFolder)
        answer()

        hold.complete(Unit)
        answer()
        assertEquals(listOf(Screen.Home, Screen.Settings, Screen.SyncFolders, Screen.JoinFolder), gate.stack)
    }

    @Test
    fun joinFinishingOnJoinGoesBack_SPEC_R110() = runComposeUiTest {
        val gate = joinRunning()
        hold.complete(Unit)
        answer()
        assertEquals(listOf(Screen.Home, Screen.Settings, Screen.SyncFolders), gate.stack)
    }
}
