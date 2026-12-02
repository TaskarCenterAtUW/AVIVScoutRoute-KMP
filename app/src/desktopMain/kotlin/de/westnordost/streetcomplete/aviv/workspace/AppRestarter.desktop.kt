package de.westnordost.streetcomplete.aviv.workspace

import org.koin.core.scope.Scope
import kotlin.system.exitProcess

/** Desktop is only a development target: it just quits, start it again. */
actual fun Scope.createAppRestarter(): AppRestarter = AppRestarter { exitProcess(0) }
