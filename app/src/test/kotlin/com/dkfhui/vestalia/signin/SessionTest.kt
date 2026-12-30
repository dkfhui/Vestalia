package com.dkfhui.vestalia.signin

import com.dkfhui.vestalia.fireboard.FireboardClient
import com.dkfhui.vestalia.fireboard.RateLimiter
import com.dkfhui.vestalia.live.BROWSING_REFRESH_INTERVAL_MILLIS
import com.dkfhui.vestalia.live.LiveState
import com.dkfhui.vestalia.live.REFRESH_INTERVAL_MILLIS
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

private class FakeTokenStore(var token: String? = null) : TokenStore {
    override fun load() = token
    override fun save(token: String?): Boolean {
        this.token = token
        return true
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTest {
    private val store = FakeTokenStore()

    // What the made-up Fireboard answers. No test talks to the real one.
    private var loginStatus = HttpStatusCode.OK
    private var isOffline = false
    private val acceptedTokens = mutableSetOf("new-token", "saved-token")
    private val paths = mutableListOf<String>()

    private fun TestScope.session(): Session {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = MockEngine.create {
            this.dispatcher = dispatcher
            addHandler { request ->
                if (isOffline) throw IOException("offline")
                val path = request.url.encodedPath
                paths += path
                val token = request.headers[HttpHeaders.Authorization]?.removePrefix("Token ")
                when {
                    path.endsWith("login/") -> respond("""{"key":"new-token"}""", loginStatus)
                    token !in acceptedTokens -> respond("", HttpStatusCode.Unauthorized)
                    path.endsWith("devices.json") ->
                        respond("""[{"uuid":"abc","channels":[{"channel":1,"channel_label":"Pit"}]}]""")
                    path.endsWith("sessions.json") -> respond("[]")
                    else -> respond("""[{"channel":1,"temp":225.5,"degreetype":2}]""")
                }
            }
        }
        val client = FireboardClient(rateLimiter = RateLimiter(timeSource = testScheduler.timeSource), engine = engine)
        return Session(client, store, dispatcher)
    }

    /** Runs the session until its first readings, and returns the label and value of each. */
    private suspend fun TestScope.firstReadings(session: Session): List<Pair<String, Double?>> {
        val job = launch { session.run() }
        val state = assertIs<SessionState.SignedIn>(session.state.value).monitor.state
            .first { it != LiveState.Loading }
        job.cancel()
        return assertIs<LiveState.Content>(state).probes.map { it.label to it.temperature }
    }

    @Test
    fun `asks for a sign-in when no token is saved`() = runTest {
        val session = session()
        assertEquals(SessionState.Starting, session.state.value)
        session.restore()
        assertEquals(SessionState.SignedOut(), session.state.value)
    }

    @Test
    fun `signing in saves the token and shows live readings`() = runTest {
        val session = session()
        session.restore()
        session.signIn("cook", "password")

        assertEquals("new-token", store.token)
        assertEquals(listOf<Pair<String, Double?>>("Pit" to 225.5), firstReadings(session))
    }

    @Test
    fun `a saved token skips the sign-in`() = runTest {
        store.token = "saved-token"
        val session = session()
        session.restore()

        assertEquals(listOf<Pair<String, Double?>>("Pit" to 225.5), firstReadings(session))
    }

    @Test
    fun `says why a sign-in failed`() = runTest {
        val session = session()
        session.restore()
        suspend fun problem(): SignInProblem? {
            session.signIn("cook", "password")
            return assertIs<SessionState.SignedOut>(session.state.value).problem
        }

        loginStatus = HttpStatusCode.BadRequest
        assertEquals(SignInProblem.WRONG_PASSWORD, problem())
        loginStatus = HttpStatusCode.InternalServerError
        assertEquals(SignInProblem.OTHER, problem())
        isOffline = true
        assertEquals(SignInProblem.OFFLINE, problem())
        assertNull(store.token)
    }

    @Test
    fun `does not wait minutes for the rate limit`() = runTest {
        val session = session()
        session.restore()
        loginStatus = HttpStatusCode.TooManyRequests
        repeat(2) {
            session.signIn("cook", "password")
            assertEquals(SessionState.SignedOut(problem = SignInProblem.TOO_MANY_REQUESTS), session.state.value)
        }
        assertEquals(40_000L, currentTime)
    }

    @Test
    fun `a cancelled sign-in frees the form`() = runTest {
        val session = session()
        session.restore()
        val job = launch { session.signIn("cook", "password") }
        session.state.first { it is SessionState.SignedOut && it.isSigningIn }
        job.cancel()
        job.join()
        assertEquals(SessionState.SignedOut(), session.state.value)
    }

    @Test
    fun `signs out when Fireboard rejects the token`() = runTest {
        store.token = "expired"
        val session = session()
        session.restore()
        val job = launch { session.run() }
        val state = session.state.first { it is SessionState.SignedOut }
        assertEquals(SessionState.SignedOut(problem = SignInProblem.SIGNED_OUT_BY_FIREBOARD), state)
        assertNull(store.token)

        // The same run picks up the next sign-in.
        session.signIn("cook", "password")
        val monitor = assertIs<SessionState.SignedIn>(session.state.value).monitor
        assertIs<LiveState.Content>(monitor.state.first { it != LiveState.Loading })
        job.cancel()
    }

    @Test
    fun `live updates pause while past cooks are open`() = runTest {
        store.token = "saved-token"
        val session = session()
        session.restore()
        val cooks = assertIs<SessionState.SignedIn>(session.state.value).cooks
        val job = launch { session.run() }
        delay(1_000)

        cooks.open()
        delay(1_000)
        paths.clear()
        delay(120_000)
        assertEquals(emptyList<String>(), paths)

        cooks.back()
        // The monitor goes by the real clock, so it can wait out a whole interval here.
        delay(REFRESH_INTERVAL_MILLIS + 1_000)
        assertEquals("/api/v1/devices/abc/temps.json", paths.first())
        job.cancel()
    }

    @Test
    fun `live updates only slow down when alerts are waiting`() = runTest {
        store.token = "saved-token"
        val session = session()
        session.restore()
        val cooks = assertIs<SessionState.SignedIn>(session.state.value).cooks
        val job = launch { session.run(alertsOn = MutableStateFlow(true)) }
        delay(1_000)

        cooks.open()
        delay(1_000)
        paths.clear()
        // The monitor goes by the real clock, so it can wait out a whole interval here.
        delay(BROWSING_REFRESH_INTERVAL_MILLIS + 1_000)
        assertEquals("/api/v1/devices/abc/temps.json", paths.first())
        job.cancel()
    }

    @Test
    fun `signing out forgets the token`() = runTest {
        store.token = "saved-token"
        val session = session()
        session.restore()
        session.signOut()
        assertEquals(SessionState.SignedOut(), session.state.value)
        assertNull(store.token)
    }
}
