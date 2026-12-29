package com.dkfhui.vestalia.live

import com.dkfhui.vestalia.fireboard.Device
import com.dkfhui.vestalia.fireboard.FireboardClient
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import com.dkfhui.vestalia.fireboard.TemperatureUnit as FireboardUnit

/**
 * Readings from the account's first Fireboard. Not used by the app yet: it needs a
 * signed-in [client], and there is no sign-in screen.
 */
class FireboardTemperatureSource(private val client: FireboardClient) : TemperatureSource {
    // Listed once, so that each refresh costs a single call.
    private var device: Device? = null

    override suspend fun latestReadings(): List<ProbeReading> {
        val device = device ?: client.devices().firstOrNull()?.also { device = it }
            ?: error("No Fireboard on this account.")
        // Fireboard leaves out channels with no reading from the last minute.
        val temperatures = client.temperatures(device.uuid).associateBy { it.channel }
        val channels = device.channels.filter { it.enabled }.map { it.number }
        return (channels + temperatures.keys).distinct().sorted().map { number ->
            val temperature = temperatures[number]
            ProbeReading(
                channel = number,
                label = device.channels.find { it.number == number }?.label
                    ?.takeIf { it.isNotBlank() } ?: "Channel $number",
                temperature = temperature?.value,
                unit = when (temperature?.unit) {
                    FireboardUnit.CELSIUS -> TemperatureUnit.CELSIUS
                    FireboardUnit.FAHRENHEIT -> TemperatureUnit.FAHRENHEIT
                    null -> null
                },
                readAtMillis = temperature?.created?.let(::parseMillis),
            )
        }
    }

    private fun parseMillis(time: String): Long? = try {
        OffsetDateTime.parse(time).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}
