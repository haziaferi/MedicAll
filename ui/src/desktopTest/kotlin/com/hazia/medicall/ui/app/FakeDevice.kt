package com.hazia.medicall.ui.app

import com.hazia.medicall.core.crypto.Unlock
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.core.look.Palette
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext

/**
 * A [DevicePort] for the screens' tests: folders and profiles held in lists the test fills, and each call's result
 * scriptable through a field. Every call is written to [calls], so a test can say what reached the device. The lock is
 * a real [AppLock] on a clock the test moves ([clock]). Invented names only (SPEC:R06).
 */
class FakeDevice(lockState: LockState = LockState.OFF) : DevicePort {
    /** The lock's clock, in milliseconds; tests move it to pass a timeout or a wait. */
    var clock = 0L

    /** The lock's state as last saved. */
    var savedLock: LockState = lockState
        private set

    override val lock = AppLock(lockState, { clock }) { savedLock = it }

    val folderList = mutableListOf<FolderView>()
    val profileList = mutableListOf<ProfileView>()
    val binned = mutableListOf<ProfileView>()
    val calls = mutableListOf<String>()

    /** What [join] and [reopen] give; a [Opening.Ready] join adds the folder. */
    var joinResult: Opening = Opening.Ready
    var reopenResult: Opening = Opening.Ready
    var checkResult: FolderCheck = FolderCheck.Read(changed = 0, waiting = 0)

    /** What [backUpNow] gives: null when written, otherwise the failure in words. */
    var backupResult: String? = null

    /** The passphrases that open a joined folder, for [removeForgottenPin]. */
    val passphrases = mutableSetOf<String>()
    var deviceLook = DeviceLook.DEFAULT

    /** The passphrases passed in, as they were when they arrived (the caller clears its own copy afterwards). */
    val passphrasesSeen = mutableListOf<String>()

    /** The passphrase arrays themselves, so a test can check the caller zeroed them after the call. */
    val passphraseArrays = mutableListOf<CharArray>()

    /** How many of the next [start], [folders] and [profiles] calls throw, as a device error would. */
    var startFailures = 0
    var foldersFailures = 0
    var profilesFailures = 0

    /** Runs once inside the next [profiles] call, after it has read the list and before it answers. */
    var whileProfilesAnswer: (() -> Unit)? = null

    /** Each joined folder's URI, by folder id: a join of one already joined is refused, as the device refuses it. */
    val uris = mutableMapOf<String, String>()

    /** Folder URIs that hold another sync folder: picked again ([regrantFolder]) for a folder, they are refused. */
    val otherTrees = mutableSetOf<String>()

    /** When set, [join] waits for it before it answers, as a slow key derivation would. */
    var joinHold: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    fun addFolder(id: String, label: String, open: Boolean = true, reachable: Boolean = true, uri: String = "content://tree/$id"): FolderView =
        FolderView(id, label, open, reachable, backupChosen = false).also { folderList += it; uris[id] = uri }

    fun addShownProfile(folderId: String, profileId: String, name: String, shown: Boolean = true): ProfileView =
        ProfileView(ProfileRef(folderId, profileId), name, birthDate = null, ModuleView.entries.toSet(), shown,
            remindersHere = true, Palette.DEFAULT).also { profileList += it }

    override suspend fun start(): List<FolderView> {
        calls += "start"
        if (startFailures > 0) { startFailures--; throw IllegalStateException("start failed (scripted)") }
        return folderList.toList()
    }

    override fun folders(): List<FolderView> {
        calls += "folders"
        if (foldersFailures > 0) { foldersFailures--; throw IllegalStateException("folders failed (scripted)") }
        return folderList.toList()
    }

    /** Folder URIs with no key file yet: a join without create is refused there, as the device refuses it. */
    val keyless = mutableSetOf<String>()

    /** The create flag of each [join], in order. */
    val joinCreates = mutableListOf<Boolean>()

    /** First run's flag as the device keeps it ([DevicePort.firstRunPending]). */
    var firstRunPendingKept = false

    override suspend fun join(label: String, folderUri: String, passphrase: CharArray, create: Boolean): Opening {
        calls += "join $label $folderUri"
        joinCreates += create
        passphrasesSeen += passphrase.concatToString()
        passphraseArrays += passphrase
        joinHold?.await()
        // As the device: a folder already joined is refused before anything opens.
        check(folderUri !in uris.values) { "this folder is already joined" }
        if (!create && folderUri in keyless) return Opening.Refused(Unlock.NoKeyFile)
        val result = joinResult
        if (result == Opening.Ready) {
            keyless -= folderUri
            addFolder("folder-${folderList.size + 1}", label, uri = folderUri)
        }
        return result
    }

    /** As the device: the same folder at [uri] opens again and is kept; another joined folder or tree is refused. */
    override suspend fun regrantFolder(folderId: String, uri: String): Opening {
        calls += "regrantFolder $folderId $uri"
        if (uris.any { (id, u) -> id != folderId && u == uri } || uri in otherTrees) return Opening.Refused(Unlock.WrongPassphrase)
        uris[folderId] = uri
        replaceFolder(folderId) { it.copy(open = true, reachable = true) }
        return Opening.Ready
    }

    override fun firstRunPending(): Boolean = firstRunPendingKept

    override suspend fun setFirstRunPending(on: Boolean) {
        calls += "setFirstRunPending $on"
        firstRunPendingKept = on
    }

    override suspend fun reopen(folderId: String, passphrase: CharArray): Opening {
        calls += "reopen $folderId"
        passphrasesSeen += passphrase.concatToString()
        passphraseArrays += passphrase
        val result = reopenResult
        if (result == Opening.Ready) replaceFolder(folderId) { it.copy(open = true) }
        return result
    }

    override suspend fun profiles(): List<ProfileView> {
        calls += "profiles"
        if (profilesFailures > 0) { profilesFailures--; throw IllegalStateException("profiles failed (scripted)") }
        // As the device: only the profiles of folders that are open.
        val answer = profileList.filter { p -> folderList.any { it.id == p.ref.folderId && it.open } }
        // What happens elsewhere while the device answers (the lock closing, a tap), once.
        whileProfilesAnswer?.also { whileProfilesAnswer = null }?.invoke()
        return answer
    }

    override suspend fun addProfile(folderId: String, name: String, birthDate: String?): String {
        calls += "addProfile $folderId $name $birthDate"
        val id = "profile-${profileList.size + binned.size + 1}"
        profileList += ProfileView(ProfileRef(folderId, id), name, birthDate, ModuleView.entries.toSet(), shown = true,
            remindersHere = true, Palette.DEFAULT)
        return id
    }

    override suspend fun rename(ref: ProfileRef, name: String) {
        calls += "rename ${ref.profileId} $name"
        replaceProfile(ref) { it.copy(name = name) }
    }

    override suspend fun setBirthDate(ref: ProfileRef, date: String?) {
        calls += "setBirthDate ${ref.profileId} $date"
        replaceProfile(ref) { it.copy(birthDate = date) }
    }

    override suspend fun setModule(ref: ProfileRef, module: ModuleView, on: Boolean) {
        calls += "setModule ${ref.profileId} $module $on"
        replaceProfile(ref) { it.copy(modules = if (on) it.modules + module else it.modules - module) }
    }

    override suspend fun setShownHere(ref: ProfileRef, on: Boolean) {
        calls += "setShownHere ${ref.profileId} $on"
        replaceProfile(ref) { it.copy(shown = on) }
    }

    override suspend fun setRemindersHere(ref: ProfileRef, on: Boolean) {
        calls += "setRemindersHere ${ref.profileId} $on"
        replaceProfile(ref) { it.copy(remindersHere = on) }
    }

    override suspend fun setPaletteHere(ref: ProfileRef, palette: Palette) {
        calls += "setPaletteHere ${ref.profileId} $palette"
        replaceProfile(ref) { it.copy(palette = palette) }
    }

    override suspend fun moveToBin(ref: ProfileRef) {
        calls += "moveToBin ${ref.profileId}"
        val p = profileList.first { it.ref == ref }
        profileList -= p
        binned += p
    }

    override suspend fun checkFolder(folderId: String): FolderCheck {
        calls += "checkFolder $folderId"
        return checkResult
    }

    override suspend fun setBackupFolder(folderId: String, uri: String) {
        calls += "setBackupFolder $folderId $uri"
        replaceFolder(folderId) { it.copy(backupChosen = true) }
    }

    override suspend fun backUpNow(folderId: String): String? {
        calls += "backUpNow $folderId"
        return backupResult
    }

    override fun removeForgottenPin(passphrase: CharArray): Verdict {
        calls += "removeForgottenPin"
        val typed = passphrase.concatToString()
        passphrasesSeen += typed
        passphraseArrays += passphrase
        return lock.removeForgottenPinIf { typed in passphrases }
    }

    override fun look(): DeviceLook = deviceLook

    private fun replaceFolder(id: String, change: (FolderView) -> FolderView) {
        val i = folderList.indexOfFirst { it.id == id }
        folderList[i] = change(folderList[i])
    }

    private fun replaceProfile(ref: ProfileRef, change: (ProfileView) -> ProfileView) {
        val i = profileList.indexOfFirst { it.ref == ref }
        profileList[i] = change(profileList[i])
    }

    companion object {
        /** A lock state with [pin] set, as a device file holds it: an [AppLock] made from it starts locked. */
        fun pinnedLock(pin: String): LockState {
            var saved = LockState.OFF
            AppLock(LockState.OFF, { 0L }) { saved = it }.setPin(pin.toCharArray())
            return saved
        }
    }
}

/** A [FingerprintPort] whose answer the test sets. */
class FakeFingerprint(var isAvailable: Boolean = true) : FingerprintPort {
    enum class Answer { PASSED, NOT_PASSED, LOST }

    var answer = Answer.PASSED
    var notPassedWords = "Not recognised"
    var enrolled = false
        private set
    var asks = 0
        private set

    override fun available(): Boolean = isAvailable

    override fun enroll() {
        enrolled = true
    }

    override fun forget() {
        enrolled = false
    }

    override fun ask(passed: () -> Unit, notPassed: (String) -> Unit, lost: () -> Unit) {
        asks++
        when (answer) {
            Answer.PASSED -> passed()
            Answer.NOT_PASSED -> notPassed(notPassedWords)
            Answer.LOST -> lost()
        }
    }
}

/**
 * The gate's IO dispatcher in tests: work queues until the test calls [run], so the order of a test's steps is
 * explicit (what is drawn before the device answers, and after).
 */
class StepDispatcher : CoroutineDispatcher() {
    private val queue = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        synchronized(queue) { queue.addLast(block) }
    }

    /** How much work waits to run. */
    val pending: Int get() = synchronized(queue) { queue.size }

    /** Runs everything queued, including what that work queues in turn. */
    fun run() {
        while (true) {
            val next = synchronized(queue) { queue.removeFirstOrNull() } ?: return
            next.run()
        }
    }
}
