package com.hazia.medicall.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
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

    /** The device failed before the gate reached any other state: nothing is shown but the failure ([Failed]). */
    data class Failed(val retry: Boolean = true) : GateState
}

/**
 * The app's gate, made once and kept as long as the process: what the device's state lets the screens show
 * ([state]), the open profile ([openProfile]), the profiles ([profiles]) and the stack of screens ([stack]). The
 * device is called only on [io], never from a composable. The ports bound to an activity ([fingerprint], [picker])
 * come with [attach] and go with [detach]; while detached they are null, and screens hide what needs them.
 *
 * Provisional (phase 2b thin pass, owner 2026-12-02): the open profile is not kept across starts.
 */
class Gate(
    /** The device: the screens' state holders call it, on [io]; composables must not. */
    internal val device: DevicePort,
    /** The dispatcher for device calls: the screens' state holders use it; composables must not call the device. */
    internal val io: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + io)

    /** One refresh at a time, so an older one never overwrites a newer one's result. */
    private val refreshing = Mutex()
    private var started = false

    private val _state = MutableStateFlow<GateState>(GateState.Starting)
    val state: StateFlow<GateState> = _state.asStateFlow()

    private val _openProfile = MutableStateFlow<ProfileRef?>(null)

    /** The profile the screens show: the first shown one at start, kept while it stays shown (SPEC:R110). */
    val openProfile: StateFlow<ProfileRef?> = _openProfile.asStateFlow()

    private val _profiles = MutableStateFlow<List<ProfileView>>(emptyList())

    /** The profiles of the open folders, shown here or not, none in the bin; as of the last [refresh]. */
    val profiles: StateFlow<List<ProfileView>> = _profiles.asStateFlow()

    private val _bandShowsProfileName = MutableStateFlow(false)

    /**
     * Whether the band leads with the open profile's name: two or more profiles are shown on the device, not hidden
     * and not in the bin (SPEC:R116). The profile list and device settings ignore it.
     */
    val bandShowsProfileName: StateFlow<Boolean> = _bandShowsProfileName.asStateFlow()

    private val _stack = mutableStateListOf<Screen>(Screen.Home)

    /**
     * The screens drawn while [GateState.Ready]: the top one is on screen, and the base (see [setBase]) at the bottom.
     * Read in composition, it redraws as [push], [back] and [open] change it.
     */
    val stack: List<Screen> get() = _stack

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
        _stack.add(s)
    }

    /** Pops the top screen; false at the base, which back leaves to the system. */
    fun back(): Boolean {
        if (_stack.size <= 1) return false
        _stack.removeAt(_stack.lastIndex)
        return true
    }

    /** Opens profile [ref] and returns to its Home. */
    fun open(ref: ProfileRef) {
        _openProfile.value = ref
        Snapshot.withMutableSnapshot {
            _stack.clear()
            _stack.add(Screen.Home)
        }
    }

    /**
     * Makes [base] the bottom of the stack: [Screen.Home] with a profile open, [Screen.Profiles] with none shown, or
     * [Screen.SyncFolders] with every folder out of reach. A new base starts the stack again; one change, so no
     * frame sees it empty.
     */
    private fun setBase(base: Screen) {
        if (_stack.firstOrNull() == base) return
        Snapshot.withMutableSnapshot {
            _stack.clear()
            _stack.add(base)
        }
    }

    /**
     * Reads the device again and moves [state], [profiles] and [openProfile] to match: called after the app returns to
     * the foreground, an unlock, a change of the lock, and a change of a profile. The first call sweeps and opens the
     * folders ([DevicePort.start]).
     *
     * A closed lock wins over everything else, so no profile shows behind it (SPEC:R11): it is read at once, before
     * the device is asked anything, and again just before each new state is set. A device call that fails keeps the
     * last good state, or gives [GateState.Failed] when there is none yet; a failed start is tried again by the next
     * refresh. A device error never ends the app.
     */
    fun refresh() {
        if (device.lock.isLocked) _state.update { GateState.Locked }
        scope.launch {
            refreshing.withLock {
                try {
                    update()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update {
                        when {
                            device.lock.isLocked -> GateState.Locked
                            it == GateState.Starting -> GateState.Failed()
                            else -> it
                        }
                    }
                }
            }
        }
    }

    private suspend fun update() {
        val folders = if (started) device.folders() else device.start().also { started = true }
        if (device.lock.isLocked) {
            _state.update { GateState.Locked }
            return
        }
        val next = when {
            folders.isEmpty() -> GateState.NeedsFolder
            else -> folders.firstOrNull { !it.open && it.reachable }?.let { GateState.NeedsPassphrase(it) } ?: GateState.Ready
        }
        if (next == GateState.Ready) {
            if (folders.none { it.open }) {
                // Every folder is out of reach (none to ask a passphrase for): Sync folders asks for them again and
                // says nothing was lost (SPEC:R16).
                _profiles.value = emptyList()
                _bandShowsProfileName.value = false
                _openProfile.value = null
                setBase(Screen.SyncFolders)
            } else {
                val before = _profiles.value
                val now = device.profiles()
                _profiles.value = now
                _bandShowsProfileName.value = now.count { it.shown } >= 2
                // An update, so a profile opened meanwhile (open) is judged, not overwritten.
                val open = _openProfile.updateAndGet { stillOpen(it, before, now) }
                // No profile shown here: the profile list, where one is shown or added (SPEC:R110).
                setBase(if (open == null) Screen.Profiles else Screen.Home)
            }
        }
        // The lock may have closed while the device answered; the update re-reads it if the main thread wrote meanwhile.
        _state.update { if (device.lock.isLocked) GateState.Locked else next }
    }

    /**
     * The profile to keep open: [open] while it is shown, otherwise the next shown one after it (in [now]'s order, or in
     * [before]'s when it has gone to the bin), otherwise the first shown one, or none (SPEC:R110).
     */
    private fun stillOpen(open: ProfileRef?, before: List<ProfileView>, now: List<ProfileView>): ProfileRef? {
        val shown = now.filter { it.shown }.map { it.ref }
        if (open == null) return shown.firstOrNull()
        if (open in shown) return open
        val order = now.map { it.ref }.takeIf { open in it } ?: before.map { it.ref }
        return order.drop(order.indexOf(open) + 1).firstOrNull { it in shown } ?: shown.firstOrNull()
    }
}
