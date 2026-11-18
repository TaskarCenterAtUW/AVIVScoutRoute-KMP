package de.westnordost.streetcomplete.aviv.icons

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import org.jetbrains.compose.resources.decodeToSvgPainter

actual fun ByteArray.decodeSvgToPainter(density: Density): Painter = decodeToSvgPainter(density)
