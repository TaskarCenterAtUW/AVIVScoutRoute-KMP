package de.westnordost.streetcomplete.aviv.conflicts

import de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesTable.Columns.CREATED_TIMESTAMP
import de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesTable.Columns.EDIT_TYPE
import de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesTable.Columns.ELEMENT_ID
import de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesTable.Columns.ELEMENT_TYPE
import de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesTable.Columns.ID
import de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesTable.Columns.REASON
import de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesTable.NAME
import de.westnordost.streetcomplete.data.AllEditTypes
import de.westnordost.streetcomplete.data.CursorPosition
import de.westnordost.streetcomplete.data.Database
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditType
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An edit that had to be dropped on upload, e.g. because its element was deleted or its shape
 *  changed a lot in the meantime. Nothing can be decided; without this notice, the user would
 *  only notice it much later when the quest shows up again, as in the old app. */
data class DiscardedEditNotice(
    val id: Long = 0,
    val editType: ElementEditType,
    /** null if the edit was not about an existing element (e.g. a new node) */
    val elementType: ElementType?,
    val elementId: Long?,
    /** why, as the uploader said it (e.g. "Element deleted"), see [DiscardReason] */
    val reason: String,
    val createdTimestamp: Long,
)

/** The known reasons, to show something better than the uploader's English message */
enum class DiscardReason { ElementDeleted, GeometryChanged, Other }

val DiscardedEditNotice.discardReason: DiscardReason get() = when (reason) {
    "Element deleted" -> DiscardReason.ElementDeleted
    "Element geometry changed substantially" -> DiscardReason.GeometryChanged
    else -> DiscardReason.Other
}

object DiscardedEditNoticesTable {
    const val NAME = "aviv_discarded_edit_notices"

    object Columns {
        const val ID = "id"
        const val EDIT_TYPE = "edit_type"
        const val ELEMENT_TYPE = "element_type"
        const val ELEMENT_ID = "element_id"
        const val REASON = "reason"
        const val CREATED_TIMESTAMP = "created"
    }

    const val CREATE = """
        CREATE TABLE $NAME (
            ${Columns.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
            ${Columns.EDIT_TYPE} varchar(255) NOT NULL,
            ${Columns.ELEMENT_TYPE} varchar(255),
            ${Columns.ELEMENT_ID} int,
            ${Columns.REASON} text NOT NULL,
            ${Columns.CREATED_TIMESTAMP} int NOT NULL
        );
    """
}

class DiscardedEditNoticesDao(
    private val db: Database,
    private val allEditTypes: AllEditTypes,
) {
    fun add(notice: DiscardedEditNotice) {
        db.insert(NAME, listOf(
            EDIT_TYPE to notice.editType.name,
            ELEMENT_TYPE to notice.elementType?.name,
            ELEMENT_ID to notice.elementId,
            REASON to notice.reason,
            CREATED_TIMESTAMP to notice.createdTimestamp,
        ))
    }

    fun getAll(): List<DiscardedEditNotice> =
        db.query(NAME, orderBy = "$CREATED_TIMESTAMP, $ID") { it.toNotice() }.filterNotNull()

    fun delete(id: Long): Boolean = db.delete(NAME, "$ID = $id") == 1

    /** null if its edit type does not exist anymore (the workspace's long form changed) */
    private fun CursorPosition.toNotice(): DiscardedEditNotice? {
        val editType = allEditTypes.getByName(getString(EDIT_TYPE)) as? ElementEditType ?: return null
        return DiscardedEditNotice(
            id = getLong(ID),
            editType = editType,
            elementType = getStringOrNull(ELEMENT_TYPE)?.let { ElementType.valueOf(it) },
            elementId = getLongOrNull(ELEMENT_ID),
            reason = getString(REASON),
            createdTimestamp = getLong(CREATED_TIMESTAMP),
        )
    }
}

class DiscardedEditNoticesController(private val dao: DiscardedEditNoticesDao) {
    private val _count = MutableStateFlow(dao.getAll().size)
    /** number of notices the user has not seen yet */
    val count: StateFlow<Int> = _count.asStateFlow()

    /** Called by upstream's ElementEditsUploader when it drops [edit] */
    fun onDiscarded(edit: ElementEdit, reason: String?) {
        val elementKey = edit.action.elementKeys.firstOrNull()
        dao.add(DiscardedEditNotice(
            editType = edit.type,
            elementType = elementKey?.type,
            elementId = elementKey?.id,
            reason = reason.orEmpty(),
            createdTimestamp = nowAsEpochMilliseconds(),
        ))
        _count.value = dao.getAll().size
    }

    fun getOldest(): DiscardedEditNotice? = dao.getAll().firstOrNull()

    fun dismiss(notice: DiscardedEditNotice) {
        dao.delete(notice.id)
        _count.value = dao.getAll().size
    }
}
