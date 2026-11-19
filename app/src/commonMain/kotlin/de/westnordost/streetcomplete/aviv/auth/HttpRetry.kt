package de.westnordost.streetcomplete.aviv.auth

import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal fun HttpStatusCode.isTransientFailure(): Boolean =
    value in 500..599 || this == HttpStatusCode.TooManyRequests

/** Runs [block] (a single HTTP call), retrying with exponential backoff (500 ms, then 1 s) on
 *  failures that are likely transient (exceptions such as no connection or timeouts, 5xx, 429),
 *  but not on other 4xx: those mean the server has definitely rejected the request.
 *  Ported unchanged from the old app's `util/network/HttpRetry.kt`. */
suspend fun retryOnTransientHttpFailure(
    maxAttempts: Int = 3,
    initialDelayMillis: Long = 500,
    block: suspend () -> HttpResponse,
): HttpResponse {
    var attempt = 1
    while (true) {
        val response = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (attempt >= maxAttempts) throw e
            delay(initialDelayMillis * (1L shl (attempt - 1)))
            attempt++
            continue
        }
        if (!response.status.isTransientFailure() || attempt >= maxAttempts) return response
        delay(initialDelayMillis * (1L shl (attempt - 1)))
        attempt++
    }
}
