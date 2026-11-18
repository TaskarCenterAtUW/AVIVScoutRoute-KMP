package de.westnordost.streetcomplete.aviv.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import com.caverock.androidsvg.SVG
import kotlin.math.ceil

/** Renders the SVG into a bitmap. Its size is the SVG's own size in dp (or [FALLBACK_SIZE_DP] if
 *  it only has a viewBox, like most icon sets), so it stays sharp when drawn into a map pin. */
actual fun ByteArray.decodeSvgToPainter(density: Density): Painter {
    val svg = SVG.getFromString(decodeToString())
    val viewBox = svg.documentViewBox
    val docWidth = svg.documentWidth.takeIf { it > 0 }
    val docHeight = svg.documentHeight.takeIf { it > 0 }
    val (widthDp, heightDp) = when {
        docWidth != null && docHeight != null -> docWidth to docHeight
        viewBox != null && viewBox.width() > 0 && viewBox.height() > 0 -> {
            val aspect = viewBox.width() / viewBox.height()
            if (aspect >= 1f) FALLBACK_SIZE_DP to FALLBACK_SIZE_DP / aspect
            else FALLBACK_SIZE_DP * aspect to FALLBACK_SIZE_DP
        }
        else -> FALLBACK_SIZE_DP to FALLBACK_SIZE_DP
    }
    val widthPx = ceil(widthDp * density.density).toInt().coerceIn(1, MAX_SIZE_PX)
    val heightPx = ceil(heightDp * density.density).toInt().coerceIn(1, MAX_SIZE_PX)
    svg.setDocumentWidth(widthPx.toFloat())
    svg.setDocumentHeight(heightPx.toFloat())
    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    svg.renderToCanvas(Canvas(bitmap))
    return BitmapPainter(bitmap.asImageBitmap())
}

private const val FALLBACK_SIZE_DP = 64f
private const val MAX_SIZE_PX = 1024
