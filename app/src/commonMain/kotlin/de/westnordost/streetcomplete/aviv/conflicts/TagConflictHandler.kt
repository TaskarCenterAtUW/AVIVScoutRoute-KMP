package de.westnordost.streetcomplete.aviv.conflicts

import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryChange
import de.westnordost.streetcomplete.data.osm.mapdata.Element

/** What upstream's ElementEditUploader does when tags of an edit collide with a concurrent edit
 *  of someone else (upstream drops the whole edit). A long-form answer sets many tags at once, so
 *  that would lose a lot; instead, depending on the workspace's "overrideConflicts":
 *  - true: the app's own values win, the edit is uploaded right away;
 *  - false / missing (default): the edit is held, nothing of it is uploaded, until the user has
 *    decided per tag (see [PendingTagConflictsController]). */
interface TagConflictHandler {
    /** true if the app's own values win (the workspace's "overrideConflicts") */
    val isOverriding: Boolean

    /** Hold [edit] for the user to decide on [conflicts], its changes that collide with the tags
     *  of [currentElement] (as it is on the server now) */
    fun hold(edit: ElementEdit, currentElement: Element, conflicts: List<StringMapEntryChange>)
}

/** Thrown by the uploader when an edit is held for conflict resolution: nothing was uploaded and
 *  nothing is to be dropped. [currentElement] is the element as it is on the server now. */
class HeldForConflictResolutionException(val currentElement: Element) :
    RuntimeException("Edit held until its tag conflicts are resolved")
