package com.hazia.medicall.data.device

import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.look.DeviceLook
import com.hazia.medicall.core.look.LightDark
import com.hazia.medicall.core.look.Palette
import com.hazia.medicall.core.sync.Ids
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A sync folder this device joins (SPEC:R110): [folderUri] is where Syncthing keeps it, [backupUri] the backup
 * folder chosen for it (SPEC:R22), null until chosen. Its records live in their own database, [databaseName],
 * under their own key (SPEC:R10).
 *
 * [keyId] is the sync folder's identity: the id of its key when this device last opened it (SPEC:R16). Every key file
 * of that folder after it holds it in its chain (a passphrase change seals the older keys in, SPEC:R109), and no other
 * folder's does, so a folder picked again is checked against it. Null for a folder joined before it was kept, until
 * the folder next opens.
 */
data class JoinedFolder(val id: String, val label: String, val folderUri: String, val backupUri: String?, val keyId: String? = null) {
    val databaseName: String get() = "medicall-$id.db"
}

/**
 * Everything the device keeps apart from the folders' databases: the folders it joins, its app lock (SPEC:R11) and
 * its [look], light or dark and the device palette (SPEC:R114), which no folder and no backup holds; and whether first
 * run is under way and not finished ([firstRunPending], SPEC:R110).
 */
data class DeviceSettings(
    val folders: List<JoinedFolder>,
    val lock: LockState,
    val look: DeviceLook = DeviceLook.DEFAULT,
    val firstRunPending: Boolean = false,
) {
    fun encode(): ByteArray = buildJsonObject {
        put("v", JsonPrimitive(1))
        put("folders", JsonArray(folders.map { f ->
            buildJsonObject {
                put("id", JsonPrimitive(f.id))
                put("label", JsonPrimitive(f.label))
                put("folder", JsonPrimitive(f.folderUri))
                put("backup", f.backupUri?.let(::JsonPrimitive) ?: JsonNull)
                put("key", f.keyId?.let(::JsonPrimitive) ?: JsonNull)
            }
        }))
        put("lock", Json.parseToJsonElement(lock.encode().decodeToString()))
        put("look", buildJsonObject {
            put("lightDark", JsonPrimitive(look.lightDark.id))
            put("palette", JsonPrimitive(look.palette.id))
        })
        put("firstRunPending", JsonPrimitive(firstRunPending))
    }.toString().encodeToByteArray()

    companion object {
        val EMPTY = DeviceSettings(emptyList(), LockState.OFF)

        /**
         * [bytes] as [encode] wrote them, and whether every part read ([Decoded.whole]). No file is a first run
         * ([EMPTY]). Otherwise each part reads on its own: a folder entry that does not read is left out and the others
         * kept, and a lock that does not read stays closed ([LockState.UNREADABLE]), never off. A lock kept as
         * [LockState.UNREADABLE] (written back after a set-aside) reads whole: it is still closed, and the file that
         * did not read is already kept aside. The look's light/dark setting and palette each read on their own:
         * missing (a file from before the look) or not read, each is [DeviceLook.DEFAULT]'s, and the file is still whole.
         * [firstRunPending] missing (a file from before it) or not read is false, and the file is still whole.
         */
        fun decode(bytes: ByteArray?): Decoded {
            if (bytes == null) return Decoded(EMPTY, whole = true)
            val o = try {
                Json.parseToJsonElement(bytes.decodeToString()).jsonObject.also { require(it.getValue("v").jsonPrimitive.int == 1) }
            } catch (_: Exception) {
                return Decoded(DeviceSettings(emptyList(), LockState.UNREADABLE), whole = false)
            }
            var whole = true
            val folders = (runCatching { o.getValue("folders").jsonArray }.getOrNull() ?: JsonArray(emptyList()).also { whole = false })
                .mapNotNull { e ->
                    runCatching {
                        val f = e.jsonObject
                        fun text(key: String) = f.getValue(key).jsonPrimitive.takeUnless { it is JsonNull }?.content
                        // A folder's key id missing (a file from before it) is null, and the file is still whole.
                        val keyId = runCatching { f["key"]?.jsonPrimitive?.takeUnless { it is JsonNull }?.content }.getOrNull()
                        JoinedFolder(text("id")!!, text("label")!!, text("folder")!!, text("backup"), keyId)
                    }.getOrNull().also { if (it == null) whole = false }
                }
            val lockJson = runCatching { o.getValue("lock") as JsonObject }.getOrNull()
            val lock = lockJson?.let { LockState.decode(it.toString().encodeToByteArray()) } ?: LockState.UNREADABLE
            if (lock == LockState.UNREADABLE && lockJson != UNREADABLE_LOCK) whole = false
            // The look is only how the app looks: a part that does not read (a palette a later version added, say)
            // is its default and leaves the file whole, so it is never set aside over a colour.
            val l = runCatching { o.getValue("look").jsonObject }.getOrNull()
            fun lookPart(key: String) = runCatching { l?.getValue(key)?.jsonPrimitive?.content }.getOrNull()
            val look = DeviceLook(
                lookPart("lightDark")?.let(LightDark::byId) ?: DeviceLook.DEFAULT.lightDark,
                lookPart("palette")?.let(Palette::byId) ?: DeviceLook.DEFAULT.palette,
            )
            val firstRunPending = runCatching { o["firstRunPending"]?.jsonPrimitive?.boolean }.getOrNull() ?: false
            return Decoded(DeviceSettings(folders, lock, look, firstRunPending), whole)
        }

        private val UNREADABLE_LOCK = Json.parseToJsonElement(LockState.UNREADABLE.encode().decodeToString())
    }

    /** What [decode] read; [whole] is false when some part did not read, and the file should be kept aside. */
    data class Decoded(val settings: DeviceSettings, val whole: Boolean)
}

/**
 * The folders this device joins, its app lock and its look (SPEC:R110, SPEC:R11, SPEC:R114), kept in [file]. Every change is
 * written at once, one at a time. No passphrase is kept here: each folder's is in the key store beside its
 * database key. A file that opens but does not read whole has a copy kept aside, so what it held is kept for repair,
 * and what did read is written back over it at once (a lock that did not read as [LockState.UNREADABLE], closed): the
 * app may close before any change, and the next start must not find no file and read as a first run, the lock off.
 * The file stays in place until that write replaces it, so dying, or the key store failing, in between leaves the
 * file as it was: the next start reads it closed again and keeps one more copy aside.
 */
class FolderRegistry(private val file: SealedFile) {
    private var settings = DeviceSettings.decode(file.read()).let { d ->
        if (!d.whole) {
            file.keepCopyAside()
            file.write(d.settings.encode())
        }
        d.settings
    }

    @Synchronized fun folders(): List<JoinedFolder> = settings.folders

    /**
     * Joins a new folder at [folderUri], under [id] (a new one by default); a folder already joined throws an
     * [IllegalStateException].
     */
    @Synchronized fun add(label: String, folderUri: String, id: String = Ids.new(), keyId: String? = null): JoinedFolder {
        checkNew(folderUri)
        require(settings.folders.none { it.id == id }) { "folder id $id is taken" }
        val folder = JoinedFolder(id, label, folderUri, backupUri = null, keyId = keyId)
        save(settings.copy(folders = settings.folders + folder))
        return folder
    }

    /** Throws an [IllegalStateException] when [folderUri] is already joined. */
    @Synchronized fun checkNew(folderUri: String) = check(settings.folders.none { it.folderUri == folderUri }) { "this folder is already joined" }

    /**
     * Folder [id] is now reached at [folderUri] (picked again after its grant was lost, SPEC:R16): the same folder, its id
     * and backup folder kept. A URI joined as another folder throws an [IllegalStateException].
     */
    @Synchronized fun moveTo(id: String, folderUri: String, keyId: String) {
        check(settings.folders.none { it.id != id && it.folderUri == folderUri }) { "this folder is already joined" }
        change(id) { it.copy(folderUri = folderUri, keyId = keyId) }
    }

    /** Folder [id]'s key is now [keyId] (SPEC:R16): saved only when it differs, so an ordinary open writes nothing. */
    @Synchronized fun setKeyId(id: String, keyId: String) {
        if (settings.folders.firstOrNull { it.id == id }?.keyId == keyId) return
        change(id) { it.copy(keyId = keyId) }
    }

    @Synchronized fun rename(id: String, label: String) = change(id) { it.copy(label = label) }

    @Synchronized fun setBackup(id: String, backupUri: String?) = change(id) { it.copy(backupUri = backupUri) }

    /** Forgets folder [id]; its database is set aside by the caller, never deleted. */
    @Synchronized fun remove(id: String) {
        require(settings.folders.any { it.id == id }) { "no joined folder $id" }
        save(settings.copy(folders = settings.folders.filter { it.id != id }))
    }

    @Synchronized fun lock(): LockState = settings.lock

    @Synchronized fun saveLock(state: LockState) = save(settings.copy(lock = state))

    /** Light or dark and the device palette (SPEC:R114). */
    @Synchronized fun look(): DeviceLook = settings.look

    @Synchronized fun saveLook(look: DeviceLook) = save(settings.copy(look = look))

    /** Whether first run is under way and not finished (SPEC:R110). */
    @Synchronized fun firstRunPending(): Boolean = settings.firstRunPending

    @Synchronized fun saveFirstRunPending(on: Boolean) {
        if (settings.firstRunPending != on) save(settings.copy(firstRunPending = on))
    }

    private fun change(id: String, block: (JoinedFolder) -> JoinedFolder) {
        require(settings.folders.any { it.id == id }) { "no joined folder $id" }
        save(settings.copy(folders = settings.folders.map { if (it.id == id) block(it) else it }))
    }

    private fun save(new: DeviceSettings) {
        file.write(new.encode())
        settings = new
    }
}
