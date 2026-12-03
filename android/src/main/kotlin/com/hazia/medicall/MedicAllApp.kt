package com.hazia.medicall

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ProcessLifecycleOwner
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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

    /** A folder pick under way: the activity instance that asked ([requesterCreated]) and the screen's [done]. */
    private class PendingPick(val requester: Int, val done: (String?) -> Unit)

    /** The pick under way, kept by the process so a result that outlives its activity is still handled. Main thread. */
    private var pending: PendingPick? = null

    private var lastRequester = 0
    private val liveRequesters = mutableSetOf<Int>()

    /** Not built yet; on the main thread, for a folder that waits for the unlock. */
    private val mainScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    /** True while the app's own folder picker is open for a screen. Main thread. */
    val ownPickerOpen: Boolean get() = pending != null

    /** A new activity instance that can ask for a folder; its id. Main thread, from its onCreate. */
    internal fun requesterCreated(): Int = (++lastRequester).also { liveRequesters += it }

    /** The activity instance [id] is destroyed: a folder it asked for is not delivered to it. Main thread. */
    internal fun requesterGone(id: Int) {
        liveRequesters -= id
    }

    /**
     * Activity instance [requester] opens the picker for [done]. A pick still pending is answered `null` first, so
     * every caller hears once; one whose activity is gone is dropped unanswered, since its `done` could reset the state
     * of a screen that is on show now. Main thread.
     */
    internal fun pickStarted(requester: Int, done: (String?) -> Unit) {
        val earlier = pending
        pending = PendingPick(requester, done)
        if (earlier != null && earlier.requester in liveRequesters) earlier.done(null)
    }

    /** The picker could not open: the caller gets null. Main thread. */
    internal fun pickFailed() {
        val p = pending ?: return
        pending = null
        p.done(null)
    }

    /**
     * The system picker returned [uri] (null: none chosen or its grant not taken), to whichever activity instance is
     * alive now; [grantMadeNow] says the persisted grant on it was taken by this pick, not held before. Main thread.
     * - The instance that asked is gone (recreated, or the process restarted, so nothing is pending): no screen waits
     *   for it, and a grant this pick made is released, so no unused grant is kept. A grant held before (a sync or
     *   backup folder picked again) is never released here: grants are not counted, so releasing it would cut off the
     *   folder that uses it (SPEC:R110, SPEC:R22).
     * - The lock is closed (SPEC:R11): the folder is held and handed to the same `done` once the gate is past the
     *   lock ([deliverAfterUnlock]); nothing reaches a screen behind the lock.
     * - Otherwise `done(uri)` at once.
     */
    internal fun pickReturned(uri: Uri?, grantMadeNow: Boolean) {
        val p = pending
        pending = null
        if (p == null || p.requester !in liveRequesters) {
            if (uri != null && grantMadeNow) releaseGrant(uri)
            return
        }
        if (uri == null) return p.done(null)
        val device = device
        val gate = gate
        if (device == null || gate == null || !closed(device, gate.state.value)) return p.done(uri.toString())
        deliverAfterUnlock(p, uri, grantMadeNow, device, gate)
    }

    /**
     * Hands [uri] to [p] once the lock is open. Bounded and accepted: a pick nobody unlocks for waits as long as the
     * process lives, and if the process dies first the grant it took stays held (one folder's grant, unused).
     */
    private fun deliverAfterUnlock(p: PendingPick, uri: Uri, grantMadeNow: Boolean, device: DevicePort, gate: Gate) {
        mainScope.launch {
            // The gate's state moves when the lock opens (Locked to Ready, or another state past it); the lock itself
            // is read too, since the gate may not have refreshed yet when the lock closed.
            gate.state.first { !closed(device, it) }
            if (p.requester in liveRequesters) p.done(uri.toString()) else if (grantMadeNow) releaseGrant(uri)
        }
    }

    private fun closed(device: DevicePort, state: GateState) = device.lock.isLocked || state == GateState.Locked

    private fun releaseGrant(uri: Uri) {
        runCatching {
            contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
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
}
