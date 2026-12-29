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
}
