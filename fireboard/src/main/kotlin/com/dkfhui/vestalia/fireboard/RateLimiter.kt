package com.dkfhui.vestalia.fireboard

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Sliding window limit: at most [maxRequests] are let through in any [window].
 *
 * FireBoard counts requests per IP address, so use one instance for every client in the app.
 * The history is kept in memory only and starts empty when the app restarts.
 */
class RateLimiter(
    private val maxRequests: Int = FIREBOARD_MAX_REQUESTS,
    // One second longer than FireBoard's window, to absorb differences in network delay.
    private val window: Duration = 5.minutes + 1.seconds,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
    init {
        require(maxRequests > 0) { "maxRequests must be positive" }
    }

    private val mutex = Mutex()
    private val sent = ArrayDeque<ComparableTimeMark>()
    private var blockedUntil: ComparableTimeMark? = null

    /** Suspends until a request is allowed, then counts it. */
    suspend fun acquire() = mutex.withLock {
        while (true) {
            blockedUntil?.let { delay(-it.elapsedNow()) }
            while (sent.isNotEmpty() && sent.first().elapsedNow() >= window) sent.removeFirst()
            if (sent.size < maxRequests) break
            delay(window - sent.first().elapsedNow())
        }
        sent.addLast(timeSource.markNow())
    }

    /** Holds all requests for [duration], for when the server says the limit was exceeded. */
    fun blockFor(duration: Duration) {
        blockedUntil = timeSource.markNow() + duration
    }

    companion object {
        const val FIREBOARD_MAX_REQUESTS = 17
    }
}
