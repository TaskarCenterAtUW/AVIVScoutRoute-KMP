package de.westnordost.streetcomplete.aviv.photos

import com.russhwolf.settings.Settings
import de.westnordost.streetcomplete.aviv.data.AvivDatabaseConfigurator
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.data.Database
import de.westnordost.streetcomplete.data.StreetCompleteDatabaseConfigurator
import de.westnordost.streetcomplete.data.StreetCompleteDatabaseTestCase
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsController
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsDao
import de.westnordost.streetcomplete.data.osm.edits.ElementIdProvider
import de.westnordost.streetcomplete.data.osm.edits.upload.ElementEditUploader
import de.westnordost.streetcomplete.data.osm.edits.upload.ElementEditsUploader
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapChanges
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryAdd
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryChange
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryModify
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataApiClient
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataController
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataUpdates
import de.westnordost.streetcomplete.data.osmnotes.edits.NoteEditsController
import de.westnordost.streetcomplete.data.user.statistics.StatisticsController
import de.westnordost.streetcomplete.testutils.edit
import de.westnordost.streetcomplete.testutils.node
import de.westnordost.streetcomplete.testutils.way
import dev.mokkery.answering.calls
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.everySuspend
import dev.mokkery.matcher.any
import dev.mokkery.mock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun photoMarker(fileName: String) = PendingPhoto(CapturedPhoto(fileName)).toTagValue()

private fun tagEdit(
    id: Long,
    element: Element = way(1),
    changes: Set<StringMapEntryChange> = setOf(StringMapEntryAdd("surface", "asphalt")),
) = edit(id = id, timestamp = id, action = UpdateElementTagsAction(element, StringMapChanges(changes)))

private fun photoEdit(id: Long, element: Element = way(1), fileName: String = "long_form_photo_$id.jpg") =
    tagEdit(id, element, setOf(StringMapEntryAdd("surface", "asphalt"), StringMapEntryAdd(STREET_IMAGES_TAG, photoMarker(fileName))))

class PhotoUploadQueueTest : StreetCompleteDatabaseTestCase() {
    private lateinit var queue: PhotoUploadQueueImpl
    private lateinit var failuresDao: PhotoUploadFailuresDao

    override fun onDatabaseInitialized(database: Database) {
        AvivDatabaseConfigurator.onUpgrade(database, StreetCompleteDatabaseConfigurator.version)
        failuresDao = PhotoUploadFailuresDao(database)
        queue = PhotoUploadQueueImpl(failuresDao)
    }

    @Test fun `failed photo skips its edit, other elements go on`() {
        queue.onRunStarted()
        assertTrue(queue.onPhotoUploadFailed(photoEdit(1, way(1)), PanoramaxException("500")))

        assertEquals("id NOT IN (1)", queue.queueCondition())
        assertFalse(queue.mustWait(tagEdit(2, way(2))))
    }

    @Test fun `later edit of the same element waits`() {
        queue.onRunStarted()
        queue.onPhotoUploadFailed(photoEdit(1, way(1)), PanoramaxException("500"))

        assertTrue(queue.mustWait(tagEdit(2, way(1))))
        assertEquals("id NOT IN (1,2)", queue.queueCondition())
    }

    @Test fun `edit of a not yet uploaded new element waits after a skip`() {
        queue.onRunStarted()
        assertFalse(queue.mustWait(tagEdit(2, node(-1)))) // nothing skipped: its creator uploaded
        queue.onPhotoUploadFailed(photoEdit(1, way(1)), PanoramaxException("500"))
        assertTrue(queue.mustWait(tagEdit(3, node(-1))))
    }

    @Test fun `unreachable Panoramax skips the other photos, not the other edits`() {
        queue.onRunStarted()
        queue.onPhotoUploadFailed(photoEdit(1, way(1)), PanoramaxException("timeout", isUnreachable = true))

        assertTrue(queue.mustWait(photoEdit(2, way(2))))
        assertFalse(queue.mustWait(tagEdit(3, way(3))))
    }

    @Test fun `a new run starts without skips`() {
        queue.onRunStarted()
        queue.onPhotoUploadFailed(photoEdit(1), PanoramaxException("500", isUnreachable = true))
        queue.onRunStarted()

        assertNull(queue.queueCondition())
        assertFalse(queue.mustWait(photoEdit(2, way(2))))
    }

    @Test fun `other failures are not photo failures`() {
        assertFalse(queue.onPhotoUploadFailed(photoEdit(1), IllegalArgumentException("photo missing")))
        assertNull(queue.queueCondition())
    }

    @Test fun `stuck after three failures in a row, keep trying counts anew`() {
        val edit = photoEdit(1)
        repeat(2) {
            queue.onRunStarted()
            queue.onPhotoUploadFailed(edit, PanoramaxException("500"))
        }
        assertEquals(0, queue.stuckCount.value)
        queue.onPhotoUploadFailed(edit, PanoramaxException("500"))
        assertEquals(1, queue.stuckCount.value)
        assertEquals(listOf(1L), queue.getStuckEditIds())

        queue.resetAttempts(1)
        assertEquals(0, queue.stuckCount.value)
        assertEquals(0, failuresDao.getAttempts(1))
    }

    @Test fun `forget removes the count`() {
        repeat(3) { queue.onPhotoUploadFailed(photoEdit(1), PanoramaxException("500")) }
        queue.forget(listOf(1))
        assertEquals(0, queue.stuckCount.value)
    }
}

/** Upstream's ElementEditsUploader with the queue: a photo that cannot be uploaded does not stop
 *  the edits after it */
class PhotoUploadLoopTest : StreetCompleteDatabaseTestCase() {
    private lateinit var queue: PhotoUploadQueueImpl
    private lateinit var editsDao: ElementEditsDao

    override fun onDatabaseInitialized(database: Database) {
        AvivDatabaseConfigurator.onUpgrade(database, StreetCompleteDatabaseConfigurator.version)
        queue = PhotoUploadQueueImpl(PhotoUploadFailuresDao(database))
    }

    @Test fun `edits after a failing photo are uploaded, except those that depend on it`(): Unit = runBlocking {
        val failing = photoEdit(1, way(1))
        val otherElement = tagEdit(2, way(2))
        val sameElement = tagEdit(3, way(1), setOf(StringMapEntryModify("surface", "asphalt", "gravel")))
        val unsynced = mutableListOf(failing, otherElement, sameElement)

        val controller = mock<ElementEditsController>()
        // the oldest unsynced edit that the queue does not exclude
        every { controller.getOldestUnsynced() } calls {
            val skipped = queue.queueCondition()?.substringAfter("(")?.substringBefore(")")
                ?.split(",")?.map { it.trim().toLong() }.orEmpty()
            unsynced.firstOrNull { it.id !in skipped }
        }
        every { controller.getIdProvider(any()) } returns ElementIdProvider(emptyList())
        every { controller.markSynced(any(), any()) } calls { (edit: ElementEdit, _: MapDataUpdates) -> unsynced.remove(edit); Unit }
        val singleUploader = mock<ElementEditUploader>()
        val uploaded = mutableListOf<Long>()
        everySuspend { singleUploader.upload(any(), any()) } calls { (edit: ElementEdit, _: () -> ElementIdProvider) ->
            uploaded += edit.id
            MapDataUpdates()
        }
        val uploader = ElementEditsUploader(
            controller, mock<NoteEditsController>(relaxed()), mock<MapDataController>(relaxed()), singleUploader,
            mock<MapDataApiClient>(), mock<StatisticsController>(relaxed()),
            uploadPendingPhoto = { if (hasPendingPhotos(it)) throw PanoramaxException("500") else it },
            photoUploadQueue = queue,
        )

        uploader.upload()

        assertEquals(listOf(2L), uploaded)
        assertEquals(listOf(failing, sameElement), unsynced) // tried again on the next sync
    }

    private fun relaxed() = dev.mokkery.MockMode.autoUnit
}

class PhotoFilesTest {
    private val root = Path(SystemTemporaryDirectory, "aviv_photo_files_" + Random.nextLong().toULong())
    private val dir = Path(root, "ws_dev_1")
    private val legacy = root
    private val now = 10L * 24 * 60 * 60 * 1000
    private val unsynced = mutableListOf<ElementEdit>()
    private val stored = mutableListOf<ElementEdit>()
    private val uploader = PendingPhotoUploader(
        PanoramaxApiClient(HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) }), CurrentWorkspaceStore(mock<Settings>())),
        mock<ElementEditsDao> {
            every { put(any()) } calls { (edit: ElementEdit) -> stored += edit; Unit }
            every { getAllUnsynced() } calls { unsynced.toList() }
        },
        SystemFileSystem, dir, legacy, now = { now },
    )

    @AfterTest fun deleteFiles() {
        fun delete(path: Path) {
            if (SystemFileSystem.metadataOrNull(path)?.isDirectory == true) SystemFileSystem.list(path).forEach(::delete)
            SystemFileSystem.delete(path, mustExist = false)
        }
        delete(root)
    }

    private fun photo(dir: Path, name: String): Path {
        SystemFileSystem.createDirectories(dir)
        val path = Path(dir, name)
        SystemFileSystem.sink(path).buffered().use { it.writeString("jpeg") }
        return path
    }

    private fun exists(path: Path) = SystemFileSystem.exists(path)

    @Test fun `remove photo keeps the rest of the answer and deletes the file`() {
        val file = photo(dir, "long_form_photo_1.jpg")
        val edit = photoEdit(1, fileName = "long_form_photo_1.jpg")

        val withoutPhoto = uploader.removePendingPhotos(edit)!!

        assertEquals(setOf(StringMapEntryAdd("surface", "asphalt")), (withoutPhoto.action as UpdateElementTagsAction).changes.changes)
        assertEquals(withoutPhoto, stored.single())
        assertFalse(exists(file))
    }

    @Test fun `remove photo of an answer that was only the photo leaves nothing`() {
        val edit = tagEdit(1, changes = setOf(StringMapEntryAdd(STREET_IMAGES_TAG, photoMarker("long_form_photo_1.jpg"))))
        assertNull(uploader.removePendingPhotos(edit))
    }

    @Test fun `remove photo rewrites a later retake that expects it`() {
        val marker = photoMarker("long_form_photo_1.jpg")
        val retake = photoMarker("long_form_photo_2.jpg")
        unsynced += tagEdit(2, changes = setOf(StringMapEntryModify(STREET_IMAGES_TAG, marker, retake)))

        uploader.removePendingPhotos(tagEdit(1, changes = setOf(StringMapEntryAdd("a", "b"), StringMapEntryAdd(STREET_IMAGES_TAG, marker))))

        val rewritten = stored.first { it.id == 2L }.action as UpdateElementTagsAction
        assertEquals(setOf(StringMapEntryAdd(STREET_IMAGES_TAG, retake)), rewritten.changes.changes)
    }

    @Test fun `photos of deleted edits are deleted unless still needed`() {
        val a = photo(dir, "long_form_photo_1.jpg")
        val b = photo(dir, "long_form_photo_2.jpg")
        uploader.deletePhotosOf(
            deleted = listOf(photoEdit(1, fileName = a.name), photoEdit(2, fileName = b.name)),
            remaining = listOf(photoEdit(3, fileName = b.name)),
        )
        assertFalse(exists(a))
        assertTrue(exists(b))
    }

    @Test fun `clean up deletes old unneeded photos only`() {
        val day = 24L * 60 * 60 * 1000
        val needed = photo(dir, "long_form_photo_${now - 5 * day}.jpg")
        val orphan = photo(dir, "long_form_photo_${now - 2 * day}.jpg")
        val young = photo(dir, "long_form_photo_${now - 60_000}.jpg") // maybe in an open form
        val notOurs = photo(dir, "something.txt")

        uploader.cleanUp(listOf(photoEdit(1, fileName = needed.name)))

        assertTrue(exists(needed))
        assertFalse(exists(orphan))
        assertTrue(exists(young))
        assertTrue(exists(notOurs))
    }

    @Test fun `clean up moves needed photos out of the old shared folder`() {
        val old = photo(legacy, "long_form_photo_1.jpg")
        val otherWorkspaces = photo(legacy, "long_form_photo_2.jpg")

        uploader.cleanUp(listOf(photoEdit(1, fileName = old.name)))

        assertFalse(exists(old))
        assertTrue(exists(Path(dir, "long_form_photo_1.jpg")))
        assertTrue(exists(otherWorkspaces)) // may be needed by another workspace's edit
    }

    @Test fun `simulated unreachable Panoramax fails without a request`(): Unit = runBlocking {
        var requests = 0
        val client = PanoramaxApiClient(
            HttpClient(MockEngine { requests++; respond("", HttpStatusCode.OK) }),
            CurrentWorkspaceStore(mock<Settings> { every { getStringOrNull(any()) } returns "DEV:1" }),
            isSimulatingUnreachable = { true },
        )
        val e = kotlin.test.assertFailsWith<PanoramaxException> {
            client.upload(listOf(PanoramaxPhoto(ByteArray(1), null, 0L, emptyMap())), de.westnordost.streetcomplete.data.osm.mapdata.LatLon(0.0, 0.0))
        }
        assertTrue(e.isUnreachable)
        assertEquals(0, requests)
    }

    @Test fun `photo timestamp`() {
        assertEquals(123L, photoTimestamp("long_form_photo_123.jpg"))
        assertNull(photoTimestamp("long_form_photo_x.jpg"))
        assertNull(photoTimestamp("other_123.jpg"))
    }
}
