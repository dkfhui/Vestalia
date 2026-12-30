package com.dkfhui.vestalia.alerts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryWarningTest {
    @Test
    fun warnsOnceEachTimeTheBatteryRunsLow() {
        val warning = BatteryWarning()

        assertFalse(warning.shouldWarn(null))
        assertFalse(warning.shouldWarn(0.5))
        assertTrue(warning.shouldWarn(0.2))
        assertFalse(warning.shouldWarn(0.1))
        // A wobble around the threshold isn't a recharge.
        assertFalse(warning.shouldWarn(0.22))
        assertFalse(warning.shouldWarn(0.19))
        assertFalse(warning.shouldWarn(0.8))
        assertTrue(warning.shouldWarn(0.15))
    }
}
