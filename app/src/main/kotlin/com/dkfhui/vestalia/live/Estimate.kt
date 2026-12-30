package com.dkfhui.vestalia.live

import kotlin.math.abs

private const val MINUTE = 60_000L

/** How far back the estimate looks. Longer is steadier, shorter follows changes sooner. */
private const val LOOK_BACK_MILLIS = 20 * MINUTE

/** Readings must cover at least this long before there is anything to go by. */
private const val ENOUGH_MILLIS = 5 * MINUTE

/** Slower than this, in °F per minute, is a stall, and any estimate would be a wild one. */
private const val SLOWEST_PER_MINUTE = 0.1

private const val FURTHEST_MILLIS = 24 * 60 * MINUTE

/**
 * How long until a probe gets to [targetFahrenheit] if it carries on as it has lately,
 * or null if there is no telling. [rising] says which way it has to go.
 */
fun millisToTarget(
    points: List<TemperaturePoint>,
    targetFahrenheit: Double,
    rising: Boolean,
    nowMillis: Long,
): Long? {
    val newest = points.lastOrNull() ?: return null
    if (nowMillis - newest.atMillis > STALE_AFTER_MILLIS) return null
    val recent = points.filter { newest.atMillis - it.atMillis <= LOOK_BACK_MILLIS }
    if (recent.size < 5 || newest.atMillis - recent.first().atMillis < ENOUGH_MILLIS) return null

    // The slope of the straight line that fits the recent readings best.
    val meanMinutes = recent.sumOf { (it.atMillis - newest.atMillis).toDouble() / MINUTE } / recent.size
    val meanDegrees = recent.sumOf { it.fahrenheit } / recent.size
    var above = 0.0
    var below = 0.0
    for (point in recent) {
        val minutes = (point.atMillis - newest.atMillis).toDouble() / MINUTE - meanMinutes
        above += minutes * (point.fahrenheit - meanDegrees)
        below += minutes * minutes
    }
    val perMinute = above / below
    val left = targetFahrenheit - newest.fahrenheit
    // Already there, going the wrong way, or barely moving.
    if (if (rising) left <= 0 || perMinute < SLOWEST_PER_MINUTE else left >= 0 || perMinute > -SLOWEST_PER_MINUTE) {
        return null
    }
    return (abs(left / perMinute) * MINUTE).toLong().takeIf { it <= FURTHEST_MILLIS }
}
