package de.westnordost.streetcomplete.aviv.conflicts

import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.CREATED_TIMESTAMP
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.EDIT_ID
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.EDIT_TYPE
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.ELEMENT_ID
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.ELEMENT_TYPE
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.ID
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.MINE_VALUE
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.TAG_KEY
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.Columns.THEIRS_VALUE
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable.NAME
import de.westnordost.streetcomplete.data.AllEditTypes
import de.westnordost.streetcomplete.data.CursorPosition
import de.westnordost.streetcomplete.data.Database
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditType
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsController
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsDao
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsSource
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapChanges
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryAdd
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryChange
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryDelete
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryModify
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One tag of an edit that collided with a concurrent edit of someone else on the same element:
 *  the user's answer [mineValue] vs. the value [theirsValue] found on the server. While an edit
 *  has any of these, none of it is uploaded (it is "held"); the user decides per tag, and then
 *  the edit is uploaded as one unit, as in the old app (2026-07-09 design). */
data class PendingTagConflict(
    val id: Long = 0,
    /** the held edit */
    val editId: Long,
    val elementType: ElementType,
    val elementId: Long,
    val tagKey: String,
    /** the user's answer, null if the user removed the tag */
    val mineValue: String?,
    /** the value on the server when the conflict was found, null if it was removed there */
    val theirsValue: String?,
    val editType: ElementEditType,
    val createdTimestamp: Long,
)

object PendingTagConflictsTable {
    const val NAME = "aviv_pending_tag_conflicts"

    object Columns {
        const val ID = "id"
        const val EDIT_ID = "edit_id"
        const val ELEMENT_TYPE = "element_type"
        const val ELEMENT_ID = "element_id"
        const val TAG_KEY = "tag_key"
        const val MINE_VALUE = "mine_value"
        const val THEIRS_VALUE = "theirs_value"
        const val EDIT_TYPE = "edit_type"
        const val CREATED_TIMESTAMP = "created"
    }

    const val CREATE = """
        CREATE TABLE $NAME (
            ${Columns.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
            ${Columns.EDIT_ID} int NOT NULL,
            ${Columns.ELEMENT_TYPE} varchar(255) NOT NULL,
            ${Columns.ELEMENT_ID} int NOT NULL,
            ${Columns.TAG_KEY} text NOT NULL,
            ${Columns.MINE_VALUE} text,
            ${Columns.THEIRS_VALUE} text,
            ${Columns.EDIT_TYPE} varchar(255) NOT NULL,
            ${Columns.CREATED_TIMESTAMP} int NOT NULL
        );
    """

    /** SQL condition on upstream's edits table: the edit is not held for conflict resolution.
     *  Passed to [ElementEditsDao] so that held edits are skipped by the upload queue (but stay
     *  unsynced, i.e. applied to the map, counted and undoable). */
    const val EDIT_NOT_HELD = "id NOT IN (SELECT $EDIT_ID FROM $NAME)"
}

class PendingTagConflictsDao(
    private val db: Database,
    private val allEditTypes: AllEditTypes,
) {
    fun addAll(conflicts: List<PendingTagConflict>) {
        db.transaction { for (conflict in conflicts) db.insert(NAME, conflict.toPairs()) }
    }

    fun getAll(): List<PendingTagConflict> =
        db.query(NAME, orderBy = "$CREATED_TIMESTAMP, $ID") { it.toPendingTagConflict() }
            .filterNotNull()

    fun delete(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        return db.delete(NAME, "$ID IN (${ids.joinToString(",")})")
    }

    fun deleteForEdits(editIds: Collection<Long>): Int {
        if (editIds.isEmpty()) return 0
        return db.delete(NAME, "$EDIT_ID IN (${editIds.joinToString(",")})")
    }

    private fun PendingTagConflict.toPairs(): List<Pair<String, Any?>> = listOf(
        EDIT_ID to editId,
        ELEMENT_TYPE to elementType.name,
        ELEMENT_ID to elementId,
        TAG_KEY to tagKey,
        MINE_VALUE to mineValue,
        THEIRS_VALUE to theirsValue,
        EDIT_TYPE to editType.name,
        CREATED_TIMESTAMP to createdTimestamp,
    )

    /** null if its edit type does not exist anymore (the workspace's long form changed) */
    private fun CursorPosition.toPendingTagConflict(): PendingTagConflict? {
        val editType = allEditTypes.getByName(getString(EDIT_TYPE)) as? ElementEditType ?: return null
        return PendingTagConflict(
            id = getLong(ID),
            editId = getLong(EDIT_ID),
            elementType = ElementType.valueOf(getString(ELEMENT_TYPE)),
            elementId = getLong(ELEMENT_ID),
            tagKey = getString(TAG_KEY),
            mineValue = getStringOrNull(MINE_VALUE),
            theirsValue = getStringOrNull(THEIRS_VALUE),
            editType = editType,
            createdTimestamp = getLong(CREATED_TIMESTAMP),
        )
    }
}

/** Holds the tag conflicts of held edits (see [PendingTagConflict]) and applies the user's
 *  decisions. Also the [TagConflictHandler] that upstream's ElementEditUploader asks when it
 *  finds conflicts. */
class PendingTagConflictsController(
    private val dao: PendingTagConflictsDao,
    private val elementEditsDao: ElementEditsDao,
    private val elementEditsController: ElementEditsController,
    /** whether the app's own values win in the current workspace ("overrideConflicts") */
    private val isOverridingConflicts: () -> Boolean,
) : TagConflictHandler {

    private val _heldEditsCount = MutableStateFlow(countHeldEdits())
    /** number of held edits, i.e. of times the user has to decide (all conflicting tags of one
     *  edit are decided together) */
    val heldEditsCount: StateFlow<Int> = _heldEditsCount.asStateFlow()

    init {
        // an edit that is undone (or dropped) while held takes its conflicts with it
        elementEditsController.addListener(object : ElementEditsSource.Listener {
            override fun onAddedEdit(edit: ElementEdit) {}
            override fun onSyncedEdit(edit: ElementEdit) {}
            override fun onDeletedEdits(edits: List<ElementEdit>) {
                if (dao.deleteForEdits(edits.map { it.id }) > 0) updateCount()
            }
        })
    }

    override val isOverriding: Boolean get() = isOverridingConflicts()

    override fun hold(edit: ElementEdit, currentElement: Element, conflicts: List<StringMapEntryChange>) {
        val now = nowAsEpochMilliseconds()
        // found again (e.g. a third value came in before the re-upload): only the new state counts
        dao.deleteForEdits(listOf(edit.id))
        dao.addAll(conflicts.map { change ->
            PendingTagConflict(
                editId = edit.id,
                elementType = currentElement.type,
                elementId = currentElement.id,
                tagKey = change.key,
                mineValue = change.mineValue(),
                theirsValue = currentElement.tags[change.key],
                editType = edit.type,
                createdTimestamp = now,
            )
        })
        updateCount()
    }

    /** All conflicts of the held edit that was held first, to be decided together */
    fun getOldestGroup(): List<PendingTagConflict> {
        val all = dao.getAll()
        val editId = all.firstOrNull()?.editId ?: return emptyList()
        return all.filter { it.editId == editId }
    }

    /** Applies the user's decisions for the conflicts of one held edit: for each, true = keep the
     *  user's answer, false = keep the value someone else set. The edit is then no longer held
     *  and is uploaded with the next upload. Returns whether there is something to upload. */
    fun resolve(decisions: Map<PendingTagConflict, Boolean>): Boolean {
        val editId = decisions.keys.firstOrNull()?.editId ?: return false
        val edit = elementEditsController.get(editId)
        val action = edit?.action as? UpdateElementTagsAction
        dao.delete(decisions.keys.map { it.id })
        updateCount()
        if (edit == null || action == null) return false

        val byKey = decisions.entries.associate { (conflict, keepMine) -> conflict.tagKey to (conflict to keepMine) }
        val newChanges = action.changes.changes.mapNotNull { change ->
            val (conflict, keepMine) = byKey[change.key] ?: return@mapNotNull change
            // keep mine: the same answer, but as a change from the value found on the server, so
            // that the upload does not see the conflict that was just decided again. (A third
            // value that comes in before the upload is found and held again.)
            // keep theirs: the server has it already, nothing to upload for this tag
            if (keepMine) change.rebuiltAgainst(conflict.theirsValue) else null
        }.toSet()

        if (newChanges.isEmpty()) {
            // the server has everything the user wanted to keep: nothing left to upload
            elementEditsController.undo(edit)
            return false
        }
        if (newChanges != action.changes.changes) {
            elementEditsDao.put(edit.copy(action = action.copy(changes = StringMapChanges(newChanges))))
        }
        return true
    }

    private fun countHeldEdits(): Int = dao.getAll().distinctBy { it.editId }.size

    private fun updateCount() {
        _heldEditsCount.value = countHeldEdits()
    }
}

/** the value the user wants for this tag, null = removed */
internal fun StringMapEntryChange.mineValue(): String? = when (this) {
    is StringMapEntryAdd -> value
    is StringMapEntryModify -> value
    is StringMapEntryDelete -> null
}

/** The same wanted value (or removal), but as a change from [currentValue] */
internal fun StringMapEntryChange.rebuiltAgainst(currentValue: String?): StringMapEntryChange {
    val mine = mineValue()
    return when {
        mine != null && currentValue != null -> StringMapEntryModify(key, currentValue, mine)
        mine != null -> StringMapEntryAdd(key, mine)
        currentValue != null -> StringMapEntryDelete(key, currentValue)
        else -> this
    }
}
