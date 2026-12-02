package com.hazia.medicall

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ProcessLifecycleOwner
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FolderCheck
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.ModuleView
import com.hazia.medicall.ui.app.Opening
import com.hazia.medicall.ui.app.ProfileRef
import com.hazia.medicall.ui.app.ProfileView
import org.junit.Assert.fail
import org.robolectric.Shadows.shadowOf

/** The app under Robolectric: its device is a [TestDevice], not the phone's folders. */
class TestMedicAllApp : MedicAllApp() {
    val testDevice = TestDevice()

    override fun makeDevice(): DevicePort = testDevice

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
    override suspend fun join(label: String, folderUri: String, passphrase: CharArray): Opening = Opening.Ready
    override suspend fun reopen(folderId: String, passphrase: CharArray): Opening = Opening.Ready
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

/** Waits for the gate (on the real IO dispatcher) to reach a state [ok] accepts, running the main looper meanwhile. */
fun TestMedicAllApp.awaitGate(ok: (GateState) -> Boolean) {
    val until = System.currentTimeMillis() + 5_000
    while (System.currentTimeMillis() < until) {
        shadowOf(Looper.getMainLooper()).idle()
        if (ok(gate.state.value)) {
            shadowOf(Looper.getMainLooper()).idle()
            return
        }
        Thread.sleep(10)
    }
    fail("the gate stayed ${gate.state.value}")
}
