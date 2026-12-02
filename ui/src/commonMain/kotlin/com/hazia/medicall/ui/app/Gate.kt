package com.hazia.medicall.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the app stands, which decides what [Root] draws. */
sealed interface GateState {
    /** The device's folders are being swept and opened. */
    data object Starting : GateState

    /** No sync folder is joined yet: first run (SPEC:R110). */
    data object NeedsFolder : GateState

    /** [folder] can be reached but did not open: its passphrase is asked for (SPEC:R109). */
    data class NeedsPassphrase(val folder: FolderView) : GateState

    /** The app lock is closed: only the lock screen is drawn (SPEC:R11). */
    data object Locked : GateState

    data object Ready : GateState
}

/**
 * The app's gate, made once and kept as long as the process: what the device's state lets the screens show
 * ([state]), the open profile ([openProfile]) and the stack of screens ([stack]). [device] is called only on [io].
 * The ports bound to an activity ([fingerprint], [picker]) come with [attach] and go with [detach]; while detached
 * they are null, and screens hide what needs them.
 *
 * Provisional (phase 2b thin pass, owner 2026-12-02): the open profile is not kept across starts.
 */
class Gate(val device: DevicePort, val io: CoroutineDispatcher) {
    private val scope = CoroutineScope(SupervisorJob() + io)

    /** One refresh at a time, so an older one never overwrites a newer one's result. */
    private val refreshing = Mutex()
    private var started = false

    private val _state = MutableStateFlow<GateState>(GateState.Starting)
    val state: StateFlow<GateState> = _state.asStateFlow()

    private val _openProfile = MutableStateFlow<ProfileRef?>(null)

    /** The profile the screens show: the first shown one at start, kept while it stays shown. */
    val openProfile: StateFlow<ProfileRef?> = _openProfile.asStateFlow()

    /** The screens drawn while [GateState.Ready]: the top one is on screen, and [Screen.Home] is always at the bottom. */
    val stack: SnapshotStateList<Screen> = mutableStateListOf(Screen.Home)

    var fingerprint: FingerprintPort? by mutableStateOf(null)
        private set

    var picker: FolderPicker? by mutableStateOf(null)
        private set

    init {
        refresh()
    }

    /** The activity's ports, from its creation. */
    fun attach(fingerprint: FingerprintPort, picker: FolderPicker) {
        this.fingerprint = fingerprint
        this.picker = picker
    }

    /** The activity is gone: its ports with it. */
    fun detach() {
        fingerprint = null
        picker = null
    }

    fun push(s: Screen) {
        stack.add(s)
    }

    /** Pops the top screen; false at [Screen.Home], which back leaves to the system. */
    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /**
     * Reads the device again and moves [state] and [openProfile] to match: called after the app returns to the
     * foreground, an unlock, a change of the lock, and a change of a profile. The first call sweeps and opens the
     * folders ([DevicePort.start]). A closed lock wins over everything else, so no profile shows behind it (SPEC:R11).
     */
    fun refresh() {
        scope.launch {
            refreshing.withLock {
                val folders = if (started) device.folders() else device.start().also { started = true }
                val next = when {
                    device.lock.isLocked -> GateState.Locked
                    folders.isEmpty() -> GateState.NeedsFolder
                    else -> folders.firstOrNull { !it.open && it.reachable }?.let { GateState.NeedsPassphrase(it) }
                        ?: GateState.Ready
                }
                if (next == GateState.Ready) {
                    val shown = device.profiles().filter { it.shown }.map { it.ref }
                    _openProfile.value = _openProfile.value?.takeIf { it in shown } ?: shown.firstOrNull()
                }
                _state.value = next
            }
        }
    }
}
