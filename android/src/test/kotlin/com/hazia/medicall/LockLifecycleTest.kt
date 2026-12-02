package com.hazia.medicall

import android.app.Activity
import android.content.Intent
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.hazia.medicall.ui.app.GateState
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
import java.time.Duration

/** The lock follows the process, not one activity: ProcessLifecycleOwner's stop comes 700 ms after the last activity's. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestMedicAllApp::class)
class LockLifecycleTest {
    private val app get() = RuntimeEnvironment.getApplication() as TestMedicAllApp
    private val lock get() = app.testDevice.lock

    @Test
    fun configurationChangeDoesNotLock_SPEC_R11() {
        app.testDevice.pinSetAndUnlocked()
        lock.setTimeout(0)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.recreate()
            pastProcessStopDelay()
            assertFalse("a rotation is no trip to the background", lock.isLocked)
            app.awaitGate { it == GateState.Ready }
        }
    }

    @Test
    fun recreatedActivityHasThePorts() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.recreate()
            awaitMain({ "ports detached after recreate" }) { app.builtGate.picker != null && app.builtGate.fingerprint != null }
        }
    }

    @Test
    fun backgroundPastTimeoutLocks_SPEC_R11() {
        app.testDevice.pinSetAndUnlocked()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.moveToState(Lifecycle.State.CREATED)
            pastProcessStopDelay()
            app.testDevice.clock += 60_000 // the default timeout, one minute
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertTrue(lock.isLocked)
            app.awaitGate { it == GateState.Locked }
        }
    }

    @Test
    fun backgroundWithinTimeoutStaysOpen_SPEC_R11() {
        app.testDevice.pinSetAndUnlocked()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.moveToState(Lifecycle.State.CREATED)
            pastProcessStopDelay()
            app.testDevice.clock += 59_000
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertFalse(lock.isLocked)
        }
    }

    @Test
    fun ownPickerReturnWithinGraceDoesNotLock_SPEC_R11() {
        app.testDevice.pinSetAndUnlocked()
        lock.setTimeout(0)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var picked: String? = "not answered"
            scenario.onActivity { requireNotNull(app.builtGate.picker).pick { picked = it } }
            assertTrue(app.ownPickerOpen)
            // The system picker covers the app: the process goes to the background and comes back.
            scenario.moveToState(Lifecycle.State.CREATED)
            pastProcessStopDelay()
            app.testDevice.clock += 60_000
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertFalse("the app's own picker is no trip away", lock.isLocked)
            scenario.onActivity { activity ->
                val shadow = shadowOf(activity)
                val started = shadow.nextStartedActivityForResult
                assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, started.intent.action)
                shadow.receiveResult(started.intent, Activity.RESULT_CANCELED, null)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(picked)
            assertFalse(app.ownPickerOpen)
        }
    }

    @Test
    fun ownPickerLeftOpenPastGraceLocks_SPEC_R11() {
        app.testDevice.pinSetAndUnlocked()
        lock.setTimeout(0)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.onActivity { requireNotNull(app.builtGate.picker).pick { } }
            // The picker is left open, the person goes elsewhere, and comes back through Recents much later.
            scenario.moveToState(Lifecycle.State.CREATED)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MedicAllApp.PICKER_GRACE_MS + 1_000))
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertTrue("past the grace the picker excuses nothing", lock.isLocked)
            app.awaitGate { it == GateState.Locked }
        }
    }

    private fun pastProcessStopDelay() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
}
