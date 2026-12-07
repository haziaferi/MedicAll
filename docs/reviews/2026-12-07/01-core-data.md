## Code Review: `core/src` and `data/src` (main code, as on `main` at f91e903)
**Language:** Kotlin Multiplatform (commonMain, jvmShared, jvmCommon, androidMain, desktopMain), plus two patched Commons Compress Java files
**Verdict:** No critical defect and nothing that leaks data at rest. Before relying on it: fix H1 before attachments of real-world size are used, fix M1 before the reopen path runs alongside syncs, and build the owed R109 change flow (M2).
**Summary:** The crypto layering is sound: AES-256-GCM lines with the key id bound as AAD, a PBKDF2 600k key file with sanity bounds on planted files, a random SQLCipher key separate from the passphrase, and a 7z writer that seals the header with a fresh IV per stream. The sync merge is careful and well tested. The real risks are memory and I/O growth with attachments, a closed core that stays live next to its replacement, and one Acceptance line (R109) that nothing implements yet.
**Requirements:** see the SPEC-rule table below.

---

### PERFORMANCE (1 issue)

#### [H1] Attachments are held whole in memory, several times over, and every sync reads every attachment: HIGH
**Location:** `data/src/commonMain/kotlin/com/hazia/medicall/data/blob/BlobSync.kt:234-236`; `Blobs.kt:78-81`, `Blobs.kt:122-123`; `core/.../crypto/LineCipher.kt:36-37`; `data/src/jvmCommon/.../backup/SevenZip.kt:26` with `BackupRestore.kt:60,69` and `IntegrityCheck.kt:210,218`
**What:** A file is sealed as a single AES-GCM message and kept as base64 text. `storeBytes` holds the plain bytes, the ciphertext, the base64 `String`, the concatenated line and its UTF-8 bytes all at the same time, so the peak is about 5 to 6 times the file's size. Reading reverses the same steps. On top of that, the publish loop in `BlobSync.exchange()` calls `store.read(name)` for every live attachment just to compare its length with the folder copy, and `syncNow()` runs `exchange()` twice.
**Why it matters:** R21 accepts "files of any type". On a phone heap of 256-512 MB, a video or a large scan of a few tens of MB can throw OutOfMemoryError on add, read, restore or repair. The restore cap (`maxMemory()/4`) lets in entries that `storeBytes` then cannot seal. Even with small files, every sync reads and allocates the whole attachment store twice.
**Fix:**
1. Now, with no format change: add `fun size(name: String): Long?` to `BlobStore` (`Files.size` in `DirectoryBlobStore`) and use it in the publish loop. Read the bytes only when the sizes differ:
   ```kotlin
   for (name in shared intersect held) {
       val localSize = store.size(name) ?: continue
       if (name in inFolder && folder.size("$BLOBS/$name") == localSize) continue
       val sealed = store.read(name) ?: continue
       if (verified(store, cipher, name) == null) held -= name else folder.replace("$BLOBS/$name", sealed)
   }
   ```
2. Next: a streamed blob format. Use binary, not base64, starting with a magic/version byte so the old text blobs still open. Seal fixed-size segments (for example 1 MiB) with AES-GCM each, with AAD = keyId ‖ blob name ‖ segment index ‖ last-segment flag. Add `InputStream`/`OutputStream` paths through `Blobs`, `BlobSync`, `BackupContent` and `BackupRestore`. Size the restore cap to the bytes that are actually needed.
**Confidence:** HIGH that memory grows with file size and that the full read runs on every sync. MEDIUM on the exact file size at which a given phone fails, since nothing was run.

---

### LOGIC (3 issues)

#### [M1] A closed core keeps writing and syncing, beside its replacement, with its own clock and its own sync lock: MEDIUM
**Location:** `data/src/jvmCommon/.../device/MedicAllDevice.kt:140-145` (reopen builds a second core over the same database, then closes the old one); `data/src/jvmCommon/.../MedicAllCore.kt:299-301, 334-337` (`close()` only clears the passphrase, and only the backup calls check `closed`); `MedicAllCore.kt:386` (each open loads its own `HybridClock`); `data/src/commonMain/.../sync/FolderSync.kt:41, 70` ("Import and export are serialised", true per instance only)
**What:** After `reopen`, the old `MedicAllCore` still accepts `syncNow`, profile writes and bin writes. Its `FolderSync` mutex and its `HybridClock` are separate objects from the new core's, even though both cores share one database and one sync folder. `DeviceAdapter.checkFolder` (android) calls `reopen` straight after a `syncNow`, so another call that is already in flight on the old core overlaps with the new one.
**Why it matters:** Two exports can interleave. Both read the same segment, the older snapshot of the outbox is written last, and both clear the outbox, so lines are dropped from the folder until the row is edited again or a snapshot is taken (R16 convergence). Two clocks for one device can also issue the same stamp to two different writes. The merge keeps the first version it reads when stamps are equal, so peers can settle on different values.
**Fix:** Fence the old core. Call `checkOpen()` first in every public suspend method (`syncNow`, the writes, `remove`/`restore`, `addFile`), and have `close()` wait for calls in flight: one `Mutex` in the core that every call takes and `close()` takes last. Also keep one `HybridClock` and one sync `Mutex` per database, owned by whatever holds the database rather than by each core, so two cores over one file can never run apart.
**Confidence:** HIGH that nothing stops the old core. LOW that the overlap happens often, because it depends on the shell's call pattern (android/, not reviewed here).

#### [M2] SPEC:R109's passphrase change has no implementation in the data layer: MEDIUM
**Location:** `core/.../crypto/KeyFolder.kt:103-113` (`change`) is called only from tests; `data/src/jvmCommon/.../MedicAllCore.kt` has no change API; `data/src/desktopTest/.../MedicAllCoreTest.kt:379` ("as the owed flow will make it")
**What:** The other half of the rule is in place: another device notices the change (`unlockAgain`), refuses backups under the old passphrase, and asks once. What is missing is the change itself, with its required "fresh automatic and weekly backup under the new passphrase straight away", and the one-time notice that older backups still open with the old passphrase. SPEC's Evidence line already lists this as not checked.
**Why it matters:** The R109 Acceptance line ("right after a change, a new automatic and weekly backup exist that open only with the new one") cannot pass. Until it does, the only change path is a raw `KeyFolder.change`, which leaves the running core's cipher and its kept passphrase stale.
**Fix:** Add `suspend fun changePassphrase(old: CharArray, new: CharArray, target: BackupTarget?): Opened` to `MedicAllDevice`/`MedicAllCore`. Under the core's lock (see M1): `keys.settleConflicts()`, then `KeyFolder.change(old, new)`, then reopen the core with `new`. Then `backUp(target, LATEST)` and `backUp(target, WEEKLY)`, and return a flag for the "older backups open with the old passphrase" notice. Add a test that the two fresh backups open only with `new`.
**Confidence:** HIGH.

#### [L1] A purge put and taken back in the same merge counts as an undone purge and forces a full re-read of the folder: LOW
**Location:** `data/src/commonMain/.../sync/StagedStore.kt:68-73` with `core/.../sync/Merge.kt:147-149`; consequence at `FolderSync.kt:81-88`
**What:** `Merger.import` calls `putPurge(id, stamp)` and then `removePurge(id)` when the local row is newer. `removePurge` sets `undidPurge` whenever `id in purges`, and that is always true here because the id was put a moment earlier. The KDoc says the flag means a purge "that was here", whose cascade removed child rows. Here nothing was removed.
**Why it matters:** Each such purge, and each later compaction of the peer that re-sends it in a snapshot, clears every read position and re-reads and decrypts every file, this device's own included. The cost is time only; data stays correct.
**Fix:** Record the registry as loaded and test against it:
```kotlin
private val loadedPurges = purges.keys.toSet()
override fun removePurge(id: String) {
    if (id in loadedPurges) undidPurge = true
    loaded(id); purges.remove(id); changedPurges += id
}
```
**Confidence:** HIGH on the mechanism; it happens only when a purge meets a later edit.

#### [L2] A damaged folder copy of an attachment that keeps its size is never replaced: LOW
**Location:** `data/src/commonMain/.../blob/BlobSync.kt:226-228` (the fetcher skips a copy that does not open) and `BlobSync.kt:236` (the publisher skips when the sizes match)
**What:** If the copy under `blobs/<sha256>` in the sync folder is damaged but keeps its length (a bit flip), the device that holds the file never re-publishes it, and devices that lack it skip it on every exchange.
**Why it matters:** A device that never held the file never gets it. The R23 repair covers only each device's own store.
**Fix:** In the fetch loop, when `opened(...)` is null and `cipher.keyIdOf(text)` names a key this cipher knows, delete the folder copy (as is already done for conflict copies). The holder then publishes a fresh one on its next exchange.
**Confidence:** HIGH.

---

### SECURITY (1 issue)

#### [L3] A public Android API opens the database unencrypted under the production name: LOW
**Location:** `data/src/androidMain/kotlin/com/hazia/medicall/data/OpenDatabase.android.kt:6-12` (`openMedicAllDatabase(context)` → `medicall.db` through `KeepFileOnCorruptionDriver`, with no SQLCipher)
**What:** Production code uses only `openEncryptedDatabase`. The only callers of this function are `androidHostTest`, but it is public in `androidMain`.
**Why it matters:** One wrong call from the shell would write health records in plaintext, against R10, and nothing would flag it.
**Fix:** Move it to the `androidHostTest` source set, or make it `internal` with `@VisibleForTesting` and a name such as `openPlainDatabaseForTests`.
**Confidence:** HIGH.

---

### STYLE / DURABILITY / FORMAT (5 issues)

- [L4] **No fsync before the atomic rename:** LOW. `DirectoryBlobStore.kt:288-289` (Android's attachment store) and `DirectorySyncFolder.kt:95-96` (desktop). After a power cut, the rename can survive while the data does not, leaving a zero-length file. On Android the result is a damaged attachment that R23 repairs. On the desktop it could be a zero-length `keys/keyinfo.json`, which Syncthing then copies to every device, each of which reads `Unlock.Damaged`. Fix: write through `FileChannel` and call `force(true)` before `Files.move`, as `DirectoryBackupTarget.Disk.copy` (`BackupTarget.kt:246-250`) already does. Confidence MEDIUM, since it depends on the file system.
- [L5] **Data layer does not enforce SPEC:R14 "name: required":** LOW. `MedicAllCore.kt:126` (`addProfile`) and `MedicAllCore.kt:222` (`rename`) accept `""` and whitespace. Only the first-run UI trims. Fix: `val n = name.trim(); require(n.isNotEmpty()) { "a profile needs a name" }` in both.
- [L6] **`records/records.json` is JSON Lines, not a JSON document:** LOW. `BackupContent.kt:25, 64`. R22 promises "CSV and JSON" readable without MedicAll, but `json.load`-style tools reject a file with more than one row. Fix: name it `records.jsonl` and say so in `HOW-TO-OPEN.txt`, with restore accepting both names. Alternatively, keep the lines and add a `records/records.json` array.
- [L7] **CSV cells are not neutralised for spreadsheets:** LOW. `BackupContent.kt:119` and `Csv.field` at `:155-156`. A profile name or an imported file's name that starts with `=`, `+`, `-` or `@` runs as a formula when the backup's CSV is opened in Excel or LibreOffice. Fix: prefix such cells with `'` in the `.csv` copies only, since `records.json` stays exact. Confidence MEDIUM, because the values are the user's own and file names are the likely carrier.
- [L8] **Duplicated helpers:** LOW. `constantTimeEquals` appears in `KeyFolder.kt:266` and `AppLock.kt:240`. Hex encoding is repeated in `KeyFolder.kt:229, 264`, `AppLock.kt:247`, `Blobs.kt:118-119`, `Archive.kt:177` and `EncryptedDatabase.android.kt:46`. Two different functions are both called `sha256Hex` (`blob/Blobs.kt:118`, `backup/Archive.kt:169/181`). Fix: one `ByteArray.toHex()` and one `constantTimeEquals` in `core.crypto` (on the JVM, `MessageDigest.isEqual`).

---
**Issues by severity:** CRITICAL: 0 | HIGH: 1 | MEDIUM: 2 | LOW: 8

### Before merging the fixes
- Tests to add: `exchangeDoesNotReadHeldFilesWhoseSizeMatches` (H1, through a counting `BlobStore`); an add/read/restore round trip of a 64 MiB file under a capped heap (`-Xmx256m` desktop test) once the streamed format lands; `aClosedCoreRefusesWritesAndSync_SPEC_R16` (M1); `aPassphraseChangeWritesFreshBackupsUnderTheNewOne_SPEC_R109` (M2); `aPurgeOverruledInOneMergeDoesNotRereadTheFolder` (L1); `aDamagedFolderCopyOfTheSameSizeIsReplaced_SPEC_R23` (L2).
- A streamed blob format (H1, step 2) is a sync-folder format change: keep reading the current text blobs, and add a rule for when a device may first write the new form so older peers still read it.

---

### SPEC rules: does the code and its tests meet the Acceptance line?

| Rule | Acceptance (short) | Result | Evidence / finding |
|---|---|---|---|
| R10 Encryption at rest | DB file and an attachment copied off do not open without the key; restart asks no passphrase; new DB key sets old DB aside | **Not checkable without a device** (data side meets it) | `openEncryptedDatabase` (raw 32-byte key, set-aside never deletes), `newDatabaseKey`, `BlobSyncTest.storedBytesAreNotPlain_SPEC_R10`. The at-rest and restart parts are tested only in `android/src/androidTest` (`EncryptedDatabaseTest`), which needs a device. The desktop database is plain, as R10 allows for now. See L3, L4. |
| R109 One passphrase per folder | Backup opens by hand with the passphrase; right after a change, fresh automatic and weekly backups open only with the new one; a second device asks once | **Partly; fails on the change** | Second device asking once, and backup sealed with the sync passphrase: met (`peerPassphraseChangeIsNoticed_SPEC_R109`, `backupUsesThePassphraseThatUnlockedSync_SPEC_R109`). The change and its fresh backups: **M2**. |
| R11 App lock | With the lock on, no data visible after background past timeout; changing the PIN changes no sync or backup file | **Meets it (core); visibility not checkable without the UI/device** | `AppLock` values match the table (4-6 digits, 0/1/5/15 min, 5 free tries then 30 s doubling to 1 h, forgotten PIN via passphrase, counted). `changingThePinTouchesNoFolderOrBackup_SPEC_R11`. Whether screens actually hide data is the shell's job. |
| R14 Profiles | Two profiles keep separate records; a module off for one leaves the other unchanged | **Meets it** | `twoProfilesKeepTheirModulesApart_SPEC_R14`, birth-date range check. "Name required" is not enforced in the data layer: **L5**. |
| R110 Profiles per device | A synced profile fires no reminder on a second device until switched on; a device in only folder B holds nothing of A | **Meets it** | `aSyncedProfileFiresNoReminderOnTheSecondDevice_SPEC_R110`, `aDeviceInOnlyFolderBHoldsNothingOfFolderA_SPEC_R110`; one database per `JoinedFolder`. |
| R15 Record identity | Offline creation keeps two ids; a record whose profile does not exist cannot be written | **Meets it** | `Ids.new()` random UUID (`idsAreDistinct_SPEC_R15`); deferred FK on `blob_ref` (`blobRefWithoutProfileIsRefused_SPEC_R15`); late parents wait (`aFileReferenceThatArrivesBeforeItsProfileWaitsForIt_SPEC_R15`). |
| R16 Sync through Syncthing | Two devices editing one record offline converge on the later edit, whatever the read order | **Meets it, with findings** | `twoDevicesConverge_SPEC_R16` and `laterEditWins_SPEC_R16` run both read orders. Guards present: HLC, the one-day clock-ahead hold (`LineGuard`), atomic replace, sealed lines, attachments named by SHA-256, conflict copies merged then deleted. Risks: **M1** (two cores), **L1**, **L4**. "Folder unreachable: the app asks again" is the shell's job (not checked). |
| R22 Backups | Opens in 7-Zip with the passphrase, file list hidden without it, CSV holds every result line | **Partly checkable** | Names hidden: `namesHiddenWithoutPassword_SPEC_R22`. Opening in real 7-Zip: `SevenZipInteropTest`, which `assumeTrue`-skips where 7-Zip is absent (the Linux CI), so CI never runs it. "Every result line": no results module exists yet, so not checkable. See **L6**, **L7**, **H1**. |
| R112 7-Zip writer | Android- and Windows-written backups open in desktop 7-Zip; `7z l` without passphrase lists no names | **Not checkable without a device** (desktop half passes where 7-Zip is installed) | Patched writer: one key per archive, fresh IV per stream and for the header, header sealed. Android-written archive needs a device. |
| R23 File integrity | A file altered by one byte is reported at the next check and restored from a backup holding the intact copy | **Meets it** | `alteredByteIsFoundAndRepaired_SPEC_R23`, `missingFileIsRepairedToo_SPEC_R23`. The folder copy is outside this path: **L2**. |
| R18 Bin | A removed medicine with its history is restored complete on day 29 | **Meets it for profiles and files; medicines not built yet** | `Bin` 30-day retention counted from `max(removed_at, removal stamp)`, `BinTest`. |
| R19 Irreversible actions | Emptying the bin cannot complete until "DELETE" is typed | **Meets it (data side)** | `Bin.empty` requires `"DELETE"`; `emptyNeedsTypedDelete_SPEC_R19`. |
| R114 Palettes (cited) | Palette chosen per device, never synced | **Meets it (data side)** | `profile_device.palette`, device look in the sealed settings file; `aProfilesPaletteIsChosenOnEachDeviceAndNeverSynced_SPEC_R114`. |
| R119 Lock screen (cited) | Wait shown and followed | **Meets it (core)** | `AppLock.waitLeft`, the three `waitLeft…_SPEC_R119` tests. |
| R97, R100, R73 (cited) | | **Not checked as rules** | R97: `aPurgedProfileTakesItsSwitches_SPEC_R97` passes as written. R100 is a rollout phase. R73 is only referenced for later reporting. |

No comment or test name was found claiming behaviour the code does not have, with three exceptions. FolderSync's "Import and export are serialised" holds per instance only (M1). StagedStore's "a purge that was here" (L1). The test named `databaseKeyIsRandom_SPEC_R10` checks the key's length and randomness, not R10's Acceptance line.

Not checked: nothing was built or run (Gradle not run, by instruction), so all of the above is from reading the code; Android-only behaviour (SQLCipher at rest, the key store, restart, SAF in `android/`); `SealedSevenZOutputFile.java` was read at its patched parts only (key, IVs, header sealing), not diffed line by line against upstream 1.28.0; SQLCipher's exception mapping was not looked up (it is covered by the device tests in `EncryptedDatabaseTest`); the build files are outside the requested scope, so toolchain versions were not reviewed.
