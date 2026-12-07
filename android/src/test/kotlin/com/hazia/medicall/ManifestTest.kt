package com.hazia.medicall

import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
class ManifestTest {
    // SPEC:R12 MedicAll connects only for the medicine-list refresh, which is not built yet.
    @Test
    fun noInternetPermission_SPEC_R12() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions?.toList().orEmpty()
        assertFalse("requested: $requested", "android.permission.INTERNET" in requested)
    }

    /** A debug build has a package of its own, so it never replaces a release or reads its data (B-BUILD-R02). */
    @Test
    fun debugBuildHasItsOwnPackage() {
        assertEquals("com.hazia.medicall.debug", RuntimeEnvironment.getApplication().packageName)
    }

    /**
     * The release as it ships (its merged manifest, which the Gradle build hands this test): the release package, not
     * debuggable (B-REL-001), no INTERNET (SPEC:R12), and none of the test builds' components.
     */
    @Test
    fun releaseManifestIsTheReleases() {
        val path = requireNotNull(System.getProperty("medicall.releaseManifest")) { "run through Gradle: medicall.releaseManifest is not set" }
        val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(File(path)).documentElement
        assertEquals("com.hazia.medicall", manifest.getAttribute("package"))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertTrue(
            "the release is not debuggable",
            application.getAttributeNS(ANDROID, "debuggable").let { it.isEmpty() || it == "false" },
        )
        val permissions = names(manifest, "uses-permission")
        assertFalse("requested: $permissions", "android.permission.INTERNET" in permissions)
        val components = names(manifest, "activity") + names(manifest, "provider")
        for (testOnly in listOf("StubDocumentsProvider", "WakeActivity", "HarnessActivity", "ThemePreviewActivity")) {
            assertFalse("$testOnly is in the release: $components", components.any { it.endsWith(".$testOnly") })
        }
    }

    private fun names(root: Element, tag: String): List<String> {
        val nodes = root.getElementsByTagName(tag)
        return (0 until nodes.length).map { (nodes.item(it) as Element).getAttributeNS(ANDROID, "name") }
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
