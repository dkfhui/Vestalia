package com.dkfhui.vestalia.alerts

import com.dkfhui.vestalia.live.ProbeReading
import com.dkfhui.vestalia.live.TemperatureUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RangeAlertTest {
    private var saved = emptyList<ProbeAlert>()
    private val alerts = ProbeAlerts(object : AlertStore {
        override fun load() = saved
        override fun save(alerts: List<ProbeAlert>) {
            saved = alerts
        }
    })

    /** How many times the alert rings on getting this reading. */
    private fun rings(temperature: Double) =
        alerts.check(listOf(ProbeReading(1, "Pit", temperature, TemperatureUnit.FAHRENHEIT, 0L))).size

    @Test
    fun ringsEachTimeTheProbeLeavesTheRangeButNotWhileWarmingUp() {
        alerts.setRange(1, 225.0, 275.0, byMargin = false, TemperatureUnit.FAHRENHEIT, current = 70.0)

        assertEquals(0, rings(150.0))
        assertEquals(0, rings(230.0))
        assertEquals(1, rings(224.0))
        assertEquals("only once while it stays out", 0, rings(200.0))
        assertEquals("barely back doesn't count", 0, rings(225.5))
        assertEquals(0, rings(224.0))
        assertEquals(0, rings(250.0))
        assertEquals(1, rings(280.0))
        assertEquals("still watched", 1, alerts.state.value.waiting().size)
    }

    @Test
    fun startsArmedWhenTheProbeIsAlreadyInTheRange() {
        alerts.setRange(1, 107.0, 135.0, byMargin = true, TemperatureUnit.CELSIUS, current = 120.0)

        assertTrue(alerts.state.value.single().armed)
        // 100 °C is 212 °F, under the low end of 224.6 °F.
        assertEquals(1, rings(212.0))
    }
}
