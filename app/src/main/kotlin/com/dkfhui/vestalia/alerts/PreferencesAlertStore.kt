package com.dkfhui.vestalia.alerts

import android.content.Context

/**
 * Saves each alert under its channel number, as "target;rising;reached", followed for a
 * range by ";low;high;byMargin;armed".
 */
class PreferencesAlertStore(context: Context) : AlertStore {
    private val preferences = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)

    override fun load(): List<ProbeAlert> = preferences.all.mapNotNull { (key, value) ->
        val channel = key.toIntOrNull() ?: return@mapNotNull null
        val parts = (value as? String)?.split(';')?.takeIf { it.size == 3 || it.size == 7 } ?: return@mapNotNull null
        val target = parts[0].toDoubleOrNull() ?: return@mapNotNull null
        val range = if (parts.size == 7) {
            val low = parts[3].toDoubleOrNull() ?: return@mapNotNull null
            val high = parts[4].toDoubleOrNull() ?: return@mapNotNull null
            AlertRange(low, high, parts[5].toBoolean())
        } else {
            null
        }
        ProbeAlert(channel, target, parts[1].toBoolean(), parts[2].toBoolean(), range, parts.getOrNull(6).toBoolean())
    }.sortedBy { it.channel }

    override fun save(alerts: List<ProbeAlert>) {
        val editor = preferences.edit().clear()
        alerts.forEach { alert ->
            val range = alert.range?.let { ";${it.low};${it.high};${it.byMargin};${alert.armed}" }.orEmpty()
            editor.putString("${alert.channel}", "${alert.targetFahrenheit};${alert.rising};${alert.reached}$range")
        }
        editor.apply()
    }
}
