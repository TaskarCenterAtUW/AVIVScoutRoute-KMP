package de.westnordost.streetcomplete.aviv.multiselect

import de.westnordost.streetcomplete.aviv.longform.AddLongForm
import de.westnordost.streetcomplete.aviv.longform.LongFormAnswer
import de.westnordost.streetcomplete.aviv.longform.SPIKE_LONG_FORM
import de.westnordost.streetcomplete.aviv.photos.CapturedPhoto
import de.westnordost.streetcomplete.aviv.photos.KARTAVIEW_URL_TAG
import de.westnordost.streetcomplete.aviv.photos.PendingPhoto
import de.westnordost.streetcomplete.aviv.photos.STREET_IMAGES_TAG
import de.westnordost.streetcomplete.aviv.photos.toTagValue
import de.westnordost.streetcomplete.data.osm.edits.ElementEditAction
import de.westnordost.streetcomplete.data.osm.edits.ElementEditType
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsController
import de.westnordost.streetcomplete.data.osm.edits.MapDataWithEditsSource
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryAdd
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryDelete
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.data.osm.geometry.ElementGeometry
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.osmquests.OsmElementQuestType
import de.westnordost.streetcomplete.data.osm.osmquests.OsmQuest
import de.westnordost.streetcomplete.data.quest.Quest
import de.westnordost.streetcomplete.data.quest.QuestKey
import de.westnordost.streetcomplete.testutils.node
import de.westnordost.streetcomplete.testutils.pGeom
import dev.mokkery.answering.calls
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.mock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MultiSelectControllerTest {
    private val questType = AddLongForm(SPIKE_LONG_FORM.elements.single(), 365)
    private val elements = mutableMapOf<Long, Element>()
    private val quests = mutableMapOf<QuestKey, Quest>()
    private val added = mutableListOf<Pair<ElementEditType, ElementEditAction>>()
    private lateinit var mapData: MapDataWithEditsSource
    private lateinit var edits: ElementEditsController
    private lateinit var controller: MultiSelectController

    @BeforeTest fun setUp() {
        mapData = mock()
        edits = mock()
        every { mapData.get(any(), any()) } calls { (_: ElementType, id: Long) -> elements[id] }
        every { edits.add(any(), any(), any(), any(), any()) } calls {
            (type: ElementEditType, _: ElementGeometry, _: String, action: ElementEditAction, _: Boolean) ->
            added += type to action
        }
        controller = MultiSelectController(
            getVisibleQuest = { quests[it] },
            mapDataSource = mapData,
            elementEditsController = edits,
            isNearUserLocation = { true },
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
    }

    private fun quest(id: Long, type: OsmElementQuestType<*> = questType, tags: Map<String, String> = emptyMap()): OsmQuest {
        elements[id] = node(id, tags = tags)
        return OsmQuest(type, ElementType.NODE, id, pGeom()).also { quests[it.key] = it }
    }

    @Test fun `long press starts, taps add and remove, the last removed ends it`(): Unit = runBlocking {
        val a = quest(1)
        val b = quest(2)

        assertTrue(controller.onLongPress(a.key))
        assertEquals(listOf(a), controller.selection.value?.quests)

        controller.onClick(b.key)
        assertEquals(listOf(a, b), controller.selection.value?.quests)

        controller.onClick(a.key)
        assertEquals(listOf(b), controller.selection.value?.quests)

        controller.onClick(b.key)
        assertNull(controller.selection.value)
    }

    @Test fun `while the form is open, pins can be added and removed but not the last one`(): Unit = runBlocking {
        val a = quest(1)
        val b = quest(2)
        controller.onLongPress(a.key)
        controller.isFormOpen = true

        controller.onClick(b.key)
        assertEquals(listOf(a, b), controller.selection.value?.quests)
        controller.onClick(a.key)
        assertEquals(listOf(b), controller.selection.value?.quests)
        controller.onClick(b.key)
        assertEquals(listOf(b), controller.selection.value?.quests)
    }

    @Test fun `quests of another type are not added`(): Unit = runBlocking {
        val otherType = mock<OsmElementQuestType<*>>()
        every { otherType.name } returns "Kerbs"
        val a = quest(1)
        val other = quest(2, otherType)

        controller.onLongPress(a.key)
        controller.onClick(other.key)

        assertEquals(listOf(a), controller.selection.value?.quests)
    }

    @Test fun `only long-form quests can be multi-selected`(): Unit = runBlocking {
        val otherType = mock<OsmElementQuestType<*>>()
        every { otherType.name } returns "AddRoadName"
        val other = quest(1, otherType)

        assertFalse(controller.onLongPress(other.key))
        assertNull(controller.selection.value)
    }

    @Test fun `the answer becomes one edit per element, against each element's own tags`(): Unit = runBlocking {
        val a = quest(1, tags = mapOf("surface" to "asphalt"))
        val b = quest(2)
        val selection = MultiSelection(questType.name, listOf(a, b))

        controller.submit(questType, LongFormAnswer(mapOf("surface" to "concrete", "width" to "48")), selection)

        assertEquals(2, added.size)
        assertTrue(added.all { it.first == questType })
        val (changesA, changesB) = added.map { (it.second as UpdateElementTagsAction).changes.changes }
        assertEquals(
            setOf("surface" to "concrete", "width" to "48"),
            changesA.map { it.key to (it as? StringMapEntryAdd)?.value.orModified(it) }.toSet()
        )
        assertEquals(setOf(StringMapEntryAdd("surface", "concrete"), StringMapEntryAdd("width", "48")), changesB)
    }

    @Test fun `no edit for an element that has these values already`(): Unit = runBlocking {
        val a = quest(1, tags = mapOf("width" to "48"))
        val b = quest(2)

        controller.submit(questType, LongFormAnswer(mapOf("width" to "48")), MultiSelection(questType.name, listOf(a, b)))

        assertEquals(1, added.size)
        assertEquals(2L, (added.single().second as UpdateElementTagsAction).originalElement.id)
    }

    @Test fun `all edits share the one photo, so it is uploaded once`(): Unit = runBlocking {
        val marker = PendingPhoto(CapturedPhoto("p.jpg"), question = "Photo").toTagValue()
        val a = quest(1)
        val b = quest(2, tags = mapOf(KARTAVIEW_URL_TAG to "https://kartaview/1"))

        controller.submit(questType, LongFormAnswer(mapOf(STREET_IMAGES_TAG to marker)), MultiSelection(questType.name, listOf(a, b)))

        val changes = added.map { (_, action) -> (action as UpdateElementTagsAction).changes.changes }
        assertEquals(listOf(marker, marker), changes.map { c -> (c.first { it.key == STREET_IMAGES_TAG } as StringMapEntryAdd).value })
        // an old KartaView photo is replaced, as when answering one element
        assertTrue(changes[1].any { it is StringMapEntryDelete && it.key == KARTAVIEW_URL_TAG })
        assertTrue(changes[0].none { it.key == KARTAVIEW_URL_TAG })
    }
}

private fun String?.orModified(change: de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryChange): String? =
    this ?: (change as? de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryModify)?.value
