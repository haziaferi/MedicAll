package com.hazia.medicall

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.data.MedicAllCore
import com.hazia.medicall.data.Module
import com.hazia.medicall.data.Opened
import com.hazia.medicall.data.PROFILE
import com.hazia.medicall.data.backup.BackupResult
import com.hazia.medicall.data.device.JoinedFolder
import com.hazia.medicall.ui.app.DevicePort
import com.hazia.medicall.ui.app.FolderCheck
import com.hazia.medicall.ui.app.FolderView
import com.hazia.medicall.ui.app.ModuleView
import com.hazia.medicall.ui.app.Opening
import com.hazia.medicall.ui.app.ProfileRef
import com.hazia.medicall.ui.app.ProfileView

/**
 * The screens' [DevicePort] over the phone's [AndroidDevice]: it maps the data layer's types to the screens' ones
 * ([Opened] to [Opening], [Module] to [ModuleView], a sync's report to [FolderCheck]) and asks [SafTree.reachable]
 * whether a folder can be reached. Blocking, as the device: the gate calls it on its IO dispatcher.
 */
class DeviceAdapter(private val device: AndroidDevice, context: Context) : DevicePort {
    private val app = context.applicationContext
    private val phone get() = device.device

    override val lock: AppLock get() = phone.lock

    /** Clears what a crash left (folders no longer joined), then opens every folder with its kept passphrase. */
    override suspend fun start(): List<FolderView> {
        device.sweepOrphans()
        device.openAll()
        return folders()
    }

    override fun folders(): List<FolderView> = phone.folders().map { f ->
        FolderView(f.id, f.label, open = phone.core(f.id) != null, reachable = reachable(f), backupChosen = f.backupUri != null)
    }

    /** Only with [create] may a folder with no key file get one (SPEC:R109): passed on as given, never defaulted. */
    override suspend fun join(label: String, folderUri: String, passphrase: CharArray, create: Boolean): Opening =
        phone.join(label, folderUri, passphrase, create).opening()

    /** Kept in the device's sealed settings, so an unfinished first run resumes after a restart (SPEC:R110). */
    override fun firstRunPending(): Boolean = phone.firstRunPending()

    override suspend fun setFirstRunPending(on: Boolean) = phone.setFirstRunPending(on)

    override suspend fun reopen(folderId: String, passphrase: CharArray): Opening = phone.reopen(folderId, passphrase).opening()

    /**
     * Opens folder [folderId] at [uri] with the passphrase its vault keeps (SPEC:R16). Once that works, the old URI's
     * grant is released; when it is refused, the grant the picker took for [uri] is. Either only when no folder and no
     * backup folder uses that URI, so a grant still in use is never given up.
     */
    override suspend fun regrantFolder(folderId: String, uri: String): Opening {
        val old = folder(folderId).folderUri
        val kept = checkNotNull(KeyVault.forFolder(app, folderId).loadPassphrase()) { "no passphrase is kept for this folder" }
        val opened = try {
            phone.regrant(folderId, uri, kept)
        } finally {
            kept.fill(' ')
        }
        releaseUnused(if (opened is Opened.Ready) old else uri)
        return opened.opening()
    }

    private fun releaseUnused(uri: String) {
        if (phone.folders().any { it.folderUri == uri || it.backupUri == uri }) return
        runCatching {
            app.contentResolver.releasePersistableUriPermission(
                Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    override suspend fun profiles(): List<ProfileView> = phone.profiles().filter { (_, p) -> p.removedAt == null }.map { (f, p) ->
        val core = core(f.id)
        ProfileView(
            ProfileRef(f.id, p.id), p.name, p.birthDate, p.modules.map { ModuleView.valueOf(it.name) }.toSet(),
            shown = core.shownHere(p.id), remindersHere = core.remindersHere(p.id), palette = core.paletteHere(p.id),
        )
    }

    override suspend fun addProfile(folderId: String, name: String, birthDate: String?): String =
        core(folderId).addProfile(name, birthDate = birthDate)

    override suspend fun rename(ref: ProfileRef, name: String) = core(ref.folderId).rename(ref.profileId, name)

    override suspend fun setBirthDate(ref: ProfileRef, date: String?) = core(ref.folderId).setBirthDate(ref.profileId, date)

    override suspend fun setModule(ref: ProfileRef, module: ModuleView, on: Boolean) =
        core(ref.folderId).setModule(ref.profileId, Module.valueOf(module.name), on)

    override suspend fun setShownHere(ref: ProfileRef, on: Boolean) = core(ref.folderId).setShownHere(ref.profileId, on)

    override suspend fun setRemindersHere(ref: ProfileRef, on: Boolean) = core(ref.folderId).setRemindersHere(ref.profileId, on)

    override suspend fun setPaletteHere(ref: ProfileRef, palette: Palette) = core(ref.folderId).setPaletteHere(ref.profileId, palette)

    override suspend fun moveToBin(ref: ProfileRef) = core(ref.folderId).remove(PROFILE, ref.profileId)

    /**
     * Syncs folder [folderId] now. When the sync says the key folder moved on (SPEC:R109), the folder opens again with
     * its kept passphrase, as the harness does, and is read once more with the new core, which reads the lines the old
     * one held back under the new key; only when none is kept, or it is refused, is the passphrase asked for.
     */
    override suspend fun checkFolder(folderId: String): FolderCheck {
        val f = folder(folderId)
        if (!reachable(f)) return FolderCheck.Unreachable
        val core = phone.core(folderId) ?: return FolderCheck.UnlockAgain
        val report = core.syncNow()
        if (!report.unlockAgain) return FolderCheck.Read(changed = report.imported.changed, waiting = report.imported.waiting)
        val kept = KeyVault.forFolder(app, folderId).loadPassphrase() ?: return FolderCheck.UnlockAgain
        val opened = try {
            phone.reopen(folderId, kept)
        } finally {
            kept.fill(' ')
        }
        if (opened !is Opened.Ready) return FolderCheck.UnlockAgain
        val again = opened.core.syncNow()
        return FolderCheck.Read(changed = report.imported.changed + again.imported.changed, waiting = again.imported.waiting)
    }

    override suspend fun setBackupFolder(folderId: String, uri: String) = device.setBackup(folderId, Uri.parse(uri))

    override suspend fun backUpNow(folderId: String): String? {
        val target = device.backupTarget(folderId) ?: return NO_BACKUP_FOLDER
        return when (val r = core(folderId).backUp(target)) {
            is BackupResult.Written -> null
            is BackupResult.Failed -> r.reason
        }
    }

    override fun removeForgottenPin(passphrase: CharArray): Verdict = phone.removeForgottenPin(passphrase)

    override fun look(): DeviceLook = phone.look()

    private fun folder(id: String): JoinedFolder = requireNotNull(phone.folders().firstOrNull { it.id == id }) { "no joined folder $id" }

    private fun core(folderId: String): MedicAllCore = checkNotNull(phone.core(folderId)) { "The folder is not open." }

    private fun reachable(f: JoinedFolder): Boolean = SafTree(app, Uri.parse(f.folderUri)).reachable()

    private fun Opened.opening(): Opening = when (this) {
        is Opened.Ready -> Opening.Ready
        is Opened.Refused -> Opening.Refused(reason)
    }

    private companion object {
        const val NO_BACKUP_FOLDER = "No backup folder is chosen."
    }
}
