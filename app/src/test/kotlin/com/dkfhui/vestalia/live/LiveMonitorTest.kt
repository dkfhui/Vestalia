package com.dkfhui.vestalia.live

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
    private val liveHistory = history(1_000_000L to 225.0)

    private fun history(vararg points: Pair<Long, Double>) = listOf(
        ProbeHistory(1, "Pit", TemperatureUnit.FAHRENHEIT, points.map { TemperaturePoint(it.first, it.second) }),
    )

    private class FakeSource(var reading: ProbeReading, var history: () -> List<ProbeHistory>) : TemperatureSource {
        var historyCalls = 0
        override suspend fun latestReadings() = listOf(reading)
        override suspend fun history() = history.invoke().also { historyCalls++ }
    }

    /** Lets the monitor do one refresh, then stops it. */
    private suspend fun refreshOnce(monitor: LiveMonitor): LiveState.Content = coroutineScope {
        val job = launch { monitor.run() }
        delay(100)
        job.cancelAndJoin()
        monitor.state.value as LiveState.Content
    }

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
        assertEquals(LiveState.Content(listOf(reading), clock, history = liveHistory, historyStatus = HistoryStatus.LOADED), state)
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
        assertEquals(LiveState.Content(listOf(reading), clock, history = liveHistory, historyStatus = HistoryStatus.LOADED), firstResult(monitor))
    }

    @Test
    fun addsRefreshesToTheRecordedCookWithoutLoadingItAgain() = runBlocking {
        val source = FakeSource(reading) { history(900_000L to 200.0) }
        val monitor = LiveMonitor(source) { clock }
        refreshOnce(monitor)

        clock += REFRESH_INTERVAL_MILLIS
        source.reading = reading.copy(temperature = 226.0, readAtMillis = clock)
        val state = refreshOnce(monitor)

        assertEquals(HistoryStatus.LOADED, state.historyStatus)
        assertEquals(history(900_000L to 200.0, 1_000_000L to 225.0, clock to 226.0), state.history)
        assertEquals(1, source.historyCalls)
    }

    @Test
    fun fillsTheHoleAfterTimeInTheBackground() = runBlocking {
        val source = FakeSource(reading) { emptyList() }
        val monitor = LiveMonitor(source) { clock }
        refreshOnce(monitor)

        val missed = clock + 5 * 60_000L
        clock += 10 * 60_000L
        source.reading = reading.copy(readAtMillis = clock)
        source.history = { history(1_000_000L to 225.0, missed to 230.0) }
        val state = refreshOnce(monitor)

        assertEquals(history(1_000_000L to 225.0, missed to 230.0, clock to 225.0), state.history)
    }

    @Test
    fun waitsFiveMinutesAfterTheHistoryFails() = runBlocking {
        var calls = 0
        val source = FakeSource(reading) { calls++; throw IOException("offline") }
        val monitor = LiveMonitor(source) { clock }
        assertEquals(HistoryStatus.FAILED, refreshOnce(monitor).historyStatus)

        clock += HISTORY_INTERVAL_MILLIS - 1
        refreshOnce(monitor)
        assertEquals(1, calls)

        clock += REFRESH_INTERVAL_MILLIS
        source.history = { calls++; emptyList() }
        assertEquals(HistoryStatus.LOADED, refreshOnce(monitor).historyStatus)
        assertEquals(2, calls)
    }
}
