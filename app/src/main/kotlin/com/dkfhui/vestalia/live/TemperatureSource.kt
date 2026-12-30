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

/** A cook that FireBoard recorded. */
data class Cook(
    val id: Long,
    /** Empty if the cook has no name. */
    val title: String,
    val startMillis: Long?,
    /** Null if the cook hasn't ended or FireBoard doesn't say when it did. */
    val endMillis: Long?,
)

/** Where the live screen gets its readings. The Fireboard client fills this in. */
fun interface TemperatureSource {
    /** Returns the latest reading for each probe, or throws if they can't be fetched. */
    suspend fun latestReadings(): List<ProbeReading>

    /** Returns how full the Fireboard's battery is, from 0 to 1, or null if it isn't known. */
    suspend fun battery(): Double? = null

    /** Returns what each probe has read during the latest cook, or throws if it can't be fetched. */
    suspend fun history(): List<ProbeHistory> = emptyList()

    /** Returns the recorded cooks, newest first, or throws if they can't be fetched. */
    suspend fun cooks(): List<Cook> = emptyList()

    /** Returns what each probe read during one cook, or throws if it can't be fetched. */
    suspend fun cookHistory(id: Long): List<ProbeHistory> = emptyList()
}
