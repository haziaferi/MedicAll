import com.android.build.api.dsl.SigningConfig
import kotlin.reflect.KProperty

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/**
 * The release key's four Gradle properties, kept outside the repository (SPEC:R06): one per signing field, named after
 * it (`medicall.storeFile`, `medicall.storePassword`, `medicall.keyAlias`, `medicall.keyPassword`).
 */
val releaseKeyFields = listOf(SigningConfig::storeFile, SigningConfig::storePassword, SigningConfig::keyAlias, SigningConfig::keyPassword)

/** The Gradle property that sets signing [field]. */
fun releaseKeyProperty(field: KProperty<*>): String = "medicall.${field.name}"

/** That property's value, or null when it is not set. */
fun releaseKey(field: KProperty<*>): String? = providers.gradleProperty(releaseKeyProperty(field)).orNull?.takeIf { it.isNotBlank() }

/** All four are set: the release is signed. Without them it is built unsigned, and only with -x validateSigningRelease. */
val hasReleaseKey = releaseKeyFields.all { releaseKey(it) != null }

android {
    namespace = "com.hazia.medicall"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.hazia.medicall"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The release key comes from ~/.gradle/gradle.properties or CI secrets, never the repository (SPEC:R06). The
    // owner makes the keystore and its passwords; no agent handles them (README "How to build a release").
    signingConfigs {
        create("release") {
            releaseKey(SigningConfig::storeFile)?.let { storeFile = file(it) }
            storePassword = releaseKey(SigningConfig::storePassword)
            keyAlias = releaseKey(SigningConfig::keyAlias)
            keyPassword = releaseKey(SigningConfig::keyPassword)
        }
    }

    buildTypes {
        // A package of its own, so a debug build (invented data only) never replaces or reads a release's.
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else null
        }
        // The release exactly as R8 leaves it, signed with the debug key so CI can install it without the owner's key:
        // instrumented.yml's smoke check installs and launches it on the emulators. No test code is in it or runs
        // against it: R8 rewrites the Kotlin runtime code a test APK would share, so a test APK cannot run against a
        // shrunk app (plan 2026-12-07, PR 1). The instrumented suite runs on the debug build. A package of its own, so a
        // debug-signed copy never takes the release's id on a phone, where a real release could not install over it.
        create("minifiedTest") {
            initWith(getByName("release"))
            applicationIdSuffix = ".minified"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // The exported schemas, so an instrumented test can build a file exactly as an older version left it.
    sourceSets.getByName("androidTest").assets.srcDir(rootProject.file("data/schemas"))
}

// Without the release key, AGP has no signing step for the release (it would build an unsigned APK without a word), so
// a task of the name AGP gives its own stops assembling it, saying what is missing and where it goes. The Gate builds
// the release unsigned by leaving that task out: `-x validateSigningRelease`. With the key, AGP's own task signs.
if (!hasReleaseKey) {
    val missing = releaseKeyFields.filter { releaseKey(it) == null }.map(::releaseKeyProperty)
    val noKey = tasks.register("validateSigningRelease") {
        description = "Stops a release build when the release key's Gradle properties are not set."
        doFirst {
            throw GradleException(
                "The release key is not set: ${missing.joinToString()} missing from ~/.gradle/gradle.properties " +
                    "(README \"How to build a release\"). The Gate builds the release unsigned with -x validateSigningRelease.",
            )
        }
    }
    tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" || it.name == "packageRelease" }
        .configureEach { dependsOn(noKey) }
}

// ManifestTest checks the release's merged manifest (not debuggable, the release package, no test components), which
// the debug unit tests cannot see on their own.
val releaseManifest = layout.buildDirectory.file("intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml")
tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
    dependsOn("processReleaseManifest")
    inputs.file(releaseManifest)
    systemProperty("medicall.releaseManifest", releaseManifest.get().asFile.absolutePath)
}

dependencies {
    implementation(project(":data"))
    implementation(project(":ui"))
    implementation(libs.androidx.activity.compose)
    // The app lock follows the process, not one activity (SPEC:R11).
    implementation(libs.androidx.lifecycle.process)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
}

apply(from = rootProject.file("gradle/robolectric-offline.gradle.kts"))
