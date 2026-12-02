package de.westnordost.streetcomplete.aviv.imagery

import androidx.compose.runtime.Composable
import de.westnordost.streetcomplete.screens.main.map.MapLabel
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.layers.RasterLayer
import org.maplibre.compose.sources.RasterTileSource
import org.maplibre.compose.sources.TileScheme
import org.maplibre.compose.sources.rememberRasterTileSource
import org.maplibre.compose.util.MaplibreComposable

/** The source of the selected imagery, or null if the default map is shown */
@Composable
fun rememberImagerySource(imagery: Imagery?): RasterTileSource? {
    val tileSet = imagery?.toTileSet() ?: return null
    return rememberRasterTileSource(tiles = tileSet.tiles, tileSize = tileSet.tileSize) {
        imagery.extent?.minZoom?.let { minZoom = it }
        imagery.extent?.maxZoom?.let { maxZoom = it }
        if (tileSet.isTms) scheme = TileScheme.Tms
        attributionHtml = imagery.attributionHtml()
    }
}

/** The imagery, drawn below the roads: covers the default map's land, buildings and water.
 *
 *  The old app hid every layer of the default map but the roads, which it made half transparent.
 *  The port leaves upstream's map style alone and gets the same look by drawing the imagery
 *  once more, half transparent, above the roads ([ImageryAboveRoadsLayer]). */
@Composable @MaplibreComposable
fun ImageryBelowRoadsLayer(source: RasterTileSource) {
    RasterLayer(id = "aviv-imagery", source = source)
}

/** The imagery once more above the roads at half opacity, so roads show at half opacity */
@Composable @MaplibreComposable
fun ImageryAboveRoadsLayer(source: RasterTileSource) {
    RasterLayer(id = "aviv-imagery-above-roads", source = source, opacity = const(0.5f))
}

/** Labels hidden while imagery is shown: all but the street names (as the old app) */
val IMAGERY_HIDDEN_LABELS: Set<MapLabel> = MapLabel.entries.toSet() - MapLabel.ROADS
