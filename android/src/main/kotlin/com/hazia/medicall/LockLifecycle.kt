package com.hazia.medicall

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.hazia.medicall.core.lock.AppLock

/**
 * The app lock on the process's lifecycle ([androidx.lifecycle.ProcessLifecycleOwner]), not an activity's (SPEC:R11):
 * a rotation or a move between the app's own activities is no trip to the background, since the process stops only
 * a moment after its last activity and not when another starts meanwhile. Returning from the app's own folder picker
 * within [MedicAllApp.PICKER_GRACE_MS] of opening it ([MedicAllApp.returnFromOwnPicker]) does not count either; a
 * picker left open longer excuses nothing.
 *
 * The lock's clock calls run here on the main thread, never behind a device call, so a long sync cannot delay the
 * moment the app left nor the lock on return.
 */
class LockLifecycle(private val lock: AppLock, private val app: MedicAllApp) : DefaultLifecycleObserver {
    override fun onStop(owner: LifecycleOwner) {
        lock.onBackground()
    }

    override fun onStart(owner: LifecycleOwner) {
        if (!app.returnFromOwnPicker()) lock.onForeground()
        app.gate?.refresh()
    }
}
