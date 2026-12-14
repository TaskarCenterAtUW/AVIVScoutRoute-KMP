package de.westnordost.streetcomplete.aviv.multiselect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.aviv.icons.rememberCustomPinIconPainter
import de.westnordost.streetcomplete.aviv.theme.AvivMaterial3Theme
import de.westnordost.streetcomplete.data.quest.OsmQuestKey
import de.westnordost.streetcomplete.data.quest.QuestKey
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_multi_select_answer
import de.westnordost.streetcomplete.resources.aviv_multi_select_dismiss
import de.westnordost.streetcomplete.resources.aviv_multi_select_hint
import de.westnordost.streetcomplete.resources.aviv_multi_select_title
import de.westnordost.streetcomplete.resources.ic_check_32
import de.westnordost.streetcomplete.screens.main.map.layers.Pin
import de.westnordost.streetcomplete.screens.main.map.pinPainter
import de.westnordost.streetcomplete.screens.main.map.toGeometry
import de.westnordost.streetcomplete.ui.common.NonPredictiveBackHandler
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.image
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.util.DpPadding
import org.maplibre.compose.util.MaplibreComposable
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.FeatureCollection

/** id of the layer with the selected pins, for querying it on a long press */
const val MULTI_SELECT_PINS_LAYER = "aviv-multi-select-pins-layer"

/* The same properties as upstream's quest pins (MapQuestPinsSource, where they are private), so
   that a selected pin resolves to its quest key like any other quest pin */
private fun OsmQuestKey.toPinProperties(): JsonObject = JsonObject(mapOf(
    "quest_group" to JsonPrimitive("osm"),
    "element_type" to JsonPrimitive(elementType.name),
    "element_id" to JsonPrimitive(elementId),
    "quest_type" to JsonPrimitive(questTypeName),
))

/** While multi-selecting, only the pins of the selected quest type are shown (as the old app,
 *  where the others could not be selected) */
fun filterPinsForMultiSelect(pins: Collection<Pin>, selection: MultiSelection?): Collection<Pin> =
    if (selection == null) {
        pins
    } else {
        pins.filter { pin -> pin.properties.any { (key, value) -> key == "quest_type" && value.content == selection.questTypeName } }
    }

/** The selected pins: the quest type's icon with a tick, drawn on top of the normal pins. Tapping
 *  one reports its quest (to deselect it). */
@MaplibreComposable
@Composable
fun MultiSelectPinsLayer(selection: MultiSelection, onClickQuest: (QuestKey) -> Unit) {
    val questType = selection.quests.first().type
    val icon = rememberCustomPinIconPainter(questType) ?: painterResource(questType.icon)
    val tick = painterResource(Res.drawable.ic_check_32)
    val iconWithTick = remember(icon, tick) { TickedIconPainter(icon, tick) }

    val features = remember(selection) {
        selection.quests.flatMap { quest ->
            val properties = quest.key.toPinProperties()
            quest.markerLocations.map { Feature(geometry = it.toGeometry(), properties = properties) }
        }
    }
    val source = rememberGeoJsonSource(GeoJsonData.Features(FeatureCollection(features)))

    SymbolLayer(
        id = MULTI_SELECT_PINS_LAYER,
        source = source,
        iconImage = image(pinPainter(iconWithTick), size = DpSize(71.dp, 71.dp)),
        iconSize = const(1f),
        // same placement as upstream's pins (PinsLayers), so a selected pin covers its normal pin
        iconPadding = const(DpPadding(left = 2.5.dp, top = -2.5.dp, right = 0.dp, bottom = -7.dp)),
        iconOffset = const(DpOffset((-4.5).dp, (-34.5).dp)),
        iconAllowOverlap = const(true),
        iconIgnorePlacement = const(false),
        onClick = { clicked ->
            val properties = clicked.firstOrNull()?.properties
            val key = selection.quests.firstOrNull { it.key.toPinProperties() == properties }?.key
            if (key != null) {
                onClickQuest(key)
                ClickResult.Consume
            } else {
                ClickResult.Pass
            }
        },
    )
}

/** [icon] with a green tick in a white circle at its top right */
private class TickedIconPainter(private val icon: Painter, private val tick: Painter) : Painter() {
    override val intrinsicSize: Size get() = icon.intrinsicSize

    override fun DrawScope.onDraw() {
        with(icon) { draw(size) }
        val d = size.minDimension * 0.5f
        val center = Offset(size.width - d / 2, d / 2)
        drawCircle(Color.White, radius = d / 2, center = center)
        drawCircle(TICK_GREEN, radius = d / 2 * 0.86f, center = center)
        translate(left = size.width - d * 0.9f, top = d * 0.1f) {
            with(tick) { draw(Size(d * 0.8f, d * 0.8f), colorFilter = ColorFilter.tint(Color.White)) }
        }
    }
}

private val TICK_GREEN = Color(0xff2e7d32)

/** The old app's multi-select bottom sheet: what is selected, and "Answer Quests" / "Dismiss".
 *  Not modal: the map stays usable to select more pins. Back ends multi-select. */
@Composable
fun MultiSelectBar(onAnswer: (QuestKey) -> Unit) {
    val controller: MultiSelectController = koinInject()
    val selection by controller.selection.collectAsState()
    val current = selection ?: return

    NonPredictiveBackHandler { controller.clear() }

    // a long-form quest type's name is its element type, e.g. "Sidewalks" (as the old app showed)
    val typeName = current.questTypeName

    AvivMaterial3Theme {
        Box(Modifier.fillMaxSize()) {
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                ) {
                    Text(
                        text = stringResource(
                            Res.string.aviv_multi_select_title,
                            typeName.uppercase(), current.quests.size, typeName,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(Res.string.aviv_multi_select_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = { controller.clear() },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(Res.string.aviv_multi_select_dismiss))
                        }
                        Button(
                            onClick = {
                                controller.isFormOpen = true
                                onAnswer(current.quests.first().key)
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(Res.string.aviv_multi_select_answer))
                        }
                    }
                }
            }
        }
    }
}

/** Ends multi-select when its form closes (answered or not), or when something else is opened
 *  instead (e.g. the edit history) */
@Composable
fun MultiSelectEndEffect(isSheetOpen: Boolean) {
    val controller: MultiSelectController = koinInject()
    LaunchedEffect(isSheetOpen) {
        if (!controller.isActive) return@LaunchedEffect
        if (isSheetOpen != controller.isFormOpen) controller.clear()
    }
}

/** Handles a tap on a quest pin while multi-selecting; false if multi-select is off */
@Composable
fun rememberMultiSelectClick(): (QuestKey) -> Boolean {
    val controller: MultiSelectController = koinInject()
    val scope = rememberCoroutineScope()
    return remember(controller, scope) {
        { key ->
            if (controller.isActive) {
                scope.launch { controller.onClick(key) }
                true
            } else {
                false
            }
        }
    }
}
