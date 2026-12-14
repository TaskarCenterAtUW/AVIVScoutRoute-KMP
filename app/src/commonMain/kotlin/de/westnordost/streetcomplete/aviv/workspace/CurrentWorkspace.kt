package de.westnordost.streetcomplete.aviv.workspace

import com.russhwolf.settings.Settings
import org.koin.core.scope.Scope

/** Which workspace is open. Read when the database is opened, so it decides which workspace's
 *  data the whole app works with; change it only through [WorkspaceSwitcher]. */
class CurrentWorkspaceStore(private val settings: Settings) {
    val current: WorkspaceRef?
        get() = parseWorkspaceRef(settings.getStringOrNull(KEY))

    internal fun set(workspace: WorkspaceRef?) {
        if (workspace == null) settings.remove(KEY) else settings.putString(KEY, workspace.toString())
    }

    /** Whether the workspace was opened right before this (re)start, i.e. the user just selected
     *  it. Returns true only once: on any other start the user is asked to select a workspace. */
    fun consumeJustOpened(): Boolean {
        val justOpened = settings.getBoolean(KEY_JUST_OPENED, false)
        if (justOpened) settings.remove(KEY_JUST_OPENED)
        return justOpened
    }

    internal fun setJustOpened() {
        settings.putBoolean(KEY_JUST_OPENED, true)
    }

    /** [workspace]'s long form changed since its quests were made: its map data is to be
     *  downloaded again (which makes its quests anew), see [consumeLongFormChanged] */
    internal fun setLongFormChanged(workspace: WorkspaceRef) {
        settings.putString(KEY_LONG_FORM_CHANGED + workspace, "1")
    }

    /** Whether the long form of the current workspace changed since its quests were made.
     *  Returns true only once. */
    fun consumeLongFormChanged(): Boolean {
        val key = KEY_LONG_FORM_CHANGED + (current ?: return false)
        val changed = settings.getStringOrNull(key) != null
        if (changed) settings.remove(key)
        return changed
    }

    private companion object {
        const val KEY = "aviv.current_workspace"
        const val KEY_JUST_OPENED = "aviv.workspace_just_opened"
        const val KEY_LONG_FORM_CHANGED = "aviv.long_form_changed."
    }
}

/** Our own settings (current workspace, TDEI session). Written to disk synchronously, because the
 *  app restarts right after a workspace is selected (e.g. directly after logging in). */
expect fun Scope.createAvivSettings(): Settings

/** Restarts the app, so that everything (database, caches, view models) starts anew with the
 *  current workspace. */
fun interface AppRestarter {
    fun restart()
}

expect fun Scope.createAppRestarter(): AppRestarter

/** Opens another workspace. Each workspace has its own database (see [workspaceDatabaseName]),
 *  so this restarts the app; data of the previous workspace (incl. unsynced edits) stays in its
 *  database until that workspace is opened again. */
class WorkspaceSwitcher(
    private val store: CurrentWorkspaceStore,
    private val restarter: AppRestarter,
) {
    val current: WorkspaceRef? get() = store.current

    fun switchTo(workspace: WorkspaceRef?) {
        if (workspace == store.current) return
        store.set(workspace)
        store.setJustOpened()
        restarter.restart()
    }

    /** Opens the current workspace anew, e.g. because its long form changed: the quest types are
     *  made once at start */
    fun reopen() {
        if (store.current == null) return
        store.setJustOpened()
        restarter.restart()
    }

    /** [workspace]'s long form changed: when it is open next, its quests are made anew */
    fun onLongFormChanged(workspace: WorkspaceRef) {
        store.setLongFormChanged(workspace)
    }

    /** Closes the workspace (if any is open) because another account logs in, and restarts the app,
     *  which then shows the workspace list. [replaceSession] runs after the workspace was closed, so
     *  its data is never used with the new session. */
    fun closeForAccountSwitch(replaceSession: () -> Unit) {
        store.set(null)
        replaceSession()
        restarter.restart()
    }
}
