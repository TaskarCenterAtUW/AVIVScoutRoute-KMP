package de.westnordost.streetcomplete.aviv.conflicts

import de.westnordost.streetcomplete.aviv.data.AvivDatabaseConfigurator
import de.westnordost.streetcomplete.aviv.data.combinedVersion
import de.westnordost.streetcomplete.aviv.data.splitVersion
import de.westnordost.streetcomplete.data.AllEditTypes
import de.westnordost.streetcomplete.data.Database
import de.westnordost.streetcomplete.data.StreetCompleteDatabaseConfigurator
import de.westnordost.streetcomplete.data.StreetCompleteDatabaseTestCase
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsController
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsDao
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsSource
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapChanges
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryAdd
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryDelete
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryModify
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.data.osm.geometry.ElementPointGeometry
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.data.osm.osmquests.TestQuestType
import de.westnordost.streetcomplete.data.quest.QuestTypeRegistry
import de.westnordost.streetcomplete.testutils.way
import dev.mokkery.answering.calls
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.mock
import dev.mokkery.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AvivDatabaseVersionTest {
    @Test fun `version keeps upstream and AVIV versions apart`() {
        assertEquals(2201, combinedVersion(22, 1))
        assertEquals(22 to 1, splitVersion(2201))
        assertEquals(23 to 0, splitVersion(2300))
    }

    @Test fun `database from before AVIV tables is upstream version and AVIV version 0`() {
        assertEquals(22 to 0, splitVersion(22))
    }

    @Test fun `combined version is above upstream version`() {
        assertTrue(AvivDatabaseConfigurator.version > StreetCompleteDatabaseConfigurator.version)
        assertEquals(
            StreetCompleteDatabaseConfigurator.version to AvivDatabaseConfigurator.AVIV_VERSION,
            splitVersion(AvivDatabaseConfigurator.version)
        )
    }
}

class PendingTagConflictsTest : StreetCompleteDatabaseTestCase() {
    private lateinit var editsDao: ElementEditsDao
    private lateinit var dao: PendingTagConflictsDao
    private lateinit var editsController: ElementEditsController
    private lateinit var controller: PendingTagConflictsController
    private var editsListener: ElementEditsSource.Listener? = null
    private var isOverriding = false

    override fun onDatabaseInitialized(database: Database) {
        // an upstream-only database, as on devices before F6: the upgrade adds AVIV's tables
        AvivDatabaseConfigurator.onUpgrade(database, StreetCompleteDatabaseConfigurator.version)

        val allEditTypes = AllEditTypes(listOf(QuestTypeRegistry(listOf(1 to QUEST_TYPE))))
        editsDao = ElementEditsDao(database, allEditTypes) { PendingTagConflictsTable.EDIT_NOT_HELD }
        dao = PendingTagConflictsDao(database, allEditTypes)
        editsController = mock()
        every { editsController.addListener(any()) } calls { (listener: ElementEditsSource.Listener) -> editsListener = listener }
        every { editsController.get(any()) } calls { (id: Long) -> editsDao.get(id) }
        every { editsController.undo(any()) } returns true
        controller = PendingTagConflictsController(dao, editsDao, editsController) { isOverriding }
    }

    @Test fun `held edit is skipped by the upload queue but stays unsynced`() {
        val held = tagEdit(timestamp = 1, changes = setOf(StringMapEntryAdd("surface", "asphalt")))
        val other = tagEdit(timestamp = 2, changes = setOf(StringMapEntryAdd("width", "2")))
        editsDao.put(held)
        editsDao.put(other)

        controller.hold(held, way(1, tags = mapOf("surface" to "concrete")), held.tagChanges())

        assertEquals(other.id, editsDao.getOldestUnsynced()?.id)
        assertEquals(2, editsDao.getUnsyncedCount())
        assertEquals(1, controller.heldEditsCount.value)
    }

    @Test fun `conflict records mine and theirs`() {
        val edit = tagEdit(changes = setOf(StringMapEntryModify("surface", "gravel", "asphalt")))
        editsDao.put(edit)

        controller.hold(edit, way(1, tags = mapOf("surface" to "concrete")), edit.tagChanges())

        val conflict = controller.getOldestGroup().single()
        assertEquals("surface", conflict.tagKey)
        assertEquals("asphalt", conflict.mineValue)
        assertEquals("concrete", conflict.theirsValue)
        assertEquals(QUEST_TYPE.name, conflict.editType.name)
    }

    @Test fun `all conflicts of one edit are one group, the oldest edit first`() {
        val first = tagEdit(timestamp = 1, changes = setOf(StringMapEntryAdd("a", "1"), StringMapEntryAdd("b", "1")))
        val second = tagEdit(timestamp = 2, changes = setOf(StringMapEntryAdd("c", "1")))
        editsDao.put(first)
        editsDao.put(second)
        controller.hold(first, way(1, tags = mapOf("a" to "2", "b" to "2")), first.tagChanges())
        controller.hold(second, way(1, tags = mapOf("c" to "2")), second.tagChanges())

        assertEquals(2, controller.heldEditsCount.value)
        assertEquals(setOf("a", "b"), controller.getOldestGroup().map { it.tagKey }.toSet())
    }

    @Test fun `keep mine re-bases the answer on the value on the server and releases the edit`() {
        val edit = tagEdit(changes = setOf(
            StringMapEntryModify("surface", "gravel", "asphalt"),
            StringMapEntryAdd("width", "2"),
        ))
        editsDao.put(edit)
        controller.hold(edit, way(1, tags = mapOf("surface" to "concrete")), listOf(edit.tagChanges().first()))
        val conflict = controller.getOldestGroup().single()

        assertTrue(controller.resolve(mapOf(conflict to true)))

        assertEquals(
            setOf(StringMapEntryModify("surface", "concrete", "asphalt"), StringMapEntryAdd("width", "2")),
            editsDao.get(edit.id)!!.tagChanges().toSet()
        )
        assertEquals(edit.id, editsDao.getOldestUnsynced()?.id)
        assertEquals(0, controller.heldEditsCount.value)
    }

    @Test fun `keep theirs drops that answer`() {
        val edit = tagEdit(changes = setOf(
            StringMapEntryAdd("surface", "asphalt"),
            StringMapEntryAdd("width", "2"),
        ))
        editsDao.put(edit)
        controller.hold(edit, way(1, tags = mapOf("surface" to "concrete")), listOf(edit.tagChanges().first()))

        assertTrue(controller.resolve(mapOf(controller.getOldestGroup().single() to false)))

        assertEquals(setOf(StringMapEntryAdd("width", "2")), editsDao.get(edit.id)!!.tagChanges().toSet())
    }

    @Test fun `keep theirs for every answer leaves nothing to upload`() {
        val edit = tagEdit(changes = setOf(StringMapEntryAdd("surface", "asphalt")))
        editsDao.put(edit)
        controller.hold(edit, way(1, tags = mapOf("surface" to "concrete")), edit.tagChanges())

        assertFalse(controller.resolve(mapOf(controller.getOldestGroup().single() to false)))

        verify { editsController.undo(any()) }
    }

    @Test fun `undoing a held edit removes its conflicts`() {
        val edit = tagEdit(changes = setOf(StringMapEntryAdd("surface", "asphalt")))
        editsDao.put(edit)
        controller.hold(edit, way(1, tags = mapOf("surface" to "concrete")), edit.tagChanges())

        editsListener!!.onDeletedEdits(listOf(edit))

        assertEquals(0, controller.heldEditsCount.value)
        assertTrue(controller.getOldestGroup().isEmpty())
    }

    @Test fun `found again replaces the earlier conflicts of that edit`() {
        val edit = tagEdit(changes = setOf(StringMapEntryAdd("surface", "asphalt")))
        editsDao.put(edit)
        controller.hold(edit, way(1, tags = mapOf("surface" to "concrete")), edit.tagChanges())
        controller.hold(edit, way(1, tags = mapOf("surface" to "paving_stones")), edit.tagChanges())

        assertEquals("paving_stones", controller.getOldestGroup().single().theirsValue)
    }

    @Test fun `is overriding asks the workspace setting`() {
        assertFalse(controller.isOverriding)
        isOverriding = true
        assertTrue(controller.isOverriding)
    }

    @Test fun `rebuilt against`() {
        assertEquals(StringMapEntryModify("k", "theirs", "mine"), StringMapEntryAdd("k", "mine").rebuiltAgainst("theirs"))
        assertEquals(StringMapEntryAdd("k", "mine"), StringMapEntryModify("k", "old", "mine").rebuiltAgainst(null))
        assertEquals(StringMapEntryDelete("k", "theirs"), StringMapEntryDelete("k", "old").rebuiltAgainst("theirs"))
        assertNull(StringMapEntryDelete("k", "old").mineValue())
    }

    private fun tagEdit(timestamp: Long = 1, changes: Set<de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryChange>) =
        ElementEdit(
            id = 0,
            type = QUEST_TYPE,
            originalGeometry = ElementPointGeometry(LatLon(0.0, 0.0)),
            source = "survey",
            createdTimestamp = timestamp,
            isSynced = false,
            action = UpdateElementTagsAction(way(1), StringMapChanges(changes)),
            isNearUserLocation = true,
        )

    private fun ElementEdit.tagChanges() = (action as UpdateElementTagsAction).changes.changes.toList()

    private companion object {
        val QUEST_TYPE = TestQuestType()
    }
}
