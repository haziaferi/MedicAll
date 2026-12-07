# MedicAll: fixes from the 2026-12-07 review of main, plan

**Goal:** fix what the review of `main` at f91e903 found, one PR per area, in merge order. The walk-blocking fixes land
before the phase 2 walk (plan 2026-12-02, Task 8) records results.

**Source:** four read-only reports in `docs/reviews/2026-12-07/`:
- `01-core-data.md`, whose findings are cited here as **D-**;
- `02-ui.md`, cited as **U-**;
- `03-android.md`, cited as **A-**;
- `04-android-audit.md`, cited as **B-** (its own check ids).

No finding was CRITICAL. The HIGH one is D-H1 (attachments in memory); B-REL-001 (every build is debuggable) is MEDIUM by the owner's answer below.

**How it runs:**
- One agent at a time across the whole session family, one PR at a time, in the order below. Each PR rebases onto the
  merged one before it.
- Builds use `./gradlew --max-workers=2`, one at a time, and never `./gradlew --stop`.
- Each PR is test-first where behaviour changes: the test is seen failing, then the fix makes it pass. The Gate passes
  before each push. Each PR is a squash PR, reviewed before merging, and the owner says when to merge.
- Layout-pass choices stay provisional. A visual point that blocks nothing goes to the 2b plan's Refinement list.

**Owner answer (2026-12-07):** debug builds only ever hold invented walk and test data, never real records. So
B-REL-001 is MEDIUM. PR 1 is unchanged, and a phone holding real records gets a release build only.

## PR 1: Release build and a separate debug package (before the walk)

**Why first:** giving debug a package suffix changes the package installed on the three walk phones. Doing it before the
walk means reinstalling only invented data, once.

**Findings:**
- B-REL-001, a debuggable-only build;
- B-BUILD-004, no signing config;
- B-BUILD-R02, one applicationId for debug and release;
- B-BUILD-001/002/003, R8 and resource shrinking off, no `proguard-rules.pro`;
- B-CI-001, no release variant in CI;
- B-BUILD-014, the daemon JDK not pinned.

**Files:**
- `android/build.gradle.kts`;
- a new `android/proguard-rules.pro`, empty apart from a comment;
- `android/src/debug/AndroidManifest.xml`, with the stub provider's authority set to `${applicationId}.stubdocs`;
- `StubDocumentsProvider.kt`, deriving its authority from the package name;
- `.github/workflows/gate.yml`;
- a new `gradle/gradle-daemon-jvm.properties`;
- README "How to build a release".

**Steps:**
- [x] Add a debug build type with `applicationIdSuffix = ".debug"` and `versionNameSuffix = "-debug"`.
- [x] Add a release build type with minify, shrinkResources and the optimize ProGuard file, signed from Gradle
  properties (`medicall.storeFile`, `medicall.storePassword`, `medicall.keyAlias`, `medicall.keyPassword`). They live in
  `~/.gradle/gradle.properties` or CI secrets, never the repo (R06).
  - **Owner step:** the owner creates the release keystore and its passwords and backs them up. No agent handles them.
  - Without those properties, `assembleRelease` fails at `validateSigningRelease`, naming the missing ones.
- [x] ~~Add a `minifiedTest` build type (`initWith(release)`, signed with the debug key) as `testBuildType`.~~
- [x] ~~Run the instrumented suite on it, and an R22 backup and restore. Add a keep rule only for a class a run shows R8
  broke, for example the patched Commons Compress classes in `data/src/jvmCommon/java/org/apache/...`.~~
- [x] **Changed (owner, 2026-12-07: "Split the checks"):** the instrumented suite stays on the debug build, and the shrunk
  release gets a smoke check of its own.
  - **Why:** a test APK can't run against a shrunk app. The test APK leaves out what the app ships, and R8 rewrites that
    shared code for the app alone, Kotlin's runtime included. #31's runs showed it four ways:
    - the runner crashed on removed classes (`androidx.tracing.Trace`, Kotlin's `Lambda.<init>(int)`);
    - coroutine lambdas in the test APK no longer overrode `create`, whose parameters R8 had swapped;
    - methods were made static or final under the tests;
    - fields changed type.

    Keep rules made the tests run, but each fix exposed more, and the rules froze the very code the build was meant to
    test.
  - `minifiedTest` is the release exactly as R8 leaves it, signed with the debug key and with no test code, under a
    package of its own (`com.hazia.medicall.minified`) so it never takes the release's id on a phone.
    `instrumented.yml` installs it on the API 30 and 36 emulators, launches `MainActivity` (`am start -W`), and passes
    only if first run shows, the process is alive, and the log has no FATAL EXCEPTION (`tools/ci-smoke-release.sh`).
  - R22 runs in the suite (`BackupRestoreTest`), on the debug build.
  - **Open gap:** nothing yet checks the shrunk release past first run: its database, a backup, a restore and the
    sync folder. The smoke check stops at first run, and the walk phones run the debug build. It stays open until the
    release walk step below is done.
- [x] Gate:
  - add `:android:lintRelease`;
  - add `:android:assembleRelease -x validateSigningRelease`, which builds the release without signing it.
- [x] Pin the Gradle daemon to JDK 21: `gradle/gradle-daemon-jvm.properties` with `toolchainVersion=21`, written by
  hand, because `updateDaemonJvm` in Gradle 9.7 needs a toolchain download repository (the foojay plugin) that this
  build does not use.
- [x] Make `ManifestTest` check that the debug package has the `.debug` suffix and that the release manifest is not
  debuggable.
- [ ] Walk set-up: uninstall `com.hazia.medicall` on the three phones (invented data only), then install the
  `.debug` build. Create `docs/walks/2026-phase-2.md` with that set-up.
- [ ] Release walk step, once the owner's release key exists: on one phone, install the signed release
  (`com.hazia.medicall`), go through first run with invented data, back up to a folder, and restore that backup on a
  second phone running the same release. This closes the open gap above; a class R8 is shown to break gets a keep
  rule in `android/proguard-rules.pro`, with that walk named beside it.

## PR 2: The walk blockers in the screens

**Findings:**
- **U-M2:** "Choose folder again" goes to Join, which the device refuses for a folder it already has. This also covers
  the owner's #24 ruling ("Fix all before merge", H-A: a `regrantFolder` that restores the same entry), which is
  missing from main.
- **U-M1:** a join that finishes after the person left Join pops an unrelated screen.
- **U-M3:** a failed first-run resume falls back to the purpose step, can't finish, and shows no message.
- **A-M2:** "Check folder now" that reopens the folder says "Read" without reading with the new core.
- **U-L1:** a PIN shorter than 4 digits costs one of the 5 free tries, which walk step 4 counts.
- **U-L6:** a wrong current PIN shows in the error colour, against R122.
- The two R16 tests named in U-M2 that claim more than they check.

**Files:** `DevicePort` (Ports.kt) and `DeviceAdapter.kt`, for a regrant that keeps the folder's id, key and records and
swaps only the URI and its grant. Also `MedicAllDevice` or `FolderRegistry` in `data`, `SyncFolders.kt`,
`FirstRunState.kt`, `FirstRun.kt`, the lock screen and App lock settings, and their tests.

**Steps:**
- [x] **U-M2:** add `DevicePort.regrantFolder(folderId, newUri)`, which checks that the picked tree holds the same key
  folder and passphrase file, then updates the stored URI. Release the old grant only after the new one works.
  "Choose folder again" calls it. Rewrite both R16 tests so they pick, submit and see the folder read again.
  - **As built:** `MedicAllDevice.regrant` opens the folder at the new URI with the passphrase the vault keeps. The
    device settings keep each folder's key id (`JoinedFolder.keyId`, written at join, regrant and every open), and
    the picked tree's key chain must know it (`MedicAllCore.knowsKey`): a passphrase change seals older keys in, so
    the folder's own files pass, and another folder with the same passphrase is refused, open or shut. Another joined
    folder's URI is refused too. A refusal changes nothing and the card says so. A refused pick's grant is released
    when nothing else uses it.
  - **Known limit closed** (the 2026-12-07 review of #32 rated the shut-folder case HIGH): it was the kept passphrase
    alone for a folder shut since start. What is left: a folder joined before key ids were kept, and shut since, has
    no id to check, so its pick is refused until it opens once with the kept passphrase (it then gets its id). Only
    debug builds with invented data predate this.
- [x] **U-M1:** the join's `done` acts only if Join is still the top of the stack (a `Gate.held` check, as #28 does).
  Back stays live. As built: `Gate.leave(screen, holder)` pops only while that screen is on top with that holder.
- [x] **U-M3:** a failed resume shows its words and offers "Try again". It never resets to step 1 while a folder is open.
- [x] **A-M2:** after a reopen inside `checkFolder`, sync once with the new core before reporting. The debug harness
  does the same.
- [x] **U-L1:** a PIN under 4 digits is refused on screen and never reaches the lock.
- [x] **U-L6:** app lock settings use the text colour, with words, for a wrong current PIN and its wait.

## PR 3: One sync or reopen at a time per folder

**Findings:**
- D-M1, a closed core keeps syncing beside its replacement, with its own clock and lock;
- A-M1, serialised only by the screen's `busy` flag;
- D-L3, the public plaintext-database opener;
- A-L1, two first seals racing on the wrapping key;
- A-L4, a set-aside settings file disables the orphan sweep for good.

**Steps:**
- [ ] **D-M1:** `MedicAllCore.close()` stops new work and waits for one running sync. `MedicAllDevice` keeps one sync
  lock and one HLC clock per folder, shared across reopen. Test: a sync on the old core during a reopen loses no line,
  and no two writes share a stamp.
- [ ] **A-M1:** add a lock per folder in `DeviceAdapter` around check and reopen.
- [ ] **D-L3:** move `openMedicAllDatabase(context)` to the test source set, or make it internal and rename it
  `openPlainDatabaseForTests`.
- [ ] **A-L1:** make wrapping-key creation in `KeyVault` single-flight.
- [ ] **A-L4:** keep the orphan sweep working after a set-aside settings file, as the report proposes.

## PR 4: Attachments streamed, not held whole (D-H1)

**Why here:** attachments have no screen until phase 6, so nothing hits this today. It must land before phase 6 or
before any real attachment.

**Steps:**
- [ ] Seal and open attachments as streams with a bounded buffer. Add a test that a file larger than the test heap
  seals and opens.
- [ ] `BlobSync.exchange()` compares size and hash from metadata, never by reading the file, and runs once per
  `syncNow`.
- [ ] **D-L2:** a damaged folder copy with the same size is caught by the hash and replaced (R23).
- [ ] **D-L1:** a purge put and taken back in the same merge doesn't force a full re-read.

## PR 5: The R109 passphrase change (D-M2)

This is new behaviour, not a repair: there is no change API, and nothing writes the fresh automatic and weekly backups.

- [ ] Add a data-layer change API. It writes the new key file, then a new automatic and weekly backup that open only
  with the new passphrase, and leaves the old backups untouched.
- [ ] Settings › Sync folders › "Change passphrase", with the gate's reopen on other devices (already built).
- [ ] Meet R109's Acceptance line in full. Remove the "Not checked" evidence once a test covers it.
- [ ] **Owner ruling needed** before starting: the wording and where the action lives (layout pass, provisional).

## PR 6: The Low findings left

Small findings, in one PR with one commit per area, each with a test where behaviour changes:
- **U-L2:** turning the lock off leaves the fingerprint key behind if the screen goes while the change runs.
- **U-L3:** the port contracts' KDoc doesn't say:
  - folder order;
  - how tries are counted;
  - which thread callbacks run on.
- **U-L4:** composables read the lock and the fingerprint port directly. Move those reads to holders.
- **U-L5:** the birth-date check and `todayIso()` are defined twice. Keep one.
- **A-L2:** grants of folders no longer used are never released. Release them on leave and on regrant.
- **A-L3:** the fingerprint comment overclaims. Reword it.
- **A-L5:** update plan Task 2 to the shell that exists and record its progress.
- **A-L6:** add a test for `setRecentsScreenshotEnabled`.
- **A-L7:** the harness joins only with `create = true` when the folder has no key, and guards its grant.
- **A-L8:** remove the unused entry points.
- **Comments and test names:** fix those that overclaim, among them `databaseKeyIsRandom_SPEC_R10`, and `FolderSync`'s
  "serialised" once PR 3 makes it true.
- **B-TOOLCHAIN-001:** confirm KSP, Room, Compose Multiplatform and the KMP library plugin against AGP 9.3.2 and
  Kotlin 2.4.10 from their release notes. Record the result in this plan.
- **B-KEY-001:** decide on `setUnlockedDeviceRequired(true)` after a test on the three R09 phones.
- **Info:** `<uses-feature android:name="android.hardware.fingerprint" android:required="false"/>`.

## Order and the walk

1. PR 1, then reinstall the walk phones.
2. PR 2.
3. Then the phase 2 walk (2b plan, Task 8).
4. PRs 3 to 6 after the walk, in this order. PR 3 must land before any second sync trigger (background sync) exists,
   and PR 4 before phase 6.

## Progress

- 2026-12-07: plan written from the four reports.
