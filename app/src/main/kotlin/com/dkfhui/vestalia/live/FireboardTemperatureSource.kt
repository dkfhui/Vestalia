package com.dkfhui.vestalia.live

import com.dkfhui.vestalia.fireboard.Device
import com.dkfhui.vestalia.fireboard.FireboardClient
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import com.dkfhui.vestalia.fireboard.TemperatureUnit as FireboardUnit

/** Readings from the account's first Fireboard. Create a new one for each sign-in. */
class FireboardTemperatureSource(
    private val client: FireboardClient,
    private val now: () -> Long = System::currentTimeMillis,
) : TemperatureSource {
    // Listed once, so that each refresh costs a single call.
    private var device: Device? = null
    private var listedMillis = 0L

    override suspend fun latestReadings(): List<ProbeReading> {
        val device = device()
        // Fireboard leaves out channels with no reading from the last minute.
        val temperatures = client.temperatures(device.uuid).associateBy { it.channel }
        val channels = device.channels.filter { it.enabled }.map { it.number }
        return (channels + temperatures.keys).distinct().sorted().map { number ->
            val temperature = temperatures[number]
            ProbeReading(
                channel = number,
                label = device.labelOf(number),
                temperature = temperature?.value,
                unit = temperature?.unit.toAppUnit(),
                readAtMillis = temperature?.created?.let(::parseMillis),
            )
        }
    }

    /** Comes with the device list, so it costs one call when that is old, and none otherwise. */
    override suspend fun battery(): Double? {
        val known = device()
        if (now() - listedMillis < BATTERY_INTERVAL_MILLIS) return known.battery
        // Set before asking, so that a failure isn't retried at every refresh.
        listedMillis = now()
        val listed = client.devices().find { it.uuid == known.uuid } ?: return known.battery
        device = listed
        return listed.battery
    }

    /** Costs two calls: the session list, then the latest session's temperatures. */
    override suspend fun history(): List<ProbeHistory> {
        val latest = cooks().firstOrNull() ?: return emptyList()
        return cookHistory(latest.id)
    }

    /** Costs one call. */
    override suspend fun cooks(): List<Cook> {
        val device = device()
        return client.sessions()
            .filter { it.mayInclude(device.uuid) }
            .map { session ->
                Cook(
                    id = session.id,
                    title = session.title.trim(),
                    startMillis = session.startTime?.let(::parseMillis),
                    endMillis = session.endTime?.let(::parseMillis),
                )
            }
            .sortedByDescending { it.startMillis ?: Long.MIN_VALUE }
    }

    /** Costs one call. */
    override suspend fun cookHistory(id: Long): List<ProbeHistory> {
        val device = device()
        val unmatched = device.channels.map { it.number }.toMutableList()
        return client.chart(id).filter { it.deviceUuid == device.uuid }.map { series ->
            // Sessions keep the label a channel had at the time, so prefer the channel number.
            val channel = series.channel?.takeIf { it in unmatched }
                ?: unmatched.find { device.labelOf(it) == series.label }
            unmatched.remove(channel)
            val unit = series.unit.toAppUnit()
            ProbeHistory(
                channel = channel,
                label = channel?.let { device.labelOf(it) } ?: series.label.orEmpty(),
                unit = unit,
                points = series.times.zip(series.values)
                    .mapNotNull { (seconds, value) ->
                        value?.let { TemperaturePoint((seconds * 1_000).toLong(), unit.toFahrenheit(it)) }
                    }
                    .sortedBy { it.atMillis },
            )
        }.filter { it.points.isNotEmpty() }
    }

    private suspend fun device(): Device = device ?: client.devices().firstOrNull()?.also {
        device = it
        listedMillis = now()
    } ?: error("No Fireboard on this account.")

    private fun Device.labelOf(channel: Int): String =
        channels.find { it.number == channel }?.label?.takeIf { it.isNotBlank() } ?: "Channel $channel"

    private fun FireboardUnit?.toAppUnit(): TemperatureUnit? = when (this) {
        FireboardUnit.CELSIUS -> TemperatureUnit.CELSIUS
        FireboardUnit.FAHRENHEIT -> TemperatureUnit.FAHRENHEIT
        null -> null
    }

    private fun parseMillis(time: String): Long? = try {
        OffsetDateTime.parse(time).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}
