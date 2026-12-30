package com.dkfhui.vestalia.alerts

import android.content.Context

/** Saves each alert under its channel number, as "target;rising;reached". */
class PreferencesAlertStore(context: Context) : AlertStore {
    private val preferences = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)

    override fun load(): List<ProbeAlert> = preferences.all.mapNotNull { (key, value) ->
        val channel = key.toIntOrNull() ?: return@mapNotNull null
        val parts = (value as? String)?.split(';')?.takeIf { it.size == 3 } ?: return@mapNotNull null
        val target = parts[0].toDoubleOrNull() ?: return@mapNotNull null
        ProbeAlert(channel, target, parts[1].toBoolean(), parts[2].toBoolean())
    }.sortedBy { it.channel }

    override fun save(alerts: List<ProbeAlert>) {
        val editor = preferences.edit().clear()
        alerts.forEach { editor.putString("${it.channel}", "${it.targetFahrenheit};${it.rising};${it.reached}") }
        editor.apply()
    }
}
