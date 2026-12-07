package com.hazia.medicall.data.device

import com.hazia.medicall.core.crypto.KeyFolder
import com.hazia.medicall.core.crypto.Unlock
import com.hazia.medicall.core.lock.AppLock
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.data.MedicAllDatabase
import com.hazia.medicall.data.Opened
import com.hazia.medicall.data.backup.BackupResult
import com.hazia.medicall.data.backup.DirectoryBackupTarget
import com.hazia.medicall.data.backup.SevenZip
import com.hazia.medicall.data.backup.read
import com.hazia.medicall.data.blob.DirectoryBlobStore
import com.hazia.medicall.data.openMedicAllDatabase
import com.hazia.medicall.data.sync.DirectorySyncFolder
import com.hazia.medicall.data.sync.FolderLayout
import com.hazia.medicall.data.sync.SyncFolder
import com.hazia.medicall.data.sync.completeLines
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.ZoneOffset
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Several sync folders on one device (SPEC:R110, SPEC:R109, SPEC:R22) and the app lock beside them (SPEC:R11). Every value is invented. */
class MedicAllDeviceTest {

    @get:Rule val tmp = TemporaryFolder()

    private val opened = mutableListOf<MedicAllDatabase>()
    @After fun close() = opened.forEach { it.close() }

    private val passA = "invented-folder-a-passphrase"
    private val passB = "invented-folder-b-passphrase"
    private val folderA by lazy { tmp.newFolder("sync-a").toPath() }
    private val folderB by lazy { tmp.newFolder("sync-b").toPath() }
    private var elapsed = 5_000_000L

    /** One device: its own settings file and databases; folders are joined by their path as the URI. */
    private inner class Phone(val name: String) {
        val dir: File = tmp.newFolder(name)
        val settings = MemorySealedFile()
        val leftAside = mutableListOf<String>()
        private val databases = mutableMapOf<String, MedicAllDatabase>()

        fun device(): MedicAllDevice {
            val registry = FolderRegistry(settings)
            val lock = AppLock(registry.lock(), { elapsed }, registry::saveLock)
            return MedicAllDevice(registry, ::open, lock, { f -> syncFolder(f) }) { f ->
                // As a shell does: the database closes first, then its file is moved aside.
                databases.remove(f.id)?.close()
                val db = File(dir, f.databaseName)
                assertTrue(db.renameTo(File(dir, f.databaseName + ".left")))
                leftAside += f.id
            }
        }

        /** Folders whose open throws, as a revoked grant would. */
        val broken = mutableSetOf<String>()

        /** Folders already open whose every read now throws, as when their grant is revoked under them. */
        val revoked = mutableSetOf<String>()

        private inner class Revocable(val label: String, val inner: SyncFolder) : SyncFolder by inner {
            override fun read(path: String): ByteArray? {
                if (label in revoked) throw java.io.IOException("the grant of $label was revoked")
                return inner.read(path)
            }
        }

        fun syncFolder(f: JoinedFolder): SyncFolder {
            check(f.label !in broken) { "the grant of ${f.label} was revoked" }
            return Revocable(f.label, DirectorySyncFolder(Paths.get(f.folderUri)))
        }

        /** Databases open now, by folder id: none is left open by an open that was not Ready. */
        val openNow: Set<String> get() = databases.keys

        private suspend fun open(f: JoinedFolder, passphrase: CharArray, create: Boolean): Opened {
            check(f.label !in broken) { "the grant of ${f.label} was revoked" }
            // As a shell does: a folder opened again keeps its database open and builds a new core over it.
            val existing = databases[f.id]
            val db = existing ?: openMedicAllDatabase(File(dir, f.databaseName)).database.also { opened += it }
            val work = File(dir, f.id)
            val result = com.hazia.medicall.data.MedicAllCore.open(
                db, syncFolder(f), name, passphrase,
                DirectoryBlobStore(work.toPath().resolve("blobs")), File(work, "work"), System::currentTimeMillis, ZoneOffset.UTC,
                create = create,
            )
            if (existing == null) {
                if (result is Opened.Ready) databases[f.id] = db else db.close()
            }
            return result
        }
    }

    private fun snapshot(vararg roots: Path): Map<String, List<Byte>> = roots.flatMap { root ->
        Files.walk(root).use { s -> s.filter { it.isRegularFile() }.toList() }.map { it.toString() to it.readBytes().toList() }
    }.toMap()

    // SPEC:R109 SPEC:R110 a folder joined as one in use never gets a key from a passphrase typed once: with no key file
    // (its data not synced here yet, or the wrong folder) the join is refused and nothing is written or remembered.
    // That is the default: a caller that does not say create never makes a key.
    @Test
    fun joiningAFolderInUseNeverMakesItsKey_SPEC_R109() = runBlocking {
        val phone = Phone("phone-1")
        val one = phone.device()
        val before = snapshot(folderA)
        val refused = assertIs<Opened.Refused>(one.join("Folder A", folderA.toString(), passA.toCharArray()))
        assertEquals(Unlock.NoKeyFile, refused.reason)
        assertNull(DirectorySyncFolder(folderA).read("keys/keyinfo.json"), "no key file was made")
        assertEquals(before, snapshot(folderA), "nothing was written to the folder")
        assertTrue(one.folders().isEmpty(), "the folder is not remembered")
        assertTrue(phone.openNow.isEmpty(), "no database stays open")

        // Made as a new folder, its key exists; joined from another device as one in use, it opens.
        assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true))
        val two = Phone("phone-2").device()
        assertIs<Opened.Ready>(two.join("Folder A", folderA.toString(), passA.toCharArray(), create = false))
        Unit
    }

    @Test
    fun aDeviceInOnlyFolderBHoldsNothingOfFolderA_SPEC_R110() = runBlocking {
        val one = Phone("phone-1").device()
        val a = assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true))
        val b = assertIs<Opened.Ready>(one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true))
        val idA = a.core.addProfile("Profile A")
        val idB = b.core.addProfile("Profile B")
        a.core.syncNow(); b.core.syncNow()
        assertEquals(setOf("Profile A", "Profile B"), one.profiles().map { it.second.name }.toSet())

        val two = Phone("phone-2").device()
        val onlyB = assertIs<Opened.Ready>(two.join("Folder B", folderB.toString(), passB.toCharArray(), create = true))
        onlyB.core.syncNow()
        assertEquals(listOf(idB), two.profiles().map { it.second.id })

        // No line of folder B, opened with B's key, names Profile A.
        val cipher = assertIs<Unlock.Unlocked>(KeyFolder(DirectorySyncFolder(folderB)).unlock(passB.toCharArray())).cipher
        var lines = 0
        Files.walk(folderB.resolve(FolderLayout.DEVICES)).use { s -> s.filter { it.isRegularFile() }.toList() }.forEach { f ->
            for (line in completeLines(f.readBytes(), 0)) {
                val text = assertNotNull(cipher.open(line.text)).decodeToString()
                assertFalse(idA in text, "folder B holds a line naming Profile A")
                lines++
            }
        }
        assertTrue(lines > 0)
    }

    @Test
    fun eachFolderHasItsOwnPassphrase_SPEC_R109() = runBlocking {
        val one = Phone("phone-1").device()
        val a = assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true))
        assertIs<Opened.Ready>(one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true))
        assertFalse(a.core.passphraseOpens(passB.toCharArray()))
        assertTrue(a.core.passphraseOpens(passA.toCharArray()))

        val phone2 = Phone("phone-2")
        val two = phone2.device()
        assertIs<Opened.Refused>(two.join("Folder A", folderA.toString(), passB.toCharArray(), create = true))
        assertTrue(phone2.openNow.isEmpty())
        assertTrue(two.folders().isEmpty())
        assertTrue(FolderRegistry(phone2.settings).folders().isEmpty())
        assertFailsWith<IllegalStateException> { one.join("Folder A again", folderA.toString(), passA.toCharArray(), create = true) }
        Unit
    }

    @Test
    fun eachFolderBacksUpApart_SPEC_R22() = runBlocking {
        val one = Phone("phone-1").device()
        val a = assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true))
        val b = assertIs<Opened.Ready>(one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true))
        a.core.addProfile("Profile A")
        val idB = b.core.addProfile("Profile B")
        val backupA = tmp.newFolder("backup-a").toPath()
        assertIs<BackupResult.Written>(a.core.backUp(DirectoryBackupTarget(backupA)))
        val archive = Files.list(backupA).use { s -> s.toList().single { it.toString().endsWith(".7z") } }.toFile()
        assertNull(SevenZip.list(archive, passB.toCharArray()))
        val names = assertNotNull(SevenZip.list(archive, passA.toCharArray()))
        for (n in names) assertFalse(idB in (SevenZip.read(archive, passA.toCharArray(), n)?.decodeToString().orEmpty()), n)
    }

    @Test
    fun changingThePinTouchesNoFolderOrBackup_SPEC_R11() = runBlocking {
        val one = Phone("phone-1").device()
        val a = assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true))
        val b = assertIs<Opened.Ready>(one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true))
        a.core.addProfile("Profile A"); b.core.addProfile("Profile B")
        a.core.syncNow(); b.core.syncNow()
        val backupA = tmp.newFolder("backup-a").toPath()
        val backupB = tmp.newFolder("backup-b").toPath()
        a.core.backUp(DirectoryBackupTarget(backupA)); b.core.backUp(DirectoryBackupTarget(backupB))
        val before = snapshot(folderA, folderB, backupA, backupB)

        one.lock.setPin("2468".toCharArray())
        assertEquals(Verdict.Ok, one.lock.changePin("2468".toCharArray(), "1357".toCharArray()))
        assertEquals(Verdict.Ok, one.lock.turnOff("1357".toCharArray()))
        a.core.syncNow(); b.core.syncNow()

        assertEquals(before, snapshot(folderA, folderB, backupA, backupB))
    }

    @Test
    fun aForgottenPinGoesWithThePassphrase_SPEC_R11() = runBlocking {
        val phone = Phone("phone-1")
        val one = phone.device()
        one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true)
        one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true)
        one.lock.setPin("2468".toCharArray())
        assertEquals(Verdict.Wrong(4), one.removeForgottenPin("not-the-passphrase-at-all".toCharArray()))
        assertTrue(one.lock.isOn)
        assertEquals(Verdict.Ok, one.removeForgottenPin(passB.toCharArray()))
        assertFalse(one.lock.isOn)
        assertFalse(FolderRegistry(phone.settings).lock().pinHash != null)
    }

    @Test
    fun withNoFolderJoinedAForgottenPinNeedsNoPassphrase_SPEC_R11() = runBlocking {
        // A settings file that opens but does not read (a downgrade, say): the lock stays closed and no folder is
        // known. Nothing is there to guard, and no passphrase could be checked, so Forgot PIN must not dead-end.
        val phone = Phone("phone-1")
        phone.settings.bytes = """{"v":2,"folders":[]}""".encodeToByteArray()
        val one = phone.device()
        assertTrue(one.lock.isLocked)
        assertEquals(Verdict.Ok, one.removeForgottenPin("anything-typed-at-all".toCharArray()))
        assertFalse(one.lock.isOn)
        assertFalse(one.lock.isLocked)
    }

    @Test
    fun aShutFolderStillTakesAForgottenPin_SPEC_R11() = runBlocking {
        val phone = Phone("phone-1")
        val first = phone.device()
        first.join("Folder A", folderA.toString(), passA.toCharArray(), create = true)
        first.join("Folder B", folderB.toString(), passB.toCharArray(), create = true)
        first.lock.setPin("2468".toCharArray())
        // After a restart no folder opened (the key store not answering, say): the PIN is forgotten.
        val again = phone.device()
        assertTrue(again.lock.isLocked)
        assertNull(again.core(again.folders().first().id))
        assertEquals(Verdict.Wrong(4), again.removeForgottenPin("not-the-passphrase-at-all".toCharArray()))
        assertEquals(Verdict.Ok, again.removeForgottenPin(passA.toCharArray()))
        assertFalse(again.lock.isOn)
    }

    @Test
    fun aFolderThatCannotBeReadDoesNotStopAForgottenPin_SPEC_R11() = runBlocking {
        val phone = Phone("phone-1")
        val one = phone.device()
        one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true)
        one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true)
        one.lock.setPin("2468".toCharArray())
        // Folder A's grant is revoked under it: checking its key file throws.
        phone.revoked += "Folder A"
        // A wrong passphrase is counted, not thrown; the passphrase of the readable folder still opens.
        assertEquals(Verdict.Wrong(4), one.removeForgottenPin("not-the-passphrase-at-all".toCharArray()))
        assertEquals(Verdict.Ok, one.removeForgottenPin(passB.toCharArray()))
        assertFalse(one.lock.isOn)
    }

    @Test
    fun leavingAFolderKeepsItsDatabase_SPEC_R10() = runBlocking {
        val phone = Phone("phone-1")
        val one = phone.device()
        val a = assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true))
        one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true)
        val idA = one.folders().first().id
        a.core.addProfile("Profile A")
        one.leave(idA)
        assertEquals(listOf("Folder B"), one.folders().map { it.label })
        assertNull(one.core(idA))
        assertEquals(listOf(idA), phone.leftAside)
        assertTrue(File(phone.dir, "medicall-$idA.db.left").isFile)
        assertFailsWith<IllegalStateException> { a.core.backUp(DirectoryBackupTarget(tmp.newFolder("late").toPath())) }
        Unit
    }

    @Test
    fun aFolderOpensAgainWithThePassphraseOfNow_SPEC_R109() = runBlocking {
        val one = Phone("phone-1").device()
        val first = assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true)).core
        val id = one.folders().single().id
        val profile = first.addProfile("Profile A")

        // A wrong passphrase leaves the open core as it is.
        assertIs<Opened.Refused>(one.reopen(id, passB.toCharArray()))
        assertTrue(one.core(id) === first)

        val second = assertIs<Opened.Ready>(one.reopen(id, passA.toCharArray())).core
        assertTrue(one.core(id) === second)
        assertEquals(listOf(profile), second.profiles().map { it.id })
        assertFailsWith<IllegalStateException> { first.backUp(DirectoryBackupTarget(tmp.newFolder("old").toPath())) }
        assertFailsWith<IllegalArgumentException> { one.reopen("no-such-folder", passA.toCharArray()) }
        Unit
    }

    @Test
    fun everyFolderOpensAgainAfterARestart_SPEC_R110() = runBlocking {
        val phone = Phone("phone-1")
        val one = phone.device()
        assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true)).core.addProfile("Profile A")
        assertIs<Opened.Ready>(one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true)).core.addProfile("Profile B")

        val again = phone.device()
        val result = again.openAll { f -> (if (f.label == "Folder A") passA else passB).toCharArray() }
        assertTrue(result.values.all { it.getOrNull() is Opened.Ready })
        assertEquals(setOf("Profile A", "Profile B"), again.profiles().map { it.second.name }.toSet())
        assertEquals(listOf("Folder A", "Folder B"), again.profiles().map { it.first.label }.sorted())

        // A folder whose passphrase is not at hand stays shut, and the others open.
        val third = phone.device()
        val some = third.openAll { f -> if (f.label == "Folder B") passB.toCharArray() else null }
        assertEquals(1, some.size)
        assertEquals(listOf("Profile B"), third.profiles().map { it.second.name })
    }

    @Test
    fun oneFailingFolderDoesNotStopTheOthers_SPEC_R110() = runBlocking {
        val phone = Phone("phone-1")
        val one = phone.device()
        assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true))
        assertIs<Opened.Ready>(one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true)).core.addProfile("Profile B")

        phone.broken += "Folder A"
        val again = phone.device()
        val result = again.openAll { f -> (if (f.label == "Folder A") passA else passB).toCharArray() }
        val (idA, idB) = again.folders().map { it.id }
        assertTrue(result.getValue(idA).isFailure)
        assertIs<Opened.Ready>(result.getValue(idB).getOrThrow())
        assertEquals(listOf("Profile B"), again.profiles().map { it.second.name })
    }

    /** A copy of [from]'s files at a new place, as the same Syncthing folder reached by another URI. */
    private fun copyOf(from: Path, name: String): Path {
        val to = tmp.newFolder(name).toPath()
        Files.walk(from).use { s ->
            s.forEach { p -> val t = to.resolve(from.relativize(p).toString()); if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t) }
        }
        return to
    }

    // SPEC:R16 a folder whose grant was lost, picked again: the same folder (its id, database and records) at the URI
    // picked, opened with the passphrase the device keeps. Not a join: nothing new is remembered.
    @Test
    fun aFolderPickedAgainKeepsItsIdAndRecords_SPEC_R16() = runBlocking {
        val phone = Phone("phone-1")
        val one = phone.device()
        val core = assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true)).core
        val profile = core.addProfile("Profile A")
        val id = one.folders().single().id
        val moved = copyOf(folderA, "sync-a-moved")

        val again = assertIs<Opened.Ready>(one.regrant(id, moved.toString(), passA.toCharArray())).core
        assertEquals(listOf(JoinedFolder(id, "Folder A", moved.toString(), null, core.keyId)), one.folders())
        assertTrue(one.core(id) === again)
        assertEquals(listOf(profile), again.profiles().map { it.id })
        assertFailsWith<IllegalStateException> { core.backUp(DirectoryBackupTarget(tmp.newFolder("old").toPath())) }

        // Kept: a restart opens it at the URI picked.
        val restarted = phone.device()
        assertIs<Opened.Ready>(restarted.openAll { passA.toCharArray() }.getValue(id).getOrThrow())
        assertEquals(listOf("Profile A"), restarted.profiles().map { it.second.name })
    }

    // SPEC:R16 SPEC:R10 a folder shut at start (its grant lost) is picked again and opens, with its records.
    @Test
    fun aShutFolderPickedAgainOpens_SPEC_R16() = runBlocking {
        val phone = Phone("phone-1")
        assertIs<Opened.Ready>(phone.device().join("Folder A", folderA.toString(), passA.toCharArray(), create = true)).core.addProfile("Profile A")
        val shut = phone.device()
        val id = shut.folders().single().id
        assertNull(shut.core(id))

        assertIs<Opened.Ready>(shut.regrant(id, copyOf(folderA, "sync-a-moved").toString(), passA.toCharArray()))
        assertEquals(listOf("Profile A"), shut.profiles().map { it.second.name })
    }

    // SPEC:R16 SPEC:R10 a tree that is not this folder is refused, and nothing changes: another joined folder, a folder
    // whose key the kept passphrase does not open, or one with the same passphrase but a key of its own.
    @Test
    fun anotherFolderPickedAgainIsRefused_SPEC_R16() = runBlocking {
        val one = Phone("phone-1").device()
        val core = assertIs<Opened.Ready>(one.join("Folder A", folderA.toString(), passA.toCharArray(), create = true)).core
        assertIs<Opened.Ready>(one.join("Folder B", folderB.toString(), passB.toCharArray(), create = true))
        val before = one.folders()
        val id = before.first().id

        assertEquals(Unlock.WrongPassphrase, assertIs<Opened.Refused>(one.regrant(id, folderB.toString(), passA.toCharArray())).reason)
        val otherKey = tmp.newFolder("sync-c").toPath()
        assertIs<Opened.Refused>(one.regrant(id, otherKey.toString(), passA.toCharArray()))
        KeyFolder(DirectorySyncFolder(otherKey)).create(passA.toCharArray())
        assertEquals(Unlock.WrongPassphrase, assertIs<Opened.Refused>(one.regrant(id, otherKey.toString(), passA.toCharArray())).reason)

        assertEquals(before, one.folders())
        assertTrue(one.core(id) === core)
        assertFailsWith<IllegalArgumentException> { one.regrant("no-such-folder", folderA.toString(), passA.toCharArray()) }
        Unit
    }

    // SPEC:R16 SPEC:R10 the HIGH case: a folder shut at start has no open key chain to compare, and another folder made
    // with the same passphrase opens with it. The key id kept at the join tells them apart: refused, nothing written,
    // remembered or opened, and the other folder's files are left as they were.
    @Test
    fun aShutFolderIsNotTakenForAnotherWithItsPassphrase_SPEC_R16() = runBlocking {
        val phone = Phone("phone-1")
        assertIs<Opened.Ready>(phone.device().join("Folder A", folderA.toString(), passA.toCharArray(), create = true)).core.addProfile("Profile A")
        val other = Phone("phone-2").device()
        assertIs<Opened.Ready>(other.join("Folder X", folderB.toString(), passA.toCharArray(), create = true)).core.addProfile("Profile X")
        other.closeAll {}

        val shut = phone.device()
        val before = shut.folders()
        val id = before.single().id
        val files = snapshot(folderB)
        assertEquals(Unlock.WrongPassphrase, assertIs<Opened.Refused>(shut.regrant(id, folderB.toString(), passA.toCharArray())).reason)
        assertEquals(before, shut.folders())
        assertEquals(before, phone.device().folders(), "nothing written")
        assertNull(shut.core(id))
        assertTrue(shut.profiles().isEmpty())
        assertEquals(files, snapshot(folderB), "the other folder is left as it was")

        // The folder's own files, at a new place, still open.
        assertIs<Opened.Ready>(shut.regrant(id, copyOf(folderA, "sync-a-moved").toString(), passA.toCharArray()))
        assertEquals(listOf("Profile A"), shut.profiles().map { it.second.name })
    }

    // SPEC:R16 SPEC:R109 the folder's passphrase changed on another device while this one was shut: its new key file
    // still carries the key kept here, so it is the same folder, and the new key id is kept from then on.
    @Test
    fun aShutFolderPickedAgainAfterAPassphraseChangeOpens_SPEC_R16() = runBlocking {
        val phone = Phone("phone-1")
        val joined = assertIs<Opened.Ready>(phone.device().join("Folder A", folderA.toString(), passA.toCharArray(), create = true)).core
        val first = joined.keyId
        val moved = copyOf(folderA, "sync-a-moved")
        KeyFolder(DirectorySyncFolder(moved)).change(passA.toCharArray(), passB.toCharArray())

        val shut = phone.device()
        val id = shut.folders().single().id
        val again = assertIs<Opened.Ready>(shut.regrant(id, moved.toString(), passB.toCharArray())).core
        assertTrue(again.keyId != first)
        assertEquals(again.keyId, phone.device().folders().single().keyId)
    }

    // SPEC:R16 a folder joined before key ids were kept has none: it gets it at its next open. Until then, shut, it is
    // not guessed at: even its own files are refused.
    @Test
    fun aFolderJoinedBeforeKeyIdsGetsItsIdAtTheNextOpen_SPEC_R16() = runBlocking {
        val phone = Phone("phone-1")
        val core = assertIs<Opened.Ready>(phone.device().join("Folder A", folderA.toString(), passA.toCharArray(), create = true)).core
        val keyId = core.keyId
        val id = phone.device().folders().single().id
        // As a file written before the key id was kept.
        phone.settings.bytes = Regex(""","key":"[^"]*"""").replace(phone.settings.bytes!!.decodeToString(), "").encodeToByteArray()
        assertNull(phone.device().folders().single().keyId)

        val shut = phone.device()
        assertIs<Opened.Refused>(shut.regrant(id, copyOf(folderA, "sync-a-moved").toString(), passA.toCharArray()))
        assertNull(shut.core(id))

        val opened = phone.device()
        assertIs<Opened.Ready>(opened.openAll { passA.toCharArray() }.getValue(id).getOrThrow())
        assertEquals(keyId, opened.folders().single().keyId)
        assertEquals(keyId, phone.device().folders().single().keyId, "written down")
    }
}
