package org.tasks.di

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderHomePolicyTest {
    @Test fun windowsUsesReminderHomeUnlessExplicitlyDisabled() {
        for (value in listOf(null, "", "1")) assertTrue(useReminderHome(Platform.WINDOWS, value))
        assertFalse(useReminderHome(Platform.WINDOWS, "0"))
    }

    @Test fun previewCannotEnableWindowsLayoutOnOtherPlatforms() {
        for (os in listOf(Platform.MAC, Platform.LINUX)) {
            for (value in listOf(null, "0", "1")) assertFalse(useReminderHome(os, value))
        }
    }
}
