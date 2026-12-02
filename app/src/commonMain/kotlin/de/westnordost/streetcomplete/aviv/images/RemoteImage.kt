package de.westnordost.streetcomplete.aviv.images

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.disk.DiskCache
import coil3.ComponentRegistry
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import de.westnordost.streetcomplete.aviv.AvivPreferences
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.io.files.Path
import okio.Path.Companion.toPath
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

private const val TAG = "AvivImages"

/** Adds the platform's network fetcher (OkHttp on Android, Ktor elsewhere) */
internal expect fun ComponentRegistry.Builder.addImageNetworkFetcher()

/** One image loader for the whole app (process), so all images share one memory and disk cache.
 *  Like the old app: disk cache "image_cache" in the platform's cache directory, 2% of the disk. */
private var sharedImageLoader: ImageLoader? = null

private fun imageLoader(context: PlatformContext, cacheDir: Path): ImageLoader =
    sharedImageLoader ?: ImageLoader.Builder(context)
        .components {
            addImageNetworkFetcher()
            add(SvgDecoder.Factory())
        }
        .diskCache {
            DiskCache.Builder()
                .directory(Path(cacheDir, "image_cache").toString().toPath())
                .maxSizePercent(0.02)
                .build()
        }
        .crossfade(false)
        .build()
        .also { sharedImageLoader = it }

@Composable
fun rememberAvivImageLoader(): ImageLoader {
    val context = LocalPlatformContext.current
    // the parent of the avatars cache directory is the platform's cache directory
    val avatarsDir: Path = koinInject(named("AvatarsCacheDirectory"))
    return remember { imageLoader(context, avatarsDir.parent ?: avatarsDir) }
}

/** Whether quest images should be shown at all (they are not in low bandwidth mode). */
@Composable
fun showQuestImages(): Boolean {
    val preferences: AvivPreferences = koinInject()
    val lowBandwidthMode by preferences.lowBandwidthMode.collectAsState()
    return !lowBandwidthMode
}

/** An image loaded from [url], with a progress indicator in the middle while it loads (like the
 *  old app's ImageView + ProgressBar). [onFailure] is called when it could not be loaded. */
@Composable
fun RemoteImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    onFailure: () -> Unit = {},
    onSuccess: () -> Unit = {},
) {
    var isLoading by remember(url) { mutableStateOf(true) }
    Box(modifier, contentAlignment = Alignment.Center) {
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            imageLoader = rememberAvivImageLoader(),
            contentScale = contentScale,
            onLoading = { isLoading = true },
            onSuccess = { isLoading = false; onSuccess() },
            onError = { state ->
                isLoading = false
                Log.w(TAG, "Could not load $url: ${state.result.throwable}")
                onFailure()
            },
            modifier = Modifier.matchParentSize(),
        )
        if (isLoading) CircularProgressIndicator(Modifier.size(48.dp))
    }
}
