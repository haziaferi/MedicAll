plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.jetbrains.compose) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Each test JVM's heap is capped. Left to the JVM it may grow to a quarter of the machine's memory, and the Gate runs
// three test JVMs beside the Gradle and Kotlin daemons (4 GB each): a test that runs away on memory then took the whole
// CI runner down ("The runner has received a shutdown signal", #32, three times on 2026-12-07) with no test named.
// Capped, it fails as an OutOfMemoryError in its own test, which the log and the report name.
subprojects {
    tasks.withType<Test>().configureEach {
        maxHeapSize = "2g"
    }
}
