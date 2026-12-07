# MedicAll

MedicAll is a safe place to gather all medical information, for one or more people: medicines and doctor's appointments, symptoms, test results and the files that come with them. Everything is encrypted on the device and in backups, and MedicAll connects to the internet only when you ask it to update the medicine list. None of it is medical advice; always consult your doctor.

Phase 1 is built: the data layer, encryption, sync and backups, with a debug-only test screen and no app screens yet. The design is in [`SPEC.md`](SPEC.md), the build plans in [`docs/plans/`](docs/plans/), and the research behind it in [`docs/research/`](docs/research/).

- Platforms: Android 11 and later first; Windows and a watch module later.
- Stack: Kotlin Multiplatform with Compose Multiplatform.
- Distribution: GitHub only.

## How changes land

Every change reaches `main` through a pull request that the owner merges, or that an agent merges on the owner's word. CI runs the full gate on each pull request, and `main`'s ruleset requires the `Gate` check to pass and blocks direct pushes, force pushes and deletion. Only when GitHub Actions or code scanning is down does the owner bypass the checks, and only while merging a pull request; an agent never does (`gh pr merge --admin`). No version tag is made before the first release (`SPEC.md`, R07).

Pick the merge method per pull request:

| Pull request | Method |
|---|---|
| A feature or a fix | **Squash**, the default: one commit on `main` |
| Commits deliberately kept clean and self-contained, each worth keeping on its own | **Rebase and merge** |
| Syncing one branch with another, never feature work | **Merge commit** |

Whoever opens a pull request names the method it expects in the description.

## How to build a release

**Packages.** The release is `com.hazia.medicall`. A debug build is `com.hazia.medicall.debug` and holds invented data only, so the two never replace or read each other. The instrumented tests run on the debug build. A third build type, `minifiedTest`, is the release exactly as R8 leaves it, signed with the debug key under a package of its own (`com.hazia.medicall.minified`, so it never takes the release's id on a phone): CI installs and launches it on emulators as a smoke check (`tools/ci-smoke-release.sh`). No test code runs against it, because R8 rewrites the Kotlin runtime code a test APK would share.

**The release key is the owner's.** Make it once, keep it outside this repository, and back it up with its passwords: a release can only be updated with the same key. For example:

```
keytool -genkeypair -v -keystore <path outside the repository>/medicall-release.jks -alias medicall -keyalg RSA -keysize 4096 -validity 10000
```

Then name it in `~/.gradle/gradle.properties` (your user folder, never the repository's `gradle.properties`, SPEC:R06):

```
medicall.storeFile=<absolute path to medicall-release.jks>
medicall.storePassword=<store password>
medicall.keyAlias=medicall
medicall.keyPassword=<key password>
```

**Build it** with `./gradlew :android:assembleRelease`. The signed APK is `android/build/outputs/apk/release/android-release.apk`; check it with `apksigner verify --print-certs` before you share it. The release is built with R8 and resource shrinking (`android/proguard-rules.pro`).

**Without the key** the build stops at `validateSigningRelease` and names the missing properties. CI builds the release unsigned with `./gradlew :android:lintRelease :android:assembleRelease -x validateSigningRelease`, so a broken release build is caught without the key ever leaving your machine.

## Licence

GPL-3.0. See [`LICENSE`](LICENSE).
