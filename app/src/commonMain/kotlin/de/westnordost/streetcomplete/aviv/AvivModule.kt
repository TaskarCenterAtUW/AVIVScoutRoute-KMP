package de.westnordost.streetcomplete.aviv

import de.westnordost.streetcomplete.aviv.icons.CustomIconCache
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceSwitcher
import de.westnordost.streetcomplete.aviv.workspace.createAppRestarter
import de.westnordost.streetcomplete.aviv.workspace.createAvivSettings
import kotlinx.io.files.Path
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** Koin module of everything AVIV ScoutRoute adds; included from upstream's commonModule. */
val avivModule = module {
    single {
        // next to the platform's avatars cache directory, so no platform module needs changes
        val avatarsDir = get<Path>(named("AvatarsCacheDirectory"))
        CustomIconCache(get(), get(), Path(avatarsDir.parent ?: avatarsDir, "aviv_custom_icons"))
    }

    // workspaces: one database per workspace, see workspaceDatabaseName
    single<com.russhwolf.settings.Settings>(named("avivSettings")) { createAvivSettings() }
    single { CurrentWorkspaceStore(get(named("avivSettings"))) }
    single { WorkspaceSwitcher(get(), createAppRestarter()) }
}
