package com.hazia.medicall

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.ui.app.FailedText
import com.hazia.medicall.ui.app.FingerprintPort
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.Root
import com.hazia.medicall.ui.screens.settings.LocalTimeNow
import com.hazia.medicall.ui.screens.settings.LocalVersionName
import com.hazia.medicall.ui.theme.FocusRingTarget
import com.hazia.medicall.ui.theme.MedicAllComponents
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import com.hazia.medicall.ui.theme.isDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import java.util.Date

/**
 * The app's one screen host: [Root] over the process's gate, once [MedicAllApp.boot] has built the device; a blank
 * ground until then, and "Try again" when it did not build. It binds the ports that need an activity (the fingerprint
 * prompt, the folder picker) while it lives, and keeps the window out of screenshots and the Recents thumbnail while
 * the lock is on, or not known yet (SPEC:R11). The lock itself follows the process ([LockLifecycle]).
 */
class MainActivity : ComponentActivity() {
    private val app get() = application as MedicAllApp

    /** This instance's id as a picker's requester ([MedicAllApp.requesterCreated]); set in onCreate. */
    private var requesterId = 0

    // The result may reach a later instance than the one that asked (recreated, or the process restarted): the
    // process-level holder in MedicAllApp decides who gets it.
    private val openTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        // A folder the app already holds (a sync or backup folder picked again) keeps its grant whatever happens to
        // this pick: grants are kept once per folder, not counted, so only one this pick made may be released.
        val alreadyHeld = uri != null && contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
        // Kept across restarts, read and write, as the sync and backup folders need (SPEC:R110, SPEC:R22).
        val kept = uri?.takeIf {
            runCatching {
                contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }.isSuccess
        }
        app.pickReturned(kept, grantMadeNow = kept != null && !alreadyHeld)
    }

    private val picker = FolderPicker { done ->
        app.pickStarted(requesterId, done)
        try {
            openTree.launch(null)
        } catch (_: ActivityNotFoundException) {
            // No app on the phone answers the folder picker: no folder.
            app.pickFailed()
        }
    }

    private val fingerprint = ActivityFingerprint(this)

    private var look by mutableStateOf(DeviceLook.DEFAULT)

    /** Set once this activity has bound itself to the built gate. */
    private var bound = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Until the lock is known to be off, nothing of the app shows in a screenshot or the Recents thumbnail (SPEC:R11).
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        requesterId = app.requesterCreated()
        app.build()
        lifecycleScope.launch {
            app.boot.collect { b -> if (b is Boot.Built) bind(b.gate) }
        }
        // What the screens leave to the app: its version for About, and the time of day in the phone's own format for
        // Sync folders' "Read 10:42".
        val versionName = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
        val timeNow = { DateFormat.getTimeFormat(this).format(Date()) }
        setContent {
            val boot by app.boot.collectAsState()
            MedicAllTheme(look.palette, isDark(look.lightDark)) {
                CompositionLocalProvider(LocalVersionName provides versionName, LocalTimeNow provides timeNow) {
                    when (val b = boot) {
                        Boot.Building -> Box(Modifier.fillMaxSize().background(MedicAllTheme.colours.ground))
                        Boot.Broken -> Broken(onTryAgain = app::build)
                        is Boot.Built -> Root(b.gate)
                    }
                }
            }
        }
    }

    /** Binds this activity to [gate] once it is built: ports, the lock's lifecycle, and FLAG_SECURE on its state. */
    private fun bind(gate: Gate) {
        if (bound) return
        bound = true
        val device = checkNotNull(app.device)
        app.watchLock(device)
        gate.attach(fingerprint, picker)
        lifecycleScope.launch {
            gate.state.collect {
                secureWhileLockOn()
                look = withContext(Dispatchers.IO) { device.look() }
            }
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

    /**
     * `adb shell dumpsys activity top` (shell only): where the start stands, by name only. Building, a gate in Starting and
     * first run waiting on its resume all draw the same blank ground; this tells them apart (CI's smoke check keeps it).
     * It ships in the release: class and state names only, never a profile or folder name, a URI, an id or a key.
     */
    override fun dump(prefix: String, fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        super.dump(prefix, fd, writer, args)
        val gate = app.gate
        // Spelled out: R8 renames the classes, so their own names would read as single letters.
        val boot = when (app.boot.value) {
            Boot.Building -> "Building"
            Boot.Broken -> "Broken"
            is Boot.Built -> "Built"
        }
        writer.println("${prefix}MedicAll start: boot=$boot device=${app.device != null} bound=$bound")
        if (gate != null) {
            val state = when (gate.state.value) {
                GateState.Starting -> "Starting"
                GateState.NeedsFolder -> "NeedsFolder"
                is GateState.NeedsPassphrase -> "NeedsPassphrase"
                GateState.Locked -> "Locked"
                GateState.Ready -> "Ready"
                GateState.Failed -> "Failed"
            }
            writer.println("${prefix}MedicAll gate: state=$state screens=${gate.stack.size} firstRun=[${com.hazia.medicall.ui.screens.firstrun.firstRunStanding(gate)}]")
        }
    }

    override fun onDestroy() {
        // A recreated activity may have bound its own ports already: only this one's are let go.
        app.gate?.let { if (it.picker === picker && it.fingerprint === fingerprint) it.detach() }
        app.requesterGone(requesterId)
        super.onDestroy()
    }

    /**
     * FLAG_SECURE while the lock is on or the device is not built yet; cleared only while the lock is off (SPEC:R11).
     * Called on each gate state, in onResume and in onPause. On Android 13 and later the Recents screenshot follows it
     * too; on Android 11 and 12 a PIN set while the gate stays Ready is secured from onPause on (checked on phones in
     * the phase walk, step 7). Main thread.
     */
    private fun secureWhileLockOn() {
        val lock = app.device?.lock ?: return
        if (lock.isOn) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!lock.isOn)
    }
}

/**
 * The device did not build (its key store or settings file failed): the words of [FailedText] with the Info icon as a
 * polite live region, and "Try again". No band; the theme's colours only. Provisional, as the screens of phase 2b.
 */
@Composable
private fun Broken(onTryAgain: () -> Unit) {
    val c = MedicAllTheme.colours
    Column(
        Modifier.fillMaxSize().background(c.ground).imePadding().verticalScroll(rememberScrollState())
            .padding(Space.screenMargin),
        verticalArrangement = Arrangement.spacedBy(Space.steps(4)),
    ) {
        Text(FailedText.title, style = MedicAllTheme.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
        Row(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(Space.steps(2)),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(painterResource(MedicAllIcons.Phosphor.Info), contentDescription = null, Modifier.size(Space.icon), tint = c.error)
            Text(FailedText.words, style = MedicAllTheme.type.body, color = c.error, modifier = Modifier.weight(1f))
        }
        FocusRingTarget { m ->
            Button(onClick = onTryAgain, modifier = m, shape = MedicAllComponents.buttonShape, colors = MedicAllComponents.buttonColours()) {
                Text(FailedText.tryAgain)
            }
        }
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
