package com.dkfhui.vestalia.live

import com.dkfhui.vestalia.fireboard.FireboardException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface LiveState {
    data object Loading : LiveState

    /** Nothing to show: no fetch has succeeded yet and the last one failed. */
    data class Error(val message: String) : LiveState

    data class Content(
        val probes: List<ProbeReading>,
        val fetchedAtMillis: Long,
        /** Set when the latest refresh failed and [probes] are from an earlier one. */
        val refreshError: String? = null,
    ) : LiveState {
        /** True when the numbers on screen may no longer be what the probes read. */
        fun isStale(nowMillis: Long): Boolean {
            if (refreshError != null) return true
            val newestReading = probes.mapNotNull { it.readAtMillis }.maxOrNull()
            return nowMillis - (newestReading ?: fetchedAtMillis) > STALE_AFTER_MILLIS
        }
    }
}

const val STALE_AFTER_MILLIS = 90_000L

/** Fireboard allows 17 calls per 5 minutes; one every 30 seconds leaves room for retries. */
const val REFRESH_INTERVAL_MILLIS = 30_000L

class LiveMonitor(
    private val source: TemperatureSource,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow<LiveState>(LiveState.Loading)
    val state: StateFlow<LiveState> = mutableState

    private var lastAttemptMillis: Long? = null

    /**
     * Refreshes until cancelled, or throws [FireboardException.Unauthorized] when the
     * token is no longer accepted. Restarting it (say, after the app returns to the
     * foreground) waits out the rest of the interval, so it can't exceed the call limit.
     */
    suspend fun run() {
        while (true) {
            lastAttemptMillis?.let { delay(it + REFRESH_INTERVAL_MILLIS - now()) }
            refresh()
        }
    }

    private suspend fun refresh() {
        val previousAttempt = lastAttemptMillis
        lastAttemptMillis = now()
        mutableState.value = try {
            LiveState.Content(source.latestReadings(), now())
        } catch (e: CancellationException) {
            // With nothing on screen yet (say, the phone was rotated), try again right away.
            if (mutableState.value == LiveState.Loading) lastAttemptMillis = previousAttempt
            throw e
        } catch (e: FireboardException.Unauthorized) {
            throw e
        } catch (e: Exception) {
            val message = e.message ?: "Couldn't reach the Fireboard."
            when (val previous = mutableState.value) {
                is LiveState.Content -> previous.copy(refreshError = message)
                else -> LiveState.Error(message)
            }
        }
    }
}
