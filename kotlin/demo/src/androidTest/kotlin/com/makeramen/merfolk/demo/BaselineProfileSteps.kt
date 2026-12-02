package com.makeramen.merfolk.demo

import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The last step of `tools/baseline-profile/baseline-profile.sh record` (docs/testing.md, "Baseline
 * Profile"): has ART write the profile it recorded in this process now, before the run ends with the
 * process and ahead of ART's next periodic save. Skipped without the script's argument.
 */
@RunWith(AndroidJUnit4::class)
class SaveProfile {
    @Test
    fun save() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("merfolkSaveProfile") == "true")
        Process.sendSignal(Process.myPid(), Process.SIGNAL_USR1)
        Thread.sleep(3_000)
    }
}
