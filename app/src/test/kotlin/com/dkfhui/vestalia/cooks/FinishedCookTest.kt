package com.dkfhui.vestalia.cooks

import com.dkfhui.vestalia.live.ProbeHistory
import com.dkfhui.vestalia.live.TemperaturePoint
import com.dkfhui.vestalia.live.TemperatureUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinishedCookTest {
    private val history = listOf(
        ProbeHistory(1, "Pit", TemperatureUnit.FAHRENHEIT, listOf(TemperaturePoint(0L, 225.0))),
    )

    @Test
    fun theNewestCookIsFinishedAfterHalfAnHourOfQuiet() {
        assertFalse(isFinished(history, isNewest = true, nowMillis = 29 * 60_000L))
        assertTrue(isFinished(history, isNewest = true, nowMillis = 30 * 60_000L))
        assertTrue(isFinished(history, isNewest = false, nowMillis = 0L))
    }
}
