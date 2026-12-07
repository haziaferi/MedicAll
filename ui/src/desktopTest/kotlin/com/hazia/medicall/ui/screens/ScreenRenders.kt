package com.hazia.medicall.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.FakeFingerprint
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.ProfileRef
import com.hazia.medicall.ui.app.Root
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.app.StepDispatcher
import com.hazia.medicall.ui.screens.firstrun.FolderChoice
import com.hazia.medicall.ui.screens.firstrun.firstRunOf
import com.hazia.medicall.ui.screens.settings.LocalTimeNow
import com.hazia.medicall.ui.screens.settings.LocalVersionName
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.ROOT
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * One PNG per screen and state, as Root draws it over a fake device, for the phase 2b design check (plan Task 7):
 * Albarello light and dark at 360 dp, and at 320 dp with 200% font (SPEC:R115's hardest case). Written to
 * ui/build/renders/ for a person and the design audit to look at; the test checks only that each one drew.
 * Invented names only (SPEC:R06).
 */
class ScreenRenders {

    /** A screen and state: how its device starts, and what to do on the gate before drawing. */
    private class Case(val name: String, val device: () -> FakeDevice, val setup: Steps.(Gate) -> Unit = {})

    /** The gate's dispatchers, run between steps and frames so each state settles before it is drawn. */
    private class Steps {
        val io = StepDispatcher()
        val ui = StepDispatcher()

        fun settle() = repeat(8) {
            io.run()
            ui.run()
        }
    }

    private fun oneProfile() = FakeDevice().apply {
        addFolder("folder-a", "Folder A")
        addShownProfile("folder-a", "profile-a", "Profile A")
    }

    private fun twoProfiles() = oneProfile().apply { addShownProfile("folder-a", "profile-b", "Profile B") }

    /** Every line a profile row can draw: the open one with a birth date, and one hidden here. */
    private fun profileRows() = twoProfiles().apply {
        profileList[0] = profileList[0].copy(birthDate = "1990-04-25")
        addShownProfile("folder-a", "profile-c", "Profile C", shown = false)
    }

    private val answeringPicker = FolderPicker { done -> done(FOLDER_B) }

    /** First run walked to step [step] (2 folder, 3 passphrase, 4 profile, 5 app lock), each step settled. */
    private fun Steps.firstRunAt(gate: Gate, step: Int) {
        val s = firstRunOf(gate)
        s.startResume() // made outside a composition here, so started by its maker
        settle() // its resume answers first
        s.toFolder()
        if (step >= 3) s.chooseFolder(FolderChoice.CREATE)
        if (step >= 4) s.submitPassphrase(PASSPHRASE.toCharArray(), PASSPHRASE.toCharArray())
        settle()
        if (step >= 5) s.addProfile("Profile A", "")
        settle()
        check(s.step.number == step) { "first run at ${s.step}, not step $step" }
    }

    private val cases = listOf(
        Case("01-firstrun-purpose", { FakeDevice() }),
        Case("02-firstrun-folder", { FakeDevice() }) { gate -> firstRunAt(gate, 2) },
        Case("03-firstrun-passphrase", { FakeDevice() }) { gate -> firstRunAt(gate, 3) },
        Case("04-firstrun-profile", { FakeDevice() }) { gate -> firstRunAt(gate, 4) },
        Case("05-firstrun-applock", { FakeDevice() }) { gate -> firstRunAt(gate, 5) },
        Case("06-lock", { FakeDevice(FakeDevice.pinnedLock("1234")).apply { addFolder("folder-a", "Folder A") } }),
        Case("07-home", ::twoProfiles),
        Case("08-profiles", ::profileRows) { it.push(Screen.Profiles) },
        Case("09-profile-detail", ::twoProfiles) { it.push(Screen.ProfileDetail(ProfileRef("folder-a", "profile-a"))) },
        Case("10-new-profile", ::oneProfile) { it.push(Screen.NewProfile("folder-a")) },
        Case("11-settings", ::oneProfile) { it.push(Screen.Settings) },
        Case("12-sync-folders", ::oneProfile) { it.push(Screen.Settings); it.push(Screen.SyncFolders) },
        Case("13-join-folder", ::oneProfile) { it.push(Screen.Settings); it.push(Screen.SyncFolders); it.push(Screen.JoinFolder) },
        Case("14-lock-settings", ::oneProfile) { it.push(Screen.Settings); it.push(Screen.LockSettings) },
        Case("15-about", ::oneProfile) { it.push(Screen.Settings); it.push(Screen.About) },
        Case("16-failed", { oneProfile().apply { startFailures = 1 } }),
    )

    @Test
    fun everyScreenRenders_SPEC_R115() {
        val out = File(ROOT, "ui/build/renders").apply { mkdirs() }
        // Its own files only (they start with a digit); StateRenders writes the s*.png beside them.
        out.listFiles { f -> f.name.first().isDigit() }?.forEach { it.delete() }
        var written = 0
        for (case in cases) {
            for (dark in listOf(false, true)) {
                // Tall canvases, so a long screen is drawn whole; each PNG is then trimmed to its content.
                render(out, case, dark, widthDp = 360f, fontScale = 1f, heightDp = 2400, suffix = "360dp")
                render(out, case, dark, widthDp = 320f, fontScale = 2f, heightDp = 5000, suffix = "320dp-200")
                written += 2
            }
        }
        assertTrue(written >= 40, "$written renders")
    }

    private fun render(out: File, case: Case, dark: Boolean, widthDp: Float, fontScale: Float, heightDp: Int, suffix: String) =
        withinDeadline("${case.name} ${if (dark) "dark" else "light"} $suffix") { draw(out, case, dark, widthDp, fontScale, heightDp, suffix) }

    private fun draw(out: File, case: Case, dark: Boolean, widthDp: Float, fontScale: Float, heightDp: Int, suffix: String) {
        val steps = Steps()
        val gate = Gate(case.device(), steps.io, steps.ui).apply { attach(FakeFingerprint(), answeringPicker) }
        steps.settle()
        steps.apply { case.setup(this, gate) }
        steps.settle()
        val density = 2f
        val scene = ImageComposeScene(
            width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density, fontScale),
        )
        try {
            scene.setContent {
                CompositionLocalProvider(LocalVersionName provides "0.0.1", LocalTimeNow provides { "10:42" }) {
                    MedicAllTheme(Palette.ALBARELLO, dark) {
                        Box(Modifier.width(widthDp.dp).fillMaxSize()) { Root(gate) }
                    }
                }
            }
            // Resource fonts and icons load over a few frames; the screens' holders read the device meanwhile.
            repeat(16) {
                scene.render(it * 50_000_000L)
                steps.settle()
            }
            val image = trimmed(scene.render(600_000_000L))
            val bytes = requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes
            File(out, "${case.name}-${if (dark) "dark" else "light"}-$suffix.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, "${case.name} drew something")
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val PASSPHRASE = "correct horse battery"
        const val FOLDER_B = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FFolder%20B"
    }
}

/**
 * Runs [block] on a daemon thread and fails naming [what] when it takes longer than [seconds]: a render that hangs
 * (a screen's wait that never settles) fails at once, by name, instead of holding the Gate until CI cancels it.
 */
internal fun withinDeadline(what: String, seconds: Long = 90, block: () -> Unit) {
    var failure: Throwable? = null
    val worker = Thread({ try { block() } catch (t: Throwable) { failure = t } }, "render $what").apply {
        isDaemon = true
        start()
    }
    worker.join(seconds * 1000)
    if (worker.isAlive) {
        val where = worker.stackTrace.take(12).joinToString("\n  at ")
        worker.interrupt()
        throw AssertionError("$what took over $seconds s; it was at:\n  at $where")
    }
    failure?.let { throw it }
}

/** [image] cut 48 px below its last row that differs from the ground (its bottom-right pixel). */
internal fun trimmed(image: Image): Image {
    val bitmap = Bitmap.makeFromImage(image)
    val ground = bitmap.getColor(image.width - 1, image.height - 1)
    var last = 0
    for (y in image.height - 1 downTo 0) {
        if ((0 until image.width step 4).any { x -> bitmap.getColor(x, y) != ground }) {
            last = y
            break
        }
    }
    val height = minOf(image.height, last + 48)
    val surface = Surface.makeRasterN32Premul(image.width, height)
    surface.canvas.drawImage(image, 0f, 0f)
    return surface.makeImageSnapshot()
}
