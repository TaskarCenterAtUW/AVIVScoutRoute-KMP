package de.westnordost.streetcomplete.aviv.shell

import org.koin.core.scope.Scope

/** Whether this is a debuggable (development / tester) build: shows e.g. the TDEI environment
 *  selection on the login screen. The old app showed it in its "debug mode" (F12). */
expect fun Scope.isDebuggableBuild(): Boolean
