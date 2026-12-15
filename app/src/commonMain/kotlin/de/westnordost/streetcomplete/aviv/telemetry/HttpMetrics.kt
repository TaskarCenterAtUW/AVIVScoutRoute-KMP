package de.westnordost.streetcomplete.aviv.telemetry

import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder

/** Times every request of the client with [telemetry] (old app: performHttpCallWithFirebaseTracing
 *  around each workspace API call). Install it before installTdeiAuth, so that a request repeated
 *  after a token refresh is timed as one request with its final status.
 *
 *  The query is not recorded (it can be long and changes with every bbox). */
fun HttpClientConfig<*>.installHttpMetrics(telemetry: () -> Telemetry) {
    install(createClientPlugin("AvivHttpMetrics") {
        on(Send) { request ->
            val url = URLBuilder(request.url).apply {
                parameters.clear()
                fragment = ""
            }.buildString()
            val metric = telemetry().startHttpMetric(url, request.method.value)
                ?: return@on proceed(request)
            try {
                val call = proceed(request)
                metric.stop(call.response.status.value, call.response.headers[HttpHeaders.ContentType])
                call
            } catch (e: Throwable) {
                metric.stop(null, null)
                throw e
            }
        }
    })
}
