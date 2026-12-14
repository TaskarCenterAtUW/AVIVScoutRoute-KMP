package de.westnordost.streetcomplete.aviv.quests

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.aviv.theme.AvivMaterial3Theme
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataApiClient
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataController
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataUpdates
import de.westnordost.streetcomplete.data.osm.osmquests.OsmElementQuestType
import de.westnordost.streetcomplete.data.quest.OsmQuestKey
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_ok
import de.westnordost.streetcomplete.resources.aviv_quest_already_answered
import de.westnordost.streetcomplete.resources.aviv_quest_check_fetching_details
import de.westnordost.streetcomplete.resources.ic_check_32
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Before a quest's form opens, its element is fetched from the server and stored, so that the
 *  form shows the latest tags, and a quest someone else answered in the meantime is not opened
 *  (its pin disappears). Like the old app's checkGigQuestNotAlreadyAnswered + QuestCheckBottomSheet.
 *  Offline, on an error or after [timeout], the form opens with the local data as before. */
class QuestFreshCheck(
    private val mapDataApi: MapDataApiClient,
    private val mapDataController: MapDataController,
    private val timeout: Duration = 30.seconds,
) {
    enum class State { Idle, Loading, AlreadyAnswered }

    private val _state = MutableStateFlow(State.Idle)
    /** shown by [QuestFreshCheckSheet] */
    val state: StateFlow<State> = _state.asStateFlow()

    /** Fetches and stores the element of the quest [key]. Returns false if the quest is not to be
     *  opened because, with the latest data, [questType] does not apply anymore. */
    suspend fun check(key: OsmQuestKey, questType: OsmElementQuestType<*>?): Boolean {
        _state.value = State.Loading
        try {
            val fresh = withTimeoutOrNull(timeout) { fetch(key.elementType, key.elementId) }
                ?: return true // offline, failed, timed out or deleted: as before, local data
            // the same refresh as after an edit was uploaded
            mapDataController.updateAll(MapDataUpdates(updated = fresh.elements))
            if (questType?.isApplicableTo(fresh.element) == false) {
                _state.value = State.AlreadyAnswered
                return false
            }
            return true
        } finally {
            if (_state.value == State.Loading) _state.value = State.Idle
        }
    }

    fun dismiss() {
        _state.value = State.Idle
    }

    private class Fetched(val element: Element, val elements: Collection<Element>)

    /** the element, a way with its nodes (for its geometry); null if it failed or was deleted */
    private suspend fun fetch(type: ElementType, id: Long): Fetched? = try {
        when (type) {
            ElementType.NODE -> mapDataApi.getNode(id)?.let { Fetched(it, listOf(it)) }
            ElementType.WAY -> mapDataApi.getWayComplete(id)?.let { data ->
                data.ways.firstOrNull { it.id == id }?.let { Fetched(it, data.toList()) }
            }
            ElementType.RELATION -> mapDataApi.getRelation(id)?.let { Fetched(it, listOf(it)) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Fetching the latest $type $id failed: ${e.message}")
        null
    }

    private companion object {
        const val TAG = "QuestFreshCheck"
    }
}

/** The old app's QuestCheckBottomSheet: "Fetching latest details…" (cannot be dismissed, the form
 *  follows a moment later), or "already answered by another user" with OK. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuestFreshCheckSheet() {
    val check: QuestFreshCheck = koinInject()
    val state by check.state.collectAsState()
    if (state == QuestFreshCheck.State.Idle) return

    AvivMaterial3Theme {
        val isLoading = state == QuestFreshCheck.State.Loading
        val sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            // while loading, there is nothing to cancel
            confirmValueChange = { it != SheetValue.Hidden || check.state.value != QuestFreshCheck.State.Loading },
        )
        ModalBottomSheet(
            onDismissRequest = { if (!isLoading) check.dismiss() },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 32.dp, vertical = 48.dp),
            ) {
                if (isLoading) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(Res.string.aviv_quest_check_fetching_details),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(56.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_check_32),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = stringResource(Res.string.aviv_quest_already_answered),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(
                        onClick = { check.dismiss() },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.widthIn(min = 120.dp),
                    ) {
                        Text(stringResource(Res.string.aviv_ok))
                    }
                }
            }
        }
    }
}
