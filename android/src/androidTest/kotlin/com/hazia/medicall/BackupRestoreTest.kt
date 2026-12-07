package com.hazia.medicall

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hazia.medicall.data.Opened
import com.hazia.medicall.data.backup.BackupResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * A backup written to a Storage Access Framework folder and restored on a second device (SPEC:R22), on the build the
 * instrumented tests run on: the release's code as R8 leaves it (minifiedTest). The archive's patched Commons Compress
 * classes and the record encoding are what R8 could break. Invented names and data only.
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val run = UUID.randomUUID().toString()
    private val folder = StubTree(context)
    private val backups = StubTree(context)
    private val made = mutableListOf<AndroidDevice>()

    private fun device(n: Int) =
        AndroidDevice(context, KeyVault(context).sealedFile(File(context.filesDir, "backup-test-$run-$n.sealed"))).also { made += it }

    @After fun clean() {
        val ids = made.flatMap { d -> d.device.folders().map { it.id } }.toSet()
        made.forEach { it.close() }
        for (id in ids) {
            context.deleteDatabase("medicall-$id.db")
            context.filesDir.listFiles { f -> id in f.name }?.forEach { it.deleteRecursively() }
            File(context.filesDir, "blobs/$id").deleteRecursively()
            File(context.filesDir, "${AndroidDevice.JOURNALS}/$id").deleteRecursively()
        }
        context.filesDir.listFiles { f -> run in f.name }?.forEach { it.delete() }
        folder.clean()
        backups.clean()
    }

    @Test
    fun backupWrittenHereRestoresOnASecondDevice_SPEC_R22() = runBlocking {
        val passphrase = "invented-passphrase-r22"
        val first = device(1).device.join("Folder A", folder.uri.toString(), passphrase.toCharArray(), create = true) as Opened.Ready
        val profile = first.core.addProfile("Profile A")
        val bytes = "Invented test file, no real data.".encodeToByteArray()
        val file = first.core.addFile(profile, "test-1.txt", "text/plain", bytes)
        val target = SafBackupTarget(context, backups.uri)

        val written = first.core.backUp(target)
        assertTrue("$written", written is BackupResult.Written)
        assertEquals(1, (written as BackupResult.Written).files)

        // A second phone joins the same folder and restores the backup into its own database.
        val second = device(2).device.join("Folder A", folder.uri.toString(), passphrase.toCharArray()) as Opened.Ready
        val restored = requireNotNull(second.core.restoreBackup(target, passphrase.toCharArray())) { "the backup restored nothing" }
        assertEquals(1, restored.files)
        assertTrue("$restored", restored.rows >= 1)
        assertEquals(listOf("Profile A"), second.core.profiles().map { it.name })
        assertArrayEquals(bytes, second.core.readFile(file))
        assertNull("a wrong passphrase restores nothing", second.core.restoreBackup(target, "another-invented-phrase".toCharArray()))
    }
}
