package com.dkfhui.vestalia.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EstimateTest {
    private fun readings(perMinute: Double, minutes: Int = 10, start: Double = 150.0) =
        (0..minutes).map { TemperaturePoint(it * 60_000L, start + perMinute * it) }

    private val now = 10 * 60_000L

    @Test
    fun carriesOnAtTheRecentRate() {
        // 160° after ten minutes, a degree a minute, so 40 minutes to 200°.
        assertEquals(40 * 60_000L, millisToTarget(readings(1.0), 200.0, rising = true, now))
        assertEquals(20 * 60_000L, millisToTarget(readings(-1.0), 120.0, rising = false, now))
    }

    @Test
    fun saysNothingWithoutGroundsForAGuess() {
        assertNull("stalled", millisToTarget(readings(0.05), 203.0, true, now))
        assertNull("cooling", millisToTarget(readings(-1.0), 203.0, true, now))
        assertNull("too little to go by", millisToTarget(readings(1.0, minutes = 3), 203.0, true, 3 * 60_000L))
        assertNull("stale", millisToTarget(readings(1.0), 203.0, true, now + 5 * 60_000L))
        assertNull("already there", millisToTarget(readings(1.0), 155.0, true, now))
        assertNull("over a day", millisToTarget(readings(0.11), 500.0, true, now))
    }
}
