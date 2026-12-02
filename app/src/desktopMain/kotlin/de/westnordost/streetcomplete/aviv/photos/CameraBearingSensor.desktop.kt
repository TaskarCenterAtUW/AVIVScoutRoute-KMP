package de.westnordost.streetcomplete.aviv.photos

import androidx.compose.runtime.Composable
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon

@Composable
actual fun rememberCameraBearingSensor(): CameraBearingSensor = NoCameraBearingSensor

private object NoCameraBearingSensor : CameraBearingSensor {
    override suspend fun awaitBearing(position: LatLon?): Float? = null
}
