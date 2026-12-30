package com.dkfhui.vestalia.live

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

/** Lines break where a probe was silent for longer than this. */
private const val GAP_MILLIS = 10 * MINUTE

private val TIME_STEPS = listOf(
    MINUTE, 2 * MINUTE, 5 * MINUTE, 10 * MINUTE, 15 * MINUTE, 30 * MINUTE,
    HOUR, 2 * HOUR, 3 * HOUR, 6 * HOUR, 12 * HOUR, 24 * HOUR, 48 * HOUR,
)

/** How much of the cook the graph shows, counting back from the newest reading. */
enum class ChartRange(val millis: Long?) { HOUR(60 * MINUTE), FOUR_HOURS(240 * MINUTE), ALL(null) }

/** The times the graph covers, or null when there is nothing to draw. */
fun List<ProbeHistory>.timeWindow(range: ChartRange): LongRange? {
    val start = minOfOrNull { it.points.first().atMillis } ?: return null
    val end = maxOf { it.points.last().atMillis }
    val from = range.millis?.let { maxOf(start, end - it) } ?: start
    // At least a few minutes wide, so that the first readings don't fill the graph.
    return minOf(from, end - 5 * MINUTE)..end
}

/** Splits the points at gaps, so that no line is drawn over a time without readings. */
fun List<TemperaturePoint>.segments(): List<List<TemperaturePoint>> {
    val segments = mutableListOf<MutableList<TemperaturePoint>>()
    for (point in this) {
        val previous = segments.lastOrNull()?.last()
        if (previous == null || point.atMillis - previous.atMillis > GAP_MILLIS) {
            segments += mutableListOf(point)
        } else {
            segments.last() += point
        }
    }
    return segments
}

/** Thins out a long history, keeping the lowest and highest point of each slice of time. */
fun List<TemperaturePoint>.thinned(window: LongRange, slices: Int = 300): List<TemperaturePoint> {
    if (size <= slices * 2) return this
    val sliceMillis = (window.last - window.first) / slices + 1
    return groupBy { (it.atMillis - window.first) / sliceMillis }.values.flatMap { slice ->
        listOf(slice.minBy { it.fahrenheit }, slice.maxBy { it.fahrenheit })
            .distinct()
            .sortedBy { it.atMillis }
    }
}

/** The reading closest to [atMillis], unless the probe was silent then. */
fun List<TemperaturePoint>.nearest(atMillis: Long): TemperaturePoint? =
    minByOrNull { abs(it.atMillis - atMillis) }?.takeIf { abs(it.atMillis - atMillis) <= GAP_MILLIS / 2 }

/** Round numbers for the temperature axis. The first and last enclose [low] and [high]. */
fun temperatureTicks(low: Double, high: Double): List<Int> {
    // A steady temperature shouldn't look like a wild one.
    val span = maxOf(high - low, 10.0)
    val rough = span / 4
    val magnitude = 10.0.pow(floor(log10(rough)))
    val step = (listOf(1, 2, 5, 10).first { it * magnitude >= rough } * magnitude).toInt().coerceAtLeast(1)
    val first = floor(low / step).toInt()
    val last = ceil(high / step).toInt().coerceAtLeast(first + 1)
    return (first..last).map { it * step }
}

/** Round clock times inside [window], at most [maxCount] of them. */
fun timeTicks(window: LongRange, maxCount: Int, zone: ZoneId): List<Long> {
    val span = window.last - window.first
    val step = TIME_STEPS.firstOrNull { span / it < maxCount } ?: (span / maxCount / (24 * HOUR) + 1) * 24 * HOUR
    // Count from local midnight, so that steps of several hours land on 6:00 and 12:00.
    val offset = zone.rules.getOffset(Instant.ofEpochMilli(window.first)).totalSeconds * 1_000L
    val first = -Math.floorDiv(-(window.first + offset), step) * step - offset
    return (first..window.last step step).toList()
}
