package com.dkfhui.vestalia.alerts

import com.dkfhui.vestalia.live.ProbeReading
import com.dkfhui.vestalia.live.TemperatureUnit
import kotlin.test.Test
import kotlin.test.assertEquals

private class FakeAlertStore(var saved: List<ProbeAlert> = emptyList()) : AlertStore {
    override fun load() = saved
    override fun save(alerts: List<ProbeAlert>) {
        saved = alerts
    }
}

private fun reading(channel: Int, temperature: Double?, unit: TemperatureUnit = TemperatureUnit.FAHRENHEIT) =
    ProbeReading(channel, "Probe $channel", temperature, unit, readAtMillis = null)

class ProbeAlertsTest {
    private val store = FakeAlertStore()
    private val alerts = ProbeAlerts(store)

    private fun channelsSetOffBy(vararg readings: ProbeReading) =
        alerts.check(readings.toList()).map { it.alert.channel }

    @Test
    fun `goes off once when a probe heats up to its target`() {
        alerts.set(1, 203.0, TemperatureUnit.FAHRENHEIT, current = 150.0)

        assertEquals(emptyList(), channelsSetOffBy(reading(1, 202.9), reading(2, 300.0)))
        assertEquals(listOf(1), channelsSetOffBy(reading(1, 203.0)))
        assertEquals(emptyList(), channelsSetOffBy(reading(1, 210.0)))
        assertEquals(true, store.saved.single().reached)
        assertEquals(emptyList(), alerts.state.value.waiting())
    }

    @Test
    fun `goes off when a probe cools down to a target below it`() {
        alerts.set(1, 140.0, TemperatureUnit.FAHRENHEIT, current = 200.0)

        assertEquals(emptyList(), channelsSetOffBy(reading(1, 141.0)))
        assertEquals(listOf(1), channelsSetOffBy(reading(1, 139.0)))
    }

    @Test
    fun `waits for a probe that isn't reporting`() {
        alerts.set(1, 203.0, TemperatureUnit.FAHRENHEIT, current = null)

        assertEquals(emptyList(), channelsSetOffBy(reading(1, null)))
        assertEquals(listOf(1), channelsSetOffBy(reading(1, 205.0)))
    }

    @Test
    fun `holds when the Fireboard changes unit`() {
        alerts.set(1, 100.0, TemperatureUnit.CELSIUS, current = 50.0)

        assertEquals(emptyList(), channelsSetOffBy(reading(1, 211.0)))
        assertEquals(listOf(1), channelsSetOffBy(reading(1, 212.0)))
    }

    @Test
    fun `keeps one alert for each probe`() {
        alerts.set(2, 100.0, TemperatureUnit.FAHRENHEIT, current = 50.0)
        alerts.set(1, 100.0, TemperatureUnit.FAHRENHEIT, current = 50.0)
        alerts.set(2, 120.0, TemperatureUnit.FAHRENHEIT, current = 50.0)

        assertEquals(listOf(1 to 100.0, 2 to 120.0), store.saved.map { it.channel to it.targetFahrenheit })
        alerts.remove(1)
        assertEquals(listOf(2), ProbeAlerts(store).state.value.map { it.channel })
    }

    @Test
    fun `notices a probe that stops reporting`() {
        val watchdog = ReadingWatchdog()
        assertEquals(emptyList(), watchdog.unread(listOf(1, 2), nowMillis = 0))
        watchdog.read(listOf(1), nowMillis = 60_000)

        assertEquals(listOf(2), watchdog.unread(listOf(1, 2), nowMillis = UNREAD_AFTER_MILLIS))
        assertEquals(listOf(1, 2), watchdog.unread(listOf(1, 2), nowMillis = 60_000 + UNREAD_AFTER_MILLIS))
        watchdog.read(listOf(1, 2), nowMillis = 400_000)
        assertEquals(emptyList(), watchdog.unread(listOf(1, 2), nowMillis = 400_000))
    }
}
