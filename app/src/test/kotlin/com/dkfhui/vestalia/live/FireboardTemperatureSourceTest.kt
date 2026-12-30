package com.dkfhui.vestalia.live

import com.dkfhui.vestalia.fireboard.FireboardClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class FireboardTemperatureSourceTest {
    @Test
    fun mapsChannelsAndListsDevicesOnce() = runBlocking {
        val paths = mutableListOf<String>()
        val engine = MockEngine { request ->
            paths += request.url.encodedPath
            respond(
                if (request.url.encodedPath.endsWith("devices.json")) {
                    """[{"uuid":"abc","channels":[{"channel":1,"channel_label":"Pit"},
                       {"channel":2,"channel_label":""},{"channel":3,"enabled":false}]}]"""
                } else {
                    """[{"channel":1,"temp":225.5,"degreetype":2,"created":"2026-12-29T17:00:00Z"}]"""
                },
            )
        }
        val source = FireboardTemperatureSource(FireboardClient(token = "test", engine = engine))

        source.latestReadings()
        val readings = source.latestReadings()

        assertEquals(
            listOf(
                ProbeReading(1, "Pit", 225.5, TemperatureUnit.FAHRENHEIT, 1_798_563_600_000L),
                ProbeReading(2, "Channel 2", null, null, null),
            ),
            readings,
        )
        assertEquals(1, paths.count { it.endsWith("devices.json") })
    }

    @Test
    fun asksForTheBatteryOnlyWhenWhatItKnowsIsOld() = runBlocking {
        var listings = 0
        var now = 0L
        val engine = MockEngine {
            listings++
            // The battery reads 90% the first time and 80% after that.
            val level = if (listings == 1) 0.9 else 0.8
            respond("""[{"uuid":"abc","last_battery_reading":1,"device_log":{"vBattPer":$level}}]""")
        }
        val source = FireboardTemperatureSource(FireboardClient(token = "test", engine = engine)) { now }

        assertEquals(0.9, source.battery()!!, 0.0)
        now = BATTERY_INTERVAL_MILLIS - 1
        assertEquals(0.9, source.battery()!!, 0.0)
        assertEquals(1, listings)
        now = BATTERY_INTERVAL_MILLIS
        assertEquals(0.8, source.battery()!!, 0.0)
        assertEquals(2, listings)
    }

    @Test
    fun listsThisFireboardsCooksNewestFirst() = runBlocking {
        val engine = MockEngine { request ->
            respond(
                if (request.url.encodedPath.endsWith("devices.json")) {
                    """[{"uuid":"abc"}]"""
                } else {
                    """[{"id":1,"title":" Ribs ","start_time":"2026-12-28T10:00:00Z","end_time":"2026-12-28T16:00:00Z"},
                       {"id":2,"start_time":"2026-12-29T10:00:00Z","end_time":null,"device_ids":["abc"]},
                       {"id":3,"start_time":"2026-12-29T12:00:00Z","device_ids":["other"]}]"""
                },
            )
        }

        val cooks = FireboardTemperatureSource(FireboardClient(token = "test", engine = engine)).cooks()

        assertEquals(
            listOf(
                Cook(2, "", 1_798_538_400_000L, null),
                Cook(1, "Ribs", 1_798_452_000_000L, 1_798_473_600_000L),
            ),
            cooks,
        )
    }

    @Test
    fun readsTheLatestSessionOfThisFireboard() = runBlocking {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            respond(
                when {
                    path.endsWith("devices.json") ->
                        """[{"uuid":"abc","channels":[{"channel":1,"channel_label":"Pit"},
                           {"channel":2,"channel_label":"Brisket"}]}]"""
                    path.endsWith("sessions.json") ->
                        """[{"id":1,"start_time":"2026-12-28T10:00:00Z","device_ids":["abc"]},
                           {"id":2,"start_time":"2026-12-29T10:00:00Z","end_time":null,"device_ids":["abc"]},
                           {"id":3,"start_time":"2026-12-29T12:00:00Z","device_ids":["other"]}]"""
                    path.endsWith("sessions/2/chart.json") ->
                        """[{"device":"abc","label":"Brisket","degreetype":1,"x":[100,160,220],"y":[50,null,60.5]},
                           {"device":"abc","label":"Old name","degreetype":2,"channel_id":"1","x":[100],"y":[225]},
                           {"device":"abc","label":"Unplugged","degreetype":null,"x":[],"y":[]},
                           {"device":"other","label":"Pit","degreetype":2,"x":[100],"y":[300]}]"""
                    else -> error(path)
                },
            )
        }

        val history = FireboardTemperatureSource(FireboardClient(token = "test", engine = engine)).history()

        assertEquals(
            listOf(
                ProbeHistory(
                    2, "Brisket", TemperatureUnit.CELSIUS,
                    listOf(TemperaturePoint(100_000L, 122.0), TemperaturePoint(220_000L, 140.9)),
                ),
                ProbeHistory(1, "Pit", TemperatureUnit.FAHRENHEIT, listOf(TemperaturePoint(100_000L, 225.0))),
            ),
            history,
        )
    }
}
