# Android app audit: MedicAll / com.hazia.medicall

The audit ran on HEAD 1db9020; the code is identical to f91e903, and only `docs/walks` changed. The auditor returned
this report in its final message and could not write files, so the main session saved it here, shortened slightly.

**Verdict:** The manifest is sound, but the app can't ship as a GitHub release yet. There is no release build type, so
the only build that exists is debuggable, and it is the one installed on the walk phones. A debuggable build undoes the
key-store sealing of the database key.

**Counts:** CRITICAL 0 · HIGH 1 · MEDIUM 5 · LOW 1 · INFO 6 · not checkable 3

**Scanned:**
- the main and debug manifests, `data_extraction_rules.xml`, and the merged debug manifest (built 2026-12-03);
- `android/build.gradle.kts`, the root build files, `gradle.properties`, `libs.versions.toml`, the wrapper
  properties, the `core`/`data`/`ui` build files and `robolectric-offline.gradle.kts`;
- `.gitignore` and the CI workflows;
- the consumer rules shipped in SQLCipher 4.19.1 and Room 2.8.4, and the native-library alignment in the debug APK;
- the manifest-related parts of `KeyVault.kt`, `MainActivity.kt` and the debug activities;
- SPEC D-R09, D-R105 and O-R06.

**Inferred from the project** (correct these and re-run if wrong):
- Android only, Kotlin Multiplatform; no Capacitor or Shizuku.
- SDK levels: minSdk 30, targetSdk 36, compileSdk 37.
- Audience: GitHub sideload only, not the Play Store (D-R105).
- Builds so far are debug only.

**Passed:**
- **Backup:** `allowBackup="false"`, and every cloud-backup and device-transfer domain is excluded.
- **Cleartext:** there is no cleartext traffic and no INTERNET permission.
- **Exported components:** only `MainActivity` is exported, as the launcher.
- **Debug-only components** sit in `src/debug` only, and no main code references them.
- **Library manifests** add only a signature-level permission and the DUMP-guarded profile-install receiver.
- **Native libraries:** the `.so` files are 16 KB-aligned.
- **Toolchain:** AGP 9.3.2 works with Gradle 9.7.1.

## HIGH

### REL-001: the only build installed on phones is debuggable

**Where:** `android/build.gradle.kts:6-30` has no build types and no signing configs, so the merged manifest has
`android:debuggable="true"`.

**Risk:** anyone with an ADB host the phone trusts can:
- run `run-as com.hazia.medicall` and copy the SQLCipher database and the sealed key and passphrase files;
- attach a debugger, which runs code as the app's own user.

The wrapping key (`KeyVault.kt:184-192`) needs no user authentication, so that code can unseal the database key and
read every record. The app lock and `FLAG_SECURE` don't help, because a debugger works below them. Walk data is invented
today; the exposure starts the day a debug build holds real records.

**Fix:** add a release build type and install only release builds on phones that hold real records. Keep USB debugging
off on those phones.

```kotlin
android {
    signingConfigs {
        create("release") {
            // From ~/.gradle/gradle.properties or CI secrets, never the repo (SPEC:R06).
            storeFile = providers.gradleProperty("medicall.storeFile").orNull?.let(::file)
            storePassword = providers.gradleProperty("medicall.storePassword").orNull
            keyAlias = providers.gradleProperty("medicall.keyAlias").orNull
            keyPassword = providers.gradleProperty("medicall.keyPassword").orNull
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }
}
```

If no debug build will ever hold real records, this is MEDIUM; the fix is the same.

## MEDIUM

### BUILD-004: no release signing config

**Where:** `android/build.gradle.kts:6-30`.

`assembleRelease` gives an unsigned APK, which Android won't install, so no GitHub release can be published.

The first signing key used becomes permanent: a sideloaded update installs only over an APK signed with the same key.
Losing that key means users must uninstall, which wipes their data.

**Fix:** use the signing block above. Keep the keystore outside the repository and back it up. `.gitignore` already
covers `*.jks`, `*.keystore` and `secrets.properties`.

### BUILD-001/002/003: R8 and resource shrinking are off; there is no `proguard-rules.pro`

Rated MEDIUM because the source is public (O-R06), so obfuscation adds nothing; what remains is size and removing
unused code. The debug APK is 44.6 MB.

SQLCipher and Room ship their own keep rules, so neither needs app rules. These need a test pass under R8:
- the patched Commons Compress classes (`SealedSevenZOutputFile.java`, `SealedAes256.java`);
- Compose Multiplatform resources;
- `isShrinkResources` together with `composeResources`.

No minified build has ever been made, so a release-only crash could exist that no debug test sees.

**Fix:** start with an empty `proguard-rules.pro`. Before the first release, run the instrumented suite and the R22
backup and restore against a minified build. One way is a build type made with `initWith(release)`, signed with the
debug key and set as `testBuildType`.

### BUILD-R02: debug and release share one applicationId

**Where:** `android/build.gradle.kts:11`.

Moving a phone from debug to release means uninstalling. That deletes the key-store wrapping key and every record not
in a synced folder or a backup.

**Fix:**
- add `applicationIdSuffix = ".debug"` to the debug build type;
- make the debug `StubDocumentsProvider` authority `${applicationId}.stubdocs` (debug manifest line 10);
- derive `StubDocumentsProvider.AUTHORITY` from the package name (`StubDocumentsProvider.kt:94`).

Now is the cheap time to do it, while the debug installs hold only invented data.

### TOOLCHAIN-001: plugin compatibility not confirmed

**Where:** `libs.versions.toml:5-8, 28, 63-70`. These pairs cross the AGP 8 to 9 boundary:
- KSP 2.3.11 with Kotlin 2.4.10 and AGP 9.3.2;
- Room 2.8.4 with KSP 2.3.11;
- Compose Multiplatform 1.12.0 with Kotlin 2.4.10;
- the Kotlin Multiplatform library plugin at 9.3.2.

The auditor had no web access to check them against the plugins' release notes. In their favour: they resolve, the
debug APK builds, and CI passes.

### BUILD-014: the JDK that runs Gradle is not pinned

CI sets JDK 21, but `jvmToolchain(21)` only picks the JDK used to compile, not the one running the Gradle daemon.

**Fix:** run `./gradlew updateDaemonJvm --jvm-version=21`, which writes `gradle/gradle-daemon-jvm.properties`.

## LOW

### CI-001: CI never builds or lints a release variant

**Where:** `gate.yml:39, 43` and `instrumented.yml:63, 73`, debug only.

**Fix:** once REL-001 lands, add `:android:lintRelease` and `:android:assembleRelease` to the Gate. Sign with a
throwaway key, or skip signing.

## INFO

- **MANIFEST-001:** the debug-only `WakeActivity` is exported with no permission. It does nothing, and adb needs it
  exported.
- **PERM-002:** `USE_BIOMETRIC` is declared without a `<uses-feature>`. Optionally add the fingerprint feature with
  `required="false"`.
- **MANIFEST-013:** when R12's medicine-list download adds INTERNET, also add a network security config that forbids
  cleartext.
- **ICON-001:** `<application>` has no `android:icon`, pending R118.
- **KEY-001:** the KeyVault wrapping key doesn't use `setUnlockedDeviceRequired(true)`. Consider adding it, and test it
  on all three R09 phones.
- **PLAY-001:** Play's health-app policy doesn't apply (D-R105).

## Not checkable without more input

- **Release merged manifest:** no release variant has ever been built.
- **Lint:** `lintRelease` was not run, because other Java processes were running.
- **TOOLCHAIN-001:** needs the plugins' release notes.

## Question for the owner

Will a debug build ever hold real records before a release build exists?
- **Yes, or not sure:** REL-001 stays HIGH.
- **No:** REL-001 drops to MEDIUM.
