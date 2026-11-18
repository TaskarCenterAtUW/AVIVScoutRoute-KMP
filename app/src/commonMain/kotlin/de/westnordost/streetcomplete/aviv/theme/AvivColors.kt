package de.westnordost.streetcomplete.aviv.theme

import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.ui.graphics.Color

/* AVIV ScoutRoute brand colors, the same as the old app's (Material 3) color scheme. Upstream still
 * uses Material 2, so primaryVariant / secondaryVariant (which the old scheme doesn't have) are
 * slightly darker (light theme) or lighter (dark theme) tones of the same hue. */

val AvivLightColors = lightColors(
    primary = Color(0xFF32006E),
    primaryVariant = Color(0xFF26005A),
    secondary = Color(0xFFB5007A),
    secondaryVariant = Color(0xFF9A0068),
    onPrimary = Color(0xFFFFFFFF),
    onSecondary = Color(0xFFFFFFFF),
)

val AvivDarkColors = darkColors(
    primary = Color(0xFFCBBEFF),
    primaryVariant = Color(0xFFB8A8FF),
    secondary = Color(0xFFFFADE1),
    secondaryVariant = Color(0xFFFF94D6),
    onPrimary = Color(0xFF32006E),
    onSecondary = Color(0xFF5D003F),
)
