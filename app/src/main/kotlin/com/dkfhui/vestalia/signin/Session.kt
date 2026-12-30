package com.dkfhui.vestalia.signin

import com.dkfhui.vestalia.cooks.CookBrowser
import com.dkfhui.vestalia.fireboard.FireboardClient
import com.dkfhui.vestalia.fireboard.FireboardException
import com.dkfhui.vestalia.live.BROWSING_REFRESH_INTERVAL_MILLIS
import com.dkfhui.vestalia.live.FireboardTemperatureSource
import com.dkfhui.vestalia.live.LiveMonitor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

sealed interface SessionState {
    /** Looking for a saved token. */
    data object Starting : SessionState

    data class SignedOut(
        val isSigningIn: Boolean = false,
        val problem: SignInProblem? = null,
    ) : SessionState

    class SignedIn(val monitor: LiveMonitor, val cooks: CookBrowser) : SessionState
}

enum class SignInProblem { WRONG_PASSWORD, SIGNED_OUT_BY_FIREBOARD, TOO_MANY_REQUESTS, OFFLINE, OTHER }

// Longer than the client's request timeout. Reaching it means the client is waiting
// for the rate limit, which can take 5 minutes.
private val SIGN_IN_TIMEOUT = 40.seconds

/** Whether the app is signed in to Fireboard. Create one for the whole app. */
class Session(
    private val client: FireboardClient,
    private val tokenStore: TokenStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Starting)
    val state: StateFlow<SessionState> = mutableState

    /** Signs in with the saved token, if there is one. Does nothing after the first time. */
    suspend fun restore() {
        if (mutableState.value != SessionState.Starting) return
        val token = withContext(io) { tokenStore.load() }
        client.token = token
        mutableState.value = if (token == null) SessionState.SignedOut() else signedIn()
    }

    /** The password is only sent to Fireboard; it is never saved. */
    suspend fun signIn(username: String, password: String) {
        mutableState.value = SessionState.SignedOut(isSigningIn = true)
        var next: SessionState = SessionState.SignedOut()
        try {
            val token = withTimeoutOrNull(SIGN_IN_TIMEOUT) { client.login(username, password) }
            if (token == null) {
                next = SessionState.SignedOut(problem = SignInProblem.TOO_MANY_REQUESTS)
            } else {
                next = signedIn()
                // If this fails, the user is still signed in, but only until the app is closed.
                withContext(io) { tokenStore.save(token) }
            }
        } catch (e: FireboardException) {
            next = SessionState.SignedOut(
                problem = when (e) {
                    is FireboardException.Unauthorized -> SignInProblem.WRONG_PASSWORD
                    is FireboardException.RateLimited -> SignInProblem.TOO_MANY_REQUESTS
                    is FireboardException.Network -> SignInProblem.OFFLINE
                    is FireboardException.Http, is FireboardException.UnexpectedResponse -> SignInProblem.OTHER
                },
            )
        } finally {
            // Also when cancelled, so that the form can be used again.
            mutableState.value = next
        }
    }

    /**
     * Forgets the token on this phone. It stays valid at Fireboard, because an account
     * has one token and other apps may be using it.
     */
    suspend fun signOut(problem: SignInProblem? = null) {
        withContext(io + NonCancellable) { tokenStore.save(null) }
        client.token = null
        mutableState.value = SessionState.SignedOut(problem = problem)
    }

    /**
     * Fetches for whichever screen is showing while signed in, until cancelled. Live
     * updates pause while past cooks are open, to leave calls for them, unless
     * [alertsOn] says that alerts are waiting for readings. Then they only slow down.
     */
    suspend fun run(alertsOn: StateFlow<Boolean> = MutableStateFlow(false)): Nothing = mutableState.collectLatest { state ->
        if (state is SessionState.SignedIn) {
            try {
                combine(state.cooks.isOpen, alertsOn, ::Pair).collectLatest { (browsing, alerts) ->
                    when {
                        !browsing -> state.monitor.run()
                        !alerts -> state.cooks.run()
                        else -> coroutineScope {
                            launch { state.cooks.run() }
                            state.monitor.run(BROWSING_REFRESH_INTERVAL_MILLIS)
                        }
                    }
                }
            } catch (_: FireboardException.Unauthorized) {
                signOut(SignInProblem.SIGNED_OUT_BY_FIREBOARD)
            }
        }
    }

    private fun signedIn(): SessionState.SignedIn {
        // Shared, so that the Fireboard is only looked up once.
        val source = FireboardTemperatureSource(client)
        return SessionState.SignedIn(LiveMonitor(source), CookBrowser(source))
    }
}
