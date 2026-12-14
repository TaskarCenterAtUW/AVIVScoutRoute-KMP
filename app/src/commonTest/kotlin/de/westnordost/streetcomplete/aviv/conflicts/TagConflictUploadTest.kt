package de.westnordost.streetcomplete.aviv.conflicts

import de.westnordost.streetcomplete.data.ConflictException
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementIdProvider
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapChanges
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryAdd
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryChange
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryModify
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.data.osm.edits.upload.ElementEditUploader
import de.westnordost.streetcomplete.data.osm.edits.upload.changesets.OpenChangesetsManager
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataApiClient
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataChanges
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataSource
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataUpdates
import de.westnordost.streetcomplete.data.osm.mapdata.Way
import de.westnordost.streetcomplete.testutils.edit
import de.westnordost.streetcomplete.testutils.way
import dev.mokkery.answering.calls
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.everySuspend
import dev.mokkery.matcher.any
import dev.mokkery.mock
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Upstream's ElementEditUploader with AVIV's tag conflict handling (F6): the edit was made on
 *  way 1 with surface=gravel; meanwhile someone else changed it on the server. */
class TagConflictUploadTest {
    private lateinit var changesetManager: OpenChangesetsManager
    private lateinit var mapDataApi: MapDataApiClient
    private lateinit var mapDataSource: MapDataSource
    private lateinit var handler: FakeHandler
    private lateinit var uploader: ElementEditUploader
    private val uploaded = mutableListOf<MapDataChanges>()

    private val original = way(1, nodes = listOf(1, 2), tags = mapOf("surface" to "gravel"), version = 1)

    @BeforeTest fun setUp() {
        changesetManager = mock()
        mapDataApi = mock()
        mapDataSource = mock()
        handler = FakeHandler()
        uploader = ElementEditUploader(changesetManager, mapDataApi, mapDataSource, handler)

        everySuspend { changesetManager.getOrCreateChangeset(any(), any(), any(), any()) } returns 1L
        everySuspend { changesetManager.createChangeset(any(), any(), any()) } returns 2L
        // the local data is outdated: uploading what was built on it is rejected (version
        // conflict), so the uploader builds the upload on the element from the server
        every { mapDataSource.get(ElementType.WAY, 1) } returns original
        every { mapDataSource.getNodes(any()) } returns emptyList()
        everySuspend { mapDataApi.uploadChanges(any(), any(), any()) } calls { (_: Long, changes: MapDataChanges) ->
            if (changes.modifications.single().version == 1) throw ConflictException("version")
            uploaded += changes
            MapDataUpdates()
        }
    }

    @Test fun `concurrent change of another tag is merged without asking`(): Unit = runBlocking {
        onServer(tags = mapOf("surface" to "gravel", "width" to "3"))

        upload(StringMapEntryModify("surface", "gravel", "asphalt"))

        assertEquals(mapOf("surface" to "asphalt", "width" to "3"), uploadedTags())
        assertNull(handler.held)
    }

    @Test fun `conflict is held for the user and nothing is uploaded`(): Unit = runBlocking {
        onServer(tags = mapOf("surface" to "concrete"))

        val e = assertFailsWith<HeldForConflictResolutionException> {
            upload(StringMapEntryModify("surface", "gravel", "asphalt"), StringMapEntryAdd("width", "2"))
        }

        assertTrue(uploaded.isEmpty())
        assertEquals(listOf("surface"), handler.held!!.map { it.key })
        assertEquals("concrete", e.currentElement.tags["surface"])
    }

    @Test fun `when overriding, the app's values win right away`(): Unit = runBlocking {
        handler.isOverriding = true
        onServer(tags = mapOf("surface" to "concrete"))

        upload(StringMapEntryModify("surface", "gravel", "asphalt"), StringMapEntryAdd("width", "2"))

        assertEquals(mapOf("surface" to "asphalt", "width" to "2"), uploadedTags())
        assertNull(handler.held)
    }

    @Test fun `deleted element still drops the edit`(): Unit = runBlocking {
        everySuspend { mapDataApi.getWay(1) } returns null

        assertFailsWith<ConflictException> { upload(StringMapEntryModify("surface", "gravel", "asphalt")) }
        assertNull(handler.held)
    }

    @Test fun `deleted element drops the edit also when overriding`(): Unit = runBlocking {
        handler.isOverriding = true
        everySuspend { mapDataApi.getWay(1) } returns null

        assertFailsWith<ConflictException> { upload(StringMapEntryModify("surface", "gravel", "asphalt")) }
    }

    private fun onServer(tags: Map<String, String>) {
        everySuspend { mapDataApi.getWay(1) } returns original.copy(tags = tags, version = 2)
    }

    private suspend fun upload(vararg changes: StringMapEntryChange) {
        val edit: ElementEdit = edit(action = UpdateElementTagsAction(original, StringMapChanges(changes.toSet())))
        uploader.upload(edit) { ElementIdProvider(emptyList()) }
    }

    private fun uploadedTags(): Map<String, String> =
        (uploaded.single().modifications.single() as Way).tags

    private class FakeHandler : TagConflictHandler {
        override var isOverriding = false
        var held: List<StringMapEntryChange>? = null
        override fun hold(edit: ElementEdit, currentElement: Element, conflicts: List<StringMapEntryChange>) {
            held = conflicts
        }
    }
}
