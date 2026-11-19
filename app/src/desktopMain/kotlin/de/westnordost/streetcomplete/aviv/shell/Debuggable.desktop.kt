package de.westnordost.streetcomplete.aviv.shell

import org.koin.core.scope.Scope

/** Desktop is only a development target */
actual fun Scope.isDebuggableBuild(): Boolean = true
