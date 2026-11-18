package de.westnordost.streetcomplete.aviv.icons

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density

/** Decodes an SVG document into a painter. compose-resources can only do this on the Skia
 *  targets (iOS, desktop), so Android has its own implementation. Throws if not a valid SVG. */
expect fun ByteArray.decodeSvgToPainter(density: Density): Painter
