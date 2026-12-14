package de.westnordost.streetcomplete.aviv.quests

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.data.download.tiles.DownloadedTilesController
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** After the current workspace's long form changed (see AvivShellViewModel.openWorkspace), its
 *  stored quests are those of the old long form: quests of removed element types are not shown
 *  anymore (their type is unknown), and those of new or changed ones only come with the map data.
 *  So the downloaded areas are marked as outdated, which makes the auto download fetch them
 *  again, like the old app (downloadedTilesController.invalidateAll() on opening a workspace). */
class LongFormChangeRefresh(
    private val workspaceStore: CurrentWorkspaceStore,
    private val downloadedTilesController: DownloadedTilesController,
) {
    fun applyIfPending() {
        if (!workspaceStore.consumeLongFormChanged()) return
        Log.i(TAG, "Long form changed: downloading the map data again")
        downloadedTilesController.invalidateAll()
    }

    private companion object {
        const val TAG = "LongFormChangeRefresh"
    }
}

@Composable
fun LongFormChangeRefreshEffect() {
    val refresh: LongFormChangeRefresh = koinInject()
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { refresh.applyIfPending() }
    }
}
