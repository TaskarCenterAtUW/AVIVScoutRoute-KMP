package de.westnordost.streetcomplete.aviv.imagery

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.RadioButton
import androidx.compose.material.RadioButtonDefaults
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import de.westnordost.streetcomplete.aviv.images.rememberAvivImageLoader
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_action_close
import de.westnordost.streetcomplete.resources.aviv_default_imagery
import de.westnordost.streetcomplete.resources.aviv_imagery_list_description
import de.westnordost.streetcomplete.resources.aviv_select_imagery_source
import de.westnordost.streetcomplete.resources.ic_aviv_close_24
import de.westnordost.streetcomplete.resources.ic_aviv_layers_24
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The old app's imagery bottom sheet: the default map and the workspace's imagery sources that
 *  cover the map center, one to select. */
@Composable
fun ImageryListSheet(
    imageryList: List<Imagery>,
    selected: Imagery?,
    onSelect: (Imagery?) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val imageLoader = rememberAvivImageLoader()
    // shown when an imagery source has no icon or it can't be loaded (dead links happen)
    val fallbackIcon = painterResource(Res.drawable.ic_aviv_layers_24)
    val fallbackTint = ColorFilter.tint(MaterialTheme.colors.primary)
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = onDismissRequest)) {
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clickable(interactionSource = null, indication = null) {},
            ) {
                Column(Modifier.navigationBarsPadding().padding(top = 16.dp, bottom = 8.dp)) {
                    // drag handle (decorative, like the old app's bottom sheet)
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .size(width = 32.dp, height = 4.dp)
                            .background(MaterialTheme.colors.primary, RoundedCornerShape(2.dp))
                    )
                    Spacer(Modifier.size(8.dp))
                    Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(Res.string.aviv_select_imagery_source),
                                style = MaterialTheme.typography.h6,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colors.primary,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                text = stringResource(Res.string.aviv_imagery_list_description),
                                style = MaterialTheme.typography.body2,
                                color = MaterialTheme.colors.primary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        IconButton(onClick = onDismissRequest) {
                            Icon(
                                painterResource(Res.drawable.ic_aviv_close_24),
                                stringResource(Res.string.aviv_action_close),
                                tint = MaterialTheme.colors.primary,
                            )
                        }
                    }
                    LazyColumn(Modifier.heightIn(max = 480.dp).padding(top = 8.dp)) {
                        item(key = "default") {
                            ImageryRow(
                                name = stringResource(Res.string.aviv_default_imagery),
                                icon = null,
                                selected = selected == null,
                                onClick = { onSelect(null) },
                            )
                        }
                        items(imageryList, key = { it.id }) { imagery ->
                            ImageryRow(
                                name = imagery.name,
                                icon = {
                                    var failed by remember(imagery.icon) { mutableStateOf(imagery.icon == null) }
                                    if (failed) {
                                        Image(fallbackIcon, null, Modifier.size(28.dp), colorFilter = fallbackTint)
                                    } else {
                                        AsyncImage(
                                            model = imagery.icon,
                                            imageLoader = imageLoader,
                                            contentDescription = null,
                                            contentScale = ContentScale.Fit,
                                            onError = { failed = true },
                                            modifier = Modifier.size(28.dp).clip(CircleShape),
                                        )
                                    }
                                },
                                selected = imagery.id == selected?.id,
                                onClick = { onSelect(imagery) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageryRow(
    name: String,
    icon: (@Composable () -> Unit)?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colors.primary),
        )
        if (icon != null) Box(Modifier.padding(start = 12.dp)) { icon() }
        Text(name, style = MaterialTheme.typography.body1, modifier = Modifier.padding(start = 12.dp))
    }
}
