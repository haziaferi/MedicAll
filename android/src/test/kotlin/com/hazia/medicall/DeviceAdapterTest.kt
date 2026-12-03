package com.hazia.medicall

import com.hazia.medicall.data.device.SealedFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * The adapter over the phone's real device, its settings in memory instead of the key store's sealed file. (Joining
 * needs the key store, so `create`'s pass-through is checked on a phone: androidTest's DeviceAdapterJoinTest.)
 */
@RunWith(RobolectricTestRunner::class)
class DeviceAdapterTest {
    private val context = RuntimeEnvironment.getApplication()

    /** The device's settings file, kept in memory across the "restarts" of a test. */
    private class MemorySealedFile : SealedFile {
        var bytes: ByteArray? = null
        override fun read(): ByteArray? = bytes?.copyOf()
        override fun write(bytes: ByteArray) {
            this.bytes = bytes.copyOf()
        }
        override fun keepCopyAside() = Unit
    }

    @Test
    fun firstRunPendingIsKeptInTheDeviceSettings_SPEC_R110() = runBlocking {
        val settings = MemorySealedFile()
        val adapter = DeviceAdapter(AndroidDevice(context, settings), context)
        assertFalse(adapter.firstRunPending())
        adapter.setFirstRunPending(true)
        assertTrue(adapter.firstRunPending())
        // As after a restart: a new device over the same settings file still knows first run is unfinished.
        assertTrue(DeviceAdapter(AndroidDevice(context, settings), context).firstRunPending())
        adapter.setFirstRunPending(false)
        assertFalse(DeviceAdapter(AndroidDevice(context, settings), context).firstRunPending())
    }
}
