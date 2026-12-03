# MedicAll phase 2b (thin): the first screens, implementation plan

**Goal:** someone can install MedicAll, set it up and use it without the debug harness. That means:
- first run: the purpose text, then create or join a sync folder with its passphrase, then a profile, then an optional PIN;
- unlock with the PIN or a fingerprint, or remove a forgotten PIN with the passphrase;
- open and switch profiles, and edit a profile's name, birth date, modules and device switches;
- see each sync folder's state, read it now, choose its backup folder and back up now;
- set the app lock, and read About.

This is enough for the phase 2 gate (R100: R14 and R11 hold on the three phones of R09), walked once for 2a and 2b together.

**Approach:**
- Thin pass: every layout, wording and navigation choice here is a **provisional quick fix** to reach a working app. The owner accepts them by approving this plan, which is the R95 discussion for this pass. Each one is refined in a later pass.
- Design choices come from the dedicated skills' evaluation of 2026-12-02 (summary below). Where a skill disagreed with SPEC.md, the SPEC wins unless the row says "Question for you".
- The screens live in `:ui` (common code, tested on the desktop JVM). They talk to the device through small interfaces that `:android` implements over `MedicAllDevice`, `AppLock`, `BiometricGate` and the folder picker.

**Stack:**
- Kotlin 2.4.10 and Compose Multiplatform 1.12.0 with Material 3 1.9.0, using the theme in `:ui`.
- AGP 9.3.2, minSdk 30, targetSdk 36. JUnit 4 and Robolectric 4.16.1, offline.
- New: `org.jetbrains.compose.ui:ui-test` (desktop screen tests) and `androidx.lifecycle:lifecycle-process` (process-wide foreground and background).

**Spec:** `SPEC.md`. Rules built or touched: R01, R11, R14, R16 (unreachable-folder row), R22 (choosing the backup folder), R93, R110, R114–R117, R119, R122. Phase gate R100.

**Carry out with:** `dev-engineering-suite:plan-runner`. Tick each step as it is done.

## Design evaluation (2026-12-02)

Four read-only evaluations were run on SPEC.md and the code:
- colour: color-optimization-core and visual-craft;
- layout and type: layout-architecture-core, app-register-layout and typography-spacing-core;
- platform: android-native-core and kotlin-android-patterns.

**Where the SPEC holds up:**
- the palettes and roles (`dk audit`: 8 pairs, no defects);
- the 7:1 text floors;
- no colour is the only signal (R117, R120, R53);
- the 1.25 type scale and the font pairing;
- the 4 dp grid, 10 dp corners and 48 dp targets;
- the 200% / 320 dp acceptance;
- the system number keyboard for the PIN, with no own keypad (R119; best for TalkBack);
- BIOMETRIC_STRONG with no device-credential fallback;
- process death is safe for the lock.

**Where a skill disagrees:**

| Rule | SPEC says | Skill says | Here (provisional) | Later |
|---|---|---|---|---|
| R119 vs R114 | The countdown ring is drawn in the accent | The accent is ornament: 2.16:1 on the card in Capsule light, under the 3:1 floor for marks | Ring in the accent as R119 says. The time is also in words, so nothing is lost | Owner ruling: the ring in the main colour, or record it as ornament |
| R114 / R122 | Error is 4.55:1 in Capsule dark, 4.92:1 in Murano dark (owner ruling) | 7:1 house floor | Kept (passes AA). Error lines in Body, never Caption | Revisit with the palettes |
| R119 | No submit control is listed | A 4–6 digit PIN cannot submit on its length; switch and TalkBack users need an action | The keyboard's Done key submits | **Question for you 1** |
| R116 | The band carries the title, with no back or actions | A pushed screen needs a visible back | Back arrow (on-main colour, 48 dp, "Back") and a Gear action in the band | Refine with the navigation decision |
| R16 / R01 / R12 | Syncthing moves the files; the app goes online only for the medicine list | "Sync now" suggests network use | Label "Check folder now" | **Question for you 2** |
| R116 | With two or more profiles shown, the band shows the open profile's name | Switching should cost at most 2 taps | Switch from Settings → Profiles (3 taps) | **Question for you 3** |
| R122 / R119 | A first-run passphrase or PIN mismatch has no rule | Error state for what the person entered | Error colour with an icon and words. The lock screen's wrong PIN stays in the text colour (R119) | **Question for you 4** |
| none | No success, warning, info or "selected row" roles | Needed by the status card and the profile list | Text or muted-text colour with an icon and words. The open profile gets a Check icon and the secondary container | Owner ruling on new roles, through a palette audit |

**Platform gaps the screens must close (not SPEC disagreements, but they block function or security):**
- The release manifest has no activity.
- The lock is driven by one activity's `onStop`/`onStart`, so a rotation locks the app at timeout 0.
- `FLAG_SECURE` is set only in the debug harness, so the Recents thumbnail shows data.
- `AppLock.isLocked` cannot be observed.
- Saved state could keep a PIN.
- The folder permission is kept only in the debug harness.

Tasks 1 and 2 close these.

## Applies to every task

- **Provisional:** every screen file starts with `// Provisional layout (phase 2b thin pass, owner 2026-12-02): refined later.` Wording sits in one `object <Screen>Text` per screen file (English only, R08). Italian moves these strings into resources later.
- **Theme only:** colours from `MedicAllTheme.colours`, type from `MedicAllTheme.type`, shapes and spacing from `Space` / `MedicAllShapes`, icons from `MedicAllIcons` (R93). `NoColourLiteralTest` must stay green.
- **Every screen:**
  - `verticalScroll` plus `imePadding()`, so the primary button is never under the keyboard;
  - no `maxLines` and no ellipsis, band titles included;
  - titles carry `heading()` semantics;
  - icon-only buttons have a `contentDescription`;
  - error lines, the wrong-PIN line and the countdown are polite live regions; the countdown announces at the start and the end only.
- **Secrets:**
  - A PIN, passphrase or "DELETE" field uses `remember { TextFieldState() }`, never `rememberSaveable` or `rememberTextFieldState`.
  - It is passed on as a `CharArray`, which is cleared after use, as in the harness.
- **Blocking calls:** `MedicAllDevice` and `AppLock` calls run on `Dispatchers.IO` inside the state holders. No composable calls them directly.
- **Citations:** code and tests that depend on a rule cite it as `SPEC:Rnn`, and test names end `_SPEC_Rnn`.
- **Test data:** invented names only ("Profile A", "Folder A"); R06.
- **Commits and pull requests:**
  - One branch and one squash pull request per task (R07). Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
  - Tasks 3–6 can run in parallel sessions, each in its own worktree.
- **Gradle:** `./gradlew <tasks> > build-logs/<name>.log 2>&1; echo "EXIT=$?"` from Git Bash in the repository root. Never pipe it into `tail`.
- **The Gate** (as in `.github/workflows/gate.yml`):
  - `./gradlew :core:desktopTest :data:desktopTest :ui:desktopTest :android:testDebugUnitTest :android:compileDebugAndroidTestSources`
  - `python tools/speccheck.py SPEC.md` (exit 0 or 1).
- **Review depth:**
  - Tasks 1 and 2 (lock, secrets, lifecycle) get the full independent review, with re-reviews until approved.
  - Tasks 3–6 get one review. Their Lows go to `## Refinement list` at the end of this file, not into another round.

## Already failing before this plan

Nothing: the Gate is green on `main` at `ddae82d`.

## Cases to watch

| Case | Behaviour | Test |
|---|---|---|
| Rotation or a dark-mode switch with timeout 0 | stays unlocked | `LockLifecycleTest.configurationChangeDoesNotLock_SPEC_R11`, Task 2 |
| Return from the system folder picker | locks only past the lock's timeout, like any trip away (owner, 2026-12-02); a folder picked while locked waits for the unlock and is not lost | `LockLifecycleTest.ownPickerReturnPastTimeoutLocks_SPEC_R11`, `pickResultWaitsForUnlock_SPEC_R11`, Task 2 |
| The app relocks while a profile screen is drawn | the profile screen leaves composition, and only the lock screen is in the tree | `RootTest.relockRemovesProfileContent_SPEC_R11`, Task 1 |
| A Recents thumbnail with the lock on | the window is secure | `MainActivityTest.windowIsSecureWhenLockOn_SPEC_R11`, Task 2 |
| A PIN or passphrase kept in saved state | none: no secret field is saveable | `NoSaveableSecretTest`, Task 1 (scans `ui/src` for `rememberSaveable` and `rememberTextFieldState` in files that hold a secret field) |
| A passphrase under 12 characters | Continue stays disabled; a line says "At least 12 characters" | `FirstRunTest.shortPassphraseIsRefused`, Task 3 |
| Joining before the other device's key file has arrived | "The key from your other device hasn't arrived yet. Let Syncthing finish, then try again." Nothing is written | `FirstRunTest.keyNotArrivedExplains`, Task 3 |
| A wrong passphrase on join | words and an icon; the field is kept; nothing is written | `FirstRunTest.wrongPassphraseExplains`, Task 3 |
| The 5th wrong PIN (SPEC:R11: 5 free tries, then the 30-second wait) | the keyboard closes, the field is disabled, "Try again in 0:30" and the ring show; the countdown follows the lock's clock, and a wait running at open shows too | `LockScreenTest.waitClosesKeyboardAndCounts_SPEC_R119`, `countdownFollowsTheLocksClock_SPEC_R119`, `waitRunningAtOpenShows_SPEC_R119`, Task 4 |
| Forgot PIN with a wrong passphrase | stays locked; says so | `LockScreenTest.forgotPinWrongPassphraseStaysLocked_SPEC_R11`, Task 4 |
| A fingerprint key invalidated (new fingerprint enrolled) | fingerprint turns off and the PIN field stays; says so once | `LockScreenTest.lostFingerprintFallsBackToPin`, Task 4 |
| A birth date after today or before 1900-01-01 | refused with words; nothing saved | `ProfileDetailTest.birthDateOutOfRangeRefused_SPEC_R14`, Task 5 |
| The open profile moved to the bin | opens the next shown profile, or the Profiles list if none is left | `ProfilesTest.binningOpenProfileMovesOn_SPEC_R110`, Task 5 |
| A second profile becomes shown | every band leads with the open profile's name, with the title as a Caption (not on Profiles or Settings) | `BandTest.twoShownProfilesPutNameFirst_SPEC_R116`, Task 1 |
| A folder that can't be reached (permission lost) | the card leads with "Can't reach this folder. Nothing was lost." and "Choose folder again" | `SyncFoldersTest.unreachableFolderOffersRepick_SPEC_R16`, Task 6 |
| "Check folder now" returns `unlockAgain` | asks for the folder's passphrase once, then reopens | `SyncFoldersTest.unlockAgainAsksPassphrase_SPEC_R109`, Task 6 |
| 200% font at 320 dp | no text is cut on any screen | `assertNoTextCut()` in every screen test (Task 1 helper) |

## Questions for you

**Answered 2026-12-02:** the owner accepted every default below, on the condition that none contradicts the SPEC and each suits real use. Checked as follows:
- 1 keeps R119's control list. The system keyboard's Done key is reachable with TalkBack and switch access.
- 2 matches R01 and R12, since the app only reads the folder.
- 3 keeps R116. Most phones hold one profile, so the extra tap falls on carers only, and it is refined later.
- 4 follows R122's own wording ("what the person entered"); R119's exemption covers only unlocking.
- 5 adds controls to the band without removing anything R116 requires.

The owner accepted these five defaults (2026-12-02). They remain provisional, as the whole layout pass is.

1. **Unlock button on the lock screen?** Planned as the keyboard's Done key only, as R119 lists no button (provisional, Task 4). A visible "Unlock" button helps switch-access users and needs an R119 ruling. **Answered (owner, 2026-12-02):** the Done key only, no visible button.
2. **What is "Sync now" called?** Planned as "Check folder now" (provisional, Task 6). The app only reads the folder; Syncthing does the moving.
3. **Switching profiles from the band?** Planned through Settings → Profiles (provisional, Task 5). With a ruling on R116, tapping the profile name in the band could open a sheet of the shown profiles (2 taps).
4. **First-run mismatch colour:** planned as the error colour with an icon and words (provisional, Task 3), as R122 reads "what the person entered". The alternative is the text colour, as on the lock screen.
5. **Navigation:** planned as a Gear in the band opening a Settings list (Profiles, Sync folders, App lock, About), with no bottom bar until phase 3 brings frequent destinations (provisional, Tasks 1 and 6).

---

### Task 1: Ports, the gate and the band in `:ui`

**Files:**
- create `ui/src/commonMain/kotlin/com/hazia/medicall/ui/app/{Ports.kt, Gate.kt, Screen.kt, Root.kt, Band.kt}`;
- test in `ui/src/desktopTest/kotlin/com/hazia/medicall/ui/app/{RootTest.kt, BandTest.kt, FakeDevice.kt, ScreenAsserts.kt, NoSaveableSecretTest.kt}`;
- change `gradle/libs.versions.toml` and `ui/build.gradle.kts`.

**Depends on:** none

**Provides:**
- `interface DevicePort` (in `Ports.kt`), all `suspend` unless marked:
  - `start(): List<FolderView>` (sweep, then open all);
  - `fun folders(): List<FolderView>`;
  - `join(label: String, folderUri: String, passphrase: CharArray): Opening`;
  - `reopen(folderId: String, passphrase: CharArray): Opening`;
  - `profiles(): List<ProfileView>` (shown or not; not those in the bin);
  - `addProfile(folderId: String, name: String, birthDate: String?): String`;
  - `rename(ref: ProfileRef, name: String)`;
  - `setBirthDate(ref: ProfileRef, date: String?)`;
  - `setModule(ref: ProfileRef, module: ModuleView, on: Boolean)`;
  - `setShownHere(ref: ProfileRef, on: Boolean)`, `setRemindersHere(ref: ProfileRef, on: Boolean)`, `setPaletteHere(ref: ProfileRef, palette: Palette)`;
  - `moveToBin(ref: ProfileRef)`;
  - `checkFolder(folderId: String): FolderCheck`;
  - `setBackupFolder(folderId: String, uri: String)`;
  - `backUpNow(folderId: String): String?` (null when written, otherwise the failure in words);
  - `fun removeForgottenPin(passphrase: CharArray): Verdict`;
  - `fun look(): DeviceLook`;
  - `val lock: AppLock`.
- The other interfaces:
  - `interface FingerprintPort { fun available(): Boolean; fun enroll(); fun forget(); fun ask(passed: () -> Unit, notPassed: (String) -> Unit, lost: () -> Unit) }`;
  - `fun interface FolderPicker { fun pick(done: (uri: String?) -> Unit) }`.
- The view types:
  - `data class FolderView(val id: String, val label: String, val open: Boolean, val reachable: Boolean, val backupChosen: Boolean)`;
  - `data class ProfileRef(val folderId: String, val profileId: String)`;
  - `data class ProfileView(val ref: ProfileRef, val name: String, val birthDate: String?, val modules: Set<ModuleView>, val shown: Boolean, val remindersHere: Boolean, val palette: Palette)`;
  - `enum class ModuleView { MEDICINES, LOG, RESULTS, CALENDAR }`;
  - `sealed interface Opening { data object Ready; data class Refused(val reason: Unlock) }`;
  - `sealed interface FolderCheck { data class Read(val changed: Int, val waiting: Int); data object UnlockAgain; data object Unreachable }`.
- `class Gate(device: DevicePort, io: CoroutineDispatcher)`, which lives as long as the process. The activity-bound ports come and go with the activity through `fun attach(fingerprint: FingerprintPort, picker: FolderPicker)` and `fun detach()`. While detached, `fingerprint` and `picker` are null, and screens hide what needs them.
- More of `Gate`:
  - `val state: StateFlow<GateState>` with `GateState = Starting | NeedsFolder | NeedsPassphrase(folder: FolderView) | Locked | Ready`;
  - `val openProfile: StateFlow<ProfileRef?>` (first shown profile at start; not kept across starts, provisional);
  - `val stack: SnapshotStateList<Screen>`;
  - `fun push(s: Screen)`, `fun back(): Boolean`;
  - `fun refresh()`, called after foreground, unlock, a lock change and a profile change.
- `sealed interface Screen { Home; Settings; Profiles; ProfileDetail(ref); NewProfile(folderId); SyncFolders; JoinFolder; LockSettings; About }`.
- `@Composable fun Root(gate: Gate)`:
  - draws only the lock screen while `Locked`, first run while `NeedsFolder`, and the passphrase screen while `NeedsPassphrase`;
  - otherwise draws the top of `stack`;
  - one placeholder `@Composable` per screen, each in its own file under `ui/.../screens/<name>/`, which Tasks 3–6 replace.
- `@Composable fun Band(title: String, profileName: String?, onBack: (() -> Unit)?, onSettings: (() -> Unit)?)`, per R116's values.
- In tests: `class FakeDevice : DevicePort` with scriptable results, `FakeFingerprint`, and `fun SemanticsNodeInteractionsProvider.assertNoTextCut()` (fontScale 2, width 320 dp; fails on any text node whose layout `hasVisualOverflow`).

- [ ] Add `compose-ui-test = { group = "org.jetbrains.compose.ui", name = "ui-test", version.ref = "composeMultiplatform" }` to the catalogue and to `desktopTest` dependencies in `ui/build.gradle.kts`.
- [ ] Write the tests first:
  - `RootTest.lockedShowsOnlyLock_SPEC_R11`;
  - `RootTest.relockRemovesProfileContent_SPEC_R11`: Ready on Home with a PIN set and unlocked. Then `lock.onBackground()`, the fake clock moved past the timeout, `lock.onForeground()` and `refresh()` → no node with the profile's name exists. (`AppLock.isLocked` has a private setter, so tests drive it through its clock.)
  - `RootTest.noFolderShowsFirstRun_SPEC_R110`;
  - `RootTest.backPopsStackButNotPastHome`;
  - `BandTest.oneShownProfileShowsTitle_SPEC_R116`, `BandTest.twoShownProfilesPutNameFirst_SPEC_R116`;
  - `BandTest.backHasLabelAnd48dp`;
  - `NoSaveableSecretTest.secretFieldsAreNotSaveable`.
- [ ] Run `./gradlew :ui:desktopTest --tests '*app.*'`. Expected: compile failure, `Unresolved reference 'Gate'`.
- [ ] Write the code to the signatures above.
- [ ] Run the same command. Expected: `BUILD SUCCESSFUL`, all `app.*` tests pass. Then the Gate.
- [ ] Commit: "Screens' ports, gate and band (SPEC:R11, R110, R116)". Pull request with full review.

### Task 2: The Android shell: one process-wide device, `MainActivity`, the lock lifecycle

**Files:**
- create `android/src/main/kotlin/com/hazia/medicall/{MedicAllApp.kt, MainActivity.kt, DeviceAdapter.kt, LockLifecycle.kt}`;
- create `android/src/main/res/xml/data_extraction_rules.xml`;
- change `android/src/main/AndroidManifest.xml`, `android/build.gradle.kts`, `gradle/libs.versions.toml`, and `android/src/debug/.../HarnessActivity.kt` (it takes the device from `MedicAllApp` and no longer builds its own);
- tests in `android/src/test/kotlin/com/hazia/medicall/{MainActivityTest.kt, LockLifecycleTest.kt}`.

**Depends on:** Task 1

**Provides:**
- `open class MedicAllApp : Application`:
  - `open fun makeDevice(): DevicePort` (default `DeviceAdapter(AndroidDevice(this), this)`);
  - `val gate: Gate by lazy { Gate(makeDevice(), Dispatchers.IO) }`;
  - the pending folder pick, held by the process (`pickStarted`, `pickReturned`, `pickFailed`, `ownPickerOpen` read-only): a result whose activity is gone releases only a grant that pick made, and a folder picked while the lock is closed waits for the unlock (owner, 2026-12-02).
  Robolectric tests use `@Config(application = TestMedicAllApp::class)`, whose `makeDevice()` returns a fake;
- `class DeviceAdapter(device: AndroidDevice, context: Context) : DevicePort` (maps `Unlock`, `Module`, `SyncReport` and `SafTree.reachable()`);
- `class ActivityFingerprint(activity: ComponentActivity) : FingerprintPort` over `BiometricGate`, keeping the `CancellationSignal` and cancelling it in `onStop`;
- `MainActivity : ComponentActivity`:
  - exported, the launcher, `windowSoftInputMode="adjustResize"`;
  - `enableEdgeToEdge()`;
  - `FLAG_SECURE` set before `setContent` and cleared only while `lock.isOn` is false (SPEC:R11);
  - `gate.attach(ActivityFingerprint(this), picker)` in `onCreate`, and `gate.detach()` in `onDestroy`;
  - `setContent { MedicAllTheme(...) { Root(app.gate) } }`;
  - its `FolderPicker` uses `registerForActivityResult(OpenDocumentTree())`, hands the pick to `MedicAllApp`'s holder, and takes read and write persistable permission;
- `class LockLifecycle(lock: AppLock, app: MedicAllApp) : DefaultLifecycleObserver` on `ProcessLifecycleOwner`:
  - `onStop` → `lock.onBackground()`;
  - `onStart` → `lock.onForeground()`, then `gate.refresh()`. The app's own folder picker is a trip away like any other: the owner capped its grace at the lock's timeout (2026-12-02), which is what `onForeground` already does, so there is no exemption;
- the manifest's `android:dataExtractionRules`, excluding everything.

- [ ] Add `androidx-lifecycle-process`, pinned to the lifecycle version `./gradlew :android:dependencies` already resolves through activity-compose, so no second lifecycle version enters.
- [ ] Write the tests first (Robolectric, `ActivityScenario`, a fake `DevicePort` injected through `MedicAllApp`):
  - `MainActivityTest.mainActivityIsExportedLauncher`;
  - `MainActivityTest.windowIsSecureWhenLockOn_SPEC_R11`;
  - `MainActivityTest.dataExtractionExcludesAll_SPEC_R10`;
  - `LockLifecycleTest.configurationChangeDoesNotLock_SPEC_R11` (timeout 0, `scenario.recreate()`, still unlocked);
  - `LockLifecycleTest.backgroundPastTimeoutLocks_SPEC_R11`;
  - `LockLifecycleTest.ownPickerReturnPastTimeoutLocks_SPEC_R11` and `pickResultWaitsForUnlock_SPEC_R11` (owner, 2026-12-02; replaced `ownPickerReturnDoesNotLock`).
  - `ManifestTest.noInternetPermission_SPEC_R12` must stay green.
- [ ] Run `./gradlew :android:testDebugUnitTest --tests '*MainActivityTest*' --tests '*LockLifecycleTest*'`. Expected: compile failure on `MedicAllApp`.
- [ ] Write the code.
- [ ] Run the same command, then the Gate, then `./gradlew :android:assembleRelease`. Expected: all pass, and the release APK has one launcher activity.
- [ ] Commit: "Android shell: one device per process, MainActivity, lock on the process lifecycle (SPEC:R10, R11)". Pull request with full review.

### Task 3: First run

**Files:** create `ui/src/commonMain/.../ui/screens/firstrun/{FirstRun.kt, FirstRunState.kt}`; test `ui/src/desktopTest/.../screens/firstrun/FirstRunTest.kt`.

**Depends on:** Task 1 (shares no files with Tasks 4–6)

**Provides:** `@Composable fun FirstRun(gate: Gate)`. The same `PassphraseStep` composable serves `NeedsPassphrase` and the "Join another folder" route of Task 6.

**Layout:** no band (R116), ground, device palette. Steps, each titled in Heading with "Step n of 5" in Caption:
1. **Purpose:** the R01 English text verbatim, then "Continue".
2. **Folder:** "Create a new sync folder" / "Join one you already use". Both open the folder picker, which shows the folder name when chosen.
3. **Passphrase:** Create asks for it twice; Join asks once. It has show and hide (Eye/EyeSlash) and the line "Keep it like a recovery code. It can't be recovered." Continue is disabled under `MIN_PASSPHRASE` (12), with the reason in words. A `Refused` reason maps to words with the Info icon.
4. **Profile:**
   - When the folder is new: a name, plus an optional birth date (ISO entry, 1900-01-01..today).
   - When the folder already holds profiles: a list of switches setting which profiles are shown on this device.
5. **App lock (optional):** "Set a PIN" (4–6 digits, entered twice) or "Not now".

- [ ] Write the tests first:
  - `purposeTextIsVerbatim_SPEC_R01`;
  - `orderIsFolderThenPassphraseThenProfile_SPEC_R110`;
  - `shortPassphraseIsRefused`;
  - `mismatchedPassphraseShowsErrorWithIcon_SPEC_R122`;
  - `wrongPassphraseExplains`;
  - `keyNotArrivedExplains`;
  - `joinShowsExistingProfilesAsSwitches_SPEC_R110`;
  - `pinStepIsSkippable_SPEC_R11`;
  - `noTextCutAt200Percent_SPEC_R115`.
- [ ] Run `./gradlew :ui:desktopTest --tests '*FirstRunTest*'`. Expected: failures (the placeholder has no content).
- [ ] Write the code.
- [ ] Run it again. Expected: all pass. Then the Gate.
- [ ] Commit: "First run: purpose, folder, passphrase, profile, optional PIN (SPEC:R01, R109, R110, R11)".

### Task 4: Lock screen and Forgot PIN

**Files:** create `ui/src/commonMain/.../ui/screens/lock/{LockScreen.kt, ForgotPin.kt}`; test `.../screens/lock/LockScreenTest.kt`.

**Depends on:** Task 1

**Provides:** `@Composable fun LockScreen(gate: Gate)`, following R119.

**Layout:** top to bottom:
- the wordmark (Display, text colour);
- the PIN field: `KeyboardType.NumberPassword`, `ImeAction.Done` submits, masked, focused on open;
- "Use fingerprint" as a secondary button, shown when fingerprint is on (the prompt opens on its own when the screen opens);
- "Forgot your PIN?" in the link colour, 48 dp target.

Behaviour:
- **Wrong PIN:** "Wrong PIN. n tries left before a wait." with the Info icon, all in the text colour. Never `isError` (R119, R122).
- **Wait:** the keyboard closes, the field is disabled, and "Try again in m:ss" (tabular figures) shows beside the accent ring.
- **Forgot PIN:** a passphrase field. If more than one folder is joined, any of their passphrases works. On `Ok`, the PIN is removed and fingerprint is forgotten.

- [ ] Write the tests first:
  - `pinFieldUsesNumberPasswordKeyboard_SPEC_R119`;
  - `doneSubmits`;
  - `wrongPinShowsWordsAndIconNoErrorState_SPEC_R119`;
  - `waitClosesKeyboardAndCounts_SPEC_R119`;
  - `fingerprintButtonOnlyWhenOn_SPEC_R11`;
  - `lostFingerprintFallsBackToPin`;
  - `forgotPinRemovesPinWithPassphrase_SPEC_R11`;
  - `forgotPinWrongPassphraseStaysLocked_SPEC_R11`;
  - `noTextCutAt200Percent_SPEC_R115`.
- [ ] Run `./gradlew :ui:desktopTest --tests '*LockScreenTest*'`. Expected: failures.
- [ ] Write the code.
- [ ] Run it again. Expected: all pass. Then the Gate.
- [ ] Commit: "Lock screen and Forgot PIN (SPEC:R11, R119)".

### Task 5: Home, Profiles and profile detail

**Files:** create `ui/src/commonMain/.../ui/screens/profiles/{Home.kt, ProfileList.kt, ProfileDetail.kt, NewProfile.kt}`; tests `.../screens/profiles/{ProfilesTest.kt, ProfileDetailTest.kt}`.

**Depends on:** Task 1

**Provides:**
- **Home:** the band (the profile's palette), plus one Body line: "This profile is ready. Medicines arrive in the next update." Gear → Settings.
- **Profiles:** a band with the title only, in the device palette.
  - Rows are grouped by folder when there is more than one. Each row holds a circle in the profile's main colour with its initial in on-main, the name in Body and the birth date in Caption.
  - The open profile has a Check icon on the secondary container.
  - Tap: opens it and returns Home. The trailing Gear opens Detail.
  - "Add profile" is the last row; it chooses the folder when more than one is joined.
- **Detail:**
  - name;
  - birth date;
  - module switches (Medicines, Daily log and trackers, Results, Calendar; R14);
  - "Shown on this device" and "Reminders on this device" (R110);
  - a palette choice of four;
  - last, "Move to bin" (it goes to the bin, which takes no typed confirmation; R19 applies only to emptying the bin).
  - Switch rows are `toggleable(role = Role.Switch)`, merged with their text.

- [ ] Write the tests first:
  - `ProfilesTest.tapOpensProfile`;
  - `ProfilesTest.groupedByFolderWhenTwo_SPEC_R110`;
  - `ProfilesTest.binningOpenProfileMovesOn_SPEC_R110`;
  - `ProfilesTest.newProfileHasEveryModuleOn_SPEC_R14`;
  - `ProfileDetailTest.moduleSwitchAffectsOnlyThatProfile_SPEC_R14`;
  - `ProfileDetailTest.birthDateOutOfRangeRefused_SPEC_R14`;
  - `ProfileDetailTest.remindersSwitchIsPerDevice_SPEC_R110`;
  - `ProfileDetailTest.switchRowsAreMergedToggles`;
  - `noTextCutAt200Percent_SPEC_R115` in both.
- [ ] Run `./gradlew :ui:desktopTest --tests '*ProfilesTest*' --tests '*ProfileDetailTest*'`. Expected: failures.
- [ ] Write the code.
- [ ] Run it again. Expected: all pass. Then the Gate.
- [ ] Commit: "Home, profiles and profile detail (SPEC:R14, R110, R116)".

### Task 6: Settings, sync folders, app-lock settings, About

**Files:** create `ui/src/commonMain/.../ui/screens/settings/{Settings.kt, SyncFolders.kt, LockSettings.kt, About.kt}`; tests `.../screens/settings/{SyncFoldersTest.kt, LockSettingsTest.kt, AboutTest.kt}`.

**Depends on:** Task 1. The "Join another folder" route uses Task 3's `PassphraseStep`, so if Task 3 is not merged yet, it pushes `Screen.JoinFolder` to Task 1's placeholder.

**Provides:**
- **Settings:** a band titled "Settings" (device palette), with rows for Profiles, Sync folders, App lock and About.
- **Sync folders:** one card per folder, holding:
  - the label;
  - the state in words with an icon: "Read 10:42, 3 changes", or "Waiting for 2 lines from a device ahead in time";
  - the backup folder: chosen, or "No backup folder yet".
  - Actions:
    - "Check folder now" (primary);
    - "Choose backup folder";
    - "Back up now";
    - "Join another folder".
  - When unreachable, the card leads with "Can't reach this folder. Nothing was lost." and the primary action becomes "Choose folder again" (R16).
  - `UnlockAgain` opens the passphrase step, then `reopen`.
- **App lock:**
  - the lock on or off (setting a PIN twice, or turning it off with the current PIN);
  - "Change PIN";
  - "Lock after" 0/1/5/15 minutes (`TIMEOUTS`);
  - "Fingerprint", shown only when `available()`.
- **About:** the band, the R01 text verbatim, the version name, and licences from `ThirdPartyNotices.all`.

- [ ] Write the tests first:
  - `SyncFoldersTest.checkShowsReadCounts_SPEC_R16`;
  - `SyncFoldersTest.unreachableFolderOffersRepick_SPEC_R16`;
  - `SyncFoldersTest.unlockAgainAsksPassphrase_SPEC_R109`;
  - `SyncFoldersTest.backupFolderChoiceIsKept_SPEC_R22`;
  - `SyncFoldersTest.backupFailureIsWordsNotCrash_SPEC_R22`;
  - `LockSettingsTest.timeoutOffersOnlySpecValues_SPEC_R11`;
  - `LockSettingsTest.changePinNeedsOldPin_SPEC_R11`;
  - `LockSettingsTest.fingerprintRowHiddenWhenUnavailable`;
  - `AboutTest.purposeTextIsVerbatim_SPEC_R01`;
  - `AboutTest.listsLicences`;
  - `noTextCutAt200Percent_SPEC_R115` in each.
- [ ] Run `./gradlew :ui:desktopTest --tests '*screens.settings.*'`. Expected: failures.
- [ ] Write the code.
- [ ] Run it again. Expected: all pass. Then the Gate.
- [ ] Commit: "Settings: sync folders, app lock, About (SPEC:R01, R11, R16, R22)".

### Task 7: Design check of the renders

**Files:**
- create `ui/src/desktopTest/.../screens/ScreenRenders.kt`, which writes one PNG per screen and state to `ui/build/renders/`, in Albarello light and dark, at 360 dp and at 320 dp with 200% font;
- append the findings to this plan's `## Refinement list`.

**Depends on:** Tasks 3–6

- [x] Run `./gradlew :ui:desktopTest --tests '*ScreenRenders*'`. Expected: about 40 PNGs in `ui/build/renders/`. (64: 16 screen states × light/dark × two sizes.)
- [x] Run the `creative-design-suite:design-auditor` agent on `ui/` and the renders. Run `creative-design-suite:design-critique-plus` on the renders.
- [x] Fix now only the findings that block function or accessibility: cut text, a target under 48 dp, a missing label, contrast under the SPEC's floors. Everything else goes to the refinement list with its rule id.
- [x] Gate green. Commit: "Phase 2b design check: renders and fixes that block use".

### Task 8: The phase 2 walk (2a and 2b together)

**Files:** create `docs/walks/2026-phase-2.md`, built from `docs/walks/2026-phase-2a.md`'s five steps, walked through the screens instead of the harness, plus these three:
- **6.** First run on the Nord CE4 Lite from a clean install.
- **7.** Rotate and switch to dark at timeout 0: stays unlocked. Recents shows a blank thumbnail with the lock on.
- **8.** 200% system font at 320 dp (`adb shell wm size 720x1600`, `wm density 360`, font scale 2.0): nothing is cut on any screen.

**Depends on:** Tasks 2–7

- [ ] Install the debug build on the 9 Pro, 6T and Nord CE4 Lite. Check the launcher in a separate command before each run. The owner sets up the Syncthing shares as in the 2a table.
- [ ] Walk steps 1–8 on all three phones and fill in the table.
- [ ] Commit the walk record. Pull request: "Phase 2 gate: profiles and the app lock on three phones (SPEC:R100, R14, R11)".

## Proof for the whole plan

- The Gate passes on `main` after Task 8's merge.
- `./gradlew :android:assembleRelease` produces an APK whose only launcher is `MainActivity`, with no `INTERNET` permission.
- `docs/walks/2026-phase-2.md` records steps 1–8 passing on all three phones, which is R100's phase 2 gate.

## Refinement list

Filled in by Tasks 3–7. These are the provisional choices to revisit before version 1, each with its rule. It starts with the evaluation's "Later" column:
- R119 ring contrast;
- error headroom in dark mode;
- success, warning, info and selected roles;
- a "why disabled" cue;
- the hit-area ladder 24/40/48/56;
- Label vs Caption contrast;
- body line height 26 on the 4 dp grid;
- a bottom bar once phase 3 exists;
- the switcher's form;
- Italian strings into resources (R08);
- the passphrase-change flow and its fresh backups (R109);
- leaving a folder, releasing its URI permission;
- `androidx.biometric` in place of the platform prompt.

From Task 7's design check (2026-12-03): 64 renders in Albarello light and dark, at 360 dp and at 320 dp with 200% font, reviewed by the design auditor and then by a critique pass on the renders. None of these blocks use; each waits for the refinement pass:
- R116: the primary action has two forms. It is full width at 48 dp in first run, the lock screen and Sync folders, but content width at Material's 40 dp in New profile, Profile detail (Save, Move to bin) and Failed. Pick one.
- R116: secondary buttons are drawn as tall and as wide as the primary they serve: "Join one you already use", "Not now", "Choose backup folder" and "Back up now". It goes with the hit-area ladder above.
- R116: Sync folders' full-width buttons left-align their label; first run centres it.
- R122: the disabled fill is tuned against the card, but on the ground it is 1.01:1 (#FEF4DE on #F5F4F0), so a disabled "Continue" or "Set a PIN" reads as a cream highlight, not as disabled. Disabled controls are exempt from WCAG.
- R114: muted text on the ground in Albarello light is 7.06:1, with 0.06 of headroom. Any tint change breaks it.
- R116: at 200% font the avatar pill on a profile row stretches into an oval, because `defaultMinSize(40)` grows with its label. Use a fixed size that scales with the font.
- R117: at 200% font, 24 dp icons beside text drawn twice as large look small (the lines in Sync folders and App lock). Decide whether icons scale with text.
- R115: at 200% font on 320 dp, the profile row's text column is narrow, so "Profile A" wraps word by word. The avatar, the open mark and the gear take about 150 dp. Consider stacking the row at large text.
- R119 (kept, owner answer 1): the Done key is the lock screen's only submit, so switch users have no visible button.
- R119 (copy): when a check fails on the last try, the lock screen says "Couldn't check that. Try again." right above "Try again in 0:30", so it tells the person to try again while a wait runs. Say only what happened while the wait shows.

Also rendered, at the review's request: 10 states with words in them, in the same four looks. They are the lock screen after a wrong PIN, during a wait, at Forgot PIN and after "Couldn't check that"; the gate asking for a folder's passphrase; Sync folders with a folder out of reach and with a failed backup; Profile detail refusing a birth date and failing to save; and Profiles unable to read the folders. Nothing in them is cut, every control has a label, and every colour clears its floor: error on the card and the ground 8.98 to 10.21:1, the wait ring 3.00:1 (light) and 8.89:1 (dark). Disabled labels are 3.54 to 4.09:1 and exempt from WCAG.

Fixed in Task 7, as blocking use:
- R122: on the open profile's row, the birth date and "Not shown on this device" were muted text on the secondary container, at 6.55:1 light and 4.80:1 dark against R122's 7:1. They now take the text colour: 11.99:1 and 7.50:1.
- R115: at 200% font on 320 dp, "Born 1990-04-25" broke inside the year ("Born 19" / "90-04-25"). It now breaks only after a hyphen. Test: `ProfileRowTextTest.birthDateBreaksOnlyAtAHyphen_SPEC_R115`.

## Progress

- Plan fixes before Task 1 (2026-12-02): `Gate` gets the activity ports through `attach`/`detach`; the relock test drives `AppLock` through its clock; Task 2's `MedicAllApp.makeDevice()` and `TestMedicAllApp` seam.
- Task 1: implemented — commit 5ddec5e on `claude/phase-2b-task-1` — `:ui:desktopTest --tests '*app.*'` → 8 passed; full Gate BUILD SUCCESSFUL, speccheck exit 0. Implementer's doubt carried into review: Task 5 has no way to set the open profile (`Gate.openProfile` is read-only).
- Task 1 review (Opus): needs fixes. H1 the gate stayed Ready for one device call after a relock (R11); H2 a device exception crashed the app or left it blank. Fix round 1 started, also taking M3 (no composable calls the device; Gate owns `profiles`), M4 (cut detector self-test, node bounds), M5 (R116's condition built in the Gate), M6 (test dispatcher), L8, L9, and `Gate.open(ref)` for Task 5. Left open: L7 secret-scan heuristic, L10 `refresh()` in `init`, L11 Placeholder in Root.kt, L12 JoinFolder has no back arrow (Task 3 decides).
- Task 1 fix round 1: done — commits 232a827, 9ce6ef9 (`Gate.device`/`io` made `internal` for the screens' state holders) — `:ui:desktopTest` green, full Gate green. Re-review: all findings fixed, no new Critical or High. Two new Lows taken at once (a lock-state write race, R11; a lost `open` tap), as `MutableStateFlow.update`. Lows left open: errors swallowed with no trace (a later task shows the stuck `Starting` state); `ScreenAssertsTest` inside `ScreenAsserts.kt`; the synchronous `isLocked` read in `refresh()` (a `@Volatile` read, accepted).
- Task 1: done — commits 5ddec5e..48508cb, PR #21 — full Gate BUILD SUCCESSFUL, speccheck 0/0/0 (rerun by the runner).
- Task 1, gaps found on the owner's request (2026-12-02): commit bdf5038. With no shown profile the base is Profiles; with every folder out of reach it is SyncFolders (R16); a failed start shows `Failed` with Try again. Scoped check: two Mediums, a lock-screen dead end after unlock and a stack snapshot-conflict crash. Fixed in d51ad0f: `lastGood`, and an immutable stack under a synchronized write. Re-review approved. Lows left open: the timing test runs on real IO and leaves coroutines running; a GateTest comment overstates the test; `ifEmpty { Home }` hides an empty stack.
