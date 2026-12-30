package com.dkfhui.vestalia.live

/** One point of a probe's history. Always in Fahrenheit, because the unit can change during a cook. */
data class TemperaturePoint(val atMillis: Long, val fahrenheit: Double)

/** What one probe has read over time, oldest first. */
data class ProbeHistory(
    /** Null for a channel in a recorded cook that doesn't match one on the Fireboard now. */
    val channel: Int?,
    val label: String,
    /** The unit to show the points in. Null if it isn't known. */
    val unit: TemperatureUnit?,
    val points: List<TemperaturePoint>,
)

fun TemperatureUnit?.toFahrenheit(value: Double): Double =
    if (this == TemperatureUnit.CELSIUS) value * 9 / 5 + 32 else value

fun TemperatureUnit?.fromFahrenheit(value: Double): Double =
    if (this == TemperatureUnit.CELSIUS) (value - 32) * 5 / 9 else value

/** A recorded cook that ended longer ago than this isn't the one going on now. */
private const val NEW_COOK_AFTER_MILLIS = 60 * 60_000L

/** Adds the latest reading of each probe. Readings without a time get [fetchedAtMillis]. */
fun List<ProbeHistory>.plusReadings(readings: List<ProbeReading>, fetchedAtMillis: Long): List<ProbeHistory> {
    val byChannel = readings.associateBy { it.channel }
    val updated = map { probe ->
        val reading = byChannel[probe.channel]
        val temperature = reading?.temperature ?: return@map probe
        val time = reading.readAtMillis ?: fetchedAtMillis
        val isNewer = probe.points.lastOrNull().let { it == null || time > it.atMillis }
        probe.copy(
            label = reading.label,
            unit = reading.unit ?: probe.unit,
            points = if (isNewer) {
                probe.points + TemperaturePoint(time, reading.unit.toFahrenheit(temperature))
            } else {
                probe.points
            },
        )
    }
    val known = mapNotNull { it.channel }.toSet()
    val added = readings.filter { it.channel !in known }.mapNotNull { reading ->
        val temperature = reading.temperature ?: return@mapNotNull null
        val point = TemperaturePoint(
            reading.readAtMillis ?: fetchedAtMillis,
            reading.unit.toFahrenheit(temperature),
        )
        ProbeHistory(reading.channel, reading.label, reading.unit, listOf(point))
    }
    return (updated + added).inOrder()
}

/**
 * Puts these live readings after those of a [recorded] cook. Returns only the live readings
 * when the recorded cook ended long before them.
 */
fun List<ProbeHistory>.mergedInto(recorded: List<ProbeHistory>): List<ProbeHistory> {
    val start = recorded.minOfOrNull { it.points.first().atMillis } ?: return this
    val end = recorded.maxOf { it.points.last().atMillis }
    val newestLive = maxOfOrNull { it.points.last().atMillis }
    if (newestLive != null && newestLive - end > NEW_COOK_AFTER_MILLIS) return this

    val live = filter { it.channel != null }.associateBy { it.channel }
    val merged = recorded.map { probe ->
        val more = live[probe.channel] ?: return@map probe
        val last = probe.points.last().atMillis
        probe.copy(
            label = more.label,
            unit = more.unit ?: probe.unit,
            points = probe.points + more.points.filter { it.atMillis > last },
        )
    }
    val recordedChannels = recorded.mapNotNull { it.channel }.toSet()
    val onlyLive = live.values.filter { it.channel !in recordedChannels }
        .map { probe -> probe.copy(points = probe.points.filter { it.atMillis >= start }) }
        .filter { it.points.isNotEmpty() }
    return (merged + onlyLive).inOrder()
}

private fun List<ProbeHistory>.inOrder() = sortedBy { it.channel ?: Int.MAX_VALUE }
