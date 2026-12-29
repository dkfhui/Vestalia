package com.dkfhui.vestalia.fireboard

import kotlin.time.Duration

/** Why a FireBoard request failed. Messages never include credentials or tokens. */
sealed class FireboardException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** Wrong username or password, or a token that is missing or no longer accepted. */
    class Unauthorized : FireboardException("FireBoard rejected the credentials or token")

    /** FireBoard is blocking this IP address for making too many requests. */
    class RateLimited(val retryAfter: Duration) :
        FireboardException("FireBoard rate limit reached, retry after $retryAfter")

    /** Any other unsuccessful HTTP status. */
    class Http(val status: Int) : FireboardException("FireBoard returned HTTP $status")

    /** The request did not get a response, for example because the phone is offline. */
    class Network(cause: Throwable) : FireboardException("Could not reach FireBoard", cause)

    /** The response was not in the expected format. */
    class UnexpectedResponse : FireboardException("FireBoard sent a response that could not be read")
}
