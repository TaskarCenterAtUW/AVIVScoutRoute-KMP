package de.westnordost.streetcomplete.aviv.photos

import com.russhwolf.settings.Settings
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsDao
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapChanges
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryAdd
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryModify
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.testutils.edit
import de.westnordost.streetcomplete.testutils.way
import dev.mokkery.answering.calls
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.mock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A photo answered for several elements at once (multi-select): one marker in several edits,
 *  uploaded once */
class SharedPhotoTest {
    private val dir = Path(SystemTemporaryDirectory, "aviv_shared_photo_" + Random.nextLong().toULong())
    private val marker = PendingPhoto(CapturedPhoto("p.jpg"), question = "Photo").toTagValue()
    private val edits = LinkedHashMap<Long, ElementEdit>()
    private val requests = mutableListOf<String>()
    private lateinit var uploader: PendingPhotoUploader

    private fun photoEdit(id: Long, element: Element) = edit(
        id = id, timestamp = id,
        action = UpdateElementTagsAction(element, StringMapChanges(setOf(
            StringMapEntryAdd("surface", "concrete"), StringMapEntryAdd(STREET_IMAGES_TAG, marker)
        ))),
    ).also { edits[id] = it }

    @BeforeTest fun setUp() {
        SystemFileSystem.createDirectories(dir)
        SystemFileSystem.sink(Path(dir, "p.jpg")).buffered().use { it.writeString("jpeg") }
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val panoramax = PanoramaxApiClient(
            HttpClient(MockEngine { request ->
                val path = request.url.encodedPath
                val body = (request.body as? TextContent)?.text.orEmpty()
                requests += "${request.method.value} $path $body".trim()
                when {
                    path.endsWith("/upload_sets") -> respond("""{"id":"set1"}""", HttpStatusCode.OK, json)
                    path.endsWith("/files") -> respond("""{"picture_id":"pic1"}""", HttpStatusCode.Accepted, json)
                    else -> respond("{}", HttpStatusCode.OK, json)
                }
            }),
            CurrentWorkspaceStore(mock<Settings> { every { getStringOrNull(any()) } returns "DEV:1765" }),
        )
        val dao = mock<ElementEditsDao> {
            every { put(any()) } calls { (edit: ElementEdit) -> edits[edit.id] = edit; Unit }
            every { getAllUnsynced() } calls { edits.values.toList() }
        }
        uploader = PendingPhotoUploader(panoramax, dao, SystemFileSystem, dir)
    }

    @AfterTest fun tearDown() {
        SystemFileSystem.list(dir).forEach { SystemFileSystem.delete(it) }
        SystemFileSystem.delete(dir)
    }

    private fun streetImage(id: Long): String? =
        (edits.getValue(id).action as UpdateElementTagsAction).changes.changes
            .firstOrNull { it.key == STREET_IMAGES_TAG }
            ?.let { (it as? StringMapEntryAdd)?.value ?: (it as? StringMapEntryModify)?.value }

    @Test fun `uploaded once, the other edits get its URL`(): Unit = runBlocking {
        val first = photoEdit(1, way(10))
        photoEdit(2, way(20))
        photoEdit(3, way(30))

        uploader.uploadPendingPhoto(first)

        assertEquals(1, requests.count { it.contains("/upload_sets") && it.startsWith("POST") && !it.contains("/files") && !it.contains("/complete") })
        val url = streetImage(1)!!
        assertTrue(url.endsWith("api/pictures/pic1/hd.jpg"))
        assertEquals(url, streetImage(2))
        assertEquals(url, streetImage(3))
        // the picture keeps only the first element's id
        assertTrue(requests.none { it.startsWith("PATCH") })
        assertFalse(SystemFileSystem.exists(Path(dir, "p.jpg")))
    }

    @Test fun `removing the photo of one edit keeps the file the others share`() {
        val first = photoEdit(1, way(10))
        photoEdit(2, way(20))

        uploader.removePendingPhotos(first)

        assertTrue(SystemFileSystem.exists(Path(dir, "p.jpg")))
        assertEquals(marker, streetImage(2))
    }

    @Test fun `undoing the first edit keeps the file the others share`() {
        val first = photoEdit(1, way(10))
        val second = photoEdit(2, way(20))

        uploader.deletePhotosOf(listOf(first), listOf(second))

        assertTrue(SystemFileSystem.exists(Path(dir, "p.jpg")))
    }
}
