package com.hazia.medicall

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.hazia.medicall.ui.app.FailedText
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.Screen
import com.hazia.medicall.ui.screens.settings.AboutText
import com.hazia.medicall.ui.screens.settings.SyncFoldersText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.time.Duration
import java.util.Properties
import java.util.concurrent.CountDownLatch
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(application = TestMedicAllApp::class)
class MainActivityTest {
    private val app get() = RuntimeEnvironment.getApplication() as TestMedicAllApp

    @Test
    @Suppress("DEPRECATION") // adjustResize, the manifest value the test checks, is deprecated since API 30
    fun mainActivityIsExportedLauncher() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        val found = app.packageManager.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
            .map { it.activityInfo }.firstOrNull { it.name == MainActivity::class.java.name }
        requireNotNull(found) { "MainActivity is not a launcher" }
        assertTrue(found.exported)
        // The keyboard resizes the window, so the primary button is never under it.
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, found.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
    }

    @Test
    fun windowIsSecureWhenLockOn_SPEC_R11() {
        app.testDevice.pinSetAndUnlocked()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.onActivity { assertTrue("lock on: FLAG_SECURE", it.isSecure()) }
        }
    }

    @Test
    fun whileBuildingNothingButTheGroundShows_SPEC_R11() {
        val held = CountDownLatch(1)
        app.buildHeld = held
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            assertEquals(Boot.Building, app.boot.value)
            scenario.onActivity {
                assertEquals("no screen of the app while building", emptyList<String>(), screenTexts(it))
                assertTrue(it.isSecure())
            }
            held.countDown()
            app.awaitGate { it == GateState.Ready }
            scenario.onActivity { assertTrue("Root once built: ${screenTexts(it)}", screenTexts(it).isNotEmpty()) }
        }
    }

    @Test
    fun deviceThatFailsToBuildShowsTryAgain() {
        app.failingBuilds = 1
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitMain({ "${app.boot.value}" }) { app.boot.value == Boot.Broken }
            scenario.onActivity {
                assertTrue(screenTexts(it).toString(), FailedText.words in screenTexts(it))
                assertTrue("nothing known of the lock: kept secure", it.isSecure())
                clickText(it, FailedText.tryAgain)
            }
            app.awaitGate { it == GateState.Ready }
            assertEquals(2, app.builds.get())
            scenario.onActivity { assertFalse(FailedText.words in screenTexts(it)) }
        }
    }

    @Test
    fun pickerWithNoAppToAnswerGivesNull() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var picked: String? = "not answered"
            scenario.onActivity {
                // No activity on this device answers OPEN_DOCUMENT_TREE.
                shadowOf(app as android.app.Application).checkActivities(true)
                requireNotNull(app.builtGate.picker).pick { uri -> picked = uri }
            }
            assertNull(picked)
            assertFalse(app.ownPickerOpen)
        }
    }

    @Test
    fun pickResultDeliveredWithoutRecreate() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var picked: String? = NOT_ANSWERED
            scenario.onActivity {
                requireNotNull(app.builtGate.picker).pick { uri -> picked = uri }
                returnPick(it, pickRequestCode(it), FOLDER_A)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(FOLDER_A.toString(), picked)
            assertTrue("read and write kept across restarts", app.hasGrant(FOLDER_A))
            assertFalse(app.ownPickerOpen)
        }
    }

    @Test
    fun pickResultAfterRecreateIsReleased() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var picked: String? = NOT_ANSWERED
            var code = 0
            scenario.onActivity {
                requireNotNull(app.builtGate.picker).pick { uri -> picked = uri }
                code = pickRequestCode(it)
            }
            // The activity that asked is gone (recreated, or the process restarted): no screen waits for the folder.
            scenario.recreate()
            scenario.onActivity { returnPick(it, code, FOLDER_A) }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("nothing delivered to a screen that is gone", NOT_ANSWERED, picked)
            assertFalse("no unused grant kept", app.hasGrant(FOLDER_A))
            assertFalse(app.ownPickerOpen)
        }
    }

    @Test
    fun secondPickAnswersFirstWithNull() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var first: String? = NOT_ANSWERED
            var second: String? = NOT_ANSWERED
            scenario.onActivity {
                val picker = requireNotNull(app.builtGate.picker)
                picker.pick { uri -> first = uri }
                pickRequestCode(it)
                picker.pick { uri -> second = uri }
                assertNull("the first caller is answered before the second takes over", first)
                assertEquals(NOT_ANSWERED, second)
                returnPick(it, pickRequestCode(it), FOLDER_A)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(first)
            assertEquals(FOLDER_A.toString(), second)
        }
    }

    @Test
    fun repickOfAHeldFolderAfterRecreateKeepsItsGrant_SPEC_R110() {
        // Folder A is already a sync or backup folder: its grant was taken when it was first picked.
        app.contentResolver.takePersistableUriPermission(FOLDER_A, READ_WRITE)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var code = 0
            scenario.onActivity {
                requireNotNull(app.builtGate.picker).pick { }
                code = pickRequestCode(it)
            }
            // The activity that asked is gone; the person picked the folder the app already holds.
            scenario.recreate()
            scenario.onActivity { returnPick(it, code, FOLDER_A) }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("a grant this pick did not make is not released", app.hasGrant(FOLDER_A))
        }
    }

    @Test
    fun stalePickIsNotAnsweredByTheNextOne() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var stale: String? = NOT_ANSWERED
            scenario.onActivity {
                requireNotNull(app.builtGate.picker).pick { uri -> stale = uri }
                pickRequestCode(it)
            }
            // The activity that asked is gone with its screen; its pick never came back.
            scenario.recreate()
            var current: String? = NOT_ANSWERED
            scenario.onActivity {
                requireNotNull(app.builtGate.picker).pick { uri -> current = uri }
                assertEquals("a gone screen's done is not called: it could reset the current screen", NOT_ANSWERED, stale)
                returnPick(it, pickRequestCode(it), FOLDER_A)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(NOT_ANSWERED, stale)
            assertEquals(FOLDER_A.toString(), current)
        }
    }

    @Test
    fun systemBarsFollowADarkModeSwitch() {
        RuntimeEnvironment.setQualifiers("notnight")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var before: MainActivity? = null
            scenario.onActivity {
                before = it
                assertTrue("light: dark bar icons", it.lightStatusBar())
            }
            // uiMode is in configChanges: the activity stays and hears of the switch.
            RuntimeEnvironment.setQualifiers("night")
            scenario.onActivity {
                assertTrue("the same activity, not a recreated one", it === before)
                it.onConfigurationChanged(it.resources.configuration)
                assertFalse("dark: light bar icons", it.lightStatusBar())
            }
        }
    }

    @Test
    fun windowIsNotSecureWhenLockOff_SPEC_R11() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.onActivity { assertFalse("lock off: no FLAG_SECURE", it.isSecure()) }
        }
    }

    @Test
    fun pinSetWhileReadySecuresOnPause_SPEC_R11() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.onActivity { assertFalse(it.isSecure()) }
            // A PIN set in the lock settings leaves the gate Ready: no state change re-checks the flag.
            app.testDevice.lock.setPin(TestDevice.PIN.toCharArray())
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity { assertTrue("paused with the lock on: FLAG_SECURE before the Recents snapshot", it.isSecure()) }
        }
    }

    @Test
    fun dataExtractionExcludesAll_SPEC_R10() {
        // Robolectric's ApplicationInfo leaves dataExtractionRulesRes unset, so the merged manifest is read itself.
        val config = Properties().apply {
            ClassLoader.getSystemResourceAsStream("com/android/tools/test_config.properties").use(::load)
        }
        val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(File(config.getProperty("android_merged_manifest")))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(ANDROID, "dataExtractionRules"))
        assertEquals("false", application.getAttributeNS(ANDROID, "allowBackup"))
        val parser = app.resources.getXml(R.xml.data_extraction_rules)
        val excluded = mutableMapOf<String, MutableSet<String>>()
        val included = mutableListOf<String>()
        var section: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "cloud-backup", "device-transfer" -> section = parser.name
                "exclude" -> {
                    assertEquals("every domain whole", ".", parser.getAttributeValue(null, "path"))
                    excluded.getOrPut(section!!) { mutableSetOf() } += parser.getAttributeValue(null, "domain")
                }
                "include" -> included += parser.getAttributeValue(null, "domain")
            }
        }
        assertEquals(emptyList<String>(), included)
        for (s in listOf("cloud-backup", "device-transfer")) assertEquals(s, ALL_DOMAINS, excluded[s])
    }

    @Test
    fun aboutShowsTheAppsVersion() {
        val version = requireNotNull(app.packageManager.getPackageInfo(app.packageName, 0).versionName)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.onActivity { app.builtGate.push(Screen.About) }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { assertTrue(screenTexts(it).toString(), AboutText.version(version) in screenTexts(it)) }
        }
    }

    @Test
    fun aFolderCheckSaysTheTimeOfDay() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.onActivity { app.builtGate.push(Screen.SyncFolders) }
            // The folder's card is drawn once the screen has read the folders, on the gate's background thread.
            awaitMain({ "no folder card yet" }) {
                var drawn = false
                scenario.onActivity { a -> drawn = SyncFoldersText.checkNow in screenTexts(a) }
                drawn
            }
            scenario.onActivity { clickText(it, SyncFoldersText.checkNow) }
            awaitMain({ "no read line yet" }) {
                var read = false
                scenario.onActivity { a -> read = screenTexts(a).any { t -> t.startsWith("Read ") } }
                read
            }
            scenario.onActivity {
                val line = screenTexts(it).first { t -> t.startsWith("Read ") }
                assertFalse("the clock is provided: $line", line.startsWith("Read just now"))
            }
        }
    }

    private fun MainActivity.lightStatusBar() =
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars

    private fun MainActivity.isSecure() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    private companion object {
        const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        val ALL_DOMAINS = setOf(
            "root", "file", "database", "sharedpref", "external",
            "device_root", "device_file", "device_database", "device_sharedpref",
        )
    }
}
