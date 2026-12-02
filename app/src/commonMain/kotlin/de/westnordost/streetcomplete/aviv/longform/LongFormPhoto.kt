package de.westnordost.streetcomplete.aviv.longform

import de.westnordost.streetcomplete.aviv.photos.CapturedPhoto
import de.westnordost.streetcomplete.aviv.photos.KARTAVIEW_URL_TAG
import de.westnordost.streetcomplete.aviv.photos.PendingPhoto
import de.westnordost.streetcomplete.aviv.photos.STREET_IMAGES_TAG
import de.westnordost.streetcomplete.aviv.photos.getAttachedPhoto
import de.westnordost.streetcomplete.aviv.photos.toTagValue
import kotlinx.serialization.Serializable

/* The photo of a long-form quest while the form is open: ported from the old app's
 * LongFormSubmission.kt (PhotoState and its transitions) and LongFormAdapter (PhotoAttachment).
 * One photo per element at most. */

/** The state of the (at most one) photo attached to this long-form quest */
@Serializable
sealed interface PhotoAttachment {
    @Serializable data object None : PhotoAttachment

    /** Taken in this form, saved locally, uploaded with the edit. [replaces] is the [Attached] or
     *  [PendingRemoval] this one would replace, so that removing this one goes back to it. */
    @Serializable data class Pending(
        val photo: CapturedPhoto,
        val replaces: PhotoAttachment? = null,
    ) : PhotoAttachment

    /** Already attached to the element: a photo URL from its tags, or a pending photo marker if
     *  the photo was answered before but not uploaded yet */
    @Serializable data class Attached(val tagValue: String) : PhotoAttachment

    /** Was [Attached], but the user removed it: visibly marked for removal, undoable until submit */
    @Serializable data class PendingRemoval(val tagValue: String) : PhotoAttachment
}

@Serializable
data class PhotoState(
    val attachment: PhotoAttachment = PhotoAttachment.None,
    /** the photo that was already attached to the element is to be removed on submit */
    val existingPhotoRemoved: Boolean = false,
)

/** A new [PhotoState] plus the local photo the caller must delete, if any */
data class PhotoTransition(val state: PhotoState, val fileToDelete: String? = null)

/** The photo state when opening the form for an element with [tags] */
fun initialPhotoState(tags: Map<String, String>): PhotoState =
    getAttachedPhoto(tags)?.let { PhotoState(PhotoAttachment.Attached(it)) } ?: PhotoState()

/** A new photo replaces whatever was there. Retaking again carries the ORIGINAL [Pending.replaces]
 *  forward, so removing always lands back on the true starting point. */
fun PhotoState.afterPhotoCaptured(photo: CapturedPhoto): PhotoTransition {
    val previous = attachment
    val replaces = when (previous) {
        is PhotoAttachment.Pending -> previous.replaces
        is PhotoAttachment.Attached, is PhotoAttachment.PendingRemoval -> previous
        PhotoAttachment.None -> null
    }
    return PhotoTransition(
        copy(attachment = PhotoAttachment.Pending(photo, replaces)),
        fileToDelete = (previous as? PhotoAttachment.Pending)?.photo?.fileName
    )
}

/** Removing a new photo goes back to what it replaced; removing an attached photo marks it for
 *  removal (undoable). */
fun PhotoState.afterPhotoDeleted(): PhotoTransition = when (val attachment = attachment) {
    is PhotoAttachment.Pending -> {
        val reverted = when (val prev = attachment.replaces) {
            is PhotoAttachment.Attached -> PhotoState(prev, existingPhotoRemoved = false)
            is PhotoAttachment.PendingRemoval -> PhotoState(prev, existingPhotoRemoved = true)
            else -> copy(attachment = PhotoAttachment.None)
        }
        PhotoTransition(reverted, fileToDelete = attachment.photo.fileName)
    }
    is PhotoAttachment.Attached ->
        PhotoTransition(PhotoState(PhotoAttachment.PendingRemoval(attachment.tagValue), existingPhotoRemoved = true))
    is PhotoAttachment.PendingRemoval, PhotoAttachment.None ->
        PhotoTransition(copy(attachment = PhotoAttachment.None))
}

fun PhotoState.afterPhotoUndoRemoval(): PhotoState {
    val attachment = attachment as? PhotoAttachment.PendingRemoval ?: return this
    return PhotoState(PhotoAttachment.Attached(attachment.tagValue), existingPhotoRemoved = false)
}

/** Unlike [afterPhotoDeleted], always ends at [PhotoAttachment.None]: used when no selected choice
 *  asks for a photo any more. An already attached photo is then removed on submit. */
fun PhotoState.afterOrphanedPhotoDiscarded(): PhotoTransition {
    val attachment = attachment
    val wasAttached = when (attachment) {
        is PhotoAttachment.Attached, is PhotoAttachment.PendingRemoval -> true
        is PhotoAttachment.Pending -> attachment.replaces != null
        PhotoAttachment.None -> false
    }
    return PhotoTransition(
        PhotoState(PhotoAttachment.None, existingPhotoRemoved = existingPhotoRemoved || wasAttached),
        fileToDelete = (attachment as? PhotoAttachment.Pending)?.photo?.fileName
    )
}

/** The question whose selected choice currently asks for a photo (its follow-up prompt), if any:
 *  the first visible one, like the old app */
fun List<LongFormQuestion>.photoQuestion(answers: LongFormAnswers): LongFormQuestion? {
    val visible = visibleQuestionIds(answers)
    return firstOrNull { it.id in visible && it.activeChoiceFollowUp(answers[it.id].orEmpty()) != null }
}

/** The follow-up prompt of the first selected choice that has one */
fun LongFormQuestion.activeChoiceFollowUp(values: List<String>): String? =
    choices.firstNotNullOfOrNull { choice ->
        choice.followUp?.takeIf { it.isNotBlank() && choice.value != null && choice.value in values }
    }

/** What submitting the photo state means. [transition] (non-null if a photo was orphaned) must be
 *  applied (its file deleted) whether anything is submitted or not. */
data class PhotoSubmission(
    val tagChanges: Map<String, String?>,
    val transition: PhotoTransition?,
)

/** The tag changes for the photo: a new photo sets [STREET_IMAGES_TAG] to a pending photo marker
 *  (replaced with the picture URL when uploading); removing the attached photo removes the tag.
 *  Only changes to tags that differ are returned (an empty change would make the edit invalid). */
fun computePhotoSubmission(
    questions: List<LongFormQuestion>,
    answers: LongFormAnswers,
    photoState: PhotoState,
    elementTags: Map<String, String>,
): PhotoSubmission {
    val photoQuestion = questions.photoQuestion(answers)
    val transition =
        if (photoState.attachment != PhotoAttachment.None && photoQuestion == null) {
            photoState.afterOrphanedPhotoDiscarded()
        } else {
            null
        }
    val finalState = transition?.state ?: photoState

    val changes = HashMap<String, String?>()
    val pending = finalState.attachment as? PhotoAttachment.Pending
    if (pending != null) {
        changes[STREET_IMAGES_TAG] = PendingPhoto(pending.photo, photoQuestion?.title, photoQuestion?.id).toTagValue()
        // a photo uploaded to KartaView before the switch to Panoramax is replaced by this one
        if (KARTAVIEW_URL_TAG in elementTags) changes[KARTAVIEW_URL_TAG] = null
    } else if (finalState.existingPhotoRemoved) {
        if (STREET_IMAGES_TAG in elementTags) changes[STREET_IMAGES_TAG] = null
        if (KARTAVIEW_URL_TAG in elementTags) changes[KARTAVIEW_URL_TAG] = null
    }
    return PhotoSubmission(changes, transition)
}
