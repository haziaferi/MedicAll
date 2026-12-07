// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.firstrun

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hazia.medicall.core.crypto.MIN_PASSPHRASE
import com.hazia.medicall.core.crypto.Unlock
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.Opening
import com.hazia.medicall.ui.app.ProfileView
import com.hazia.medicall.ui.app.Screen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/** First run's steps, in SPEC:R110's order: the folder, then its passphrase, then the profile. */
enum class FirstRunStep(val number: Int) { PURPOSE(1), FOLDER(2), PASSPHRASE(3), PROFILE(4), APP_LOCK(5) }

/** How many steps first run has. */
const val FIRST_RUN_STEPS = 5

/** Whether the person makes a new sync folder (the passphrase typed twice) or joins one in use (typed once). */
enum class FolderChoice { CREATE, JOIN }

/**
 * A line under a step, always with the Info icon: in the error colour when [isError] (what the person entered, or the
 * app, went wrong: SPEC:R122), otherwise in the text colour (a wait, as for a key file still on its way).
 */
data class Notice(val words: String, val isError: Boolean)

/**
 * First run's state (SPEC:R110): the step on screen, the folder picked, what the device said. It holds no secret: the
 * passphrase and PIN fields stay in their composables and reach it as arrays, which it clears after use.
 *
 * Device calls run on the gate's IO dispatcher. One holder lives per gate ([firstRunOf]), outside composition, so a
 * rotation keeps the step and a folder joined is not joined twice; it ends with [finished].
 *
 * The device keeps that first run is under way ([com.hazia.medicall.ui.app.DevicePort.firstRunPending]) from just
 * before the folder is joined until the last step is passed: the gate keeps first run on screen meanwhile, and a holder
 * made after the app was closed resumes at the profile step of the folder joined.
 */
class FirstRunState internal constructor(private val gate: Gate, private val today: () -> String = ::todayIso) {
    private val scope = CoroutineScope(SupervisorJob() + gate.io)

    var step by mutableStateOf(FirstRunStep.PURPOSE)
        private set

    var choice: FolderChoice? by mutableStateOf(null)
        private set

    /** The folder picked, as the picker gave it, and its name as shown. */
    var folderUri: String? by mutableStateOf(null)
        private set
    var folderName: String? by mutableStateOf(null)
        private set

    /** A device call is under way: the step's buttons wait. */
    var busy by mutableStateOf(false)
        private set

    /** The folder picker is open: Create and Join wait, so a second picker never replaces the first's answer. */
    var picking by mutableStateOf(false)
        private set

    var notice: Notice? by mutableStateOf(null)
        private set

    /** The profiles already in the joined folder (shown here or not); empty when the folder is new. */
    var existing: List<ProfileView> by mutableStateOf(emptyList())
        private set

    private var joinedFolderId: String? = null

    /**
     * The device joined the folder: a retry after a later failure goes on from there instead of joining again, and the
     * passphrase step has no way back to the folder step.
     */
    var joined by mutableStateOf(false)
        private set

    /** First run is over: the gate has been asked to move on, or it moved on by itself ([left]). Written on IO too. */
    @Volatile
    internal var finished = false
        private set

    /**
     * The gate left first run (the last step passed, or every folder left from elsewhere): this holder is done, so a
     * later first run starts again instead of resuming at a stale step. While first run is unfinished the gate keeps it
     * on screen ([com.hazia.medicall.ui.app.DevicePort.firstRunPending]).
     */
    internal fun left() {
        finished = true
    }

    /**
     * The device has not yet said whether first run resumes ([resume]): no step is drawn and the steps' actions wait,
     * so a step tapped meanwhile is never overtaken by the resume.
     */
    var resuming by mutableStateOf(true)
        private set

    private var resumeStarted = false

    /**
     * Asks the device whether first run resumes, once ([resume]). Started by the screen once it is composed
     * ([FirstRun]'s LaunchedEffect), never from this holder's making: the holder is made during a composition, inside
     * its snapshot, and an answer written from the IO thread before that composition applied was lost on an API 36
     * emulator (1 start in 4: [resuming] stayed true and first run stayed a blank ground). Main thread.
     */
    fun startResume() {
        if (resumeStarted) return
        resumeStarted = true
        resume()
    }

    init {
        // First run is over once the gate moves past it: not to the lock (a folder picked meanwhile is answered to this
        // holder after the unlock: SPEC:R11), and whether or not first run is drawn again on the way (Locked, then
        // Ready). Read from the gate, not from the screen's disposal, which the lock also causes. Unconfined: nothing
        // is queued on the gate's IO for it, and left() only sets a flag.
        scope.launch(Dispatchers.Unconfined) {
            gate.state.first { it != GateState.NeedsFolder && it != GateState.Locked && it != GateState.Starting }
            left()
        }
    }

    /**
     * First run joined its folder and was left before its last step (the app closed): on at its profile step. With
     * nothing to resume, first run starts at its purpose; [resuming] holds the steps until this has answered.
     */
    private fun resume() {
        scope.launch {
            try {
                if (!gate.device.firstRunPending()) return@launch
                val folder = gate.device.folders().lastOrNull { it.open } ?: return@launch
                val profiles = gate.device.profiles().filter { it.ref.folderId == folder.id }
                joined = true
                joinedFolderId = folder.id
                folderName = folder.label
                existing = profiles
                notice = null
                step = FirstRunStep.PROFILE
                resumeFailed = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not back to the purpose step: a folder joined may be open, and joining again would be refused or
                // join a second one. The words, and Try again.
                resumeFailed = true
                notice = Notice(FirstRunText.failed, isError = true)
            } finally {
                resuming = false
            }
        }
    }

    /** The device failed while first run resumed: its words and "Try again" are drawn ([retryResume]), no step. */
    var resumeFailed by mutableStateOf(false)
        private set

    /** "Try again" after [resumeFailed]: asks the device again. */
    fun retryResume() {
        if (resuming || !resumeFailed) return
        resuming = true
        notice = null
        resume()
    }

    fun toFolder() {
        if (resuming || resumeFailed) return
        notice = null
        step = FirstRunStep.FOLDER
    }

    /** Back to the folder step from the passphrase step, before anything is joined. */
    fun backToFolder() {
        if (step == FirstRunStep.PASSPHRASE && !busy && !joined) toFolder()
    }

    /**
     * Opens the picker for [how]; a folder chosen moves on to its passphrase. Nothing happens while detached, or while a
     * picker is already open.
     */
    fun chooseFolder(how: FolderChoice) {
        val picker = gate.picker ?: return
        if (picking || busy || resuming) return
        picking = true
        picker.pick { uri ->
            picking = false
            if (uri != null) {
                choice = how
                folderUri = uri
                folderName = folderName(uri)
                notice = null
                step = FirstRunStep.PASSPHRASE
            }
        }
    }

    private var lastPicker: FolderPicker? = null

    /**
     * The picker on screen is [picker]. A new one (the activity was made again): one left open with the old activity
     * may never answer, so Create and Join no longer wait for it. The same one drawn again (after the lock) is no change:
     * its answer is still on its way.
     */
    fun pickerIs(picker: FolderPicker?) {
        if (picker === lastPicker) return
        lastPicker = picker
        picking = false
    }

    /**
     * Joins the picked folder with [passphrase]; on [FolderChoice.CREATE] only when [again] matches it, and only then may
     * the device make the folder's key. Joining one in use never makes a key: a folder with no key file is refused
     * (SPEC:R109). Both arrays are cleared here. Refused, the step stays with the reason in words, and nothing is
     * written. Once joined, a retry after a later failure goes on to the profile step without joining again.
     */
    fun submitPassphrase(passphrase: CharArray, again: CharArray?) {
        val uri = folderUri
        if (busy || uri == null || passphrase.size < MIN_PASSPHRASE) return clear(passphrase, again)
        if (choice == FolderChoice.CREATE && (again == null || !again.contentEquals(passphrase))) {
            notice = Notice(FirstRunText.mismatch, isError = true)
            return clear(passphrase, again)
        }
        again?.fill('\u0000')
        val label = folderName ?: FirstRunText.unnamedFolder
        val create = choice == FolderChoice.CREATE
        work(passphrase) {
            if (!joined) {
                // Kept before the join, so a first run left after it resumes (SPEC:R110).
                gate.device.setFirstRunPending(true)
                when (val opened = gate.device.join(label, uri, passphrase, create)) {
                    is Opening.Refused -> {
                        notice = refusal(opened.reason, joining = true)
                        return@work
                    }
                    Opening.Ready -> joined = true
                }
            }
            // First run starts with no folder joined: the one there now is the one just joined.
            val id = gate.device.folders().lastOrNull()?.id
            joinedFolderId = id
            existing = gate.device.profiles().filter { it.ref.folderId == id }
            notice = null
            step = FirstRunStep.PROFILE
        }
    }

    /** Adds the first profile to a new folder: [name] and an optional ISO [birthDate] from 1900-01-01 to today (SPEC:R14). */
    fun addProfile(name: String, birthDate: String) {
        val id = joinedFolderId ?: run {
            notice = Notice(FirstRunText.failed, isError = true)
            return
        }
        val trimmed = name.trim()
        val date = birthDate.trim().ifEmpty { null }
        when {
            busy -> return
            trimmed.isEmpty() -> notice = Notice(FirstRunText.nameNeeded, isError = true)
            date != null && !birthDateOk(date, today()) -> notice = Notice(FirstRunText.dateWrong, isError = true)
            else -> work {
                gate.device.addProfile(id, trimmed, date)
                toAppLock()
            }
        }
    }

    /**
     * On to the app lock step; with a PIN already set (first run again after every folder was left, or resumed after
     * the PIN was set) a second one can't be set over it (SPEC:R11: it is changed in Settings), so first run ends here.
     */
    private suspend fun toAppLock() {
        if (gate.device.lock.isOn) return finish()
        notice = null
        step = FirstRunStep.APP_LOCK
    }

    /** This device's "shown" switch for an existing profile (SPEC:R110). */
    fun setShown(profile: ProfileView, on: Boolean) {
        if (busy) return
        work {
            gate.device.setShownHere(profile.ref, on)
            existing = existing.map { if (it.ref == profile.ref) it.copy(shown = on) else it }
        }
    }

    /** From the switches of an existing folder to the app lock step. */
    fun profilesDone() {
        if (busy) return
        work { toAppLock() }
    }

    /** Turns the app lock on with [pin] when [again] matches (SPEC:R11), then ends first run. Both arrays are cleared. */
    fun setPin(pin: CharArray, again: CharArray) {
        if (busy || !pinOk(pin)) return clear(pin, again)
        if (!again.contentEquals(pin)) {
            notice = Notice(FirstRunText.pinMismatch, isError = true)
            return clear(pin, again)
        }
        again.fill('\u0000')
        work(pin) {
            // A PIN set meanwhile (by a try that set it, then failed to finish) is kept, not set over.
            if (!gate.device.lock.isOn) gate.device.lock.setPin(pin)
            finish()
        }
    }

    /** "Not now": no PIN (SPEC:R11); ends first run. */
    fun skipPin() {
        if (busy) return
        work { finish() }
    }

    /** First run is over: the device forgets it was under way, and the gate moves on to the profile. */
    private suspend fun finish() {
        gate.device.setFirstRunPending(false)
        finished = true
        gate.refresh()
    }

    /** Runs [call] on the gate's IO; a device error becomes words, and [secret] is cleared after. */
    private fun work(secret: CharArray? = null, call: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                call()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = Notice(FirstRunText.failed, isError = true)
            } finally {
                secret?.fill('\u0000')
                busy = false
            }
        }
    }
}

/** One first run per gate, kept while it lasts; a finished one gives way to a new one (every folder left). */
private val firstRuns = HashMap<Gate, FirstRunState>()

/** [gate]'s first run. Called on the main thread. */
internal fun firstRunOf(gate: Gate): FirstRunState =
    firstRuns[gate]?.takeUnless { it.finished } ?: FirstRunState(gate).also { firstRuns[gate] = it }

/**
 * Where [gate]'s first run stands, for the shell's state dump, which ships in the release: flags and the step's number
 * only, never a name, folder, passphrase or anything typed. Main thread.
 */
fun firstRunStanding(gate: Gate): String =
    firstRuns[gate]?.let { "resuming=${it.resuming} resumeFailed=${it.resumeFailed} step=${it.step.number} finished=${it.finished}" } ?: "not made"

/**
 * The passphrase screen outside first run (SPEC:R109): [folder] did not open and is asked for again; with no folder,
 * joining another one (SPEC:R110), where the folder is picked first.
 */
class PassphraseState internal constructor(private val gate: Gate, val folder: FolderView?) {
    private val scope = CoroutineScope(SupervisorJob() + gate.io)

    var folderUri: String? by mutableStateOf(null)
        private set
    var folderName: String? by mutableStateOf(folder?.label)
        private set
    var busy by mutableStateOf(false)
        private set

    /** The folder picker is open: "Choose folder" waits, so a second picker never replaces the first's answer. */
    var picking by mutableStateOf(false)
        private set
    var notice: Notice? by mutableStateOf(null)
        private set

    /** Whether the passphrase can be sent: a folder is known. */
    val ready: Boolean get() = folder != null || folderUri != null

    fun chooseFolder() {
        val picker = gate.picker ?: return
        if (picking || busy) return
        picking = true
        picker.pick { uri ->
            picking = false
            if (uri != null) {
                folderUri = uri
                folderName = folderName(uri)
                notice = null
            }
        }
    }

    private var lastPicker: FolderPicker? = null

    /** See [FirstRunState.pickerIs]. */
    fun pickerIs(picker: FolderPicker?) {
        if (picker === lastPicker) return
        lastPicker = picker
        picking = false
    }

    /**
     * Opens [folder] again, or joins the picked one as a folder in use (no key is ever made: SPEC:R109), with
     * [passphrase], which is cleared here; then the gate is asked to refresh and [onDone] runs. The refresh runs on its
     * own: [onDone] may run before it has finished.
     */
    fun submit(passphrase: CharArray, onDone: () -> Unit = {}) {
        if (busy || !ready || passphrase.size < MIN_PASSPHRASE) return passphrase.fill('\u0000')
        val uri = folderUri
        val label = folderName ?: FirstRunText.unnamedFolder
        busy = true
        scope.launch {
            try {
                val opened = if (folder != null) gate.device.reopen(folder.id, passphrase) else gate.device.join(label, uri!!, passphrase, create = false)
                when (opened) {
                    // Joined from Sync folders, where no new folder is offered: only the wait is said.
                    is Opening.Refused -> notice =
                        if (folder == null && opened.reason == Unlock.NoKeyFile) Notice(FirstRunText.noDataYetJoin, isError = false)
                        else refusal(opened.reason)
                    Opening.Ready -> {
                        notice = null
                        // Joined from Settings: back where the person came from; the profiles show on Profiles. Only
                        // while this Join is still on top: Back stays live during the join, and must not cost a screen.
                        if (folder == null) gate.leave(Screen.JoinFolder, this@PassphraseState)
                        gate.refresh()
                        onDone()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = Notice(FirstRunText.failed, isError = true)
            } finally {
                passphrase.fill('\u0000')
                busy = false
            }
        }
    }
}

/**
 * What a folder that did not open says, in words (SPEC:R122: the error colour only for what went wrong). [joining]: a
 * folder joined as one in use, where no key file means its data has not synced here yet (or it is the wrong folder):
 * a wait, in the text colour, with the way to start a new folder instead.
 */
internal fun refusal(reason: Unlock, joining: Boolean = false): Notice = when (reason) {
    Unlock.WrongPassphrase -> Notice(FirstRunText.wrongPassphrase, isError = true)
    Unlock.KeyFileNotArrived -> Notice(FirstRunText.notArrived, isError = false)
    Unlock.Damaged -> Notice(FirstRunText.damaged, isError = true)
    Unlock.NoKeyFile -> if (joining) Notice(FirstRunText.noDataYet, isError = false) else Notice(FirstRunText.noKeyFile, isError = true)
    is Unlock.Unlocked -> Notice(FirstRunText.failed, isError = true)
}

private fun clear(a: CharArray, b: CharArray?) {
    a.fill('\u0000')
    b?.fill('\u0000')
}

/** A PIN of 4 to 6 digits (SPEC:R11). */
internal fun pinOk(pin: CharArray): Boolean = pin.size in 4..6 && pin.all { it in '0'..'9' }

/** The folder's name from the picker's [uri]: its last path part, decoded (a tree URI's `primary:Documents/Folder A`). */
internal fun folderName(uri: String): String =
    percentDecode(uri.trimEnd('/').substringAfterLast('/')).substringAfterLast('/').substringAfterLast(':')
        .ifBlank { FirstRunText.unnamedFolder }

/** Decodes `%XX` escapes as UTF-8; anything malformed stays as written. */
private fun percentDecode(s: String): String {
    if ('%' !in s) return s
    val bytes = ArrayList<Byte>(s.length)
    var i = 0
    while (i < s.length) {
        val hex = if (s[i] == '%' && i + 2 <= s.lastIndex && s[i + 1].isHex() && s[i + 2].isHex()) s.substring(i + 1, i + 3).toInt(16) else null
        if (hex != null) {
            bytes += hex.toByte()
            i += 3
        } else {
            bytes += s[i].toString().encodeToByteArray().toList()
            i++
        }
    }
    return bytes.toByteArray().decodeToString()
}

private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

/** [date] is an ISO date (`yyyy-MM-dd`) that exists, from 1900-01-01 to [today] (SPEC:R14). */
internal fun birthDateOk(date: String, today: String): Boolean {
    val (y, m, d) = Regex("""(\d{4})-(\d{2})-(\d{2})""").matchEntire(date)?.destructured?.toList()?.map(String::toInt)
        ?: return false
    if (m !in 1..12) return false
    val leap = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
    val days = intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)[m - 1]
    return d in 1..days && date >= "1900-01-01" && date <= today
}

/** Today on this device, as an ISO date. */
internal expect fun todayIso(): String
