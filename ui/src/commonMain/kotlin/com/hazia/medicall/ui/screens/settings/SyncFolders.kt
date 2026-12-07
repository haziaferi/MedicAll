// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.
package com.hazia.medicall.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.hazia.medicall.ui.app.Band
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FolderCheck
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.Held
import com.hazia.medicall.ui.app.Opening
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.screens.firstrun.PassphraseStep
import com.hazia.medicall.ui.theme.MedicAllIcons
import com.hazia.medicall.ui.theme.MedicAllShapes
import com.hazia.medicall.ui.theme.MedicAllTheme
import com.hazia.medicall.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

object SyncFoldersText {
    const val title = "Sync folders"
    const val checkNow = "Check folder now"
    const val chooseBackup = "Choose backup folder"
    const val backUpNow = "Back up now"
    const val join = "Join another folder"
    const val unreachable = "Can't reach this folder. Nothing was lost."
    const val chooseAgain = "Choose folder again"
    const val notChecked = "Not read since you opened this screen"
    const val checkFailed = "Couldn't read this folder. Nothing was lost."
    const val needsPassphrase =
        "This folder's passphrase was changed on another device. Check folder now to type the new one. Nothing was lost."
    const val backupChosen = "Backup folder chosen"
    const val noBackup = "No backup folder yet"
    const val backupWritten = "Backup written."
    const val somethingWentWrong = "Something went wrong. Nothing was lost."
    const val notThisFolder = "That folder isn't this sync folder. Nothing was changed. Choose the folder again."

    /** Test tag of the passphrase step drawn when a folder must be unlocked again (SPEC:R109). */
    const val unlockAgainTag = "syncFolders.unlockAgain"

    /** "Read 10:42, 3 changes": [at] is the time of day, or null when the caller gave no clock. */
    fun read(at: String?, changed: Int): String {
        val changes = when (changed) {
            0 -> "no changes"
            1 -> "1 change"
            else -> "$changed changes"
        }
        return "Read ${at ?: "just now"}, $changes"
    }

    fun waiting(lines: Int): String = "Waiting for $lines ${if (lines == 1) "line" else "lines"} from a device ahead in time"

    fun backupFailed(words: String): String = "Backup not written. $words"
}

/**
 * The time of day as the person reads it ("10:42"), for "Read 10:42, 3 changes". The app's caller provides it with
 * the system's own time format; without it the line says "just now".
 */
val LocalTimeNow = staticCompositionLocalOf<() -> String?> { { null } }

/**
 * Each joined sync folder on a card: its label, its state in words with an icon, its backup folder, and its actions
 * (SPEC:R16, SPEC:R22). A folder that can't be reached leads with that, and its action becomes choosing it again
 * (SPEC:R16). When reading a folder finds its passphrase changed on another device, first run's passphrase step is
 * drawn in the screen's place, once (SPEC:R109); leaving it reads the folder again.
 */
@Composable
fun SyncFolders(gate: Gate) {
    // Kept while Sync folders is on the stack, not only while drawn: a backup folder picked while the lock closed is
    // answered to it after the unlock (SPEC:R11, SPEC:R22).
    val holder = gate.held(Screen.SyncFolders) { SyncFoldersHolder(gate) }
    holder.now = LocalTimeNow.current
    LaunchedEffect(holder) { holder.load() }
    // A new picker (the activity made again): one left open with the old activity may never answer.
    LaunchedEffect(holder, gate.picker) { holder.pickerIs(gate.picker) }

    val unlocking = holder.unlocking
    if (unlocking != null) {
        Column(Modifier.fillMaxSize().background(MedicAllTheme.colours.ground)) {
            Band(SyncFoldersText.title, profileName = null, onBack = { holder.leaveUnlock() }, onSettings = null)
            Box(Modifier.weight(1f).fillMaxWidth().testTag(SyncFoldersText.unlockAgainTag)) {
                PassphraseStep(gate, unlocking, onDone = { holder.unlocked(unlocking) })
            }
        }
        return
    }

    SettingsScreen(gate, SyncFoldersText.title) {
        for (folder in holder.folders) FolderCard(gate, holder, folder)
        Column(Modifier.padding(horizontal = Space.screenMargin)) {
            SecondaryButton(SyncFoldersText.join) { gate.pushFrom(Screen.SyncFolders, Screen.JoinFolder) }
        }
    }
}

@Composable
private fun FolderCard(gate: Gate, holder: SyncFoldersHolder, folder: FolderView) {
    val c = MedicAllTheme.colours
    val note = holder.notes[folder.id]
    Column(
        Modifier.padding(horizontal = Space.screenMargin).fillMaxWidth()
            .background(c.card, MedicAllShapes.medium).padding(Space.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Space.steps(3)),
    ) {
        if (!folder.reachable || note == FolderNote.Unreachable || note == FolderNote.NotThisFolder) {
            // Not a live region: it is the folder's standing state, read with the card, not announced on every visit.
            IconLine(MedicAllIcons.Phosphor.Info, SyncFoldersText.unreachable, c.text)
            Text(folder.label, style = MedicAllTheme.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
            when (note) {
                FolderNote.NotThisFolder -> IconLine(MedicAllIcons.Phosphor.Info, SyncFoldersText.notThisFolder, c.error, live = true)
                FolderNote.CheckFailed -> IconLine(MedicAllIcons.Phosphor.Info, SyncFoldersText.somethingWentWrong, c.error, live = true)
                else -> Unit
            }
            // The same folder picked again, not a join (SPEC:R16): it needs the activity's picker.
            PrimaryButton(SyncFoldersText.chooseAgain, enabled = gate.picker != null && !holder.busy && !holder.picking) {
                holder.chooseAgain(folder)
            }
            return@Column
        }
        Text(folder.label, style = MedicAllTheme.type.heading, color = c.text, modifier = Modifier.semantics { heading() })
        when (note) {
            is FolderNote.Read -> {
                IconLine(MedicAllIcons.Phosphor.Check, SyncFoldersText.read(note.at, note.changed), c.text, live = true)
                if (note.waiting > 0) IconLine(MedicAllIcons.Phosphor.Clock, SyncFoldersText.waiting(note.waiting), c.text)
            }
            FolderNote.CheckFailed -> IconLine(MedicAllIcons.Phosphor.Info, SyncFoldersText.checkFailed, c.error, live = true)
            FolderNote.NeedsPassphrase -> IconLine(MedicAllIcons.Phosphor.Key, SyncFoldersText.needsPassphrase, c.text, live = true)
            FolderNote.Unreachable, null -> IconLine(MedicAllIcons.Phosphor.Clock, SyncFoldersText.notChecked, c.mutedText)
        }
        IconLine(
            MedicAllIcons.Phosphor.Folder,
            if (folder.backupChosen) SyncFoldersText.backupChosen else SyncFoldersText.noBackup,
            c.text,
        )
        when (val b = holder.backupNotes[folder.id]) {
            BackupNote.Written -> IconLine(MedicAllIcons.Phosphor.Check, SyncFoldersText.backupWritten, c.text, live = true)
            is BackupNote.Failed -> IconLine(MedicAllIcons.Phosphor.Info, SyncFoldersText.backupFailed(b.words), c.error, live = true)
            null -> Unit
        }
        PrimaryButton(SyncFoldersText.checkNow, enabled = !holder.busy) { holder.check(folder) }
        // Choosing a folder needs the activity's picker: hidden while none is attached.
        val picker = gate.picker
        if (picker != null) {
            SecondaryButton(SyncFoldersText.chooseBackup, enabled = !holder.busy && !holder.picking) { holder.chooseBackup(folder) }
        }
        SecondaryButton(SyncFoldersText.backUpNow, enabled = folder.backupChosen && !holder.busy) { holder.backUpNow(folder) }
    }
}

/** What the last action on a folder found, until the screen is left. */
internal sealed interface FolderNote {
    /** Read at [at] (time of day, or null): [changed] lines taken in, [waiting] held for a device ahead in time. */
    data class Read(val at: String?, val changed: Int, val waiting: Int) : FolderNote

    data object Unreachable : FolderNote

    /** The passphrase step was left before the folder opened (SPEC:R109). */
    data object NeedsPassphrase : FolderNote

    /** The device failed while reading: words, not a crash. */
    data object CheckFailed : FolderNote

    /** The folder picked again was not this sync folder (SPEC:R16): nothing changed. */
    data object NotThisFolder : FolderNote
}

internal sealed interface BackupNote {
    data object Written : BackupNote

    data class Failed(val words: String) : BackupNote
}

/**
 * Sync folders' state: the folders as the device last gave them, what each action found, and the folder whose
 * passphrase is asked again. Device calls run on the gate's IO dispatcher; a call that fails gives words, never a
 * crash. After a folder is read or its backup folder chosen, the gate refreshes (the profiles may have changed).
 *
 * Kept by [Gate.held] while Sync folders is on the stack, so the lock (which takes the screen out of composition) does
 * not end it; its work stops when the screen leaves the stack ([ended]). Its state is written on the gate's UI
 * dispatcher ([Gate.ui]), as the screen reads it; only the device calls move to IO.
 */
internal class SyncFoldersHolder(private val gate: Gate) : Held {
    private val scope = CoroutineScope(SupervisorJob() + gate.ui)

    /** The time of day, as the screen's caller gives it ([LocalTimeNow]); set by each composition. */
    @Volatile
    var now: () -> String? = { null }

    override fun ended() {
        scope.cancel()
    }

    var folders: List<FolderView> by mutableStateOf(emptyList())
        private set
    val notes = mutableStateMapOf<String, FolderNote>()
    val backupNotes = mutableStateMapOf<String, BackupNote>()

    /** The folder whose passphrase step is drawn (SPEC:R109), or null. */
    var unlocking: FolderView? by mutableStateOf(null)
        private set

    /** An action is running: the actions wait for it. */
    var busy: Boolean by mutableStateOf(false)
        private set

    suspend fun load() {
        device { folders() }.onSuccess { folders = it }
    }

    fun check(folder: FolderView) = act {
        read(folder)
        load()
        gate.refresh()
    }

    /** Reads [folder] now and notes what that found. */
    private suspend fun read(folder: FolderView) {
        when (val found = device { checkFolder(folder.id) }.getOrNull()) {
            null -> notes[folder.id] = FolderNote.CheckFailed
            is FolderCheck.Read -> notes[folder.id] = FolderNote.Read(now(), found.changed, found.waiting)
            FolderCheck.Unreachable -> notes[folder.id] = FolderNote.Unreachable
            FolderCheck.UnlockAgain -> {
                notes.remove(folder.id)
                unlocking = folder
            }
        }
    }

    /**
     * "Choose folder again" on a folder that can't be reached (SPEC:R16): the folder picked is the same sync folder at a
     * new grant, not a new one to join. When the device takes it, the folder is read at once; a tree that is not this
     * folder changes nothing and says so.
     */
    fun chooseAgain(folder: FolderView) {
        val picker = gate.picker ?: return
        if (picking || busy) return
        picking = true
        picker.pick { uri ->
            picking = false
            if (uri != null) {
                act {
                    when (val r = device { regrantFolder(folder.id, uri) }.getOrNull()) {
                        null -> notes[folder.id] = FolderNote.CheckFailed
                        is Opening.Refused -> notes[folder.id] = FolderNote.NotThisFolder
                        Opening.Ready -> {
                            notes.remove(folder.id)
                            read(folder)
                        }
                    }
                    load()
                    gate.refresh()
                }
            }
        }
    }

    /**
     * Leaves the passphrase step without reading the folder again, so Back always gets out even while the passphrase
     * is still unknown; the card says the passphrase is still asked for, and "Check folder now" tries again.
     */
    fun leaveUnlock() {
        val folder = unlocking ?: return
        unlocking = null
        notes[folder.id] = FolderNote.NeedsPassphrase
    }

    /** The folder picker is open: "Choose backup folder" waits, so a second picker never opens over the first. */
    var picking: Boolean by mutableStateOf(false)
        private set

    private var lastPicker: FolderPicker? = null

    /**
     * See [picking]: a new picker (the activity made again) frees "Choose backup folder" from one that may never answer.
     * The same picker drawn again (after the lock) is no change: its answer is still on its way.
     */
    fun pickerIs(picker: FolderPicker?) {
        if (picker === lastPicker) return
        lastPicker = picker
        picking = false
    }

    /**
     * The passphrase step opened [folder] (SPEC:R109): back to the list, and the folder is read at once. Called on the
     * gate's IO dispatcher ([PassphraseStep]'s `onDone`): its state changes are made on the holder's UI scope.
     */
    fun unlocked(folder: FolderView) {
        // Called on IO: the state it changes is written on the UI dispatcher.
        scope.launch {
            if (unlocking?.id != folder.id) return@launch
            unlocking = null
            notes.remove(folder.id)
            check(folder)
        }
    }

    fun chooseBackup(folder: FolderView) {
        val picker = gate.picker ?: return
        if (picking || busy) return
        picking = true
        picker.pick { uri ->
            picking = false
            if (uri != null) {
                act {
                    device { setBackupFolder(folder.id, uri) }
                        .onSuccess { backupNotes.remove(folder.id) }
                        .onFailure { backupNotes[folder.id] = BackupNote.Failed(SyncFoldersText.somethingWentWrong) }
                    load()
                    gate.refresh()
                }
            }
        }
    }

    fun backUpNow(folder: FolderView) = act {
        backupNotes[folder.id] = device { backUpNow(folder.id) }.fold(
            onSuccess = { words -> if (words == null) BackupNote.Written else BackupNote.Failed(words) },
            onFailure = { BackupNote.Failed(SyncFoldersText.somethingWentWrong) },
        )
    }

    /** Runs [action] unless another is running. */
    private fun act(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } finally {
                busy = false
            }
        }
    }

    /** [call] on the device, on the gate's IO dispatcher; a device error is a failure, cancellation passes through. */
    private suspend fun <T> device(call: suspend DevicePort.() -> T): Result<T> = try {
        Result.success(withContext(gate.io) { gate.device.call() })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
