package com.hazia.medicall.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.Density
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.ProfileRef
import com.hazia.medicall.ui.app.Root
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.screens.lock.LockScreen
import com.hazia.medicall.ui.screens.lock.LockScreenText
import com.hazia.medicall.ui.screens.profiles.ProfileDetailText
import com.hazia.medicall.ui.screens.profiles.ProfileFieldsText
import com.hazia.medicall.ui.screens.settings.LocalTimeNow
import com.hazia.medicall.ui.screens.settings.LocalVersionName
import com.hazia.medicall.ui.screens.settings.SyncFoldersText
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.ROOT
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The screens' states with words in them (a refusal, a wait, a failure), which [ScreenRenders]' resting states don't
 * reach: drawn the way the screens' own tests reach them (typing, taps, a device that fails), in the same four looks,
 * into ui/build/renders/ as `s*.png`. These are where R115, R119 and R122 bite (plan Task 7).
 */
@OptIn(ExperimentalTestApi::class)
class StateRenders {

    /** A state: its device, the screen to draw (Root unless said), and the steps that reach it. */
    private class Case(
        val name: String,
        val device: () -> DevicePort,
        val screen: ((Gate) -> @Composable () -> Unit)? = null,
        val reach: SkikoComposeUiTest.(Gate, Steps) -> Unit = { _, _ -> },
    )

    private class Steps {
        val io = StepDispatcher()
        val ui = StepDispatcher()
    }

    private fun SkikoComposeUiTest.settle(s: Steps) = repeat(8) {
        s.io.run()
        s.ui.run()
        mainClock.advanceTimeByFrame()
    }

    private fun SkikoComposeUiTest.field() = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))

    private fun SkikoComposeUiTest.enterPin(typed: String, s: Steps) {
        field().performTextInput(typed)
        field().performImeAction()
        settle(s)
    }

    private fun oneProfile() = FakeDevice().apply {
        addFolder("folder-a", "Folder A")
        addShownProfile("folder-a", "profile-a", "Profile A")
    }

    private fun locked(tries: Int = 0, clock: Long = 0) =
        oneProfile().let { FakeDevice(FakeDevice.pinnedLock(PIN).copy(wrongTries = tries, lastWrongAtElapsed = 0L)).apply {
            folderList += it.folderList
            profileList += it.profileList
            this.clock = clock
        } }

    private val cases = listOf(
        Case("s01-lock-wrong-pin", { locked() }) { _, s -> enterPin("9999", s) },
        // Five wrong PINs ten seconds ago: the wait counts down.
        Case("s02-lock-wait", { locked(tries = 5, clock = 10_000) }),
        Case("s03-lock-forgot", { locked() }) { _, s ->
            onNodeWithText(LockScreenText.forgot).performClick()
            settle(s)
        },
        Case(
            "s04-lock-could-not-check",
            { locked(tries = 4) },
            screen = { gate -> { LockScreen(gate, unlock = { (gate.device as FakeDevice).lock.removeForgottenPinIf { error("scripted") } }) } },
        ) { _, s -> enterPin("9999", s) },
        Case("s05-gate-asks-passphrase", { oneProfile().apply { addFolder("folder-b", "Folder B", open = false) } }),
        Case("s06-sync-unreachable", { oneProfile().apply { addFolder("folder-c", "Folder C", open = false, reachable = false) } }) { gate, s ->
            gate.push(Screen.Settings)
            gate.push(Screen.SyncFolders)
            settle(s)
        },
        Case("s07-sync-backup-failed", {
            oneProfile().apply {
                folderList[0] = folderList[0].copy(backupChosen = true)
                backupResult = "The backup folder can't be written."
            }
        }) { gate, s ->
            gate.push(Screen.Settings)
            gate.push(Screen.SyncFolders)
            settle(s)
            onNodeWithText(SyncFoldersText.backUpNow).performScrollTo().performClick()
            settle(s)
        },
        Case("s08-detail-date-refused", ::oneProfile) { gate, s ->
            gate.push(Screen.ProfileDetail(A))
            settle(s)
            onNode(hasSetTextAction() and hasText(ProfileFieldsText.birthDate)).performScrollTo().performTextReplacement("2999-01-01")
            onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
            settle(s)
        },
        Case("s09-detail-save-failed", {
            val fake = oneProfile()
            object : DevicePort by fake {
                override suspend fun rename(ref: ProfileRef, name: String) = error("rename failed (scripted)")
            }
        }) { gate, s ->
            gate.push(Screen.ProfileDetail(A))
            settle(s)
            onNode(hasSetTextAction() and hasText(ProfileFieldsText.name)).performScrollTo().performTextReplacement("Profile C")
            onNodeWithText(ProfileDetailText.save).performScrollTo().performClick()
            settle(s)
        },
        Case("s10-profiles-folders-unread", {
            FakeDevice().apply {
                addFolder("folder-a", "Folder A")
                foldersFailures = 1
            }
        }),
    )

    @Test
    fun everyStateWithWordsRenders_SPEC_R115() {
        val out = File(ROOT, "ui/build/renders").apply { mkdirs() }
        out.listFiles { f -> f.name.startsWith("s") }?.forEach { it.delete() }
        for (case in cases) for (dark in listOf(false, true)) {
            render(out, case, dark, widthDp = 360, fontScale = 1f, heightDp = 2400, suffix = "360dp")
            render(out, case, dark, widthDp = 320, fontScale = 2f, heightDp = 5000, suffix = "320dp-200")
        }
    }

    /** The lock screen hides the keyboard during a wait: a no-op one, as its own tests give it, not the platform's. */
    private object NoKeyboard : SoftwareKeyboardController {
        override fun show() = Unit
        override fun hide() = Unit
    }

    private fun render(out: File, case: Case, dark: Boolean, widthDp: Int, fontScale: Float, heightDp: Int, suffix: String) =
        withinDeadline("${case.name} ${if (dark) "dark" else "light"} $suffix", DEADLINE_SECONDS) { draw(out, case, dark, widthDp, fontScale, heightDp, suffix) }

    private fun draw(out: File, case: Case, dark: Boolean, widthDp: Int, fontScale: Float, heightDp: Int, suffix: String) {
        val density = 2f
        runSkikoComposeUiTest(
            size = Size(widthDp * density, heightDp * density),
            density = Density(density, fontScale),
            testTimeout = 60.seconds,
        ) {
            val s = Steps()
            val gate = Gate(case.device(), s.io, s.ui)
            // The screens' clock moves only by these steps: a countdown or a cursor never keeps a wait going.
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(
                    LocalVersionName provides "0.0.1",
                    LocalTimeNow provides { "10:42" },
                    LocalSoftwareKeyboardController provides NoKeyboard,
                ) {
                    MedicAllTheme(Palette.ALBARELLO, dark) { (case.screen?.invoke(gate) ?: { Root(gate) })() }
                }
            }
            settle(s)
            case.reach(this, gate, s)
            // Resource fonts and icons load over a few frames: a fixed count, on the screens' own clock.
            repeat(16) { settle(s) }
            val image = trimmed(Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()))
            val bytes = requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes
            File(out, "${case.name}-${if (dark) "dark" else "light"}-$suffix.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, "${case.name} drew something")
        }
    }

    private companion object {
        /** How long one render may take before it fails by name, well inside CI's 30 minutes for the whole Gate. */
        const val DEADLINE_SECONDS = 90L
        const val PIN = "1234"
        val A = ProfileRef("folder-a", "profile-a")
    }
}
