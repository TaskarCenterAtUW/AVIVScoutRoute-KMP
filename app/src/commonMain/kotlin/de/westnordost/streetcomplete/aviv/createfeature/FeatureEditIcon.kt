package de.westnordost.streetcomplete.aviv.createfeature

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.painter.Painter
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import de.westnordost.streetcomplete.aviv.images.rememberAvivImageLoader
import de.westnordost.streetcomplete.data.edithistory.Edit
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.create.CreateNodeAction
import org.jetbrains.compose.resources.painterResource
import org.koin.compose.koinInject

/** For a feature added with "Add new feature": the icon of its preset (built-in, else the
 *  workspace's custom icon), as the old app showed in the edit history. Null for other edits, for
 *  presets that no longer exist and while/if a custom icon can't be loaded: then the edit type's
 *  own icon (the pushpin) is shown. */
@Composable
fun rememberFeatureEditIcon(edit: Edit): Painter? {
    val tags = ((edit as? ElementEdit)?.takeIf { it.type == AddFeaturePreset }?.action as? CreateNodeAction)?.tags
        ?: return null
    val presetsSource: FeaturePresetsSource = koinInject()
    val icon = presetsSource.presets.findPresetFor(tags)?.icon ?: return null
    presetIconDrawable(icon)?.let { return painterResource(it) }
    val url = presetsSource.customIcons.presetIconUrl(icon) ?: return null
    val painter = rememberAsyncImagePainter(url, rememberAvivImageLoader())
    val state by painter.state.collectAsState()
    return painter.takeIf { state is AsyncImagePainter.State.Success }
}
