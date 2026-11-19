package de.westnordost.streetcomplete.aviv.shell

import org.koin.core.scope.Scope

/** TODO PHASE 6: a debug build configuration for iOS */
actual fun Scope.isDebuggableBuild(): Boolean = false
