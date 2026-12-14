package de.westnordost.streetcomplete.aviv.multiselect

import de.westnordost.streetcomplete.aviv.longform.AddLongForm
import de.westnordost.streetcomplete.aviv.longform.LongFormAnswer
import de.westnordost.streetcomplete.aviv.photos.KARTAVIEW_URL_TAG
import de.westnordost.streetcomplete.aviv.photos.STREET_IMAGES_TAG
import de.westnordost.streetcomplete.aviv.photos.isPendingPhotoTagValue
import de.westnordost.streetcomplete.data.osm.geometry.ElementGeometry
import de.westnordost.streetcomplete.data.osm.geometry.ElementPointGeometry
import de.westnordost.streetcomplete.data.osm.geometry.ElementPolylinesGeometry
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsController
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapChangesBuilder
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.edits.MapDataWithEditsSource
import de.westnordost.streetcomplete.data.osm.osmquests.OsmQuest
import de.westnordost.streetcomplete.data.quest.OsmQuestKey
import de.westnordost.streetcomplete.data.quest.QuestKey
import de.westnordost.streetcomplete.data.quest.Quest
import de.westnordost.streetcomplete.util.logs.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quests picked together on the map, all of the same quest type ([questTypeName]) */
data class MultiSelection(val questTypeName: String, val quests: List<OsmQuest>) {
    fun contains(elementType: ElementType, elementId: Long): Boolean =
        quests.any { it.elementType == elementType && it.elementId == elementId }
}

/** The pin positions of all selected quests, for the camera to show them all */
fun MultiSelection.pinsGeometry(): ElementGeometry {
    val points = quests.flatMap { it.markerLocations }
    return if (points.size == 1) ElementPointGeometry(points.single())
    else ElementPolylinesGeometry(listOf(points), points.first())
}

/** Multi-select, as in the old app: a long press on a quest pin starts it, then tapping pins of
 *  the same quest type adds or removes them. One form is then answered for all of them: the answer
 *  is applied to each element as its own edit (each can be undone on its own; conflicts are
 *  handled per edit when uploading).
 *
 *  Only long-form quests can be multi-selected. */
class MultiSelectController(
    /** the visible quest with this key (VisibleQuestsSource.get) */
    private val getVisibleQuest: (QuestKey) -> Quest?,
    private val mapDataSource: MapDataWithEditsSource,
    private val elementEditsController: ElementEditsController,
    /** whether the user was near [ElementGeometry] (SurveyChecker.checkIsSurvey) */
    private val isNearUserLocation: (ElementGeometry) -> Boolean,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _selection = MutableStateFlow<MultiSelection?>(null)
    /** The quests selected, null if multi-select is off */
    val selection: StateFlow<MultiSelection?> = _selection

    /** Whether the form for the selection is open (closing it ends the multi-select) */
    /** the form for the selection is open: pins can still be added and removed, the elements are
     *  taken when the answer is submitted */
    var isFormOpen: Boolean by mutableStateOf(false)

    val isActive: Boolean get() = _selection.value != null

    /** A long press on the pin of the quest [key]: starts multi-select with it, or (already
     *  selecting this quest type) selects or deselects it. False if it can't be multi-selected. */
    suspend fun onLongPress(key: QuestKey): Boolean {
        val quest = getQuest(key) ?: return false
        _selection.update { current ->
            if (current == null || current.questTypeName != quest.type.name) {
                MultiSelection(quest.type.name, listOf(quest))
            } else {
                current.toggled(quest)
            }
        }
        return true
    }

    /** A tap on the pin of the quest [key] while multi-selecting: selects or deselects it (only
     *  quests of the selected quest type) */
    suspend fun onClick(key: QuestKey) {
        val quest = getQuest(key) ?: return
        _selection.update { current ->
            when {
                current == null || current.questTypeName != quest.type.name -> current
                // the open form needs at least one element
                isFormOpen && current.quests.size == 1 && quest.key == current.quests.single().key -> current
                else -> current.toggled(quest)
            }
        }
    }

    /** Ends multi-select */
    fun clear() {
        _selection.value = null
        isFormOpen = false
    }

    /** Applies [answer] (made with the form of [questType], not pre-filled from any element) to
     *  each quest of [selection], as one edit each. A photo is shared: all edits get the same
     *  pending photo marker, so it is uploaded once and its URL goes to all of them (unlike the old
     *  app, which uploaded it once per element), see PendingPhotoUploader. */
    fun submit(questType: AddLongForm, answer: LongFormAnswer, selection: MultiSelection) {
        scope.launch {
            for (quest in selection.quests) {
                try {
                    submitOne(questType, answer, quest)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not apply the answer to ${quest.elementType} ${quest.elementId}: ${e.message}")
                }
            }
        }
    }

    private fun submitOne(questType: AddLongForm, answer: LongFormAnswer, quest: OsmQuest) {
        val element = mapDataSource.get(quest.elementType, quest.elementId) ?: return
        // only what is different on this element (the form was not pre-filled from it)
        val tagChanges = answer.tagChanges.filterTo(LinkedHashMap()) { (key, value) -> element.tags[key] != value }

        // a photo uploaded to KartaView before the switch to Panoramax is replaced by this one
        val newPhoto = tagChanges[STREET_IMAGES_TAG]?.let(::isPendingPhotoTagValue) == true
        if (newPhoto && KARTAVIEW_URL_TAG in element.tags) tagChanges[KARTAVIEW_URL_TAG] = null

        val builder = StringMapChangesBuilder(element.tags)
        questType.applyAnswerTo(LongFormAnswer(tagChanges), builder, quest.geometry, element.timestampEdited)
        val changes = builder.create()
        // the element has these values already
        if (changes.isEmpty()) return
        elementEditsController.add(
            questType, quest.geometry, "survey", UpdateElementTagsAction(element, changes), isNearUserLocation(quest.geometry)
        )
    }

    private suspend fun getQuest(key: QuestKey): OsmQuest? {
        if (key !is OsmQuestKey) return null
        val quest = withContext(Dispatchers.IO) { getVisibleQuest(key) } as? OsmQuest
        return quest?.takeIf { it.type is AddLongForm }
    }

    private companion object {
        const val TAG = "MultiSelect"
    }
}

private fun MultiSelection.toggled(quest: OsmQuest): MultiSelection? {
    val selected = quests.any { it.key == quest.key }
    val newQuests = if (selected) quests.filter { it.key != quest.key } else quests + quest
    // nothing selected any more: multi-select ends, as there is nothing to answer
    return if (newQuests.isEmpty()) null else copy(quests = newQuests)
}
