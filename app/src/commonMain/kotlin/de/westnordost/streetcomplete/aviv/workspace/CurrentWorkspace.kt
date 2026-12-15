package de.westnordost.streetcomplete.aviv.workspace

import com.russhwolf.settings.Settings
import de.westnordost.streetcomplete.aviv.auth.TdeiSession
import org.koin.core.scope.Scope

/** Which workspace is open, and for which user. Read when the database is opened, so it decides which workspace's
 *  data the whole app works with; change it only through [WorkspaceSwitcher]. */
class CurrentWorkspaceStore(private val settings: Settings) {
    val current: WorkspaceRef?
        get() = parseWorkspaceRef(settings.getStringOrNull(KEY))

    /** The user the workspace was opened by: its database has this user's unsynced edits. It stays
     *  open when the user logs out. null if no workspace is open (or it is not known, see [onStart]). */
    val currentUserId: String?
        get() = if (current == null) null else settings.getStringOrNull(KEY_USER)

    /** Whether the workspace that is open (if any) was opened by the user of [session] */
    fun isOpenFor(session: TdeiSession): Boolean =
        current?.environment == session.environment && currentUserId == session.userId

    /** file name of the database of the current workspace and user */
    val databaseName: String get() = workspaceDatabaseName(current, userSuffix())

    /** name of the photo folder of the current workspace and user */
    val photosFolderName: String get() = photosFolderName(current, userSuffix())

    internal fun set(workspace: WorkspaceRef, userId: String) {
        claimUnsuffixedNames(workspace.environment, userId)
        settings.putString(KEY_USER, userId)
        settings.putString(KEY, workspace.toString())
    }

    internal fun clear() {
        settings.remove(KEY)
        settings.remove(KEY_USER)
    }

    /** At app start, with the current session: before 2026-12-14 the user was not stored and the
     *  databases were not per user. Those that exist then are the logged in user's. */
    internal fun onStart(session: TdeiSession?) {
        if (session == null) return
        claimUnsuffixedNames(session.environment, session.userId)
        if (current?.environment == session.environment && currentUserId == null) {
            settings.putString(KEY_USER, session.userId)
        }
    }

    /** The first user on this device (per environment) keeps the database names without a user, as
     *  they were before there was one database per user: so nothing has to be renamed or is lost */
    private fun claimUnsuffixedNames(environment: Environment, userId: String) {
        val key = KEY_FIRST_USER + environment.name
        if (settings.getStringOrNull(key) == null) settings.putString(key, userId)
    }

    private fun userSuffix(): String {
        val environment = current?.environment ?: return ""
        val userId = currentUserId ?: return ""
        if (settings.getStringOrNull(KEY_FIRST_USER + environment.name) == userId) return ""
        // a UUID, but make sure that it is usable in a file name
        return "_u_" + userId.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-') it else '_' }
            .joinToString("")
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
        val key = KEY_LONG_FORM_CHANGED + workspace
        val count = settings.getStringOrNull(key)?.toIntOrNull() ?: 0
        settings.putString(key, (count + 1).toString())
    }

    /** Whether the long form of the current workspace changed since its quests were made.
     *  Returns true only once for each user, because each user has their own database. */
    fun consumeLongFormChanged(): Boolean {
        val count = settings.getStringOrNull(KEY_LONG_FORM_CHANGED + (current ?: return false)) ?: return false
        val seenKey = KEY_LONG_FORM_SEEN + databaseName
        if (settings.getStringOrNull(seenKey) == count) return false
        settings.putString(seenKey, count)
        return true
    }

    private companion object {
        const val KEY = "aviv.current_workspace"
        const val KEY_USER = "aviv.current_workspace_user"
        const val KEY_FIRST_USER = "aviv.first_user."
        const val KEY_JUST_OPENED = "aviv.workspace_just_opened"
        /** + workspace: how often its long form changed */
        const val KEY_LONG_FORM_CHANGED = "aviv.long_form_changed."
        /** + database name: the count above when its quests were made */
        const val KEY_LONG_FORM_SEEN = "aviv.long_form_seen."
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

/** Opens another workspace. Each workspace and user has its own database (see [workspaceDatabaseName]),
 *  so this restarts the app; data of the previous workspace (incl. unsynced edits) stays in its
 *  database until the same user opens that workspace again. */
class WorkspaceSwitcher(
    private val store: CurrentWorkspaceStore,
    private val restarter: AppRestarter,
) {
    val current: WorkspaceRef? get() = store.current

    /** see [CurrentWorkspaceStore.isOpenFor] */
    fun isOpenFor(session: TdeiSession): Boolean = store.isOpenFor(session)

    /** Opens [workspace] for the user [userId] */
    fun switchTo(workspace: WorkspaceRef, userId: String) {
        if (workspace == store.current && userId == store.currentUserId) return
        store.set(workspace, userId)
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
        store.clear()
        replaceSession()
        restarter.restart()
    }
}
