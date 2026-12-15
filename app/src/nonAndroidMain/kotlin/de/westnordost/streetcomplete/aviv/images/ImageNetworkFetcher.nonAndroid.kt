package de.westnordost.streetcomplete.aviv.images

import coil3.ComponentRegistry
import coil3.network.ktor3.KtorNetworkFetcherFactory
import de.westnordost.streetcomplete.aviv.telemetry.AvivTelemetry
import de.westnordost.streetcomplete.aviv.telemetry.installHttpMetrics
import io.ktor.client.HttpClient

internal actual fun ComponentRegistry.Builder.addImageNetworkFetcher() {
    // image downloads are timed too (iOS: Firebase Performance, whose automatic timing is off)
    add(KtorNetworkFetcherFactory(httpClient = { HttpClient { installHttpMetrics { AvivTelemetry.instance } } }))
}
