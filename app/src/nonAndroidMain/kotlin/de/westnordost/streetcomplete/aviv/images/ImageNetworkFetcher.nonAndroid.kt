package de.westnordost.streetcomplete.aviv.images

import coil3.ComponentRegistry
import coil3.network.ktor3.KtorNetworkFetcherFactory

internal actual fun ComponentRegistry.Builder.addImageNetworkFetcher() {
    add(KtorNetworkFetcherFactory())
}
