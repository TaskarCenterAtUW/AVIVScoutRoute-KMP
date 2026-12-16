package de.westnordost.streetcomplete.aviv.telemetry

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/* No request leaves the test: the HttpClient runs on a MockEngine. */
class HttpMetricsTest {
    private data class Recorded(val url: String, val method: String, var status: Int? = -1, var contentType: String? = null)

    private class RecordingTelemetry : Telemetry {
        val metrics = mutableListOf<Recorded>()
        override fun setUser(userId: String?, environment: String?) {}
        override fun logEvent(name: String, params: Map<String, String>) {}
        override fun startHttpMetric(url: String, method: String): HttpMetric {
            val recorded = Recorded(url, method).also { metrics += it }
            return object : HttpMetric {
                override fun stop(statusCode: Int?, contentType: String?) {
                    recorded.status = statusCode
                    recorded.contentType = contentType
                }
            }
        }
    }

    @Test fun `records url without query method status and content type`() = runBlocking {
        val telemetry = RecordingTelemetry()
        val client = HttpClient(MockEngine {
            respond("[]", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json"))
        }) { installHttpMetrics { telemetry } }

        client.get("https://example.org/api/map?bbox=1,2,3,4#x")
        client.post("https://example.org/api/upload")

        assertEquals(
            listOf(
                Recorded("https://example.org/api/map", "GET", 404, "application/json"),
                Recorded("https://example.org/api/upload", "POST", 404, "application/json"),
            ),
            telemetry.metrics
        )
    }

    @Test fun `a request that fails without a response is stopped without status`() {
        val telemetry = RecordingTelemetry()
        val client = HttpClient(MockEngine { throw IllegalStateException("offline") }) {
            installHttpMetrics { telemetry }
        }

        assertFailsWith<IllegalStateException> { runBlocking { client.get("https://example.org/a") } }

        assertEquals(listOf(Recorded("https://example.org/a", "GET", null, null)), telemetry.metrics)
    }
}
