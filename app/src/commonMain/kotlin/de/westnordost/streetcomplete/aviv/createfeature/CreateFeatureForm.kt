package de.westnordost.streetcomplete.aviv.createfeature

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import de.westnordost.streetcomplete.aviv.images.rememberAvivImageLoader
import de.westnordost.streetcomplete.aviv.longform.CustomIcon
import de.westnordost.streetcomplete.aviv.longform.FeaturePreset
import de.westnordost.streetcomplete.aviv.photos.CapturedPhoto
import de.westnordost.streetcomplete.aviv.photos.rememberPhotoCapture
import de.westnordost.streetcomplete.aviv.ui.PinGroundShadow
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.screens.main.bottom_sheet.note.animateFallDown
import de.westnordost.streetcomplete.ui.common.bottom_sheet.BottomSheetFormScaffold
import de.westnordost.streetcomplete.ui.common.quest.QuestHeader
import de.westnordost.streetcomplete.ui.theme.Dimensions
import de.westnordost.streetcomplete.util.image.fileBitmapPainter
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import kotlin.time.Duration.Companion.milliseconds

/** The old app's "Add new feature" bottom sheet: first pick one of the workspace's feature presets,
 *  then optionally add a note and photos and add the feature at the pin (the map can be moved
 *  under it). [onAddFeature] gets the tags of the new node. */
@Composable
fun CreateFeatureForm(
    presets: List<FeaturePreset>,
    customIcons: List<CustomIcon>,
    mapPosition: LatLon,
    onAddFeature: (preset: FeaturePreset, tags: Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val photosDir: Path = koinInject(named("avivPhotosDir"))
    val fileSystem: FileSystem = koinInject()

    var selectedPresetName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedPreset = presets.firstOrNull { it.name == selectedPresetName }
    var notes by rememberSaveable { mutableStateOf("") }
    var photos by rememberSaveable { mutableStateOf(listOf<String>()) } // CapturedPhoto as JSON
    val capturedPhotos = photos.map { kotlinx.serialization.json.Json.decodeFromString<CapturedPhoto>(it) }
    var submitted by remember { mutableStateOf(false) }

    // photos taken but not submitted belong to nobody once the form is closed. (Not on dispose:
    // the form is also disposed when the activity is recreated, and then restored with them.)
    fun discard() {
        capturedPhotos.forEach { fileSystem.delete(Path(photosDir, it.fileName), mustExist = false) }
        onDismiss()
    }

    val takePhoto = rememberPhotoCapture(mapPosition) { photo ->
        photos = photos + kotlinx.serialization.json.Json.encodeToString(photo)
    }

    val openFormPadding = Dimensions.getOpenQuestFormMapPadding(
        LocalWindowInfo.current,
        WindowInsets.safeDrawing.asPaddingValues()
    )

    fun back() {
        if (selectedPreset != null) selectedPresetName = null else discard()
    }

    Box(modifier.fillMaxSize()) {
        // the old app's red pushpin; its needle tip (bottom center) is where the feature is added.
        // It drops in; its shadow on the ground stays where it is and only fades in
        Box(
            Modifier
                .padding(openFormPadding)
                .align(Alignment.Center)
                .padding(bottom = PIN_SIZE)
                .size(PIN_SIZE)
        ) {
            PinGroundShadow(
                Modifier
                    .align(Alignment.BottomCenter)
                    .animateFallDown(startDelay = 200.milliseconds, startOffsetY = 0.dp)
            )
            Image(
                painter = painterResource(Res.drawable.ic_aviv_pin_new),
                contentDescription = null,
                modifier = Modifier
                    .matchParentSize()
                    .animateFallDown(startDelay = 200.milliseconds)
            )
        }

        BottomSheetFormScaffold(
            onDismissRequest = ::back,
            header = {
                QuestHeader(
                    title = stringResource(Res.string.aviv_add_new_feature),
                    subtitle = null,
                    hintText = null,
                    hintImages = emptyList(),
                    headerActions = {
                        IconButton(onClick = ::discard) {
                            Icon(painterResource(Res.drawable.ic_aviv_close_24), stringResource(Res.string.aviv_action_close))
                        }
                    }
                )
            },
            content = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    if (selectedPreset == null) {
                        PresetPicker(presets, customIcons, onSelect = { selectedPresetName = it.name })
                        OutlinedButton(onClick = ::discard, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Text(stringResource(Res.string.cancel))
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PresetIcon(selectedPreset.icon, customIcons, Modifier.size(40.dp))
                            Text(
                                text = stringResource(Res.string.aviv_create_feature_new_title, selectedPreset.name),
                                style = MaterialTheme.typography.subtitle1,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 12.dp).semantics { heading() },
                            )
                        }
                        OutlinedTextField(
                            value = notes,
                            onValueChange = { notes = it },
                            placeholder = { Text(stringResource(Res.string.aviv_add_feature_notes_hint)) },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 96.dp),
                        )
                        FeaturePhotos(
                            photos = capturedPhotos,
                            photosDir = photosDir,
                            fileSystem = fileSystem,
                            onTakePhoto = takePhoto,
                            onDelete = { index ->
                                fileSystem.delete(Path(photosDir, capturedPhotos[index].fileName), mustExist = false)
                                photos = photos.filterIndexed { i, _ -> i != index }
                            },
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        Button(
                            onClick = {
                                submitted = true
                                onAddFeature(selectedPreset, selectedPreset.toNewNodeTags(notes, capturedPhotos))
                            },
                            enabled = !submitted,
                            colors = ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.colors.primary),
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        ) {
                            Text(stringResource(Res.string.aviv_create_feature_confirm))
                        }
                        OutlinedButton(onClick = ::back, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Text(stringResource(Res.string.cancel))
                        }
                    }
                }
            },
        )
    }
}

/** Grid of the presets, three per row (as the old app) */
@Composable
private fun PresetPicker(
    presets: List<FeaturePreset>,
    customIcons: List<CustomIcon>,
    onSelect: (FeaturePreset) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in presets.chunked(GRID_COLUMNS)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in row) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { onSelect(preset) }
                            .padding(8.dp),
                    ) {
                        PresetIcon(preset.icon, customIcons, Modifier.size(48.dp))
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.body2,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A preset's icon: built-in drawable, else the workspace's custom icon, else a generic marker */
@Composable
private fun PresetIcon(icon: String?, customIcons: List<CustomIcon>, modifier: Modifier = Modifier) {
    val drawable = presetIconDrawable(icon)
    val url = if (drawable == null) customIcons.presetIconUrl(icon) else null
    val fallback = painterResource(Res.drawable.preset_maki_marker_stroked)
    val tint = ColorFilter.tint(MaterialTheme.colors.onSurface)
    when {
        drawable != null -> Image(painterResource(drawable), null, modifier, colorFilter = tint)
        url != null -> {
            var failed by remember(url) { mutableStateOf(false) }
            if (failed) {
                Image(fallback, null, modifier, colorFilter = tint)
            } else {
                AsyncImage(
                    model = url,
                    imageLoader = rememberAvivImageLoader(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    onError = { failed = true },
                    modifier = modifier,
                )
            }
        }
        else -> Image(fallback, null, modifier, colorFilter = tint)
    }
}

/** The photos taken for the new feature, and a button to take another */
@Composable
private fun FeaturePhotos(
    photos: List<CapturedPhoto>,
    photosDir: Path,
    fileSystem: FileSystem,
    onTakePhoto: () -> Unit,
    onDelete: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Button(
            onClick = onTakePhoto,
            colors = ButtonDefaults.buttonColors(backgroundColor = MaterialTheme.colors.primary),
        ) {
            Icon(painterResource(Res.drawable.ic_add_photo_24), stringResource(Res.string.aviv_upload_a_picture))
        }
        if (photos.isEmpty()) {
            Text(
                text = stringResource(Res.string.aviv_photo_makes_it_more_useful),
                style = MaterialTheme.typography.body2,
                modifier = Modifier.padding(start = 12.dp),
            )
        } else {
            Spacer(Modifier.width(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(photos.size) { index ->
                    Box {
                        val painter = fileBitmapPainter(fileSystem, Path(photosDir, photos[index].fileName))
                        if (painter != null) {
                            Image(
                                painter = painter,
                                contentDescription = stringResource(Res.string.aviv_image),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(4.dp)),
                            )
                        }
                        IconButton(onClick = { onDelete(index) }, modifier = Modifier.align(Alignment.TopEnd).size(32.dp)) {
                            Icon(
                                painterResource(Res.drawable.ic_aviv_close_24),
                                stringResource(Res.string.aviv_photo_remove),
                                tint = MaterialTheme.colors.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val GRID_COLUMNS = 3
private val PIN_SIZE = 64.dp
