package de.westnordost.streetcomplete.aviv.icons

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import de.westnordost.streetcomplete.screens.main.map.MapImages
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.seconds

/** Name of the map style image of a quest pin with the custom icon at [url] */
fun customPinImageName(url: String): String = "pin_custom_" + customIconKey(url)

/** Downloads (or loads from disk) the custom pin icons at [urls] and adds them to the map style
 *  as quest pins, named [customPinImageName]. Pins whose custom image isn't in the style yet
 *  show their built-in icon (see PinsLayers). */
@Composable
fun CustomPinIconsEffect(
    urls: Set<String>,
    mapImages: MapImages,
    cache: CustomIconCache = koinInject(),
) {
    val density = LocalDensity.current
    LaunchedEffect(urls, mapImages, density) {
        var missing = urls
        var attempt = 0
        // retry icons that could not be downloaded (e.g. offline), with an increasing delay
        while (missing.isNotEmpty()) {
            if (attempt > 0) delay(RETRY_DELAY * minOf(attempt, MAX_RETRY_FACTOR))
            attempt++
            val painters = coroutineScope {
                missing.map { url ->
                    async {
                        val bytes = cache.get(url) ?: return@async null
                        val painter = withContext(Dispatchers.Default) { bytes.toPainter(density) }
                        // the bytes are an image but can't be decoded: retrying won't help
                        if (painter == null) Log.w(TAG, "Could not decode custom icon: $url")
                        url to painter
                    }
                }.awaitAll().filterNotNull()
            }
            val loaded = painters.mapNotNull { (url, painter) -> painter?.let { customPinImageName(url) to it } }
            if (loaded.isNotEmpty()) mapImages.addCustomPins(loaded.toMap())
            val done = painters.map { it.first }.toSet()
            missing = missing - done
        }
    }
}

/** The custom icon at [url] (downloaded or from disk) as a painter (SVG: a vector painter, sharp
 *  at any size), or null while loading or if it can't be loaded */
@Composable
fun rememberCustomIconPainter(url: String, cache: CustomIconCache = koinInject()): Painter? {
    val density = LocalDensity.current
    val painter by produceState<Painter?>(null, url, density) {
        val bytes = cache.get(url) ?: return@produceState
        value = withContext(Dispatchers.Default) { bytes.toPainter(density) }
    }
    return painter
}

private fun ByteArray.toPainter(density: Density): Painter? =
    try {
        if (isSvg()) decodeSvgToPainter(density) else BitmapPainter(decodeToImageBitmap())
    } catch (e: Exception) {
        null
    }

private const val TAG = "CustomPinIcons"
private val RETRY_DELAY = 30.seconds
private const val MAX_RETRY_FACTOR = 10

/** The custom pin icon of [questType], if it has one, as a painter for the selected-quest pin
 *  (like the old app). Null if it has none, while loading, or if it can't be loaded: then the
 *  built-in icon is shown. */
@Composable
fun rememberCustomPinIconPainter(questType: Any?): Painter? =
    customPinIconUrlOf(questType)?.let { rememberCustomIconPainter(it) }

/** The custom icon URL of [type] (a quest or edit type), if it has one */
fun customPinIconUrlOf(type: Any?): String? = (type as? HasCustomPinIcon)?.customPinIconUrl

/** The custom icon URL of the quest type an edit was made with, if it has one */
fun customPinIconUrlOf(edit: de.westnordost.streetcomplete.data.edithistory.Edit): String? =
    customPinIconUrlOf((edit as? de.westnordost.streetcomplete.data.osm.edits.ElementEdit)?.type)

/** The icon of a quest or edit [type]: its custom icon if it has one (and it is loaded), else
 *  [builtIn]. For lists such as the quest list, the edit history and the conflict sheet. */
@Composable
fun QuestTypeIcon(
    type: Any?,
    builtIn: org.jetbrains.compose.resources.DrawableResource,
    contentDescription: String?,
    modifier: androidx.compose.ui.Modifier,
) {
    androidx.compose.foundation.Image(
        painter = rememberCustomPinIconPainter(type)
            ?: org.jetbrains.compose.resources.painterResource(builtIn),
        contentDescription = contentDescription,
        modifier = modifier,
    )
}
