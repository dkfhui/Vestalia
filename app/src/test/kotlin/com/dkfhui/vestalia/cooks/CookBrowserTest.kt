package com.dkfhui.vestalia.cooks

import com.dkfhui.vestalia.fireboard.FireboardException
import com.dkfhui.vestalia.live.Cook
import com.dkfhui.vestalia.live.ProbeHistory
import com.dkfhui.vestalia.live.ProbeReading
import com.dkfhui.vestalia.live.TemperatureSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

private val RIBS = Cook(1, "Ribs", 0L, null)
private val BRISKET = Cook(2, "Brisket", 0L, null)

private class FakeSource : TemperatureSource {
    var listCalls = 0
    val historyCalls = mutableListOf<Long>()
    var problem: Exception? = null
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun latestReadings() = emptyList<ProbeReading>()

    override suspend fun cooks(): List<Cook> {
        listCalls++
        problem?.let { throw it }
        return listOf(BRISKET, RIBS)
    }

    override suspend fun cookHistory(id: Long): List<ProbeHistory> {
        historyCalls += id
        gate?.await()
        return emptyList()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CookBrowserTest {
    private var clock = 0L
    private val source = FakeSource()
    private val browser = CookBrowser(source) { clock }

    @Test
    fun `fetches the list and each cook once until they are old`() = runTest {
        val job = launch { browser.run() }
        browser.open()
        runCurrent()
        assertEquals(CooksState.Listing(Load.Done(listOf(BRISKET, RIBS))), browser.state.value)

        repeat(2) {
            browser.select(RIBS)
            runCurrent()
            assertEquals(CooksState.Viewing(RIBS, Load.Done(emptyList()), isNewest = false), browser.state.value)
            browser.back()
            runCurrent()
        }
        assertEquals(1, source.listCalls)
        assertEquals(listOf(1L), source.historyCalls)

        clock = 5 * 60_000L
        browser.select(RIBS)
        runCurrent()
        browser.back()
        runCurrent()
        assertEquals(2, source.listCalls)
        assertEquals(listOf(1L, 1L), source.historyCalls)

        browser.back()
        assertEquals(CooksState.Closed, browser.state.value)
        job.cancel()
    }

    @Test
    fun `an answer for a cook that was left is dropped`() = runTest {
        val job = launch { browser.run() }
        browser.open()
        runCurrent()
        source.gate = CompletableDeferred()
        browser.select(RIBS)
        runCurrent()
        browser.back()
        source.gate?.complete(Unit)
        runCurrent()

        assertEquals(CooksState.Listing(Load.Done(listOf(BRISKET, RIBS))), browser.state.value)
        job.cancel()
    }

    @Test
    fun `a failure can be retried`() = runTest {
        source.problem = FireboardException.Network(IOException("offline"))
        val job = launch { browser.run() }
        browser.open()
        runCurrent()
        assertEquals(
            CooksState.Listing(Load.Failed(source.problem!!.message!!)),
            browser.state.value,
        )

        source.problem = null
        browser.retry()
        runCurrent()
        assertEquals(CooksState.Listing(Load.Done(listOf(BRISKET, RIBS))), browser.state.value)
        job.cancel()
    }
}
