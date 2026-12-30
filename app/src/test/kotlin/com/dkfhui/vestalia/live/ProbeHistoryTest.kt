package com.dkfhui.vestalia.live

import org.junit.Assert.assertEquals
import org.junit.Test

class ProbeHistoryTest {
    private val minute = 60_000L

    private fun probe(channel: Int?, vararg minutes: Int) = ProbeHistory(
        channel, "Probe $channel", TemperatureUnit.FAHRENHEIT, minutes.map { TemperaturePoint(it * minute, 200.0) },
    )

    @Test
    fun storesReadingsInFahrenheitAndSkipsRepeats() {
        val reading = ProbeReading(1, "Pit", 100.0, TemperatureUnit.CELSIUS, 5 * minute)
        val silent = ProbeReading(2, "Meat", null, null, null)
        val history = emptyList<ProbeHistory>()
            .plusReadings(listOf(reading, silent), 6 * minute)
            .plusReadings(listOf(reading, silent), 7 * minute)

        assertEquals(
            listOf(ProbeHistory(1, "Pit", TemperatureUnit.CELSIUS, listOf(TemperaturePoint(5 * minute, 212.0)))),
            history,
        )
    }

    @Test
    fun putsLiveReadingsAfterTheRecordedOnes() {
        val live = listOf(probe(1, 5, 20), probe(3, 5, 20))
        val recorded = listOf(probe(null, 10, 12), probe(1, 10, 15))

        // Channel 3 loses what it read before the recorded cook began.
        assertEquals(listOf(probe(1, 10, 15, 20), probe(3, 20), probe(null, 10, 12)), live.mergedInto(recorded))
    }

    @Test
    fun leavesOutACookThatEndedLongAgo() {
        val live = listOf(probe(1, 200))
        assertEquals(live, live.mergedInto(listOf(probe(1, 0, 100))))
        assertEquals(listOf(probe(1, 0, 100)), emptyList<ProbeHistory>().mergedInto(listOf(probe(1, 0, 100))))
    }
}
