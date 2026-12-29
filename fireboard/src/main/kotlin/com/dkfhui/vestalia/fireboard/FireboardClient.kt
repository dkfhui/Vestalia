package com.dkfhui.vestalia.fireboard

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.Closeable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** One poll of a device's temperatures. */
sealed interface TemperatureUpdate {
    /** [temperatures] is empty when the device has not reported in the last minute. */
    data class Reading(val temperatures: List<Temperature>) : TemperatureUpdate
    data class Failed(val error: FireboardException) : TemperatureUpdate
}

/**
 * Client for the FireBoard Cloud API, https://docs.fireboard.io/app/api.html
 *
 * @property token a token saved from an earlier [login], so that the app need not log in again.
 *   Set it to null to sign out. Keep it out of logs.
 * @param rateLimiter every request, including [login], waits for it.
 */
class FireboardClient(
    @Volatile var token: String? = null,
    private val rateLimiter: RateLimiter = RateLimiter(),
    engine: HttpClientEngine = OkHttp.create(),
) : Closeable {

    private val http = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) { requestTimeoutMillis = 30_000 }
    }
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /**
     * Logs in and returns the account's API token, which is also used for later calls.
     * Treat the token like a password: keep it in encrypted storage and don't log it.
     */
    suspend fun login(username: String, password: String): String {
        val body = json.encodeToString(Credentials.serializer(), Credentials(username, password))
        val response = send<LoginResponse>("rest-auth/login/", isLogin = true) {
            method = HttpMethod.Post
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        token = response.key
        return response.key
    }

    suspend fun devices(): List<Device> = send("v1/devices.json")

    /** Latest reading per channel. FireBoard only includes readings less than a minute old. */
    suspend fun temperatures(deviceUuid: String): List<Temperature> =
        send("v1/devices/${deviceUuid.encodeURLPathPart()}/temps.json")

    /** Every session on the account, in no particular order. */
    suspend fun sessions(): List<CookSession> = send("v1/sessions.json")

    /** All temperatures recorded in a session, one series per channel. */
    suspend fun chart(sessionId: Long): List<ChartSeries> = send("v1/sessions/$sessionId/chart.json")

    /**
     * Polls [temperatures] while collected, waiting [interval] after each response.
     * Failures are emitted and polling carries on, except [FireboardException.Unauthorized],
     * which ends the flow. When the rate limit is used up, the next poll waits for room.
     */
    fun temperatureUpdates(
        deviceUuid: String,
        interval: Duration = DEFAULT_POLL_INTERVAL,
    ): Flow<TemperatureUpdate> {
        require(interval.isPositive()) { "interval must be positive" }
        return flow {
            while (true) {
                val update = try {
                    TemperatureUpdate.Reading(temperatures(deviceUuid))
                } catch (e: FireboardException) {
                    TemperatureUpdate.Failed(e)
                }
                emit(update)
                if (update is TemperatureUpdate.Failed && update.error is FireboardException.Unauthorized) break
                delay(interval)
            }
        }
    }

    override fun close() = http.close()

    private suspend inline fun <reified T> send(
        path: String,
        isLogin: Boolean = false,
        crossinline configure: HttpRequestBuilder.() -> Unit = {},
    ): T {
        val authToken = if (isLogin) null else token ?: throw FireboardException.Unauthorized()
        rateLimiter.acquire()
        val (status, text) = try {
            val response = http.request {
                url("$BASE_URL$path")
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                if (authToken != null) header(HttpHeaders.Authorization, "Token $authToken")
                configure()
            }
            response.status.value to response.bodyAsText()
        } catch (e: Exception) {
            // A cancelled caller must stay cancelled; a timeout or I/O error is a network failure.
            currentCoroutineContext().ensureActive()
            throw FireboardException.Network(e)
        }
        when {
            status == 429 -> {
                rateLimiter.blockFor(BLOCK_DURATION)
                throw FireboardException.RateLimited(BLOCK_DURATION)
            }
            // Django REST framework answers a wrong password with 400.
            status == 401 || status == 403 || (isLogin && status == 400) ->
                throw FireboardException.Unauthorized()
            status !in 200..299 -> throw FireboardException.Http(status)
        }
        return try {
            json.decodeFromString<T>(text)
        } catch (_: SerializationException) {
            // The parser's message quotes the response, which can hold the token, so drop it.
            throw FireboardException.UnexpectedResponse()
        }
    }

    @Serializable
    private class Credentials(val username: String, val password: String)

    @Serializable
    private class LoginResponse(val key: String)

    companion object {
        private const val BASE_URL = "https://fireboard.io/api/"

        // FireBoard requires a User-Agent on every request.
        private const val USER_AGENT = "Vestalia/0.1"

        // FireBoard says a block lasts about 5 minutes.
        private val BLOCK_DURATION = 5.minutes

        /** 15 polls per 5 minutes, leaving 2 of the 17 for logging in and listing devices. */
        val DEFAULT_POLL_INTERVAL = 20.seconds
    }
}
