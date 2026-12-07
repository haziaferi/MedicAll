package com.hazia.medicall

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ProcessLifecycleOwner
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FolderCheck
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.ModuleView
import com.hazia.medicall.ui.app.Opening
import com.hazia.medicall.ui.app.ProfileRef
import com.hazia.medicall.ui.app.ProfileView
import org.junit.Assert.fail
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The app under Robolectric: its device is a [TestDevice], not the phone's folders. */
class TestMedicAllApp : MedicAllApp() {
    val testDevice = TestDevice()

    /** How many of the next builds throw, as a device whose key store or settings file fails. */
    @Volatile var failingBuilds = 0

    /** While set, a build waits for it to open (up to 10 s), so a test sees the app while it is still building. */
    @Volatile var buildHeld: CountDownLatch? = null

    /** How many builds were started. */
    val builds = AtomicInteger()

    override fun makeDevice(): DevicePort {
        builds.incrementAndGet()
        buildHeld?.await(10, TimeUnit.SECONDS)
        if (failingBuilds > 0) {
            failingBuilds--
            throw IllegalStateException("the device did not build (scripted)")
        }
        return testDevice
    }

    override fun onCreate() {
        super.onCreate()
        // Robolectric does not run androidx.startup's provider, so ProcessLifecycleOwner never hears of an activity.
        // Its own start-up call (internal to lifecycle-process, hence by name) attaches it to this test's application,
        // as the provider does on a phone. Each test has a new application; the owner is one per JVM.
        ProcessLifecycleOwner.Companion::class.java
            .getMethod("init\$lifecycle_process_release", Context::class.java)
            .invoke(ProcessLifecycleOwner.Companion, this)
    }
}

/**
 * A [DevicePort] with one open folder ("Folder A") and one shown profile ("Profile A"), and a real [AppLock] on a
 * clock the test moves ([clock]). Invented names only (SPEC:R06).
 */
class TestDevice : DevicePort {
    @Volatile var clock = 0L
    private var lockState = LockState.OFF

    override val lock = AppLock(LockState.OFF, { clock }) { lockState = it }

    private val folder = FolderView("folder-a", "Folder A", open = true, reachable = true, backupChosen = false)
    private val profile = ProfileView(ProfileRef("folder-a", "profile-a"), "Profile A", birthDate = null,
        ModuleView.entries.toSet(), shown = true, remindersHere = true, Palette.DEFAULT)

    override suspend fun start(): List<FolderView> = listOf(folder)
    override fun folders(): List<FolderView> = listOf(folder)
    override suspend fun join(label: String, folderUri: String, passphrase: CharArray, create: Boolean): Opening = Opening.Ready
    override suspend fun reopen(folderId: String, passphrase: CharArray): Opening = Opening.Ready
    override suspend fun regrantFolder(folderId: String, uri: String): Opening = Opening.Ready
    override suspend fun profiles(): List<ProfileView> = listOf(profile)
    override suspend fun addProfile(folderId: String, name: String, birthDate: String?): String = "profile-b"
    override suspend fun rename(ref: ProfileRef, name: String) = Unit
    override suspend fun setBirthDate(ref: ProfileRef, date: String?) = Unit
    override suspend fun setModule(ref: ProfileRef, module: ModuleView, on: Boolean) = Unit
    override suspend fun setShownHere(ref: ProfileRef, on: Boolean) = Unit
    override suspend fun setRemindersHere(ref: ProfileRef, on: Boolean) = Unit
    override suspend fun setPaletteHere(ref: ProfileRef, palette: Palette) = Unit
    override suspend fun moveToBin(ref: ProfileRef) = Unit
    override suspend fun checkFolder(folderId: String): FolderCheck = FolderCheck.Read(changed = 0, waiting = 0)
    override suspend fun setBackupFolder(folderId: String, uri: String) = Unit
    override suspend fun backUpNow(folderId: String): String? = null
    override fun removeForgottenPin(passphrase: CharArray): Verdict = Verdict.Ok
    override fun look(): DeviceLook = DeviceLook.DEFAULT

    /** Turns the lock on with PIN "1234" and opens it, as a person who set a PIN and unlocked. */
    fun pinSetAndUnlocked() {
        lock.setPin(PIN.toCharArray())
        check(lock.unlock(PIN.toCharArray()) == Verdict.Ok)
    }

    companion object {
        const val PIN = "1234"
    }
}

/** The gate, once the device is built. */
val TestMedicAllApp.builtGate: Gate get() = (boot.value as Boot.Built).gate

/** Waits for [ok] (the device builds and the gate runs on real background threads), running the main looper meanwhile. */
fun awaitMain(what: () -> String, ok: () -> Boolean) {
    val until = System.currentTimeMillis() + 5_000
    while (System.currentTimeMillis() < until) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        if (ok()) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            return
        }
        Thread.sleep(10)
    }
    fail("still ${what()}")
}

/** Waits for the device to build and the gate to reach a state [ok] accepts. */
fun TestMedicAllApp.awaitGate(ok: (GateState) -> Boolean) =
    awaitMain({ "${boot.value} ${(boot.value as? Boot.Built)?.gate?.state?.value}" }) {
        (boot.value as? Boot.Built)?.gate?.state?.value?.let(ok) == true
    }

/** The words on [activity]'s screen, as its Compose semantics give them (merged, as a screen reader reads them). */
fun screenTexts(activity: MainActivity): List<String> = semanticsNodes(activity).flatMap { n ->
    n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
}

/** Clicks the node on [activity]'s screen whose words include [text]. */
fun clickText(activity: MainActivity, text: String) {
    val node = semanticsNodes(activity).first { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } && n.config.contains(SemanticsActions.OnClick)
    }
    requireNotNull(node.config[SemanticsActions.OnClick].action).invoke()
}

private fun semanticsNodes(activity: MainActivity): List<SemanticsNode> {
    fun find(v: View): ViewRootForTest? = v as? ViewRootForTest
        ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
    val root = find(activity.window.decorView) ?: return emptyList()
    fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
    return all(root.semanticsOwner.rootSemanticsNode)
}

/** What a pick's `done` holds until it is called. */
const val NOT_ANSWERED = "not answered"

/** A folder the system picker could return (invented: "Folder A"). */
val FOLDER_A: Uri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AFolderA")

/** The request code of the folder picker [activity] just launched (taken from Robolectric's record of it). */
fun pickRequestCode(activity: MainActivity): Int {
    val started = shadowOf(activity).nextStartedActivityForResult
    check(started.intent.action == Intent.ACTION_OPEN_DOCUMENT_TREE) { "not the folder picker: ${started.intent}" }
    return started.requestCode
}

/** The system picker returns [uri] (null: cancelled) to [activity], as its result for request [code]. */
fun returnPick(activity: MainActivity, code: Int, uri: Uri?) {
    val data = uri?.let {
        Intent().setData(it).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        )
    }
    check(activity.activityResultRegistry.dispatchResult(code, if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, data))
}

/** Whether the app keeps a persisted read and write grant on [uri]. */
fun TestMedicAllApp.hasGrant(uri: Uri): Boolean =
    contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
