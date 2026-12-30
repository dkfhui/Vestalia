package com.dkfhui.vestalia.alerts

/** The battery is low at or below this, on a scale from 0 to 1. */
const val LOW_BATTERY = 0.2

/** Charged this far again, a later drop is worth another warning. */
private const val RECHARGED = 0.3

fun isBatteryLow(battery: Double?): Boolean = battery != null && battery <= LOW_BATTERY

/** Says when to warn about the battery: once each time it runs low. */
class BatteryWarning {
    private var warned = false

    fun shouldWarn(battery: Double?): Boolean {
        if (battery == null) return false
        if (battery >= RECHARGED) warned = false
        if (warned || !isBatteryLow(battery)) return false
        warned = true
        return true
    }
}
