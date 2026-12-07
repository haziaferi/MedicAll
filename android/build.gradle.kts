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
        // The release's code as R8 leaves it, signed with the debug key, for the instrumented tests: they run on what
        // ships, not on the debug build.
        create("minifiedTest") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            testProguardFiles("proguard-test-rules.pro")
            // What the tests call that the app itself never uses as a class (found by comparing the APKs: the file says how).
            proguardFile("proguard-minifiedtest-rules.pro")
        }
    }
    testBuildType = "minifiedTest"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // The exported schemas, so an instrumented test can build a file exactly as an older version left it.
    sourceSets.getByName("androidTest").assets.srcDir(rootProject.file("data/schemas"))
    // What the instrumented tests need inside the app (the stub documents provider, the wake activity): in the debug
    // build and in the minified one they run on, never in a release.
    for (name in listOf("debug", "minifiedTest")) sourceSets.getByName(name).kotlin.srcDir("src/testHooks/kotlin")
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

// AGP 9 makes unit tests only for testBuildType. The Robolectric tests belong to the debug build (its package, its test
// application), and the instrumented ones to minifiedTest: so debug's unit tests are switched on and minifiedTest's off.
androidComponents {
    beforeVariants { variant ->
        (variant as? com.android.build.api.variant.HasHostTestsBuilder)
            ?.hostTests?.get(com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE)
            ?.enable = variant.buildType == "debug"
    }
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
