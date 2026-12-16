package de.westnordost.streetcomplete.aviv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.ic_aviv_pin_new
import org.jetbrains.compose.resources.painterResource

/** The old app's pin shown where the map was long-pressed while the long-press menu is open: its
 *  needle tip (bottom center) at [point] (relative to the map), with a soft ground shadow. */
@Composable
fun LongPressPin(point: DpOffset, modifier: Modifier = Modifier) {
    Box(modifier.offset(point.x - PIN_SIZE / 2, point.y - PIN_SIZE).size(PIN_SIZE)) {
        PinGroundShadow(Modifier.align(Alignment.BottomCenter))
        Image(painterResource(Res.drawable.ic_aviv_pin_new), contentDescription = null, modifier = Modifier.size(PIN_SIZE))
    }
}

private val PIN_SIZE = 48.dp

/** The soft ground shadow of the pin: an ellipse centered on the needle tip. Place it at the
 *  bottom center of the pin's box. */
@Composable
fun PinGroundShadow(modifier: Modifier = Modifier) {
    Box(
        modifier
            .offset(y = 4.dp)
            .size(width = 16.dp, height = 8.dp)
            .background(
                Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent)),
                CircleShape
            )
    )
}
