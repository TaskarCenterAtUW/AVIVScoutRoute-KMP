package de.westnordost.streetcomplete.aviv.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.resources.*
import org.jetbrains.compose.resources.Font
import androidx.compose.material.MaterialTheme as Material2Theme

/* The old app's Material 3 theme (its ui/theme Color.kt, Typography.kt, Shapes.kt), for the screens
 * that look exactly like the old app's (login, workspace list). Upstream's app stays Material 2. */

private val LightColorScheme = lightColorScheme(
    primary = AvivLightColors.primary,
    secondary = AvivLightColors.secondary,
    onPrimary = AvivLightColors.onPrimary,
    onSecondary = AvivLightColors.onSecondary,
)

private val DarkColorScheme = darkColorScheme(
    primary = AvivDarkColors.primary,
    secondary = AvivDarkColors.secondary,
    onPrimary = AvivDarkColors.onPrimary,
    onSecondary = AvivDarkColors.onSecondary,
)

private val defaultTypography = Typography()

private val AvivTypography = Typography(
    headlineLarge = defaultTypography.headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineSmall = defaultTypography.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = defaultTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = defaultTypography.titleMedium.copy(fontWeight = FontWeight.Bold),
    titleSmall = defaultTypography.titleSmall.copy(fontWeight = FontWeight.Bold),
)

private val AvivShapes = Shapes(
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(10.dp),
)

/** The old app's brand font (the "AVIV ScoutRoute" word mark) */
@Composable
fun proximaNovaFontFamily(): FontFamily = FontFamily(
    Font(Res.font.aviv_proximanova_regular, FontWeight.Normal),
    Font(Res.font.aviv_proximanova_bold, FontWeight.Bold),
    Font(Res.font.aviv_proximanova_light, FontWeight.Light),
    Font(Res.font.aviv_proximanova_semibold, FontWeight.SemiBold),
)

/** Material 3 theme like the old app's. Light or dark follows upstream's (Material 2) theme, so the
 *  app's theme setting applies. */
@Composable
fun AvivMaterial3Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (Material2Theme.colors.isLight) LightColorScheme else DarkColorScheme,
        typography = AvivTypography,
        shapes = AvivShapes,
        content = content,
    )
}
