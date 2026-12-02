package de.westnordost.streetcomplete.aviv.shell

import org.koin.core.scope.Scope

/** Set from Swift (`#if DEBUG` in iOSApp.swift) via `initKoin(debuggable:)` before Koin starts.
 *  True for the Debug Xcode configuration, false for Release. */
internal var iosDebuggableBuild: Boolean = false

actual fun Scope.isDebuggableBuild(): Boolean = iosDebuggableBuild
