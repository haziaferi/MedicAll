package com.hazia.medicall

import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hazia.medicall.data.openEncryptedDatabase
import com.hazia.medicall.data.ownLogRead
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** SQLCipher on a real phone (SPEC:R10). Each test uses a throwaway database name, never the app's own file. */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test-${UUID.randomUUID()}.db"
    private val keyA = ByteArray(32) { (it * 5 + 1).toByte() }
    private val keyB = ByteArray(32) { (it * 3 + 2).toByte() }

    @After fun clean() {
        context.getDatabasePath(name).parentFile?.listFiles { f -> f.name.startsWith(name) }?.forEach { it.delete() }
        ownLogRead(context, name)
        File(context.filesDir, "vault-test.sealed").delete()
        File(context.filesDir, "vault-test-passphrase.sealed").delete()
    }

    private fun openAndProbe(key: ByteArray) {
        val db = openEncryptedDatabase(context, key, name).database
        runBlocking { db.useReaderConnection { c -> c.usePrepared("SELECT count(*) FROM profile") { it.step() } } }
        db.close()
    }

    @Test
    fun fileIsNotPlainSqlite_SPEC_R10() {
        openAndProbe(keyA)
        val header = context.getDatabasePath(name).readBytes().copyOf(16)
        assertFalse("SQLite format 3".toByteArray().plus(0) contentEquals header)
    }

    @Test
    fun wrongKeyCannotReadAndLeavesTheFile() {
        openAndProbe(keyA)
        val file = context.getDatabasePath(name)
        val before = file.readBytes()

        val failure = runCatching { openAndProbe(keyB) }.exceptionOrNull()

        assertNotNull("another key must not open the file", failure)
        assertTrue("the file is still there", file.exists())
        assertArrayEquals("and unchanged", before, file.readBytes())
        openAndProbe(keyA) // the right key still opens it
    }

    @Test
    fun keySurvivesRestart() {
        val file = File(context.filesDir, "vault-test.sealed")
        KeyVault(context, file).store(keyA)
        assertFalse("the key is not stored in the clear", file.readBytes().toList().windowed(32).any { it.toByteArray() contentEquals keyA })
        assertArrayEquals(keyA, KeyVault(context, file).load())
    }

    // SPEC:R109 the passphrase is entered once per device: it survives a restart, sealed, never in the clear.
    @Test
    fun passphraseSurvivesRestart_SPEC_R109() {
        val keyFile = File(context.filesDir, "vault-test.sealed")
        val file = File(context.filesDir, "vault-test-passphrase.sealed")
        val passphrase = "invented-walk-passphrase-é"
        KeyVault(context, keyFile, file).storePassphrase(passphrase.toCharArray())
        val stored = file.readBytes()
        val plain = passphrase.encodeToByteArray()
        assertFalse("the passphrase is not stored in the clear", stored.toList().windowed(plain.size).any { it.toByteArray() contentEquals plain })
        assertEquals(passphrase, KeyVault(context, keyFile, file).loadPassphrase()?.concatToString())
        assertFalse("the key file is apart and untouched", keyFile.exists())
    }

    // SPEC:R10 the database key is made once, kept once the database opens with it, and comes back after a restart.
    @Test
    fun databaseKeyIsMadeOnceAndKept_SPEC_R10() {
        val file = File(context.filesDir, "vault-test.sealed")
        val first = KeyVault(context, file).databaseKey()
        assertTrue("an empty vault makes a key", first.isNew)
        assertEquals(32, first.bytes.size)
        assertFalse("a new key is not stored before the caller keeps it", file.exists())
        KeyVault(context, file).store(first.bytes)
        val again = KeyVault(context, file).databaseKey()
        assertFalse("a kept key is not new", again.isNew)
        assertArrayEquals(first.bytes, again.bytes)
    }

    // SPEC:R10 a key store that fails for a moment is not taken for a lost key: nothing is replaced or set aside.
    @Test
    fun aKeyStoreErrorIsNotALostKey_SPEC_R10() {
        val file = File(context.filesDir, "vault-test.sealed")
        KeyVault(context, file).store(keyA)
        val before = file.readBytes()
        val failing = KeyVault(context, file, wrappingKeyNow = { throw java.security.KeyStoreException("invented hiccup") })
        assertNotNull("the error reaches the caller", runCatching { failing.databaseKey() }.exceptionOrNull())
        assertArrayEquals("the sealed key is untouched", before, file.readBytes())
        assertArrayEquals(keyA, KeyVault(context, file).databaseKey().bytes)
    }

    // SPEC:R10 a key the key store really lost gives a new key; the sealed file of the old one is kept aside, not overwritten.
    @Test
    fun aLostKeyKeepsItsSealedFile_SPEC_R10() {
        val file = File(context.filesDir, "vault-test.sealed")
        KeyVault(context, file).store(keyA)
        val before = file.readBytes()
        val lost = KeyVault(context, file, wrappingKeyNow = { null }).databaseKey()
        assertTrue(lost.isNew)
        val aside = context.filesDir.listFiles { f -> f.name.startsWith("vault-test.sealed.unopenable-") }!!
        try {
            assertEquals(1, aside.size)
            assertArrayEquals(before, aside.single().readBytes())
            assertFalse("nothing is stored until the caller keeps the new key", file.exists())
        } finally {
            aside.forEach { it.delete() }
        }
    }

    // SPEC:R10 a database set aside stays marked as made anew until its own log has been read back, across restarts.
    @Test
    fun aSetAsideIsRememberedUntilTheOwnLogIsRead_SPEC_R10() {
        openAndProbe(keyA)
        openEncryptedDatabase(context, keyB, name, setAsideExisting = true).also { assertTrue(it.recovered) }.database.close()
        val again = openEncryptedDatabase(context, keyB, name)
        again.database.close()
        assertTrue("a restart before the first sync still reads the own log back", again.recovered)
        ownLogRead(context, name)
        val later = openEncryptedDatabase(context, keyB, name)
        later.database.close()
        assertFalse(later.recovered)
    }

    // SPEC:R10 a new key (the old one lost with the key store) sets the old database aside, kept, and starts an
    // empty one marked recovered, so the sync reads every peer's log again.
    @Test
    fun newKeySetsTheOldDatabaseAside_SPEC_R10() {
        openAndProbe(keyA)
        val file = context.getDatabasePath(name)
        val before = file.readBytes()

        val open = openEncryptedDatabase(context, keyB, name, setAsideExisting = true)
        runBlocking { open.database.useReaderConnection { c -> c.usePrepared("SELECT count(*) FROM profile") { it.step() } } }
        open.database.close()

        assertTrue("the result says the database was set aside", open.recovered)
        val aside = file.parentFile!!.listFiles { f -> f.name.startsWith("$name.unopenable-") }!!
        assertEquals(1, aside.size)
        assertArrayEquals("the old file is kept as it was", before, aside.single().readBytes())
        openAndProbe(keyB) // the new database opens with the new key
    }

    // A kept key opens the database as it is: nothing is set aside.
    @Test
    fun keptKeyLeavesTheDatabase() {
        openAndProbe(keyA)
        val open = openEncryptedDatabase(context, keyA, name, setAsideExisting = false)
        open.database.close()
        assertFalse(open.recovered)
        assertEquals(0, context.getDatabasePath(name).parentFile!!.listFiles { f -> f.name.startsWith("$name.unopenable-") }!!.size)
    }

    // SPEC:R15 an upgrade drops the old file's triggers first (a table-rebuilding migration would fail on them),
    // and keeps each birth date's stamp.
    @Test
    fun anUpgradeDropsTheOldTriggersFirst_SPEC_R15() {
        writeVersionTwo()

        val db = openEncryptedDatabase(context, keyA, name).database
        try {
            val triggers = runBlocking {
                db.useReaderConnection { c -> c.usePrepared("SELECT name FROM sqlite_master WHERE type = 'trigger'") { s -> buildList { while (s.step()) add(s.getText(0)) } } }
            }
            assertFalse(triggers.toString(), "old_sentinel" in triggers)
            assertTrue(triggers.toString(), "profile_outbox_update" in triggers)
            val stamp = runBlocking {
                db.useReaderConnection { c -> c.usePrepared("SELECT birth_hlc, birth_device FROM profile WHERE id = 'p-old'") { s -> s.step(); s.getLong(0) to s.getText(1) } }
            }
            assertEquals(7L to "dev-old", stamp)
        } finally {
            db.close()
        }
    }

    /**
     * The encrypted file as schema 2 left it, built from the exported `2.json` (never by undoing the later versions
     * by hand, which goes stale when a version is added), holding one profile, an app trigger and one no version makes.
     */
    private fun writeVersionTwo() {
        val schema = InstrumentationRegistry.getInstrumentation().context.assets
            .open("com.hazia.medicall.data.MedicAllDatabase/2.json").bufferedReader().use { JSONObject(it.readText()) }
            .getJSONObject("database")
        openAndProbe(keyA) // the file, keyed
        val db = openEncryptedDatabase(context, keyA, name).database
        runBlocking {
            db.useWriterConnection { c ->
                suspend fun exec(sql: String) = c.usePrepared(sql) { it.step() }
                val tables = c.usePrepared("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'") { s ->
                    buildList { while (s.step()) add(s.getText(0)) }
                }
                exec("PRAGMA foreign_keys = OFF")
                tables.forEach { exec("DROP TABLE `$it`") } // its triggers and indices go with it
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val e = entities.getJSONObject(i)
                    val table = e.getString("tableName")
                    exec(e.getString("createSql").replace("\${TABLE_NAME}", table))
                    val indices = e.optJSONArray("indices") ?: continue
                    for (j in 0 until indices.length()) exec(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) exec(setup.getString(i))
                exec(
                    "INSERT INTO profile(id, name, name_hlc, name_device, birth_date, kind, details_hlc, details_device, removed_at, removed_hlc, removed_device) " +
                        "VALUES ('p-old', 'Profile Old', 5, 'dev-old', '1990-01-01', 'person', 7, 'dev-old', NULL, 5, 'dev-old')"
                )
                // The triggers a version 2 open left, and one no version makes: an upgrade must not keep either.
                exec("CREATE TRIGGER profile_outbox_update AFTER UPDATE ON profile BEGIN INSERT INTO sync_outbox(id, tbl) VALUES (NEW.id, 'profile'); END")
                exec("CREATE TRIGGER old_sentinel AFTER UPDATE ON profile BEGIN SELECT 1; END")
                exec("PRAGMA user_version = 2")
            }
        }
        db.close()
    }

    @Test
    fun unreadableFileIsKeptNotDeleted() {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val junk = ByteArray(8192) { (it % 251).toByte() }
        file.writeBytes(junk)

        val failure = runCatching { openAndProbe(keyA) }.exceptionOrNull()

        assertNotNull(failure)
        assertTrue(file.exists())
        assertArrayEquals("SQLCipher cannot tell junk from a wrong key, so the file is left as it was", junk, file.readBytes())
        assertEquals(0, file.parentFile!!.listFiles { f -> f.name.startsWith("$name.unopenable-") }!!.size)
    }
}
