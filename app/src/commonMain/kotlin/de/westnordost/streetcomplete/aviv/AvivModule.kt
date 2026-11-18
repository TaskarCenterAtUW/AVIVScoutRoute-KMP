package de.westnordost.streetcomplete.aviv

import de.westnordost.streetcomplete.aviv.icons.CustomIconCache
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
}
