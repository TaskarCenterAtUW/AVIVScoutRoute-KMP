package de.westnordost.streetcomplete.aviv.workspace

/** Identifies a workspace. Workspace ids are only unique within one [environment]. */
data class WorkspaceRef(val environment: Environment, val id: Long) {

    /** e.g. "DEV:42", see [parseWorkspaceRef] */
    override fun toString(): String = "${environment.name}:$id"
}

/** Parses what [WorkspaceRef.toString] returns; null if [value] is null or not valid (e.g. an
 *  environment that no longer exists), which then counts as "no workspace selected". */
fun parseWorkspaceRef(value: String?): WorkspaceRef? {
    if (value == null) return null
    val environment = value.substringBefore(':', "")
    val id = value.substringAfter(':', "").toLongOrNull() ?: return null
    return Environment.entries.firstOrNull { it.name == environment }?.let { WorkspaceRef(it, id) }
}

/** The database file of [workspace]. Each workspace has its own database, so that the data of
 *  several workspaces (map data, quests, edits, notes, …) can be kept side by side without
 *  mixing: element ids are not unique across workspaces.
 *
 *  Each user has their own, too ([userSuffix], see [CurrentWorkspaceStore.databaseName]): it contains
 *  the unsynced edits, which must never be uploaded as another user.
 *
 *  Never the old app's names ("aviv.db", "aviv_v2.db"), which are deleted on the first start
 *  (clean start, F19). */
fun workspaceDatabaseName(workspace: WorkspaceRef?, userSuffix: String = ""): String =
    if (workspace == null) {
        "aviv_no_workspace.db"
    } else {
        "aviv_ws_${workspace.environment.name.lowercase()}_${workspace.id}$userSuffix.db"
    }

/** The photo folder of [workspace] (inside the photos folder): like the database, one per
 *  workspace and user, so that it is known which photos its unsynced edits still need */
fun photosFolderName(workspace: WorkspaceRef?, userSuffix: String = ""): String =
    if (workspace == null) "no_workspace"
    else "ws_${workspace.environment.name.lowercase()}_${workspace.id}$userSuffix"
