package com.dkfhui.vestalia.fireboard

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class RateLimiterTest {

    @Test
    fun `never lets more than 17 requests through in any 5 minutes`() = runTest {
        val limiter = RateLimiter(timeSource = testScheduler.timeSource)
        val times = mutableListOf<Long>()

        repeat(60) { launch { limiter.acquire(); times += currentTime } }
        testScheduler.advanceUntilIdle()

        assertEquals(60, times.size)
        assertEquals(17, times.count { it == 0L })
        assertTrue(times.windowed(18).all { it.last() - it.first() > 5.minutes.inWholeMilliseconds })
    }

    @Test
    fun `holds requests while blocked`() = runTest {
        val limiter = RateLimiter(timeSource = testScheduler.timeSource)

        limiter.blockFor(5.minutes)
        limiter.acquire()

        assertEquals(5.minutes.inWholeMilliseconds, currentTime)
    }
}
