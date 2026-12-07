package com.hazia.medicall

import android.app.Activity
import android.os.Bundle

/**
 * Test builds only (debug, and the minifiedTest build the instrumented tests run on): brings the process to the
 * foreground and closes at once. OxygenOS's freezer stops an instrumented run's process in the background;
 * `adb shell am start -n com.hazia.medicall/com.hazia.medicall.WakeActivity` wakes the minifiedTest build's (the debug
 * build's package is `com.hazia.medicall.debug`). It touches no data, unlike the debug harness, whose start-up clean-up
 * ([AndroidDevice.sweepOrphans]) would take the tests' folders, joined under other settings files, for orphans.
 */
class WakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
