package com.hazia.medicall

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.Gate
import kotlinx.coroutines.Dispatchers

/**
 * The app's process: one device and one [gate] for as long as it lives, whatever activities come and go, so a
 * folder's database is never opened twice. Nothing is built at process start: the device and gate come with their
 * first use ([MainActivity], or the debug harness for [androidDevice] alone), so an instrumented test's process
 * never sweeps or opens the app's folders.
 *
 * Robolectric tests replace the device through [makeDevice] (`TestMedicAllApp`).
 */
open class MedicAllApp : Application() {
    /** The phone's device. Blocking to build (it reads the sealed settings file). */
    val androidDevice: AndroidDevice by lazy { AndroidDevice(this) }

    /** The device the screens use; a test returns a fake. */
    open fun makeDevice(): DevicePort = DeviceAdapter(androidDevice, this)

    /** The one device of the process, which [gate] and the lock's lifecycle share. */
    internal val device: DevicePort by lazy { makeDevice() }

    val gate: Gate by lazy { Gate(device, Dispatchers.IO) }

    /**
     * True while the app's own folder picker covers it: coming back from it is no return from the background, so the
     * lock does not close (SPEC:R11). Main thread.
     */
    var ownPickerOpen: Boolean = false

    private var lockWatched = false

    /**
     * Starts [LockLifecycle] once per process, after [gate] is built (an observer added while the process is started
     * gets `onStart` at once, which refreshes the gate). Main thread. The debug harness alone does not call it: it
     * drives the lock itself.
     */
    internal fun watchLock() {
        if (lockWatched) return
        lockWatched = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(LockLifecycle(device.lock, this))
    }
}
