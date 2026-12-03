package com.hazia.medicall

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.hazia.medicall.core.lock.AppLock

/**
 * The app lock on the process's lifecycle ([androidx.lifecycle.ProcessLifecycleOwner]), not an activity's (SPEC:R11):
 * a rotation or a move between the app's own activities is no trip to the background, since the process stops only
 * a moment after its last activity and not when another starts meanwhile.
 *
 * The app's own folder picker counts as a trip away like any other (owner, 2026-12-02: its grace is capped at the
 * lock's timeout). A grace of min(5 minutes, timeout) would change nothing, since [AppLock.onForeground] locks only
 * after the timeout anyway: so there is none. A folder picked while the lock closed waits for the unlock
 * ([MedicAllApp.pickReturned]).
 *
 * The lock's clock calls run here on the main thread, never behind a device call, so a long sync cannot delay the
 * moment the app left nor the lock on return.
 */
class LockLifecycle(private val lock: AppLock, private val app: MedicAllApp) : DefaultLifecycleObserver {
    override fun onStop(owner: LifecycleOwner) {
        lock.onBackground()
    }

    override fun onStart(owner: LifecycleOwner) {
        lock.onForeground()
        app.gate?.refresh()
    }
}
