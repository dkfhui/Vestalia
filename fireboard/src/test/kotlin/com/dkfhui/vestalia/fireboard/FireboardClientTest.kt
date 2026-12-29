package com.dkfhui.vestalia.fireboard

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Sample responses with made-up values. No test talks to FireBoard.
private const val TOKEN = "sample-token"
private const val DEVICES = """
[{"id": 1, "uuid": "device-1", "title": "Smoker", "hardware_id": "ABC", "channel_count": 6,
  "device_log": {"vBatt": 4.1, "nightmode": false},
  "channels": [
    {"channel": 1, "channel_label": "Pit", "enabled": true, "alerts": []},
    {"channel": 2, "channel_label": null, "enabled": false}
  ]},
 {"UUID": "device-2", "title": "Grill"}]
"""
private const val TEMPS = """
[{"temp": 225.5, "channel": 1, "degreetype": 2, "created": "2026-01-01T12:00:00Z"},
 {"temp": 63, "channel": 2, "degreetype": 1, "created": "2026-01-01T12:00:00Z"}]
"""

@OptIn(ExperimentalCoroutinesApi::class)
class FireboardClientTest {

    private val requests = mutableListOf<HttpRequestData>()

    private fun TestScope.client(
        token: String? = TOKEN,
        handler: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): FireboardClient {
        val engine = MockEngine.create {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { requests += it; handler(it) }
        }
        return FireboardClient(token, RateLimiter(timeSource = testScheduler.timeSource), engine)
    }

    @Test
    fun `login posts the credentials and uses the token afterwards`() = runTest {
        val client = client(token = null) {
            if (it.method == HttpMethod.Post) respond("""{"key": "$TOKEN"}""") else respond("[]")
        }

        assertEquals(TOKEN, client.login("cook@example.com", "p\"ss"))
        client.devices()

        val (login, list) = requests
        assertEquals("https://fireboard.io/api/rest-auth/login/", login.url.toString())
        assertEquals("""{"username":"cook@example.com","password":"p\"ss"}""", login.body.toByteArray().decodeToString())
        assertNull(login.headers[HttpHeaders.Authorization])
        assertEquals("Token $TOKEN", list.headers[HttpHeaders.Authorization])
        assertTrue(requests.all { it.headers[HttpHeaders.UserAgent] == "Vestalia/0.1" })
    }

    @Test
    fun `reads the device list`() = runTest {
        val devices = client { respond(DEVICES) }.devices()

        assertEquals("https://fireboard.io/api/v1/devices.json", requests.single().url.toString())
        assertEquals(listOf("device-1", "device-2"), devices.map { it.uuid })
        assertEquals(listOf(Channel(1, "Pit", true), Channel(2, null, false)), devices[0].channels)
    }

    @Test
    fun `reads current temperatures`() = runTest {
        val temps = client { respond(TEMPS) }.temperatures("device-1")

        assertEquals("https://fireboard.io/api/v1/devices/device-1/temps.json", requests.single().url.toString())
        assertEquals(listOf(225.5, 63.0), temps.map { it.value })
        assertEquals(listOf(TemperatureUnit.FAHRENHEIT, TemperatureUnit.CELSIUS), temps.map { it.unit })
    }

    @Test
    fun `reads sessions and their charts`() = runTest {
        val client = client {
            if (it.url.encodedPath.endsWith("sessions.json")) {
                respond("""[{"id": 7, "title": "Brisket", "start_time": "2026-01-01T12:00:00Z", "end_time": null,
                    "device_ids": ["device-1"], "owner": {"id": 1}}, {"id": 8, "devices": [{"uuid": "device-2"}]}, {"id": 9}]""")
            } else {
                respond("""[{"device": "device-1", "label": "Pit", "degreetype": 2, "channel_id": 1,
                    "x": [1767268800, 1767268860], "y": [225.5, null]}]""")
            }
        }

        val sessions = client.sessions()
        val series = client.chart(7).single()

        assertEquals("https://fireboard.io/api/v1/sessions/7/chart.json", requests.last().url.toString())
        assertEquals(listOf(true, false, true), sessions.map { it.mayInclude("device-1") })
        assertEquals(1, series.channel)
        assertEquals(TemperatureUnit.FAHRENHEIT, series.unit)
        assertEquals(listOf(1767268800.0, 1767268860.0), series.times)
        assertEquals(listOf(225.5, null), series.values)
    }

    @Test
    fun `sends nothing without a token`() = runTest {
        val client = client(token = null) { respond("[]") }

        assertFailsWith<FireboardException.Unauthorized> { client.devices() }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `maps failures without leaking the response`() = runTest {
        var status = HttpStatusCode.BadRequest
        var body = ""
        val client = client { respond(body, status) }

        assertFailsWith<FireboardException.Unauthorized> { client.login("a", "b") }
        status = HttpStatusCode.Unauthorized
        assertFailsWith<FireboardException.Unauthorized> { client.devices() }
        status = HttpStatusCode.InternalServerError
        assertEquals(500, assertFailsWith<FireboardException.Http> { client.devices() }.status)
        status = HttpStatusCode.OK
        body = """{"key": 1, "secret": "$TOKEN""""
        val error = assertFailsWith<FireboardException.UnexpectedResponse> { client.devices() }
        assertNull(error.cause)
    }

    @Test
    fun `waits out a 429 before the next request`() = runTest {
        val client = client {
            if (requests.size == 1) respond("", HttpStatusCode.TooManyRequests) else respond("[]")
        }

        assertFailsWith<FireboardException.RateLimited> { client.devices() }
        client.devices()

        assertEquals(300_000L, currentTime)
    }

    @Test
    fun `polls every 20 seconds and carries on after a network failure`() = runTest {
        val times = mutableListOf<Long>()
        val client = client {
            times += currentTime
            if (requests.size == 2) throw IOException("offline") else respond(TEMPS)
        }

        val updates = client.temperatureUpdates("device-1").take(3).toList()

        assertIs<TemperatureUpdate.Reading>(updates[0])
        assertIs<FireboardException.Network>(assertIs<TemperatureUpdate.Failed>(updates[1]).error)
        assertIs<TemperatureUpdate.Reading>(updates[2])
        assertEquals(listOf(0L, 20_000L, 40_000L), times)
    }

    @Test
    fun `polling ends when the token is rejected`() = runTest {
        val updates = client { respond("", HttpStatusCode.Unauthorized) }
            .temperatureUpdates("device-1").toList()

        assertIs<FireboardException.Unauthorized>(assertIs<TemperatureUpdate.Failed>(updates.single()).error)
    }
}
