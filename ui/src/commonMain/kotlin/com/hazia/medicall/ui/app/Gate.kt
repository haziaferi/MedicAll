package com.hazia.medicall.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.jvm.Synchronized

/** Where the app stands, which decides what [Root] draws. */
sealed interface GateState {
    /** The device's folders are being swept and opened. */
    data object Starting : GateState

    /**
     * First run (SPEC:R110): no sync folder is joined yet, or first run joined one and has not finished
     * ([DevicePort.firstRunPending]), so it resumes at its profile step instead of being skipped.
     */
    data object NeedsFolder : GateState

    /** [folder] can be reached but did not open: its passphrase is asked for (SPEC:R109). */
    data class NeedsPassphrase(val folder: FolderView) : GateState

    /** The app lock is closed: only the lock screen is drawn (SPEC:R11). */
    data object Locked : GateState

    data object Ready : GateState

    /** The device failed before the gate reached any other state: nothing is shown but the failure ([Failed]). */
    data object Failed : GateState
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
    /**
     * The UI's dispatcher, where a held screen holder ([held]) writes the state its screen draws; null is the platform's
     * main thread (`Dispatchers.Main.immediate`), read only when a holder first needs it. Tests give their own.
     */
    private val uiDispatcher: CoroutineDispatcher? = null,
) {
    /** See [uiDispatcher]. */
    internal val ui: CoroutineDispatcher get() = uiDispatcher ?: Dispatchers.Main.immediate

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

    /**
     * One state holding an immutable list, replaced whole by [changeStack]: written from the main thread and from [io]
     * alike, it never conflicts and is never seen empty.
     */
    private var _stack: List<Screen> by mutableStateOf(listOf(Screen.Home))

    /**
     * The screens drawn while [GateState.Ready]: the top one is on screen, and the base (see [setBase]) at the bottom.
     * Read in composition, it redraws as [push], [back], [open] and a refresh change it.
     */
    val stack: List<Screen> get() = _stack

    private class Kept(val screen: Screen, val holder: Any)

    /** The screens' state holders kept by [held]; guarded by this gate, as the stack is. Made before [init]'s refresh. */
    private val holders = HashMap<Any, Kept>()

    /** The folders whose passphrase the person put off ([skipPassphrase]): left shut until the process ends. */
    private val skipped = MutableStateFlow<Set<String>>(emptySet())

    /** The state reached by the last refresh that succeeded and found the lock open; see [refresh]. */
    private var lastGood: GateState? = null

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
        changeStack { it + s }
    }

    /** Pops the top screen; false at the base, which back leaves to the system. */
    fun back(): Boolean {
        var popped = false
        changeStack {
            popped = it.size > 1
            if (popped) it.dropLast(1) else it
        }
        return popped
    }

    /**
     * Pops [screen] when it is the top of the stack and [holder] is still its held holder ([held]); nothing otherwise.
     * For work that finishes after the person may have left: Back pressed meanwhile, or the screen opened again with a
     * new holder, must not have another screen popped in its place.
     */
    @Synchronized
    internal fun leave(screen: Screen, holder: Any) {
        if (_stack.lastOrNull() == screen && holders[screen]?.holder === holder) changeStack { it.dropLast(1) }
    }

    /** Opens profile [ref] and returns to its Home. */
    fun open(ref: ProfileRef) {
        _openProfile.value = ref
        changeStack { listOf(Screen.Home) }
    }

    /** Replaces the stack with [change] of it, one change at a time, so none is lost; the result is never empty. */
    @Synchronized
    private fun changeStack(change: (List<Screen>) -> List<Screen>) {
        val next = change(_stack).ifEmpty { listOf(Screen.Home) }
        _stack = next
        // A screen gone from the stack takes its state holder with it.
        val gone = holders.filterValues { it.screen !in next }
        for ((key, h) in gone) {
            holders.remove(key)
            (h.holder as? Held)?.ended()
        }
    }

    /**
     * [screen]'s state holder under [key], made by [make] the first time and kept while [screen] is on the stack:
     * outside composition, because the lock takes every screen out of composition (SPEC:R11) and a folder picked
     * meanwhile is answered to the holder once the lock opens ([FolderPicker]). When [screen] leaves the stack the holder
     * is dropped, and [Held.ended] if it is one. Any thread.
     */
    @Synchronized
    internal fun <T : Any> held(screen: Screen, key: Any = screen, make: () -> T): T {
        @Suppress("UNCHECKED_CAST")
        holders[key]?.let { return it.holder as T }
        return make().also { holders[key] = Kept(screen, it) }
    }

    /**
     * Makes [base] the bottom of the stack: [Screen.Home] with a profile open, [Screen.Profiles] with none shown, or
     * [Screen.SyncFolders] with every folder out of reach. A new base starts the stack again.
     */
    private fun setBase(base: Screen) {
        changeStack { if (it.firstOrNull() == base) it else listOf(base) }
    }

    /**
     * "Not now" on folder [folderId]'s passphrase (SPEC:R109): the folder stays shut, and the gate goes on to the other
     * folders, as if it could not be reached; Sync folders can still open it. Asked again at the next start.
     */
    fun skipPassphrase(folderId: String) {
        skipped.update { it + folderId }
        refresh()
    }

    /**
     * Reads the device again and moves [state], [profiles] and [openProfile] to match: called after the app returns to
     * the foreground, an unlock, a change of the lock, and a change of a profile. The first call sweeps and opens the
     * folders ([DevicePort.start]).
     *
     * A closed lock wins over everything else, so no profile shows behind it (SPEC:R11): it is read at once, before
     * the device is asked anything, and again just before each new state is set. A device call that fails gives
     * Locked while the lock is closed, otherwise the last good state (Ready, NeedsFolder or NeedsPassphrase), or
     * [GateState.Failed] when there is none yet; a failed start is tried again by the next refresh. A device error
     * never ends the app.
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
                    _state.update { if (device.lock.isLocked) GateState.Locked else lastGood ?: GateState.Failed }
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
        val skip = skipped.value
        val next = when {
            folders.isEmpty() -> GateState.NeedsFolder
            else -> folders.firstOrNull { !it.open && it.reachable && it.id !in skip }?.let { GateState.NeedsPassphrase(it) }
                // First run joined its folder and was left before its last step: it resumes (SPEC:R110).
                ?: if (folders.any { it.open } && device.firstRunPending()) GateState.NeedsFolder else GateState.Ready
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
        lastGood = next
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
