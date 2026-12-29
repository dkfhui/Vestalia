package com.dkfhui.vestalia.live

/** One probe's most recent reading. [temperature] is null when no probe is reporting. */
data class ProbeReading(
    val channel: Int,
    val label: String,
    val temperature: Double?,
    /** Null if the unit isn't known. */
    val unit: TemperatureUnit?,
    /** When the Fireboard took the reading, in epoch milliseconds. */
    val readAtMillis: Long?,
)

enum class TemperatureUnit(val symbol: String) { FAHRENHEIT("°F"), CELSIUS("°C") }

/** Where the live screen gets its readings. The Fireboard client fills this in. */
fun interface TemperatureSource {
    /** Returns the latest reading for each probe, or throws if they can't be fetched. */
    suspend fun latestReadings(): List<ProbeReading>
}
