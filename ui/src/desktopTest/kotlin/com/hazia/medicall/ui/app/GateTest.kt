package com.hazia.medicall.ui.app

import com.hazia.medicall.core.lock.LockState
import com.hazia.medicall.core.lock.Verdict
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The gate's own rules, without screens: errors, the open profile and the band's name (SPEC:R110, SPEC:R116). */
class GateTest {

    private val io = StepDispatcher()

    private fun ref(id: String) = ProfileRef("folder-a", id)

    private fun device(lock: LockState = LockState.OFF) = FakeDevice(lock).apply { addFolder("folder-a", "Folder A") }

    private fun FakeDevice.setShown(id: String, on: Boolean) {
        val i = profileList.indexOfFirst { it.ref == ref(id) }
        profileList[i] = profileList[i].copy(shown = on)
    }

    /** Runs [block] and gives the exceptions that reached the thread's uncaught handler, which on Android is a crash. */
    private fun uncaught(block: () -> Unit): List<Throwable> {
        val thread = Thread.currentThread()
        val before = thread.uncaughtExceptionHandler
        val caught = mutableListOf<Throwable>()
        thread.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, e -> caught += e }
        try {
            block()
        } finally {
            thread.uncaughtExceptionHandler = before
        }
        return caught
    }

    @Test
    fun heldHolderLastsWhileItsScreenIsOnTheStack() {
        val gate = Gate(device(), io)
        gate.push(Screen.Settings)
        gate.push(Screen.SyncFolders)
        var ends = 0
        val holder = object : Held {
            override fun ended() {
                ends++
            }
        }
        assertTrue(holder === gate.held(Screen.SyncFolders) { holder })
        // Kept across a push above it and any number of draws.
        gate.push(Screen.JoinFolder)
        assertTrue(holder === gate.held(Screen.SyncFolders) { error("made again") })
        gate.back()
        assertEquals(0, ends)
        // Its screen leaves the stack: ended once, and the next one is new.
        gate.back()
        assertEquals(1, ends)
        gate.push(Screen.SyncFolders)
        assertFalse(holder === gate.held(Screen.SyncFolders) { Any() })
    }

    @Test
    fun deviceErrorDoesNotCrashAndRetries() {
        val fake = device().apply {
            addShownProfile("folder-a", "a", "Profile A")
            startFailures = 1
        }
        lateinit var gate: Gate
        // start() fails: nothing crashes, and the gate says so.
        assertEquals(emptyList(), uncaught { gate = Gate(fake, io); io.run() })
        assertEquals(GateState.Failed, gate.state.value)
        // The next refresh tries start() again.
        gate.refresh()
        io.run()
        assertEquals(listOf("start", "start", "profiles"), fake.calls)
        assertEquals(GateState.Ready, gate.state.value)
        assertEquals(ref("a"), gate.openProfile.value)

        // A later folders() or profiles() failure keeps the last state.
        fake.foldersFailures = 1
        assertEquals(emptyList(), uncaught { gate.refresh(); io.run() })
        fake.profilesFailures = 1
        assertEquals(emptyList(), uncaught { gate.refresh(); io.run() })
        assertEquals(GateState.Ready, gate.state.value)
        assertEquals(ref("a"), gate.openProfile.value)

        // A closed lock still wins when the device fails (SPEC:R11).
        fake.lock.setPin("1234".toCharArray())
        fake.lock.onBackground()
        fake.clock += 60_000L
        fake.lock.onForeground()
        fake.foldersFailures = 1
        assertEquals(emptyList(), uncaught { gate.refresh(); io.run() })
        assertEquals(GateState.Locked, gate.state.value)
    }

    @Test
    fun failedStartShowsFailedAndRetries() {
        val fake = device().apply {
            addShownProfile("folder-a", "a", "Profile A")
            startFailures = 2
        }
        val gate = Gate(fake, io)
        io.run()
        assertEquals(GateState.Failed, gate.state.value)
        // Trying again and failing again stays Failed.
        gate.refresh()
        io.run()
        assertEquals(GateState.Failed, gate.state.value)
        // The third start() works.
        gate.refresh()
        io.run()
        assertEquals(GateState.Ready, gate.state.value)
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)

        // With the lock closed, a failing start shows the lock, not Failed (SPEC:R11).
        val locked = device(FakeDevice.pinnedLock("1234")).apply { startFailures = 1 }
        val lockedGate = Gate(locked, io)
        io.run()
        assertEquals(GateState.Locked, lockedGate.state.value)
    }

    @Test
    fun failureAfterUnlockShowsFailedNotLock_SPEC_R11() {
        val fake = device(FakeDevice.pinnedLock("1234")).apply {
            addShownProfile("folder-a", "a", "Profile A")
            startFailures = 2
        }
        val gate = Gate(fake, io)
        io.run()
        // The device fails while the lock is closed: the lock is shown.
        assertEquals(GateState.Locked, gate.state.value)

        // Unlocked, and the device fails again: the failure is shown, not a lock that is open.
        assertEquals(Verdict.Ok, fake.lock.unlock("1234".toCharArray()))
        gate.refresh()
        io.run()
        assertEquals(GateState.Failed, gate.state.value)

        // The next try works.
        gate.refresh()
        io.run()
        assertEquals(GateState.Ready, gate.state.value)

        // After a good state, a failure while unlocked keeps it (Ready), and one while locked shows the lock.
        fake.foldersFailures = 1
        gate.refresh()
        io.run()
        assertEquals(GateState.Ready, gate.state.value)
    }

    @Test
    fun stackChangesFromTwoThreadsNeverFailOrEmpty() {
        val fake = device().apply { addShownProfile("folder-a", "a", "Profile A") }
        val gate = Gate(fake, Dispatchers.IO)
        val errors = ConcurrentLinkedQueue<Throwable>()
        val threads = List(2) { t ->
            Thread {
                try {
                    repeat(2_000) { i ->
                        when ((i + t) % 4) {
                            0 -> gate.push(Screen.Settings)
                            1 -> gate.back()
                            2 -> gate.open(ref("a"))
                            else -> gate.refresh()
                        }
                        if (gate.stack.isEmpty()) error("the stack was empty")
                    }
                } catch (e: Throwable) {
                    errors += e
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(emptyList(), errors.toList())
        assertTrue(gate.stack.isNotEmpty())
    }

    @Test
    fun noShownProfileShowsProfiles_SPEC_R110() {
        val fake = device().apply { addShownProfile("folder-a", "a", "Profile A", shown = false) }
        val gate = Gate(fake, io)
        io.run()
        // Ready, but no profile is shown here: the profile list is the base of the stack.
        assertEquals(GateState.Ready, gate.state.value)
        assertEquals(null, gate.openProfile.value)
        assertEquals(listOf<Screen>(Screen.Profiles), gate.stack)
        assertFalse(gate.back())

        // Shown again: it opens, and Home is the base once more.
        fake.setShown("a", true)
        gate.refresh()
        io.run()
        assertEquals(ref("a"), gate.openProfile.value)
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)

        // The open profile moved to the bin with none left: back to the profile list.
        gate.push(Screen.Settings)
        fake.profileList.clear()
        gate.refresh()
        io.run()
        assertEquals(null, gate.openProfile.value)
        assertEquals(listOf<Screen>(Screen.Profiles), gate.stack)

        // Opening a profile from the list returns Home.
        fake.addShownProfile("folder-a", "b", "Profile B")
        gate.open(ref("b"))
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)
    }

    // SPEC:R110 first run left after its folder was joined (Back, another app, the process ended) resumes: a refresh
    // keeps it on screen until its last step is passed; the closed lock still comes first (SPEC:R11).
    @Test
    fun unfinishedFirstRunResumes_SPEC_R110() {
        val fake = device().apply { firstRunPendingKept = true }
        val gate = Gate(fake, io)
        io.run()
        assertEquals(GateState.NeedsFolder, gate.state.value)
        gate.refresh()
        io.run()
        assertEquals(GateState.NeedsFolder, gate.state.value)

        // The lock closed: the lock screen, not first run.
        fake.lock.setPin("4321".toCharArray())
        fake.lock.onBackground()
        fake.clock += 60_000L
        fake.lock.onForeground()
        gate.refresh()
        assertEquals(GateState.Locked, gate.state.value)
        io.run()
        assertEquals(GateState.Locked, gate.state.value)
        fake.lock.unlock("4321".toCharArray())
        assertFalse(fake.lock.isLocked)

        // First run finished: Ready.
        fake.firstRunPendingKept = false
        gate.refresh()
        io.run()
        assertEquals(GateState.Ready, gate.state.value)
    }

    // SPEC:R109 "Not now" on a folder's passphrase: it stays shut and the gate goes on to the other folders.
    @Test
    fun skippedPassphraseGoesOnToTheOtherFolders_SPEC_R109() {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A", open = false)
            addFolder("folder-b", "Folder B", open = false)
            addFolder("folder-c", "Folder C")
            addShownProfile("folder-c", "c", "Profile C")
        }
        val gate = Gate(fake, io)
        io.run()
        assertEquals("folder-a", (gate.state.value as GateState.NeedsPassphrase).folder.id)
        gate.skipPassphrase("folder-a")
        io.run()
        assertEquals("folder-b", (gate.state.value as GateState.NeedsPassphrase).folder.id)
        gate.skipPassphrase("folder-b")
        io.run()
        assertEquals(GateState.Ready, gate.state.value)
        assertEquals(ProfileRef("folder-c", "c"), gate.openProfile.value)
        // Skipped stays skipped on later refreshes.
        gate.refresh()
        io.run()
        assertEquals(GateState.Ready, gate.state.value)
    }

    @Test
    fun onlyUnreachableFoldersShowSyncFolders_SPEC_R16() {
        val fake = FakeDevice().apply {
            addFolder("folder-a", "Folder A", open = false, reachable = false)
            addShownProfile("folder-a", "a", "Profile A")
        }
        val gate = Gate(fake, io)
        io.run()
        // No folder open and none to ask a passphrase for: Sync folders, where the folder is chosen again.
        assertEquals(GateState.Ready, gate.state.value)
        assertEquals(listOf<Screen>(Screen.SyncFolders), gate.stack)
        assertEquals(null, gate.openProfile.value)

        // Another folder is open: the usual base (rule of SPEC:R110) applies.
        fake.addFolder("folder-b", "Folder B")
        fake.addShownProfile("folder-b", "b", "Profile B")
        gate.refresh()
        io.run()
        assertEquals(ProfileRef("folder-b", "b"), gate.openProfile.value)
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)
    }

    @Test
    fun openSetsProfileAndReturnsHome() {
        val fake = device().apply {
            addShownProfile("folder-a", "a", "Profile A")
            addShownProfile("folder-a", "b", "Profile B")
        }
        val gate = Gate(fake, io)
        io.run()
        assertEquals(ref("a"), gate.openProfile.value)
        gate.push(Screen.Settings)
        gate.push(Screen.Profiles)

        gate.open(ref("b"))

        assertEquals(ref("b"), gate.openProfile.value)
        assertEquals(listOf<Screen>(Screen.Home), gate.stack)
        // A refresh keeps the profile opened while it stays shown.
        gate.refresh()
        io.run()
        assertEquals(ref("b"), gate.openProfile.value)
    }

    @Test
    fun lockClosingWhileDeviceAnswersEndsLocked_SPEC_R11() {
        val fake = device().apply { addShownProfile("folder-a", "a", "Profile A") }
        fake.lock.setPin("1234".toCharArray())
        val gate = Gate(fake, io)
        io.run()
        assertEquals(GateState.Ready, gate.state.value)

        // The app comes back past the timeout while a refresh is reading the profiles.
        fake.whileProfilesAnswer = {
            fake.lock.onBackground()
            fake.clock += 60_000L
            fake.lock.onForeground()
            gate.refresh()
        }
        gate.refresh()
        io.run()
        assertEquals(GateState.Locked, gate.state.value)
    }

    @Test
    fun hiddenOpenProfileMovesToNextShown_SPEC_R110() {
        val fake = device().apply {
            addShownProfile("folder-a", "a", "Profile A")
            addShownProfile("folder-a", "b", "Profile B")
            addShownProfile("folder-a", "c", "Profile C")
        }
        val gate = Gate(fake, io)
        io.run()
        gate.open(ref("b"))

        // Hidden on this device: the next shown profile opens.
        fake.setShown("b", false)
        gate.refresh()
        io.run()
        assertEquals(ref("c"), gate.openProfile.value)

        // Moved to the bin, with no shown profile after it: the first shown one opens.
        fake.profileList.removeAll { it.ref == ref("c") }
        gate.refresh()
        io.run()
        assertEquals(ref("a"), gate.openProfile.value)

        // None left shown: no profile is open.
        fake.setShown("a", false)
        gate.refresh()
        io.run()
        assertEquals(null, gate.openProfile.value)
    }

    @Test
    fun secondShownProfilePutsNameInBand_SPEC_R116() {
        val fake = device().apply {
            addShownProfile("folder-a", "a", "Profile A")
            addShownProfile("folder-a", "b", "Profile B", shown = false)
        }
        val gate = Gate(fake, io)
        io.run()
        // One shown profile (the other hidden): the band carries the screen's title.
        assertFalse(gate.bandShowsProfileName.value)
        assertEquals(2, gate.profiles.value.size)

        fake.setShown("b", true)
        gate.refresh()
        io.run()
        assertTrue(gate.bandShowsProfileName.value)

        // One of them in the bin: back to one shown.
        fake.profileList.removeAll { it.ref == ref("b") }
        gate.refresh()
        io.run()
        assertFalse(gate.bandShowsProfileName.value)
    }
}
