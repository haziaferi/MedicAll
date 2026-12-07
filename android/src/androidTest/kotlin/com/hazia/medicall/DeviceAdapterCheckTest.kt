package com.hazia.medicall

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hazia.medicall.core.crypto.KeyFolder
import com.hazia.medicall.data.MedicAllCore
import com.hazia.medicall.data.MedicAllDatabase
import com.hazia.medicall.data.Opened
import com.hazia.medicall.data.blob.DirectoryBlobStore
import com.hazia.medicall.data.openEncryptedDatabase
import com.hazia.medicall.data.sync.DirectorySyncFolder
import com.hazia.medicall.ui.app.FolderCheck
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * "Check folder now" after another device moved the folder's key on (SPEC:R109): the folder opens again with the kept
 * passphrase and is read with the new core in the same check, so what the other device wrote under the new key is read
 * at once, not at a second tap. Invented names and data only.
 */
@RunWith(AndroidJUnit4::class)
class DeviceAdapterCheckTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val run = UUID.randomUUID().toString()
    private val folder = StubTree(context)
    private val made = mutableListOf<AndroidDevice>()
    private val peerDb = "peer-$run.db"
    private val peerFiles = File(context.filesDir, "peer-$run")
    private var peer: MedicAllDatabase? = null

    private fun device() =
        AndroidDevice(context, KeyVault(context).sealedFile(File(context.filesDir, "check-test-$run.sealed"))).also { made += it }

    /**
     * The other device: its own device id, database and files, reaching the same tree directly. Two [AndroidDevice]s in
     * one app share the app's device id, so one would take the other's log for its own and never read it.
     */
    private suspend fun peerCore(passphrase: String): MedicAllCore {
        val db = peer ?: openEncryptedDatabase(context, ByteArray(32) { (it * 7 + 3).toByte() }, peerDb).database.also { peer = it }
        val opened = MedicAllCore.open(
            db, DirectorySyncFolder(folder.dir.toPath()), "invented-peer-device", passphrase.toCharArray(),
            DirectoryBlobStore(File(peerFiles, "blobs").toPath()), File(peerFiles, "work"),
        )
        return (opened as Opened.Ready).core
    }

    @After fun clean() {
        val ids = made.flatMap { d -> d.device.folders().map { it.id } }.toSet()
        made.forEach { it.close() }
        peer?.close()
        context.deleteDatabase(peerDb)
        peerFiles.deleteRecursively()
        for (id in ids) {
            context.deleteDatabase("medicall-$id.db")
            context.filesDir.listFiles { f -> id in f.name }?.forEach { it.deleteRecursively() }
            File(context.filesDir, "blobs/$id").deleteRecursively()
            File(context.filesDir, "${AndroidDevice.JOURNALS}/$id").deleteRecursively()
        }
        context.filesDir.listFiles { f -> run in f.name }?.forEach { it.delete() }
        folder.clean()
    }

    @Test
    fun oneCheckReadsWhatWasWrittenUnderTheNewKey_SPEC_R109() = runBlocking {
        val passphrase = "invented-passphrase-r109"
        val here = device()
        val adapter = DeviceAdapter(here, context)
        assertTrue(here.device.join("Folder A", folder.uri.toString(), passphrase.toCharArray(), create = true) is Opened.Ready)
        val id = adapter.folders().single().id
        peerCore(passphrase).syncNow()

        // The other device moves the key on (the same passphrase, a new key), then writes under it.
        KeyFolder(DirectorySyncFolder(folder.dir.toPath())).change(passphrase.toCharArray(), passphrase.toCharArray())
        val renewed = peerCore(passphrase)
        renewed.addProfile("Profile B")
        renewed.syncNow()

        val found = adapter.checkFolder(id)
        assertTrue("$found", found is FolderCheck.Read)
        assertEquals(listOf("Profile B"), adapter.profiles().map { it.name })
    }
}
