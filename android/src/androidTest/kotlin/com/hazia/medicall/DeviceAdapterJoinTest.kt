package com.hazia.medicall

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hazia.medicall.core.crypto.Unlock
import com.hazia.medicall.ui.app.Opening
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** The screens' join goes through [DeviceAdapter] with its `create` as given (SPEC:R109, SPEC:R110). Throwaway names only. */
@RunWith(AndroidJUnit4::class)
class DeviceAdapterJoinTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val run = UUID.randomUUID().toString()
    private val tree = StubTree(context)
    private val device = AndroidDevice(context, KeyVault(context).sealedFile(File(context.filesDir, "device-test-$run.sealed")))
    private val adapter = DeviceAdapter(device, context)

    @After fun clean() {
        val ids = device.device.folders().map { it.id }
        device.close()
        for (id in ids) {
            context.deleteDatabase("medicall-$id.db")
            context.filesDir.listFiles { f -> id in f.name }?.forEach { it.deleteRecursively() }
            File(context.filesDir, "blobs/$id").deleteRecursively()
            File(context.filesDir, "${AndroidDevice.JOURNALS}/$id").deleteRecursively()
        }
        context.filesDir.listFiles { f -> run in f.name }?.forEach { it.delete() }
        tree.clean()
    }

    @Test
    fun joinWithoutCreateMakesNoKey_SPEC_R109() = runBlocking {
        val opened = adapter.join("Folder A", tree.uri.toString(), "invented-passphrase-a".toCharArray(), create = false)
        assertEquals(Opening.Refused(Unlock.NoKeyFile), opened)
        assertTrue("nothing joined", adapter.folders().isEmpty())
        assertTrue("no key file written", !File(tree.dir, "keys").exists() || File(tree.dir, "keys").list().isNullOrEmpty())
    }

    // SPEC:R16 "Choose folder again" through the adapter: the same folder opens with the passphrase its vault keeps and
    // keeps its id; a tree that is not this folder (here, one with no key file) changes nothing.
    @Test
    fun folderPickedAgainOpensWithTheKeptPassphrase_SPEC_R16() = runBlocking {
        assertEquals(Opening.Ready, adapter.join("Folder A", tree.uri.toString(), "invented-passphrase-a".toCharArray(), create = true))
        val id = adapter.folders().single().id
        assertEquals(Opening.Ready, adapter.regrantFolder(id, tree.uri.toString()))
        assertEquals(listOf(id), adapter.folders().map { it.id })

        val other = StubTree(context)
        try {
            assertEquals(Opening.Refused(Unlock.NoKeyFile), adapter.regrantFolder(id, other.uri.toString()))
            assertEquals(tree.uri.toString(), device.device.folders().single().folderUri)
        } finally {
            other.clean()
        }
    }

    @Test
    fun joinWithCreateMakesTheKey_SPEC_R110() = runBlocking {
        val opened = adapter.join("Folder A", tree.uri.toString(), "invented-passphrase-a".toCharArray(), create = true)
        assertEquals(Opening.Ready, opened)
        assertEquals(listOf("Folder A"), adapter.folders().map { it.label })
    }
}
