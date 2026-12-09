package de.westnordost.streetcomplete.aviv.longform

import de.westnordost.streetcomplete.data.edithistory.Edit
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.osmquests.OsmQuestHidden

/** The title of an edit of (or hiding of) a long form quest as Manage Quests shows it, i.e. its
 *  quest type name ("Sidewalks"), or null if it is no long form edit */
val Edit.longFormTitle: String? get() = when (this) {
    is ElementEdit -> (type as? AddLongForm)?.name
    is OsmQuestHidden -> (questType as? AddLongForm)?.name
    else -> null
}
