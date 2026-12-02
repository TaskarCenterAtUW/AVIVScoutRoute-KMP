package de.westnordost.streetcomplete.aviv.photos

import de.westnordost.streetcomplete.data.ConnectionException
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.data.osmnotes.NoteController
import de.westnordost.streetcomplete.data.osmnotes.NotesApiClient
import de.westnordost.streetcomplete.data.osmnotes.PhotoServiceApiClient
import de.westnordost.streetcomplete.data.osmnotes.edits.NoteEditAction
import de.westnordost.streetcomplete.data.osmnotes.edits.NoteEditsController
import de.westnordost.streetcomplete.data.osmnotes.edits.NoteEditsUploader
import de.westnordost.streetcomplete.testutils.note
import de.westnordost.streetcomplete.testutils.noteEdit
import de.westnordost.streetcomplete.testutils.p
import dev.mokkery.answering.repeat
import dev.mokkery.answering.returns
import dev.mokkery.answering.sequentially
import dev.mokkery.every
import dev.mokkery.everySuspend
import dev.mokkery.matcher.any
import dev.mokkery.mock
import dev.mokkery.verify
import dev.mokkery.verify.VerifyMode.Companion.not
import dev.mokkery.verifySuspend
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Upstream's NoteEditsUploader with the AVIV note photo uploader (Panoramax) */
class PanoramaxNotePhotosTest {

    private class FakePositionedUploader(
        val urls: List<String> = listOf("https://pano/x/hd.jpg", "https://pano/y/hd.jpg"),
    ) : PhotoServiceApiClient, PositionedPhotoUploader {
        var uploaded: Triple<List<String>, LatLon, Long>? = null
        override suspend fun upload(imagePaths: List<String>, position: LatLon, captureTime: Long): List<String> {
            uploaded = Triple(imagePaths, position, captureTime)
            return urls
        }
        override suspend fun upload(imagePaths: List<String>): List<String> = error("needs the position")
        override suspend fun activate(noteId: Long) {}
    }

    @Test fun `note photos are uploaded with the note's position and time`(): Unit = runBlocking {
        val pos = p(78.36, 17.45)
        val edit = noteEdit(action = NoteEditAction.CREATE, text = "test", pos = pos, timestamp = 1000L, imagePaths = listOf("a", "b"))
        val note = note(1)
        val notesApi: NotesApiClient = mock { everySuspend { create(any(), any()) } returns note }
        val noteEditsController: NoteEditsController = mock {
            every { getOldestNeedingImagesActivation() } returns null
            every { getOldestUnsynced() } sequentially {
                returns(edit)
                repeat { returns(null) }
            }
        }
        val noteController: NoteController = mock()
        val photos = FakePositionedUploader()

        NoteEditsUploader(noteEditsController, noteController, mock(), notesApi, mock(), photos).upload()

        assertEquals(Triple(listOf("a", "b"), pos, 1000L), photos.uploaded)
        verifySuspend { notesApi.create(pos, "test\n\nAttached photo:\nhttps://pano/x/hd.jpg\nhttps://pano/y/hd.jpg") }
        verify { noteEditsController.markSynced(edit, note) }
    }

    @Test fun `a failed photo upload leaves the note unsynced`(): Unit = runBlocking {
        val edit = noteEdit(action = NoteEditAction.CREATE, imagePaths = listOf("a"))
        val notesApi: NotesApiClient = mock()
        val noteEditsController: NoteEditsController = mock {
            every { getOldestNeedingImagesActivation() } returns null
            every { getOldestUnsynced() } returns edit
        }
        val failing = object : PhotoServiceApiClient, PositionedPhotoUploader {
            override suspend fun upload(imagePaths: List<String>, position: LatLon, captureTime: Long): List<String> =
                throw ConnectionException("Panoramax down")
            override suspend fun upload(imagePaths: List<String>): List<String> = error("")
            override suspend fun activate(noteId: Long) {}
        }

        assertFailsWith<ConnectionException> {
            NoteEditsUploader(noteEditsController, mock(), mock(), notesApi, mock(), failing).upload()
        }
        verifySuspend(not) { notesApi.create(any(), any()) }
        verify(not) { noteEditsController.markSynced(any(), any()) }
    }
}

class PanoramaxDuplicatePictureTest {
    @Test fun `picture id of a duplicate`() {
        assertEquals(
            "632ce9c5-fb37-478d-b699-c9d9c4a1470a",
            existingPictureId("""{"message":"The same picture has already been sent in a past upload","status_code":409,"upload_sets":[{"existing_item_id":"632ce9c5-fb37-478d-b699-c9d9c4a1470a","upload_set_id":"e48eaf99-0919-4fdb-b997-6e2aa3e2f19a"}]}""")
        )
    }

    @Test fun `no picture id in another conflict`() {
        assertEquals(null, existingPictureId("""{"message":"something else","status_code":409}"""))
        assertEquals(null, existingPictureId("not json"))
    }
}
