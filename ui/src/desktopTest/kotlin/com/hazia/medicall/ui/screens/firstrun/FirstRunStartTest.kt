package com.hazia.medicall.ui.screens.firstrun

import androidx.compose.runtime.snapshots.Snapshot
import com.hazia.medicall.ui.app.FakeDevice
import com.hazia.medicall.ui.app.FakeFingerprint
import com.hazia.medicall.ui.app.FolderPicker
import com.hazia.medicall.ui.app.Gate
import com.hazia.medicall.ui.app.GateState
import com.hazia.medicall.ui.app.StepDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * First run's holder is made while its screen is composed (SPEC:R110), inside that composition's snapshot. On an API 36
 * emulator its resume answer, written from the IO thread while that snapshot was still open, was lost 1 start in 4:
 * the shell's state dump read `resuming=true` and first run stayed a blank ground. Desktop Compose does not lose the
 * write, so this checks the guarantee that removes the race: nothing of the holder reaches the device until the
 * composition that made it has applied and the screen starts it. Invented values only.
 */
class FirstRunStartTest {

    private val io = StepDispatcher()

    @Test
    fun firstRunAsksTheDeviceOnlyOnceItsCompositionHasApplied_SPEC_R110() {
        val gate = Gate(FakeDevice(), io).also { it.attach(FakeFingerprint(), FolderPicker { done -> done(null) }) }
        io.run()
        assertEquals(GateState.NeedsFolder, gate.state.value)

        // As `remember { firstRunOf(gate) }` does: made inside a composition's snapshot, not applied yet.
        val composition = Snapshot.takeMutableSnapshot()
        val state = composition.enter { firstRunOf(gate) }
        assertEquals(0, io.pending, "no device call while the snapshot the holder was made in is open")
        assertTrue(state.resuming)
        composition.apply().check()
        composition.dispose()

        // The screen's LaunchedEffect, after the composition applied; a second start asks nothing more.
        state.startResume()
        state.startResume()
        assertEquals(1, io.pending)
        io.run()
        assertFalse(state.resuming, "first run's steps are drawn, not the ground alone")
        assertEquals(FirstRunStep.PURPOSE, state.step)
    }
}
