package com.hazia.medicall.data.device

import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.core.look.LightDark
import com.hazia.medicall.core.look.Palette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A sealed file held in memory, as the key store's file holds it on Android. */
internal class MemorySealedFile(var bytes: ByteArray? = null) : SealedFile {
    /** The copies [keepCopyAside] kept, oldest first. */
    val keptAside = mutableListOf<ByteArray>()

    /** When set, [write] throws before changing anything, as when the app dies or the key store fails. */
    var writeFails = false
    override fun read() = bytes?.copyOf()
    override fun write(bytes: ByteArray) {
        if (writeFails) throw IllegalStateException("the key store did not answer")
        this.bytes = bytes.copyOf()
    }
    override fun keepCopyAside() {
        bytes?.let { keptAside += it.copyOf() }
    }
}

/** The folders a device joins and its lock settings (SPEC:R110, SPEC:R11). Every value is invented. */
class FolderRegistryTest {

    @Test
    fun foldersAreKeptInOrder_SPEC_R110() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        val a = registry.add("Folder A", "content://tree/folder-a")
        val b = registry.add("Folder B", "content://tree/folder-b")
        assertEquals(listOf(a, b), registry.folders())
        registry.rename(b.id, "Folder B2")
        registry.setBackup(b.id, "content://tree/backup-b")
        registry.remove(a.id)

        val again = FolderRegistry(file).folders()
        assertEquals(listOf(JoinedFolder(b.id, "Folder B2", "content://tree/folder-b", "content://tree/backup-b")), again)
        assertEquals("medicall-${b.id}.db", again.single().databaseName)
    }

    @Test
    fun oneFolderUriIsJoinedOnce_SPEC_R110() {
        val registry = FolderRegistry(MemorySealedFile())
        registry.add("Folder A", "content://tree/folder-a")
        assertFailsWith<IllegalStateException> { registry.add("Folder A again", "content://tree/folder-a") }
        assertEquals(1, registry.folders().size)
    }

    @Test
    fun anUnknownFolderIsRefused_SPEC_R110() {
        val registry = FolderRegistry(MemorySealedFile())
        assertFailsWith<IllegalArgumentException> { registry.rename("no-such-id", "Folder X") }
        assertFailsWith<IllegalArgumentException> { registry.remove("no-such-id") }
    }

    @Test
    fun theLockIsKeptWithTheFolders_SPEC_R11() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        registry.add("Folder A", "content://tree/folder-a")
        val lock = LockState.OFF.copy(pinHash = "00ff", salt = "0102", timeoutMinutes = 5, wrongTries = 2, lastWrongAtElapsed = 77)
        registry.saveLock(lock)
        val again = FolderRegistry(file)
        assertEquals(lock, again.lock())
        assertEquals(1, again.folders().size)
    }

    @Test
    fun noSettingsMeansFirstRun_SPEC_R11() {
        val registry = FolderRegistry(MemorySealedFile(null))
        assertTrue(registry.folders().isEmpty())
        assertEquals(LockState.OFF, registry.lock())
    }

    @Test
    fun anUnreadableFileIsKeptAsideAndTheLockStaysClosed_SPEC_R11() {
        for (raw in listOf("not settings", "", """{"v":2,"folders":[]}""")) {
            val file = MemorySealedFile(raw.encodeToByteArray())
            val registry = FolderRegistry(file)
            assertTrue(registry.folders().isEmpty())
            assertEquals(LockState.UNREADABLE, registry.lock())
            registry.add("Folder A", "content://tree/folder-a")
            assertEquals(listOf(raw), file.keptAside.map { it.decodeToString() })
        }
    }

    @Test
    fun aBadFolderEntryKeepsTheOthersAndTheLock_SPEC_R110() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        registry.add("Folder A", "content://tree/folder-a")
        val b = registry.add("Folder B", "content://tree/folder-b")
        val lock = LockState.OFF.copy(pinHash = "00ff", salt = "0102")
        registry.saveLock(lock)
        val original = file.bytes!!.decodeToString()
        // Folder A's entry loses its address.
        file.bytes = original.replace(""""folder":"content://tree/folder-a",""", "").encodeToByteArray()

        val again = FolderRegistry(file)
        assertEquals(listOf(b), again.folders())
        assertEquals(lock, again.lock())
        assertEquals(1, file.keptAside.size)
    }

    // The app may close before anything is saved: the next start must not read as a first run with the lock off.
    @Test
    fun aSetAsideFileIsNeverReadAsAFirstRunNextTime_SPEC_R11() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        val a = registry.add("Folder A", "content://tree/folder-a")
        registry.saveLock(LockState.OFF.copy(pinHash = "00ff", salt = "0102"))
        registry.saveLook(DeviceLook(LightDark.DARK, Palette.MURANO))
        // The lock no longer reads (damaged, or written by a newer version).
        file.bytes = file.bytes!!.decodeToString().replace(""""tries":0""", """"tries":-1""").encodeToByteArray()

        assertEquals(LockState.UNREADABLE, FolderRegistry(file).lock())
        // Closed before any change: no save happened.
        val next = FolderRegistry(file)
        assertEquals(LockState.UNREADABLE, next.lock())
        assertEquals(listOf(a), next.folders())
        assertEquals(DeviceLook(LightDark.DARK, Palette.MURANO), next.look(), "the look is written back with the rest")
        val third = FolderRegistry(file)
        assertEquals(LockState.UNREADABLE, third.lock())
        assertEquals(1, file.keptAside.size, "what was written back reads whole and is not set aside again")
    }

    @Test
    fun aFileThatDoesNotOpenAsSettingsStaysClosedNextTime_SPEC_R11() {
        val file = MemorySealedFile("not settings".encodeToByteArray())
        FolderRegistry(file)
        val next = FolderRegistry(file)
        assertEquals(LockState.UNREADABLE, next.lock())
        assertTrue(next.folders().isEmpty())
        assertEquals(listOf("not settings"), file.keptAside.map { it.decodeToString() })
    }

    // Between keeping the copy and writing back, the app may die or the key store fail: the file must still be there.
    @Test
    fun aWriteThatFailsAfterTheCopyLeavesTheFileAndTheLockClosed_SPEC_R11() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        val a = registry.add("Folder A", "content://tree/folder-a")
        registry.saveLock(LockState.OFF.copy(pinHash = "00ff", salt = "0102"))
        val damaged = file.bytes!!.decodeToString().replace(""""tries":0""", """"tries":-1""")
        file.bytes = damaged.encodeToByteArray()

        file.writeFails = true
        assertFailsWith<IllegalStateException> { FolderRegistry(file) }
        assertEquals(damaged, file.bytes!!.decodeToString(), "the file stays in place")
        assertEquals(listOf(damaged), file.keptAside.map { it.decodeToString() })

        file.writeFails = false
        val next = FolderRegistry(file)
        assertEquals(LockState.UNREADABLE, next.lock())
        assertEquals(listOf(a), next.folders())
        assertEquals(listOf(damaged, damaged), file.keptAside.map { it.decodeToString() }, "a copy more, none lost")
        assertEquals(LockState.UNREADABLE, FolderRegistry(file).lock())
        assertEquals(2, file.keptAside.size, "what was written back reads whole")
    }

    @Test
    fun aBadFolderEntryIsNotLostNextTime_SPEC_R110() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        registry.add("Folder A", "content://tree/folder-a")
        val b = registry.add("Folder B", "content://tree/folder-b")
        val lock = LockState.OFF.copy(pinHash = "00ff", salt = "0102")
        registry.saveLock(lock)
        file.bytes = file.bytes!!.decodeToString().replace(""""folder":"content://tree/folder-a",""", "").encodeToByteArray()

        FolderRegistry(file)
        val next = FolderRegistry(file)
        assertEquals(listOf(b), next.folders())
        assertEquals(lock, next.lock())
        assertEquals(1, file.keptAside.size)
    }

    @Test
    fun theLookStartsOnAlbarelloFollowingTheSystem_SPEC_R114() {
        val registry = FolderRegistry(MemorySealedFile(null))
        assertEquals(DeviceLook(LightDark.SYSTEM, Palette.ALBARELLO), registry.look())
    }

    @Test
    fun theLookIsKeptWithTheFoldersAndTheLock_SPEC_R114() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        val folder = registry.add("Folder A", "content://tree/folder-a")
        val lock = LockState.OFF.copy(pinHash = "00ff", salt = "0102")
        registry.saveLock(lock)
        for (lightDark in LightDark.entries) for (palette in Palette.entries) {
            registry.saveLook(DeviceLook(lightDark, palette))
            val again = FolderRegistry(file)
            assertEquals(DeviceLook(lightDark, palette), again.look())
            assertEquals(listOf(folder), again.folders())
            assertEquals(lock, again.lock())
        }
        assertTrue(file.keptAside.isEmpty())
    }

    @Test
    fun aFileFromBeforeTheLookReadsWhole_SPEC_R114() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        registry.add("Folder A", "content://tree/folder-a")
        val withoutLook = Json.parseToJsonElement(file.bytes!!.decodeToString()).jsonObject.let { JsonObject(it - "look") }
        file.bytes = withoutLook.toString().encodeToByteArray()

        val again = FolderRegistry(file)
        assertEquals(DeviceLook.DEFAULT, again.look())
        assertEquals(1, again.folders().size)
        assertTrue(file.keptAside.isEmpty())
    }

    // SPEC:R110 first run left unfinished (the app closed after the folder was joined) is kept, so it resumes.
    @Test
    fun anUnfinishedFirstRunIsKept_SPEC_R110() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        assertEquals(false, registry.firstRunPending())
        registry.saveFirstRunPending(true)
        registry.add("Folder A", "content://tree/folder-a")
        val again = FolderRegistry(file)
        assertEquals(true, again.firstRunPending())
        assertEquals(1, again.folders().size)
        again.saveFirstRunPending(false)
        assertEquals(false, FolderRegistry(file).firstRunPending())

        // A file from before the flag reads whole, with first run finished.
        val withoutFlag = Json.parseToJsonElement(file.bytes!!.decodeToString()).jsonObject.let { JsonObject(it - "firstRunPending") }
        file.bytes = withoutFlag.toString().encodeToByteArray()
        assertEquals(false, FolderRegistry(file).firstRunPending())
        assertTrue(file.keptAside.isEmpty())
    }

    // SPEC:R16 each folder's key id is kept with it, written only when it changes; a file from before it reads whole.
    @Test
    fun aFoldersKeyIdIsKept_SPEC_R16() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        val a = registry.add("Folder A", "content://tree/folder-a", keyId = "invented-key-1")
        val b = registry.add("Folder B", "content://tree/folder-b")
        assertEquals(listOf(a, b), FolderRegistry(file).folders())
        assertEquals("invented-key-1", a.keyId)

        val written = file.bytes!!.decodeToString()
        registry.setKeyId(a.id, "invented-key-1")
        assertEquals(written, file.bytes!!.decodeToString(), "the same id writes nothing")
        registry.setKeyId(b.id, "invented-key-2")
        registry.moveTo(a.id, "content://tree/folder-a2", "invented-key-3")
        assertEquals(
            listOf(a.copy(folderUri = "content://tree/folder-a2", keyId = "invented-key-3"), b.copy(keyId = "invented-key-2")),
            FolderRegistry(file).folders(),
        )

        // A file from before the key id (no "key"), or one that does not read, keeps the folder with none.
        for (raw in listOf(
            Regex(""","key":"[^"]*"""").replace(file.bytes!!.decodeToString(), ""),
            file.bytes!!.decodeToString().replace(""""key":"invented-key-2"""", """"key":{"no":1}"""),
        )) {
            file.bytes = raw.encodeToByteArray()
            assertTrue(FolderRegistry(file).folders().any { it.keyId == null })
            assertEquals(2, FolderRegistry(file).folders().size)
        }
        assertTrue(file.keptAside.isEmpty())
    }

    @Test
    fun aLookThatDoesNotReadIsTheDefaultAndNeverSetsTheFileAside_SPEC_R114() {
        val file = MemorySealedFile()
        val registry = FolderRegistry(file)
        val folder = registry.add("Folder A", "content://tree/folder-a")
        val lock = LockState.OFF.copy(pinHash = "00ff", salt = "0102")
        registry.saveLock(lock)
        registry.saveLook(DeviceLook(LightDark.DARK, Palette.MURANO))
        val original = file.bytes!!.decodeToString()
        // A palette this version does not know, as a later version may write; then a look that is not an object.
        val cases = listOf(
            original.replace(""""palette":"murano"""", """"palette":"no-such-palette"""") to DeviceLook(LightDark.DARK, Palette.DEFAULT),
            original.replace(Regex(""""look":\{[^}]*\}"""), """"look":7""") to DeviceLook.DEFAULT,
        )
        for ((raw, expected) in cases) {
            file.bytes = raw.encodeToByteArray()
            assertEquals(expected, FolderRegistry(file).look())
            // The file stays where it is, so the next start still has the folder and the lock, not a first run.
            val next = FolderRegistry(file)
            assertEquals(listOf(folder), next.folders())
            assertEquals(lock, next.lock())
        }
        assertTrue(file.keptAside.isEmpty())
    }
}
