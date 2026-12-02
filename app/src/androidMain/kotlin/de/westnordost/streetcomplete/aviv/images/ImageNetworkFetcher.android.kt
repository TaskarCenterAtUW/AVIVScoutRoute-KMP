package de.westnordost.streetcomplete.aviv.images

import coil3.ComponentRegistry
import coil3.network.okhttp.OkHttpNetworkFetcherFactory

/* OkHttp, not Ktor: upstream's Ktor engine on Android (CIO) connects only to the first address
 * of a host. When that is an IPv6 address that can't be reached (seen on the emulator for
 * raw.githubusercontent.com, where the workspace images are), every image load timed out.
 * OkHttp tries the other addresses. */
internal actual fun ComponentRegistry.Builder.addImageNetworkFetcher() {
    add(OkHttpNetworkFetcherFactory())
}
