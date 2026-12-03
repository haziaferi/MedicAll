package com.hazia.medicall

import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.hazia.medicall.core.lock.Verdict
import com.hazia.medicall.ui.app.GateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun ownPickerReturnPastTimeoutLocks_SPEC_R11() {
        app.testDevice.pinSetAndUnlocked() // the default timeout, one minute
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            scenario.onActivity { requireNotNull(app.builtGate.picker).pick { } }
            // The system picker covers the app for two minutes: as long away as any other trip.
            scenario.moveToState(Lifecycle.State.CREATED)
            pastProcessStopDelay()
            app.testDevice.clock += 120_000
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertTrue("the picker is no excuse past the timeout", lock.isLocked)
            app.awaitGate { it == GateState.Locked }
        }
    }

    @Test
    fun pickResultWaitsForUnlock_SPEC_R11() {
        app.testDevice.pinSetAndUnlocked()
        lock.setTimeout(0)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            app.awaitGate { it == GateState.Ready }
            var picked: String? = NOT_ANSWERED
            var code = 0
            scenario.onActivity {
                requireNotNull(app.builtGate.picker).pick { uri -> picked = uri }
                code = pickRequestCode(it)
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            pastProcessStopDelay()
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertTrue("timeout 0: back from the picker, the PIN is asked", lock.isLocked)
            app.awaitGate { it == GateState.Locked }
            scenario.onActivity { returnPick(it, code, FOLDER_A) }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("nothing reaches a screen behind the lock", NOT_ANSWERED, picked)
            assertTrue("the grant is kept for the folder", app.hasGrant(FOLDER_A))
            check(lock.unlock(TestDevice.PIN.toCharArray()) == Verdict.Ok)
            app.builtGate.refresh()
            app.awaitGate { it == GateState.Ready }
            awaitMain({ "picked=$picked" }) { picked == FOLDER_A.toString() }
        }
    }

    private fun pastProcessStopDelay() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
}
