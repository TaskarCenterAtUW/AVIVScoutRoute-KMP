package de.westnordost.streetcomplete.aviv.longform

import de.westnordost.streetcomplete.aviv.photos.CapturedPhoto
import de.westnordost.streetcomplete.aviv.photos.KARTAVIEW_URL_TAG
import de.westnordost.streetcomplete.aviv.photos.PendingPhoto
import de.westnordost.streetcomplete.aviv.photos.STREET_IMAGES_TAG
import de.westnordost.streetcomplete.aviv.photos.getPhotoPreviewUrl
import de.westnordost.streetcomplete.aviv.photos.parsePendingPhotoTagValue
import de.westnordost.streetcomplete.aviv.photos.toTagValue
import de.westnordost.streetcomplete.aviv.workspace.Environment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LongFormPhotoTest {

    private val obstruction = LongFormQuestion(
        id = 7,
        type = "ExclusiveChoice",
        tag = "ext:obstruction",
        title = "Any obstruction?",
        choices = listOf(
            LongFormChoice("yes", "Yes", followUp = "Please take a photo of the obstruction."),
            LongFormChoice("no", "No"),
        ),
    )
    private val questions = listOf(obstruction)
    private val photo1 = CapturedPhoto("a.jpg", 90f, 1000L)
    private val photo2 = CapturedPhoto("b.jpg", null, 2000L)
    private val url = "https://panoramax.example/api/pictures/1/hd.jpg"

    @Test fun `pending photo marker round trip`() {
        val pending = PendingPhoto(photo1, "Any obstruction?", 7)
        assertEquals(pending, parsePendingPhotoTagValue(pending.toTagValue()))
        assertNull(parsePendingPhotoTagValue(url))
    }

    @Test fun `follow-up of a selected choice`() {
        assertEquals("Please take a photo of the obstruction.", obstruction.activeChoiceFollowUp(listOf("yes")))
        assertNull(obstruction.activeChoiceFollowUp(listOf("no")))
        assertEquals(obstruction, questions.photoQuestion(mapOf(7 to listOf("yes"))))
        assertNull(questions.photoQuestion(mapOf(7 to listOf("no"))))
    }

    @Test fun `retaking deletes the previous new photo and keeps what it replaces`() {
        val attached = PhotoState(PhotoAttachment.Attached(url))
        val first = attached.afterPhotoCaptured(photo1)
        assertNull(first.fileToDelete)
        val second = first.state.afterPhotoCaptured(photo2)
        assertEquals("a.jpg", second.fileToDelete)
        assertEquals(PhotoAttachment.Pending(photo2, PhotoAttachment.Attached(url)), second.state.attachment)
        // removing the new photo goes back to the attached one, not to nothing
        val removed = second.state.afterPhotoDeleted()
        assertEquals("b.jpg", removed.fileToDelete)
        assertEquals(attached, removed.state)
    }

    @Test fun `removing an attached photo is undoable`() {
        val removed = PhotoState(PhotoAttachment.Attached(url)).afterPhotoDeleted().state
        assertEquals(PhotoState(PhotoAttachment.PendingRemoval(url), existingPhotoRemoved = true), removed)
        assertEquals(PhotoState(PhotoAttachment.Attached(url)), removed.afterPhotoUndoRemoval())
    }

    @Test fun `a new photo is submitted as a marker and replaces a KartaView photo`() {
        val state = PhotoState().afterPhotoCaptured(photo1).state
        val submission = computePhotoSubmission(questions, mapOf(7 to listOf("yes")), state, mapOf(KARTAVIEW_URL_TAG to "old"))
        val marker = submission.tagChanges[STREET_IMAGES_TAG]!!
        assertEquals(PendingPhoto(photo1, "Any obstruction?", 7), parsePendingPhotoTagValue(marker))
        assertTrue(submission.tagChanges.containsKey(KARTAVIEW_URL_TAG))
        assertNull(submission.tagChanges[KARTAVIEW_URL_TAG])
        assertNull(submission.transition)
    }

    @Test fun `removing the attached photo removes only existing tags`() {
        val state = PhotoState(PhotoAttachment.Attached(url)).afterPhotoDeleted().state
        val submission = computePhotoSubmission(questions, mapOf(7 to listOf("yes")), state, mapOf(STREET_IMAGES_TAG to url))
        assertEquals(mapOf<String, String?>(STREET_IMAGES_TAG to null), submission.tagChanges)
    }

    @Test fun `a photo whose choice is no longer selected is discarded`() {
        val state = PhotoState(PhotoAttachment.Attached(url)).afterPhotoCaptured(photo1).state
        val submission = computePhotoSubmission(questions, mapOf(7 to listOf("no")), state, mapOf(STREET_IMAGES_TAG to url))
        assertEquals("a.jpg", submission.transition?.fileToDelete)
        // and the photo that was attached before is removed too
        assertEquals(mapOf<String, String?>(STREET_IMAGES_TAG to null), submission.tagChanges)
    }

    @Test fun `nothing to submit when the photo is unchanged`() {
        val state = initialPhotoState(mapOf(STREET_IMAGES_TAG to url))
        assertTrue(computePhotoSubmission(questions, mapOf(7 to listOf("yes")), state, mapOf(STREET_IMAGES_TAG to url)).tagChanges.isEmpty())
    }

    @Test fun `preview of a Panoramax HD picture is its thumbnail`() {
        val base = Environment.DEV.panoramaxBaseUrl
        assertEquals("${base}api/pictures/abc/thumb.jpg", getPhotoPreviewUrl("${base}api/pictures/abc/hd.jpg"))
        // only for our instances: other URLs are shown as they are
        assertEquals(url, getPhotoPreviewUrl(url))
    }
}
