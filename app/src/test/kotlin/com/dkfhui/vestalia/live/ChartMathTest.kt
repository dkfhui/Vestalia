package com.dkfhui.vestalia.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ChartMathTest {
    private val minute = 60_000L
    private fun point(minutes: Int, value: Double = 200.0) = TemperaturePoint(minutes * minute, value)
    private fun history(vararg minutes: Int) = listOf(ProbeHistory(1, "Pit", null, minutes.map { point(it) }))

    @Test
    fun windowEndsAtTheNewestReading() {
        assertEquals(240 * minute..300 * minute, history(0, 300).timeWindow(ChartRange.HOUR))
        assertEquals(0L..30 * minute, history(0, 30).timeWindow(ChartRange.HOUR))
        assertEquals(0L..300 * minute, history(0, 300).timeWindow(ChartRange.ALL))
        assertEquals(5 * minute..10 * minute, history(10).timeWindow(ChartRange.ALL))
        assertNull(emptyList<ProbeHistory>().timeWindow(ChartRange.ALL))
    }

    @Test
    fun breaksTheLineWhereAProbeWasSilent() {
        assertEquals(
            listOf(listOf(point(0), point(10)), listOf(point(21))),
            listOf(point(0), point(10), point(21)).segments(),
        )
    }

    @Test
    fun thinningKeepsSpikes() {
        val points = (0..9_999).map { point(it, if (it == 5_000) 400.0 else 200.0 + it % 3) }
        val thinned = points.thinned(0L..9_999 * minute)
        assertTrue(thinned.size <= 600)
        assertTrue(point(5_000, 400.0) in thinned)
        assertEquals(thinned.sortedBy { it.atMillis }, thinned)
    }

    @Test
    fun readsTheNearestPointButNotAcrossAGap() {
        val points = listOf(point(0), point(20))
        assertEquals(point(0), points.nearest(4 * minute))
        assertNull(points.nearest(10 * minute))
    }

    @Test
    fun temperatureTicksAreRoundAndEncloseTheData() {
        assertEquals(listOf(0, 100, 200, 300), temperatureTicks(38.0, 262.0))
        assertEquals(listOf(225, 230), temperatureTicks(225.0, 225.0))
        assertEquals(listOf(-10, -5, 0, 5), temperatureTicks(-8.0, 4.0))
    }

    @Test
    fun timeTicksFollowTheLocalClock() {
        val zone = ZoneId.of("Asia/Kolkata")
        fun at(time: String) = Instant.parse("2026-12-29T$time:00Z").toEpochMilli()
        // 11:50 to 23:10 in India, half an hour off whole UTC hours.
        assertEquals(
            listOf(at("06:30"), at("09:30"), at("12:30"), at("15:30")),
            timeTicks(at("06:20")..at("17:40"), 4, zone),
        )
        assertTrue(timeTicks(0L..40 * 24 * 60 * minute, 4, zone).size <= 5)
    }
}
