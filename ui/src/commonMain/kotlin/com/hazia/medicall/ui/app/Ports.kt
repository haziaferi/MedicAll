package com.hazia.medicall.ui.app

import com.hazia.medicall.core.crypto.Unlock
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.core.look.Palette

/**
 * What the screens ask of the device. `:android` implements it over its device, its lock and its folders; the screens'
 * tests over a fake. Calls block or touch files, so the screens' state holders make them on the gate's IO dispatcher,
 * never from a composable. A passphrase passed in is the caller's to clear afterwards.
 */
interface DevicePort {
    /** Sweeps the device's folders, then opens all it can; the folders joined. */
    suspend fun start(): List<FolderView>

    /** The folders joined, as they are now. */
    fun folders(): List<FolderView>

    /** Joins the sync folder at [folderUri] as [label] with its [passphrase] (SPEC:R110, SPEC:R109). */
    suspend fun join(label: String, folderUri: String, passphrase: CharArray): Opening

    /** Opens folder [folderId] again with its [passphrase], as after a passphrase change on another device. */
    suspend fun reopen(folderId: String, passphrase: CharArray): Opening

    /** Every profile of the open folders, shown on this device or not; not those in the bin (SPEC:R110). */
    suspend fun profiles(): List<ProfileView>

    /** Adds a profile named [name] to folder [folderId]; its id. */
    suspend fun addProfile(folderId: String, name: String, birthDate: String?): String

    suspend fun rename(ref: ProfileRef, name: String)

    /** [date] as an ISO date, or null for none. */
    suspend fun setBirthDate(ref: ProfileRef, date: String?)

    suspend fun setModule(ref: ProfileRef, module: ModuleView, on: Boolean)

    /** The "shown" switch of this device (SPEC:R110). */
    suspend fun setShownHere(ref: ProfileRef, on: Boolean)

    /** The "reminders on this device" switch (SPEC:R110). */
    suspend fun setRemindersHere(ref: ProfileRef, on: Boolean)

    /** The profile's palette on this device (SPEC:R114). */
    suspend fun setPaletteHere(ref: ProfileRef, palette: Palette)

    suspend fun moveToBin(ref: ProfileRef)

    /** Reads folder [folderId] now. */
    suspend fun checkFolder(folderId: String): FolderCheck

    /** Chooses the backup folder at [uri] for folder [folderId] (SPEC:R22). */
    suspend fun setBackupFolder(folderId: String, uri: String)

    /** Writes a backup of folder [folderId] now: null when written, otherwise the failure in words. */
    suspend fun backUpNow(folderId: String): String?

    /** Removes a forgotten PIN when [passphrase] opens a joined folder (SPEC:R11). */
    fun removeForgottenPin(passphrase: CharArray): Verdict

    /** The device's light or dark setting and its palette (SPEC:R114). */
    fun look(): DeviceLook

    /** The app lock (SPEC:R11). */
    val lock: AppLock
}

/** The system's strong fingerprint prompt, bound to the activity on screen. */
interface FingerprintPort {
    /** Whether the device has a strong fingerprint enrolled. */
    fun available(): Boolean

    /** Makes the key the fingerprint unlocks; called when the person turns it on. */
    fun enroll()

    /** Forgets that key; called when it is turned off or the PIN is removed. */
    fun forget()

    /** Shows the prompt: [passed], [notPassed] with the system's words, or [lost] when the key is gone (a new fingerprint). */
    fun ask(passed: () -> Unit, notPassed: (String) -> Unit, lost: () -> Unit)
}

/** The system's folder picker, bound to the activity on screen: [pick] gives the folder chosen, or null. */
fun interface FolderPicker {
    fun pick(done: (uri: String?) -> Unit)
}

/** A joined sync folder as the screens show it. */
data class FolderView(
    val id: String,
    val label: String,
    val open: Boolean,
    val reachable: Boolean,
    val backupChosen: Boolean,
)

/** Where a profile lives: its folder, and its id there. */
data class ProfileRef(val folderId: String, val profileId: String)

/** A profile as the screens show it, with this device's switches (SPEC:R110) and palette (SPEC:R114). */
data class ProfileView(
    val ref: ProfileRef,
    val name: String,
    val birthDate: String?,
    val modules: Set<ModuleView>,
    val shown: Boolean,
    val remindersHere: Boolean,
    val palette: Palette,
)

/** A profile's modules (SPEC:R14). */
enum class ModuleView { MEDICINES, LOG, RESULTS, CALENDAR }

/** What opening a folder with a passphrase gave. */
sealed interface Opening {
    data object Ready : Opening

    data class Refused(val reason: Unlock) : Opening
}

/** What reading a folder now gave. */
sealed interface FolderCheck {
    /** Read: [changed] lines taken in, [waiting] held for a device ahead in time. */
    data class Read(val changed: Int, val waiting: Int) : FolderCheck

    /** The folder's passphrase changed on another device: ask for it once (SPEC:R109). */
    data object UnlockAgain : FolderCheck

    /** The folder cannot be reached, as when its permission was lost (SPEC:R16). */
    data object Unreachable : FolderCheck
}
