## Code Review: `android/src/main` and `android/src/debug` (Kotlin, as on `main` at f91e903)
**Language:** Kotlin (Android, Compose host)
**Verdict:** Ready to build on. There is no CRITICAL or HIGH finding. Fix M1 before any second sync trigger lands (automatic sync, a sync button on another screen). Fix M2 before the phase 2 walk relies on "Check folder now" after a passphrase change.
**Summary:** The security-critical parts of the shell hold up:
- Keys: the database key is random and sealed under an AES-256-GCM key that stays in the key store. It is stored only after it has opened the folder. Secrets in `CharArray`/`ByteArray` are zeroed on every path, and nothing is logged.
- Fingerprint: it needs a strong biometric for every use, and enrolling a new fingerprint invalidates it.
- `FLAG_SECURE`: set from `onCreate`, before anything is drawn. It is cleared only once the device is built with the lock off, and re-applied in `onPause` before the Recents snapshot.
- Folder pick: one held by the process waits behind the lock and releases only a grant it made itself.

The weak spots:
- Sync and reopen of one folder are kept apart only by a screen's `busy` flag. That flag dies with the screen.
- A check that reopens the folder reports "Read" without reading with the new core.
- A few smaller gaps: key-creation and grant upkeep, and doc or test claims that say more than the code does.

**Requirements:** see the rule and plan table below. The reopen race is answered in its own section.

---

### LOGIC AND CONCURRENCY (2 MEDIUM)

#### [M1] Sync and reopen of one folder are serialized only by the screen's `busy` flag, which ends with the screen: MEDIUM
**Location:** `android/src/main/kotlin/com/hazia/medicall/DeviceAdapter.kt:86-101` (`checkFolder`: `phone.core()` at :89, `syncNow()` at :90, `phone.reopen()` at :94). The guard it relies on is `ui/.../settings/SyncFolders.kt:304-314` (`act`/`busy`) with `:202-204` (`ended()` cancels the scope).
**What:** `checkFolder` reads the folder's core without any lock, syncs it, then may reopen it. Only `MedicAllDevice.reopen` holds a lock (`changes`, `MedicAllDevice.kt:120`), and `syncNow` (`MedicAllCore.kt:265`) takes no device-level lock. Two checks on one folder are kept apart only by `SyncFoldersHolder.busy`, and a new holder starts with `busy = false`. Cancelling the old holder does not stop its call:
- the call runs blocking SAF I/O inside `withContext(gate.io)` (`SyncFolders.kt:318`);
- the uncontended `Mutex.withLock` fast path does not check for cancellation;

so a cancelled check runs on to its `reopen`.
**Why it matters:** This is the path that makes data review M1 real. A second `syncNow` can run on the core that a first call's `reopen` is replacing and closing. The result is two exporters and two clocks over one database (lines dropped until re-edited, equal stamps).
**Fix:** In the shell, make sync-then-reopen one critical section per folder, and take the core inside it:
```kotlin
private val folderLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
private fun lockOf(id: String) = folderLocks.getOrPut(id) { kotlinx.coroutines.sync.Mutex() }

override suspend fun checkFolder(folderId: String): FolderCheck = lockOf(folderId).withLock {
    val f = folder(folderId)
    if (!reachable(f)) return@withLock FolderCheck.Unreachable
    val core = phone.core(folderId) ?: return@withLock FolderCheck.UnlockAgain
    // ... as now
}

override suspend fun reopen(folderId: String, passphrase: CharArray): Opening =
    lockOf(folderId).withLock { phone.reopen(folderId, passphrase).opening() }
```
Also apply the data-layer fence from data review M1 (`checkOpen()` in every public suspend method of `MedicAllCore`, and `close()` waiting for calls in flight). That fence covers profile writes made through `core(...)` (`DeviceAdapter.kt:64-80`) during a reopen, which this lock does not.
**Confidence:** HIGH that nothing below the screen serializes them. MEDIUM that a person can reach the overlap: it needs Back pressed during a running check, then Sync folders opened again and "Check folder now" tapped while the first sync still runs.

#### [M2] A check that reopens the folder says "Read" without reading with the new core: MEDIUM
**Location:** `android/src/main/kotlin/com/hazia/medicall/DeviceAdapter.kt:91-100`
**What:** When `report.unlockAgain` is true and the kept passphrase reopens the folder, `checkFolder` returns `FolderCheck.Read(report.imported...)` from the sync that the old core ran. The old cipher holds back lines under the new key (`FolderSync.kt:172`: `!cipher.knows(it)` holds them, and the read position stays). So the new core reads nothing until the person taps again.
**Why it matters:** The card shows "Read 10:42" with counts that leave out every change made since the other device's passphrase change. The person has to guess that a second tap is needed. No data is lost.
**Fix:** After a successful reopen, sync once with the new core and report that sync (inside M1's lock):
```kotlin
if (report.unlockAgain) {
    val kept = KeyVault.forFolder(app, folderId).loadPassphrase() ?: return FolderCheck.UnlockAgain
    val opened = try { phone.reopen(folderId, kept) } finally { kept.fill(' ') }
    if (opened !is Opened.Ready) return FolderCheck.UnlockAgain
    val again = opened.core.syncNow()
    return FolderCheck.Read(changed = report.imported.changed + again.imported.changed, waiting = again.imported.waiting)
}
```
Add a test to `DeviceAdapterTest`: after a peer changes the key, one `checkFolder` imports a row written under the new key. The harness has the same gap (`HarnessActivity.kt:311-318`).
**Confidence:** HIGH that no sync runs after the reopen. MEDIUM on the exact counts shown.

---

### SECURITY (4 LOW)

#### [L1] Two first seals at once can each create the wrapping key, and the second replaces the first: LOW
**Location:** `android/src/main/kotlin/com/hazia/medicall/KeyVault.kt:152` (`wrappingKeyNow() ?: newWrappingKey()`), `:184-193`
**What:** No lock covers the check and the key creation. If two `seal` calls run while the key store has no `medicall-database-key` (a first run, or after the key store lost it), both generate one. The second `generateKey` replaces the alias, so the file the first call sealed fails its tag and is set aside as Lost. That is either the device settings (the lock off, the joined folders forgotten) or a folder's database key (its database set aside). Today's first run seals sequentially: `setFirstRunPending(true)` comes before `join` (`FirstRunState.kt:210-211`), so the race is not reached now.
**Fix:** Make create-if-missing atomic for the process:
```kotlin
companion object {
    private val keyLock = Any()
    internal fun wrappingKey(): SecretKey = synchronized(keyLock) { existingKey() ?: newWrappingKey() }
}
// seal(): cipher.init(Cipher.ENCRYPT_MODE, wrappingKeyNow() ?: wrappingKey())
```
**Confidence:** MEDIUM. It relies on AndroidKeyStore replacing an existing alias on `generateKey`, which is its documented behaviour, but this was not run.

#### [L2] Grants of folders that are no longer used are never released, against the code's own "no unused grant is kept": LOW
**Location:** `android/src/main/kotlin/com/hazia/medicall/AndroidDevice.kt:46-52` (`setAside` on leave), `:68` (`setBackup` replaces the backup URI). The claim is at `MedicAllApp.kt:127-130`.
**What:** A folder that is left, and a backup folder that is replaced, both keep their persisted read-and-write grant for good. The app keeps write access to a folder that may hold another household's records, and every re-pick adds to the platform's capped list of grants.
**Fix:** After `registry.remove`/`setBackup`, release a URI that no remaining `folderUri` or `backupUri` names. Use the same no-counting rule as `pickReturned`, so a URI shared with another role is never released.
**Confidence:** HIGH on the behaviour. The impact is least privilege, not a leak.

#### [L3] The fingerprint's crypto check is described as stopping a hooked callback, which in-process code can bypass: LOW
**Location:** `android/src/main/kotlin/com/hazia/medicall/BiometricGate.kt:20-21`
**What:** `doFinal(CHALLENGE)` proves that the prompt really authenticated. But the result only calls `passed()` → `AppLock.unlockedByFingerprint()`, which a hook in the process can call directly. This matches R11 (the lock encrypts nothing), but the KDoc claims a protection the design does not give.
**Fix:** Reword: "guards against a success callback the system did not authenticate; it does not protect against code running inside the app's process, which the lock (R11) does not claim to."

#### [L4] One set-aside settings file switches off the orphan sweep for good, so crash-orphaned passphrase files stay: LOW
**Location:** `android/src/main/kotlin/com/hazia/medicall/AndroidDevice.kt:86-88`, with `KeyVault.kt:209-210` ("kept, never deleted")
**What:** `sweepOrphans` returns early while any `device-settings.sealed.unopenable-*` exists. Those copies are never removed, so after a single key-store loss no later start deletes a passphrase file left by a crashed join or leave. That file "would open the folder's future content" (`AndroidDevice.kt:49-51`).
**Fix:** Skip only the passphrase files of folder ids that an aside settings file still names. Or give the repair flow a step that retires the aside copy once the folders are rebuilt.
**Confidence:** MEDIUM. It needs both a crash mid-join or mid-leave and an earlier key-store loss.

---

### CLAIMS, PLAN AND STYLE (4 LOW)

#### [L5] Plan Task 2 describes a shell that no longer exists, and its progress is not recorded: LOW
**Location:** `docs/plans/2026-12-02-phase-2b-thin-screens.md:217-234`, `:463-470`
**What:** The plan does not match the code:
- The plan gives `val gate: Gate by lazy { Gate(makeDevice(), Dispatchers.IO) }` and `gate.attach(...)` in `onCreate`. The code builds the device off the main thread through `Boot` (`MedicAllApp.kt:20-81`) and attaches on `Boot.Built` (`MainActivity.kt:116-118, 138-150`). The fix commit 3689c44 made that change for good reasons.
- Task 2's checkboxes are open, and Progress has no Task 2 entry.
**Fix:** Update Provides to the `Boot` flow, and add the Task 2 lines to Progress: commits d33797f..9f53334, PR #26, and the review rounds.

#### [L6] The test listed for the Recents case checks only `FLAG_SECURE`; `setRecentsScreenshotEnabled` is untested: LOW
**Location:** `android/src/test/.../MainActivityTest.kt:51-57` against the plan's case row (`:105`); the code is at `MainActivity.kt:180`
**What:** `windowIsSecureWhenLockOn_SPEC_R11` stands for "a Recents thumbnail with the lock on", but it asserts only the window flag. The Android 13+ call is not asserted, and the KDoc's "checked on phones in the phase walk, step 7" (`MainActivity.kt:172-174`) is manual evidence.
**Fix:** Add `@Config(sdk = [33])` and assert the Recents screenshot state through the shadow activity, or name the walk step as the evidence in the plan's case row.

#### [L7] The debug harness always joins with `create = true` and does not guard the grant it takes: LOW
**Location:** `android/src/debug/kotlin/com/hazia/medicall/HarnessActivity.kt:282`, `:270`
**What:**
- Join from the harness can make a new key file in a folder whose other device's key file has not arrived yet. That splits the folder's keys, which `DeviceAdapter.join` deliberately never defaults (`DeviceAdapter.kt:45`, R109).
- `takePersistableUriPermission` is not in `runCatching`, so a provider that gives no persistable grant crashes the harness.

Both are debug-only. No main code references a debug class (checked by search), so nothing of the harness reaches a release.
**Fix:** Join with `create = p.device.folders().isEmpty() && <explicit "new folder" button>`, and wrap the grant as `MainActivity.kt:84-88` does.

#### [L8] Unused entry points that invite the bugs the code avoids: LOW
- `SafSyncFolder.kt:38-39`: the public constructor shares one journal (`saf-writes`) across folders, which `AndroidDevice.kt:178` says must not happen. Main code does not use it. Make it `internal` or remove it.
- `KeyVault.kt:74-75`: `load()` is used only by tests. Mark it `@VisibleForTesting internal`.

---
**Issues by severity:** CRITICAL: 0 | HIGH: 0 | MEDIUM: 2 | LOW: 8

### The reopen race (data review M1): can the shell run a sync on a core while `reopen` replaces it?

**Yes, but only through one narrow sequence of actions. The usual path is sequential.**

- **Sync call sites in production:** one only, `DeviceAdapter.checkFolder` → `core.syncNow()` (`DeviceAdapter.kt:90`). It is reached only from `SyncFoldersHolder.check` (`ui/.../SyncFolders.kt:223-224`) through `act` (`:304-314`). The shell has no other trigger:
  - no WorkManager, AlarmManager, service or periodic job (searched in `android/src`, `ui/src/commonMain` and `data/src`);
  - the gate never syncs: `Gate.update` (`Gate.kt:229-262`) calls only `start`, `folders`, `profiles` and `firstRunPending`;
  - `openAll` skips folders that are already open (`MedicAllDevice.kt:98`).
- **Reopen call sites in production:**
  - `DeviceAdapter.checkFolder` → `phone.reopen` (`DeviceAdapter.kt:94`), in the same coroutine and only after its own `syncNow` has returned, so these two never overlap with each other;
  - `DeviceAdapter.reopen` (`:54`) from `PassphraseState.submit` (`FirstRunState.kt:383`). That runs in Sync folders' passphrase step after an `UnlockAgain` (the check has finished by then), or in the gate's NeedsPassphrase state for a folder that is not open (no old core exists).
- **What allows the overlap:** `MedicAllDevice.reopen` holds `changes`, but `core()` (`MedicAllDevice.kt:62`) and `syncNow` take no device-level lock. The only thing keeping two checks of one folder apart is the holder's `busy` flag. The holder ends when Sync folders leaves the stack, but the blocking work in its `withContext(gate.io)` runs on to the `reopen` (see M1). The sequence:
  1. The person taps "Check folder now".
  2. While the sync runs, the person goes Back, opens Sync folders again and taps again.
  3. The second call takes the old core and syncs on it.
  4. The first call's `reopen` closes that core and puts in a new one.

  Profile writes in flight on `gate.io` can also meet a reopen. That is M1's write half.
- **Likelihood:** LOW today. It needs the sync to report `unlockAgain` (a passphrase changed on another device) and that sequence within the seconds a sync takes. It becomes likely as soon as a second sync trigger exists. Fix the shell side (M1 here) and the data-side fence (data review M1) before then.

### SPEC rules and plan Task 2

| Rule / item | What the shell must do | Where | Evidence (tests, not run here) | Verdict |
|---|---|---|---|---|
| R10 | Database encrypted, random key in the key store, passphrase entered once and kept; a new key sets the old database aside; nothing in Android backups | `KeyVault.kt:65-100, 150-193`; `AndroidDevice.kt:108-148` (key and passphrase stored only after a successful open; key bytes zeroed in `finally`) | `EncryptedDatabaseTest`, `AndroidDeviceTest`, `SealedDeviceFileTest` (androidTest); `MainActivityTest.dataExtractionExcludesAll_SPEC_R10` | Met. See L1 for the key-creation race |
| R11 (Recents, screenshots) | No profile shows in Recents or a screenshot with the lock on | `MainActivity.kt:113, 152-181` | `windowIsSecureWhenLockOn_SPEC_R11`, `windowIsNotSecureWhenLockOff_SPEC_R11`, `pinSetWhileReadySecuresOnPause_SPEC_R11`, `whileBuildingNothingButTheGroundShows_SPEC_R11` | Met. The Android 13+ Recents call is untested (L6) |
| R11 (timeout) | Lock past the timeout on the process lifecycle; a rotation is no trip away; the folder picker gets no grace | `LockLifecycle.kt:20-28`; `MedicAllApp.kt:177-181` | `LockLifecycleTest` (5 tests named in the plan, plus `recreatedActivityHasThePorts`) | Met |
| R11 (pick behind the lock) | A folder picked while locked waits for the unlock | `MedicAllApp.kt:135-160` | `pickResultWaitsForUnlock_SPEC_R11`, `pickResultAfterRecreateIsReleased`, `stalePickIsNotAnsweredByTheNextOne` | Met |
| R11 (fingerprint) | System strong biometric; invalidated by new enrolment; falls back to the PIN | `BiometricGate.kt:38-117`; `MainActivity.kt:217-245` (prompt cancelled on stop) | `BiometricGateTest` (unit and androidTest) | Met. The KDoc overclaims (L3) |
| R109 | Kept passphrase reopens after a peer's change; asked for only when none is kept or it is refused | `DeviceAdapter.kt:86-101` | `DeviceAdapterTest` | Met for "asks once". The report after a reopen is wrong (M2); the change flow itself is data review M2 |
| R110 | One vault, database, file store and journal per joined folder | `KeyVault.forFolder` (`KeyVault.kt:219-223`, id validated against path tricks); `AndroidDevice.kt:110-171` | `AndroidDeviceTest`, `DeviceAdapterJoinTest` | Met |
| R12 | No network call site | No URL, socket or HTTP client anywhere in `android/src/main` or `android/src/debug` (searched) | `ManifestTest.noInternetPermission_SPEC_R12` (manifest, out of scope here) | Met for the Kotlin |
| R16 | Writes to the sync folder never torn; unreachable folders detected | `SafSyncFolder.kt:68-120`; `SafTree.reachable` (`SafTree.kt:97-109`) | `SafSyncFolderTest` | Met. See M1 for sync concurrency |
| R22 | Backup folder kept across restarts; writes never torn | `MainActivity.kt:77-90`; `SafBackupTarget.kt:51-111` | `SafBackupTargetTest`, `repickOfAHeldFolderAfterRecreateKeepsItsGrant_SPEC_R110` | Met. Stale grants are kept (L2) |
| R100 | Harness in debug builds only | `android/src/debug/...` only; no main reference | none needed | Met |
| Plan Task 2: Provides | `MedicAllApp`, `DeviceAdapter`, `ActivityFingerprint`, `MainActivity`, `LockLifecycle` | as listed | — | Met in substance; the plan text is out of date (L5) |
| Plan Task 2: tests | The seven named tests | `MainActivityTest`, `LockLifecycleTest` | All seven exist by name | Present, not run |

### Before relying on it
- Add the tests named under M1 (two `checkFolder` calls on one folder with a fake whose `syncNow` blocks; assert that the second waits) and M2.
- If a debug build is ever installed on a phone that holds real records (the R09 walk phones), its debuggable flag lets `run-as` and a debugger use the app's key-store keys. That belongs to the manifest and Gradle audit; flag it there.

Not checked: nothing was built or run (Gradle is not allowed in this review), so every test above was read, not run. The manifest and Gradle files were out of scope. The androidTest bodies were read only for names. The review did not establish whether `syncNow` stops at a cancellation point before it reaches `reopen`: data and ui code was read only around the call sites, which leaves the MEDIUM confidence on M1's reachability.
