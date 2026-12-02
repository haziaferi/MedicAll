package com.hazia.medicall

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.ProcessLifecycleOwner
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.Gate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where the process's device stands: [MainActivity] draws nothing of the app until it is [Built]. */
sealed interface Boot {
    /** The device is being built, off the main thread (key store, sealed settings file). */
    data object Building : Boot

    data class Built(val gate: Gate) : Boot

    /** The device did not build: nothing was opened, so nothing was lost; [MedicAllApp.build] tries again. */
    data object Broken : Boot
}

/**
 * The app's process: one device and one gate for as long as it lives, whatever activities come and go, so a folder's
 * database is never opened twice. Nothing is built at process start: [MainActivity] calls [build], which builds the
 * device on a background thread and gives the gate through [boot]; the debug harness uses [androidDevice] alone. So an
 * instrumented test's process never sweeps or opens the app's folders.
 *
 * Robolectric tests replace the device through [makeDevice] (`TestMedicAllApp`).
 */
open class MedicAllApp : Application() {
    /** The phone's device. Blocking to build (it reads the sealed settings file): never on the main thread. */
    val androidDevice: AndroidDevice by lazy { AndroidDevice(this) }

    /** The device the screens use; a test returns a fake. Blocking: called on a background thread. */
    open fun makeDevice(): DevicePort = DeviceAdapter(androidDevice, this)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _boot = MutableStateFlow<Boot>(Boot.Building)
    private var building = false

    val boot: StateFlow<Boot> = _boot.asStateFlow()

    /** The one device of the process, once built; the gate and the lock's lifecycle share it. */
    @Volatile
    internal var device: DevicePort? = null
        private set

    /** The gate, once the device is built. */
    val gate: Gate? get() = (_boot.value as? Boot.Built)?.gate

    /** Builds the device and its gate on a background thread, once; after [Boot.Broken], again. Any thread. */
    @Synchronized
    fun build() {
        if (building || _boot.value is Boot.Built) return
        building = true
        _boot.value = Boot.Building
        scope.launch {
            val next = try {
                val d = makeDevice()
                device = d
                Boot.Built(Gate(d, Dispatchers.IO))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Boot.Broken
            }
            synchronized(this@MedicAllApp) {
                building = false
                _boot.value = next
            }
        }
    }

    /**
     * True while the app's own folder picker covers it: coming back from it soon is no return from the background, so
     * the lock does not close (SPEC:R11). Main thread.
     */
    var ownPickerOpen: Boolean = false
        set(value) {
            field = value
            pickerOpenedAt = if (value) SystemClock.elapsedRealtime() else null
        }

    private var pickerOpenedAt: Long? = null

    /**
     * Whether coming back now is the return from the app's own picker: it is open, and was opened less than
     * [PICKER_GRACE_MS] ago. A picker left open longer (the person went elsewhere and came back through Recents hours
     * later) excuses nothing (SPEC:R11). Main thread.
     */
    fun returnFromOwnPicker(): Boolean {
        val at = pickerOpenedAt ?: return false
        return ownPickerOpen && SystemClock.elapsedRealtime() - at < PICKER_GRACE_MS
    }

    private var lockWatched = false

    /**
     * Starts [LockLifecycle] once per process, after the device is built (an observer added while the process is
     * started gets `onStart` at once, which refreshes the gate). Main thread. The debug harness alone does not call
     * it: it drives the lock itself.
     */
    internal fun watchLock(device: DevicePort) {
        if (lockWatched) return
        lockWatched = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(LockLifecycle(device.lock, this))
    }

    companion object {
        /** How long the app's own picker may cover it and still not count as a trip away. */
        const val PICKER_GRACE_MS = 5 * 60_000L
    }
}
