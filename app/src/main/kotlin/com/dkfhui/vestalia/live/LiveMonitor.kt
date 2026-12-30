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
        val history: List<ProbeHistory> = emptyList(),
        val historyStatus: HistoryStatus = HistoryStatus.LOADING,
        /** How full the Fireboard's battery is, from 0 to 1. Null if it isn't known. */
        val battery: Double? = null,
    ) : LiveState {
        /** True when the numbers on screen may no longer be what the probes read. */
        fun isStale(nowMillis: Long): Boolean {
            if (refreshError != null) return true
            val newestReading = probes.mapNotNull { it.readAtMillis }.maxOrNull()
            return nowMillis - (newestReading ?: fetchedAtMillis) > STALE_AFTER_MILLIS
        }
    }
}

/** Whether the temperatures from before the app was opened are in the history. */
enum class HistoryStatus { LOADING, LOADED, FAILED }

const val STALE_AFTER_MILLIS = 90_000L

/** How often the battery level is asked for. It costs one call. */
const val BATTERY_INTERVAL_MILLIS = 10 * 60_000L

/** Fireboard allows 17 calls per 5 minutes; one every 30 seconds leaves room for retries. */
const val REFRESH_INTERVAL_MILLIS = 30_000L

/**
 * Loading the history costs two calls. Together with the refreshes that is 12 calls per
 * 5 minutes, or 14 with signing in and listing devices.
 */
const val HISTORY_INTERVAL_MILLIS = 5 * 60_000L

/** Slower while past cooks are open with alerts waiting, to leave calls for the cooks. */
const val BROWSING_REFRESH_INTERVAL_MILLIS = 60_000L

class LiveMonitor(
    private val source: TemperatureSource,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow<LiveState>(LiveState.Loading)
    val state: StateFlow<LiveState> = mutableState

    private var lastAttemptMillis: Long? = null
    private var battery: Double? = null

    private var history = emptyList<ProbeHistory>()
    private var historyStatus = HistoryStatus.LOADING
    private var lastSuccessMillis: Long? = null
    private var lastHistoryAttemptMillis: Long? = null

    /**
     * Refreshes until cancelled, or throws [FireboardException.Unauthorized] when the
     * token is no longer accepted. Restarting it (say, after the app returns to the
     * foreground) waits out the rest of the interval, so it can't exceed the call limit.
     */
    suspend fun run(intervalMillis: Long = REFRESH_INTERVAL_MILLIS) {
        while (true) {
            lastAttemptMillis?.let { delay(it + intervalMillis - now()) }
            refresh()
            loadHistoryIfNeeded()
            checkBattery()
        }
    }

    private suspend fun refresh() {
        val previousAttempt = lastAttemptMillis
        lastAttemptMillis = now()
        mutableState.value = try {
            val probes = source.latestReadings()
            val fetchedAt = now()
            // Readings were missed, say while the app was in the background.
            if (lastSuccessMillis?.let { fetchedAt - it > STALE_AFTER_MILLIS } == true) {
                historyStatus = HistoryStatus.LOADING
            }
            lastSuccessMillis = fetchedAt
            history = history.plusReadings(probes, fetchedAt)
            LiveState.Content(probes, fetchedAt, history = history, historyStatus = historyStatus, battery = battery)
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

    private suspend fun checkBattery() {
        val content = mutableState.value as? LiveState.Content ?: return
        if (content.refreshError != null) return
        battery = try {
            source.battery()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FireboardException.Unauthorized) {
            throw e
        } catch (_: Exception) {
            battery
        }
        mutableState.value = content.copy(history = history, historyStatus = historyStatus, battery = battery)
    }

    /** Fetches the latest cook when it isn't loaded or has a hole in it. */
    private suspend fun loadHistoryIfNeeded() {
        val content = mutableState.value as? LiveState.Content ?: return
        if (historyStatus == HistoryStatus.LOADED || content.refreshError != null) return
        val previousAttempt = lastHistoryAttemptMillis
        if (previousAttempt != null && now() - previousAttempt < HISTORY_INTERVAL_MILLIS) return
        lastHistoryAttemptMillis = now()
        historyStatus = try {
            history = history.mergedInto(source.history())
            HistoryStatus.LOADED
        } catch (e: CancellationException) {
            lastHistoryAttemptMillis = previousAttempt
            throw e
        } catch (e: FireboardException.Unauthorized) {
            throw e
        } catch (_: Exception) {
            HistoryStatus.FAILED
        }
        mutableState.value = content.copy(history = history, historyStatus = historyStatus)
    }
}
