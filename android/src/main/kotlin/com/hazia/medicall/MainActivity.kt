package com.hazia.medicall

import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.ui.app.FingerprintPort
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.Root
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.isDark
import kotlinx.coroutines.launch

/**
 * The app's one screen host: [Root] over the process's gate ([MedicAllApp.gate]). It binds the ports that need an
 * activity (the fingerprint prompt, the folder picker) while it lives, and keeps the window out of screenshots and the
 * Recents thumbnail while the lock is on (SPEC:R11). The lock itself follows the process ([LockLifecycle]).
 */
class MainActivity : ComponentActivity() {
    private val app get() = application as MedicAllApp

    /** The screen's callback for the picker on screen; null while none is open. */
    private var pickDone: ((String?) -> Unit)? = null

    private val openTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        app.ownPickerOpen = false
        // Kept across restarts, read and write, as the sync and backup folders need (SPEC:R110, SPEC:R22).
        val kept = uri?.takeIf {
            runCatching {
                contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }.isSuccess
        }
        val done = pickDone
        pickDone = null
        done?.invoke(kept?.toString())
    }

    private val picker = FolderPicker { done ->
        pickDone = done
        app.ownPickerOpen = true
        openTree.launch(null)
    }

    private var look by mutableStateOf(DeviceLook.DEFAULT)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Until the lock is known to be off, nothing of the app shows in a screenshot or the Recents thumbnail (SPEC:R11).
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val gate = app.gate
        app.watchLock()
        gate.attach(ActivityFingerprint(this), picker)
        lifecycleScope.launch {
            gate.state.collect {
                look = app.device.look()
                secureWhileLockOn()
            }
        }
        setContent {
            MedicAllTheme(look.palette, isDark(look.lightDark)) { Root(gate) }
        }
    }

    override fun onResume() {
        super.onResume()
        secureWhileLockOn()
    }

    // Before the Recents snapshot: a PIN set while the gate stayed Ready secures the window before the app leaves.
    override fun onPause() {
        secureWhileLockOn()
        super.onPause()
    }

    override fun onDestroy() {
        app.gate.detach()
        super.onDestroy()
    }

    /** FLAG_SECURE while the lock is on; cleared only while it is off (SPEC:R11). Main thread. */
    private fun secureWhileLockOn() {
        if (app.device.lock.isOn) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/**
 * The lock's fingerprint (SPEC:R11) through [BiometricGate], bound to [activity]: a prompt still open when the
 * activity stops is cancelled, so it does not wait over another app or a stopped screen.
 */
class ActivityFingerprint(private val activity: ComponentActivity) : FingerprintPort {
    private var signal: CancellationSignal? = null

    init {
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                signal?.cancel()
                signal = null
            }
        })
    }

    override fun available(): Boolean = BiometricGate.available(activity)

    override fun enroll() = BiometricGate.enroll()

    override fun forget() = BiometricGate.forget()

    override fun ask(passed: () -> Unit, notPassed: (String) -> Unit, lost: () -> Unit) {
        signal?.cancel()
        val s = CancellationSignal().also { signal = it }
        BiometricGate.ask(activity, TITLE, USE_PIN, passed, notPassed, lost, s)
    }

    private companion object {
        const val TITLE = "Unlock MedicAll"
        const val USE_PIN = "Use the PIN"
    }
}
