package de.westnordost.streetcomplete.aviv.createfeature

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import de.westnordost.streetcomplete.aviv.images.rememberAvivImageLoader
import de.westnordost.streetcomplete.data.edithistory.Edit
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.create.CreateNodeAction
import org.jetbrains.compose.resources.painterResource
import org.koin.compose.koinInject

/** For a feature added with "Add new feature": its preset's icon as a painter for the map pin of
 *  the selected edit, else null (then the edit type's icon, the pushpin) */
@Composable
fun rememberFeatureEditPinIcon(edit: Edit): androidx.compose.ui.graphics.painter.Painter? {
    val tags = ((edit as? ElementEdit)?.takeIf { it.type == AddFeaturePreset }?.action as? CreateNodeAction)?.tags
        // an answer to a quest: the quest type's custom icon, if any (F8)
        ?: return de.westnordost.streetcomplete.aviv.icons.rememberCustomPinIconPainter((edit as? ElementEdit)?.type)
    val presetsSource: FeaturePresetsSource = koinInject()
    val icon = presetsSource.presets.findPresetFor(tags)?.icon ?: return null
    presetIconDrawable(icon)?.let { return painterResource(it) }
    val url = presetsSource.customIcons.presetIconUrl(icon) ?: return null
    return de.westnordost.streetcomplete.aviv.icons.rememberCustomIconPainter(url)
}

/** Draws the icon of an edit in the edit history: for a feature added with "Add new feature" the
 *  icon of its preset (built-in, else the workspace's custom icon), as the old app did; for other
 *  edits, presets that no longer exist and custom icons that can't be loaded: [fallback] (upstream's
 *  icon). A custom (SVG) icon is rendered at the size it is shown, so it stays sharp. */
@Composable
fun FeatureEditIcon(edit: Edit, modifier: Modifier, fallback: @Composable () -> Unit) {
    val tags = ((edit as? ElementEdit)?.takeIf { it.type == AddFeaturePreset }?.action as? CreateNodeAction)?.tags
    if (tags == null) return fallback()
    val presetsSource: FeaturePresetsSource = koinInject()
    val icon = presetsSource.presets.findPresetFor(tags)?.icon ?: return fallback()

    val drawable = presetIconDrawable(icon)
    if (drawable != null) return Image(painterResource(drawable), null, modifier)

    val url = presetsSource.customIcons.presetIconUrl(icon) ?: return fallback()
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) return fallback()
    AsyncImage(
        model = url,
        imageLoader = rememberAvivImageLoader(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        onError = { failed = true },
        modifier = modifier,
    )
}
