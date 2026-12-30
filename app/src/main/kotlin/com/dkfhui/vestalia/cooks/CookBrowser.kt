package com.dkfhui.vestalia.cooks

import com.dkfhui.vestalia.fireboard.FireboardException
import com.dkfhui.vestalia.live.Cook
import com.dkfhui.vestalia.live.ProbeHistory
import com.dkfhui.vestalia.live.TemperatureSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Failed(val message: String) : Load<Nothing>
    data class Done<T>(val value: T) : Load<T>
}

sealed interface CooksState {
    /** The dashboard is showing instead. */
    data object Closed : CooksState

    data class Listing(val cooks: Load<List<Cook>>) : CooksState

    data class Viewing(val cook: Cook, val history: Load<List<ProbeHistory>>) : CooksState
}

/** How long something fetched is shown again without asking Fireboard. */
private const val KEEP_MILLIS = 5 * 60_000L

/**
 * The list of past cooks and the one being looked at. Each fetch costs one of the few
 * calls Fireboard allows, so results are kept for a while.
 */
class CookBrowser(
    private val source: TemperatureSource,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Kept<T>(val value: T, val atMillis: Long)

    private var keptCooks: Kept<List<Cook>>? = null
    private val keptHistories = mutableMapOf<Long, Kept<List<ProbeHistory>>>()

    private val mutableState = MutableStateFlow<CooksState>(CooksState.Closed)
    val state: StateFlow<CooksState> = mutableState

    val isOpen: Flow<Boolean> = mutableState.map { it != CooksState.Closed }.distinctUntilChanged()

    fun open() {
        mutableState.value = listing()
    }

    fun select(cook: Cook) {
        val kept = keptHistories[cook.id]?.fresh()
        mutableState.value = CooksState.Viewing(cook, kept?.let { Load.Done(it) } ?: Load.Loading)
    }

    fun back() {
        mutableState.value = if (mutableState.value is CooksState.Viewing) listing() else CooksState.Closed
    }

    fun retry() {
        mutableState.value = when (val current = mutableState.value) {
            is CooksState.Listing -> CooksState.Listing(Load.Loading)
            is CooksState.Viewing -> current.copy(history = Load.Loading)
            CooksState.Closed -> current
        }
    }

    /**
     * Fetches what the current screen is waiting for, until cancelled. Leaving the screen
     * cancels its fetch. Throws [FireboardException.Unauthorized] when the token is no
     * longer accepted.
     */
    suspend fun run(): Nothing = mutableState.collectLatest { current ->
        // compareAndSet, so that a late answer doesn't replace a screen opened since.
        when {
            current is CooksState.Listing && current.cooks == Load.Loading -> {
                val cooks = load { source.cooks().also { keptCooks = Kept(it, now()) } }
                mutableState.compareAndSet(current, CooksState.Listing(cooks))
            }
            current is CooksState.Viewing && current.history == Load.Loading -> {
                val id = current.cook.id
                val history = load { source.cookHistory(id).also { keptHistories[id] = Kept(it, now()) } }
                mutableState.compareAndSet(current, current.copy(history = history))
            }
        }
    }

    /** The list as far as it is known. A list that is out of date is fetched again. */
    private fun listing() = CooksState.Listing(keptCooks?.fresh()?.let { Load.Done(it) } ?: Load.Loading)

    private fun <T> Kept<T>.fresh(): T? = value.takeIf { now() - atMillis < KEEP_MILLIS }

    private suspend fun <T> load(fetch: suspend () -> T): Load<T> = try {
        Load.Done(fetch())
    } catch (e: CancellationException) {
        throw e
    } catch (e: FireboardException.Unauthorized) {
        throw e
    } catch (e: Exception) {
        Load.Failed(e.message ?: "Couldn't reach Fireboard.")
    }
}
