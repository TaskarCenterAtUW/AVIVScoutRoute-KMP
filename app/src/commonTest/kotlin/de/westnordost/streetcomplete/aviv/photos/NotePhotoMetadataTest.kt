package de.westnordost.streetcomplete.aviv.photos

import com.russhwolf.settings.Settings
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.mock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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

class NotePhotoMetadataTest {
    private val dir = Path(SystemTemporaryDirectory, "aviv_note_photo_test_" + Random.nextLong().toULong())

    @AfterTest fun tearDown() {
        if (SystemFileSystem.exists(dir)) {
            SystemFileSystem.list(dir).forEach { SystemFileSystem.delete(it) }
            SystemFileSystem.delete(dir)
        }
    }

    private fun write(name: String, text: String): String {
        SystemFileSystem.createDirectories(dir)
        val path = Path(dir, name)
        SystemFileSystem.sink(path).buffered().use { it.writeString(text) }
        return path.toString()
    }

    @Test fun `metadata is read`() {
        val image = write("a.jpg", "jpeg")
        assertNull(readNotePhotoMetadata(SystemFileSystem, image))
        write("a.jpg.aviv.json", """{"bearing":90.5,"capturedAt":1234}""")
        assertEquals(NotePhotoMetadata(90.5f, 1234), readNotePhotoMetadata(SystemFileSystem, image))
        write("a.jpg.aviv.json", "garbage")
        assertNull(readNotePhotoMetadata(SystemFileSystem, image))
    }

    @Test fun `note photos are uploaded with the recorded direction and time`(): Unit = runBlocking {
        val image = write("a.jpg", "jpeg")
        write("a.jpg.aviv.json", """{"bearing":90.0,"capturedAt":1796215528076}""")
        val fileParts = mutableListOf<String>()
        val panoramax = PanoramaxApiClient(
            HttpClient(MockEngine { request ->
                val path = request.url.encodedPath
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                when {
                    path.endsWith("/upload_sets") -> respond("""{"id":"set1"}""", HttpStatusCode.OK, json)
                    path.endsWith("/files") -> {
                        fileParts += request.body.toByteArray().decodeToString()
                        respond("""{"picture_id":"pic1"}""", HttpStatusCode.Accepted, json)
                    }
                    else -> respond("{}", HttpStatusCode.OK, json)
                }
            }),
            CurrentWorkspaceStore(mock<Settings> { every { getStringOrNull(any()) } returns "DEV:1765" }),
        )

        val urls = PanoramaxNotePhotos(panoramax, SystemFileSystem).upload(listOf(image), LatLon(17.45, 78.36), 1000L)

        assertTrue(urls.single().endsWith("api/pictures/pic1/hd.jpg"))
        val part = fileParts.single()
        assertTrue("90/1" in part, part)
        assertTrue("2026-12-02T" in part) // capture time from the metadata, not the fallback 1000
        assertFalse(SystemFileSystem.exists(Path("$image.aviv.json")))
    }
}
