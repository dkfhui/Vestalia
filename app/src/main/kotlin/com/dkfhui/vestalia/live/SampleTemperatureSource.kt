package com.dkfhui.vestalia.live

import kotlinx.coroutines.delay

/** Made-up readings so the screen works without a Fireboard account. */
class SampleTemperatureSource(
    private val now: () -> Long = System::currentTimeMillis,
) : TemperatureSource {
    private var fetches = 0

    override suspend fun latestReadings(): List<ProbeReading> {
        delay(600)
        val step = fetches++
        val time = now()
        fun probe(channel: Int, label: String, temperature: Double?) = ProbeReading(
            channel, label, temperature, TemperatureUnit.FAHRENHEIT, temperature?.let { time },
        )
        return listOf(
            probe(1, "Pit", 225.0 + (step % 5) - 2),
            probe(2, "Brisket", 151.0 + step * 0.4),
            probe(3, "Pork shoulder", 163.5 + step * 0.3),
            probe(4, "Channel 4", null),
        )
    }
}
