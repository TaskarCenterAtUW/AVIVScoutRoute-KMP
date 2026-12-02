package de.westnordost.streetcomplete.aviv.imagery

import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetails
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull

/** One imagery source of a workspace (its `imageryListDef`), in the format of the
 *  editor-layer-index (as the old app's `Imagery`). */
@Serializable
data class Imagery(
    val id: String,
    val name: String,
    val url: String,
    val type: String? = null,
    val description: String? = null,
    val icon: String? = null,
    val attribution: ImageryAttribution? = null,
    val extent: ImageryExtent? = null,
)

@Serializable
data class ImageryAttribution(
    val required: Boolean = false,
    val text: String? = null,
    val url: String? = null,
)

@Serializable
data class ImageryExtent(
    @SerialName("max_zoom") val maxZoom: Int? = null,
    @SerialName("min_zoom") val minZoom: Int? = null,
    /** rings of [longitude, latitude] */
    val polygon: List<List<List<Double>>>? = null,
)

private val imageryJson = Json { ignoreUnknownKeys = true }

/** The imagery sources of this workspace: empty if it has none, null if they can't be read
 *  (the old app then said "Failed to load imagery list"). */
fun WorkspaceDetails.parseImageryList(): List<Imagery>? {
    val definition = imageryListDef ?: return emptyList()
    if (definition is JsonNull) return emptyList()
    return try {
        imageryJson.decodeFromJsonElement(ListSerializer(Imagery.serializer()), definition)
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Could not read the imagery list of workspace $id", e)
        null
    }
}

/** The imagery sources that cover [position] (as the old app: those with a ring of their extent
 *  containing it) and that the map can show. A source without an extent covers the world. */
fun List<Imagery>.availableAt(position: LatLon): List<Imagery> = filter { imagery ->
    imagery.toTileSet() != null &&
        imagery.extent?.polygon?.any { ring -> ring.contains(position) } ?: true
}

private fun List<List<Double>>.contains(point: LatLon): Boolean {
    var inside = false
    var j = lastIndex
    for (i in indices) {
        val xi = this[i].getOrNull(0) ?: return false
        val yi = this[i].getOrNull(1) ?: return false
        val xj = this[j].getOrNull(0) ?: return false
        val yj = this[j].getOrNull(1) ?: return false
        if ((yi > point.latitude) != (yj > point.latitude) &&
            point.longitude < (xj - xi) * (point.latitude - yi) / (yj - yi) + xi
        ) {
            inside = !inside
        }
        j = i
    }
    return inside
}

/** Tile URL templates for MapLibre, made from an editor-layer-index URL */
data class ImageryTileSet(
    val tiles: List<String>,
    /** true if the URL counts y from the south ("{-y}", TMS) */
    val isTms: Boolean,
    val tileSize: Int,
)

/** The tile set for MapLibre, or null if this kind of imagery isn't supported (e.g. Bing).
 *  Supports xyz/tms URLs ({zoom}/{z}, {x}, {y}/{-y}, {switch:a,b,c}) and WMS in EPSG:3857. */
fun Imagery.toTileSet(): ImageryTileSet? {
    var template = url
    val isWms = type.equals("wms", ignoreCase = true)
    if (isWms) {
        // WMS with a projection other than web mercator can't be shown
        if ("{proj}" !in template && "3857" !in template && "900913" !in template) return null
        template = template
            .replace("{proj}", "EPSG:3857")
            .replace("{bbox}", "{bbox-epsg-3857}")
            .replace("{width}", WMS_TILE_SIZE.toString())
            .replace("{height}", WMS_TILE_SIZE.toString())
    } else {
        if (type != null && !type.equals("tms", ignoreCase = true) && !type.equals("xyz", ignoreCase = true)) return null
        template = template.replace("{zoom}", "{z}")
        if ("{z}" !in template || "{x}" !in template || ("{y}" !in template && "{-y}" !in template)) return null
    }
    val isTms = "{-y}" in template
    template = template.replace("{-y}", "{y}")
    if (!template.startsWith("https://") && !template.startsWith("http://")) return null

    val switch = SWITCH_REGEX.find(template)
    val tiles = if (switch == null) {
        listOf(template)
    } else {
        switch.groupValues[1].split(',').map { template.replaceRange(switch.range, it.trim()) }
    }
    return ImageryTileSet(tiles, isTms, if (isWms) WMS_TILE_SIZE else TILE_SIZE)
}

/** The attribution shown in the map's attribution popup, as HTML */
fun Imagery.attributionHtml(): String? {
    val text = attribution?.text?.takeIf { it.isNotBlank() } ?: return null
    val escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val link = attribution.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    return if (link != null) "<a href='${link.replace("'", "%27")}'>$escaped</a>" else escaped
}

/** The imagery shown on the map instead of the default map, or null for the default map. Like
 *  the old app, it is not stored: a (re)start shows the default map again. */
class SelectedImageryController {
    private val _selected = MutableStateFlow<Imagery?>(null)
    val selected: StateFlow<Imagery?> = _selected.asStateFlow()

    fun select(imagery: Imagery?) {
        _selected.value = imagery
    }
}

private const val TAG = "Imagery"
private const val TILE_SIZE = 256
private const val WMS_TILE_SIZE = 256
private val SWITCH_REGEX = Regex("\\{switch:([^}]*)\\}")
