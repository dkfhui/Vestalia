package com.dkfhui.vestalia.live

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LiveMonitorTest {
    private var clock = 1_000_000L
    private val reading = ProbeReading(1, "Pit", 225.0, TemperatureUnit.FAHRENHEIT, 1_000_000L)

    /** Runs the monitor just long enough for its first fetch. */
    private fun firstResult(monitor: LiveMonitor): LiveState = runBlocking {
        val job = launch { monitor.run() }
        val result = withTimeout(5_000) { monitor.state.first { it != LiveState.Loading } }
        job.cancelAndJoin()
        result
    }

    @Test
    fun showsReadingsAfterAFetch() {
        val state = firstResult(LiveMonitor({ listOf(reading) }) { clock })
        assertEquals(LiveState.Content(listOf(reading), clock), state)
    }

    @Test
    fun showsAnErrorWhenTheFirstFetchFails() {
        val state = firstResult(LiveMonitor({ throw IOException("offline") }) { clock })
        assertEquals(LiveState.Error("offline"), state)
    }

    @Test
    fun keepsOldReadingsAsStaleWhenARefreshFails() = runBlocking {
        var fail = false
        val monitor = LiveMonitor({ if (fail) throw IOException("offline") else listOf(reading) }) { clock }
        val first = launch { monitor.run() }
        withTimeout(5_000) { monitor.state.first { it is LiveState.Content } }
        first.cancelAndJoin()

        fail = true
        clock += REFRESH_INTERVAL_MILLIS
        val second = launch { monitor.run() }
        val state = withTimeout(5_000) {
            monitor.state.first { it is LiveState.Content && it.refreshError != null }
        } as LiveState.Content
        second.cancelAndJoin()

        assertEquals(listOf(reading), state.probes)
        assertTrue(state.isStale(clock))
    }

    @Test
    fun readingsGoStaleWithAge() {
        val content = LiveState.Content(listOf(reading), clock)
        assertFalse(content.isStale(clock + STALE_AFTER_MILLIS))
        assertTrue(content.isStale(clock + STALE_AFTER_MILLIS + 1))
    }

    @Test
    fun restartingDoesNotFetchEarly() = runBlocking {
        var fetches = 0
        val monitor = LiveMonitor({ fetches++; listOf(reading) }) { clock }
        repeat(2) {
            val job = launch { monitor.run() }
            kotlinx.coroutines.delay(100)
            job.cancelAndJoin()
        }
        assertEquals(1, fetches)
    }

    @Test
    fun fetchesAgainAtOnceIfTheFirstFetchWasCancelled() = runBlocking {
        var fetches = 0
        val monitor = LiveMonitor({
            if (++fetches == 1) kotlinx.coroutines.awaitCancellation()
            listOf(reading)
        }) { clock }
        val job = launch { monitor.run() }
        kotlinx.coroutines.delay(100)
        job.cancelAndJoin()
        assertEquals(LiveState.Content(listOf(reading), clock), firstResult(monitor))
    }
}
