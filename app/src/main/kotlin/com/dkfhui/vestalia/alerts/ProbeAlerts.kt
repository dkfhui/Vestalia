package com.dkfhui.vestalia.alerts

import com.dkfhui.vestalia.live.ProbeReading
import com.dkfhui.vestalia.live.TemperatureUnit
import com.dkfhui.vestalia.live.toFahrenheit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A range for a probe to stay in. Both ends are in Fahrenheit. */
data class AlertRange(
    val low: Double,
    val high: Double,
    /** True if it was set as a target and a margin, so that it is edited that way. */
    val byMargin: Boolean = false,
) {
    val target: Double get() = (low + high) / 2
    val margin: Double get() = (high - low) / 2

    operator fun contains(fahrenheit: Double) = fahrenheit in low..high

    /** Well enough back inside that a reading wobbling on an end doesn't ring again and again. */
    fun isSettled(fahrenheit: Double): Boolean {
        val inset = minOf(2.0, (high - low) / 4)
        return fahrenheit in (low + inset)..(high - inset)
    }
}

/**
 * A temperature to be told about. Without a [range] it goes off once, at [targetFahrenheit].
 * With one it goes off each time the probe leaves the range, after having been in it.
 */
data class ProbeAlert(
    val channel: Int,
    /** Always in Fahrenheit, because the unit can change during a cook. */
    val targetFahrenheit: Double,
    /** True to go off when the probe heats up to the target, false when it cools down to it. */
    val rising: Boolean,
    /** It has gone off. With a range, the probe is still outside it. */
    val reached: Boolean = false,
    val range: AlertRange? = null,
    /** With a range: the probe has been inside it, so leaving it is news. */
    val armed: Boolean = false,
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

    /**
     * [low] and [high] are in [unit]. A probe that is still warming up doesn't set this off
     * until it has been in the range. [current] is what it reads now, in the same unit.
     */
    fun setRange(
        channel: Int,
        low: Double,
        high: Double,
        byMargin: Boolean,
        unit: TemperatureUnit,
        current: Double?,
    ) {
        val range = AlertRange(unit.toFahrenheit(low), unit.toFahrenheit(high), byMargin)
        val alert = ProbeAlert(
            channel,
            // The first place the probe has to get to.
            targetFahrenheit = range.low,
            rising = true,
            range = range,
            armed = current != null && unit.toFahrenheit(current) in range,
        )
        update(mutableState.value.filter { it.channel != channel } + alert)
    }

    fun remove(channel: Int) = update(mutableState.value.filter { it.channel != channel })

    fun clear() = update(emptyList())

    /** Returns the alerts that these fresh readings set off, and marks them as reached. */
    fun check(readings: List<ProbeReading>): List<ReachedAlert> {
        val byChannel = readings.associateBy { it.channel }
        val rung = mutableListOf<ReachedAlert>()
        val checked = mutableState.value.map { alert ->
            val reading = byChannel[alert.channel] ?: return@map alert
            val temperature = reading.temperature ?: return@map alert
            val next = alert.after(reading.unit.toFahrenheit(temperature))
            if (next.reached && !alert.reached) rung += ReachedAlert(next, reading)
            next
        }
        if (checked != mutableState.value) update(checked)
        return rung
    }

    private fun ProbeAlert.after(fahrenheit: Double): ProbeAlert = when {
        range == null -> if (!reached && isReachedBy(fahrenheit)) copy(reached = true) else this
        fahrenheit !in range -> if (armed) copy(reached = true) else this
        range.isSettled(fahrenheit) -> copy(reached = false, armed = true)
        else -> copy(armed = true)
    }

    private fun update(alerts: List<ProbeAlert>) {
        val sorted = alerts.sortedBy { it.channel }
        store.save(sorted)
        mutableState.value = sorted
    }
}

/** The alerts that can still go off. A range is watched until it is removed. */
fun List<ProbeAlert>.waiting(): List<ProbeAlert> = filter { it.range != null || !it.reached }
