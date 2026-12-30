package com.dkfhui.vestalia.alerts

import com.dkfhui.vestalia.live.ProbeReading
import com.dkfhui.vestalia.live.TemperatureUnit
import com.dkfhui.vestalia.live.toFahrenheit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A temperature to be told about. It goes off once. */
data class ProbeAlert(
    val channel: Int,
    /** Always in Fahrenheit, because the unit can change during a cook. */
    val targetFahrenheit: Double,
    /** True to go off when the probe heats up to the target, false when it cools down to it. */
    val rising: Boolean,
    val reached: Boolean = false,
) {
    fun isReachedBy(fahrenheit: Double): Boolean =
        if (rising) fahrenheit >= targetFahrenheit else fahrenheit <= targetFahrenheit
}

/** An alert that has just gone off, and the reading that set it off. */
data class ReachedAlert(val alert: ProbeAlert, val reading: ProbeReading)

/** Which way a probe at [current] has to go to get to [target]. Both are in the same unit. */
fun isRising(current: Double?, target: Double): Boolean = current == null || current <= target

/** Keeps the alerts between runs of the app. */
interface AlertStore {
    fun load(): List<ProbeAlert>
    fun save(alerts: List<ProbeAlert>)
}

/** The alerts that are set, at most one for each probe. Use from the main thread. */
class ProbeAlerts(private val store: AlertStore) {
    private val mutableState = MutableStateFlow(store.load())
    val state: StateFlow<List<ProbeAlert>> = mutableState

    /** [target] is in [unit]. [current] is what the probe reads now, in the same unit. */
    fun set(channel: Int, target: Double, unit: TemperatureUnit, current: Double?) {
        val alert = ProbeAlert(channel, unit.toFahrenheit(target), isRising(current, target))
        update(mutableState.value.filter { it.channel != channel } + alert)
    }

    fun remove(channel: Int) = update(mutableState.value.filter { it.channel != channel })

    fun clear() = update(emptyList())

    /** Returns the alerts that these fresh readings set off, and marks them as reached. */
    fun check(readings: List<ProbeReading>): List<ReachedAlert> {
        val byChannel = readings.associateBy { it.channel }
        val reached = mutableState.value.mapNotNull { alert ->
            val reading = byChannel[alert.channel]
            val temperature = reading?.temperature
            if (alert.reached || temperature == null) return@mapNotNull null
            if (!alert.isReachedBy(reading.unit.toFahrenheit(temperature))) return@mapNotNull null
            ReachedAlert(alert.copy(reached = true), reading)
        }
        if (reached.isNotEmpty()) {
            val changed = reached.associate { it.alert.channel to it.alert }
            update(mutableState.value.map { changed[it.channel] ?: it })
        }
        return reached
    }

    private fun update(alerts: List<ProbeAlert>) {
        val sorted = alerts.sortedBy { it.channel }
        store.save(sorted)
        mutableState.value = sorted
    }
}

/** The alerts still waiting to go off. */
fun List<ProbeAlert>.waiting(): List<ProbeAlert> = filterNot { it.reached }
