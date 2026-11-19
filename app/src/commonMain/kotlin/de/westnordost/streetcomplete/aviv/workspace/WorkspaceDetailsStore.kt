package de.westnordost.streetcomplete.aviv.workspace

import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.readString
import kotlinx.io.writeString
import org.koin.core.scope.Scope

/** Keeps the details (incl. the long form) of each opened workspace as the server sent them, one
 *  file per workspace. Read at app start to set up the quest types of the current workspace,
 *  so the app works offline once a workspace was opened. */
class WorkspaceDetailsStore(
    private val fileSystem: FileSystem,
    private val dir: Path,
) {
    fun get(workspace: WorkspaceRef): WorkspaceDetails? {
        val file = fileFor(workspace)
        return try {
            if (!fileSystem.exists(file)) return null
            parseWorkspaceDetails(fileSystem.source(file).buffered().use { it.readString() })
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the details of workspace $workspace", e)
            null
        }
    }

    /** Stores [body], a workspace details response (see [WorkspacesApi.getWorkspaceDetails]) */
    fun put(workspace: WorkspaceRef, body: String) {
        fileSystem.createDirectories(dir, mustCreate = false)
        val file = fileFor(workspace)
        val tmp = Path(dir, file.name + ".tmp")
        fileSystem.sink(tmp).buffered().use { it.writeString(body) }
        fileSystem.atomicMove(tmp, file)
    }

    private fun fileFor(workspace: WorkspaceRef) =
        Path(dir, "${workspace.environment.name.lowercase()}_${workspace.id}.json")

    private companion object {
        const val TAG = "WorkspaceDetailsStore"
    }
}

/** A directory for the app's own files that the system doesn't delete (unlike the cache) */
expect fun Scope.avivFilesDir(): Path
