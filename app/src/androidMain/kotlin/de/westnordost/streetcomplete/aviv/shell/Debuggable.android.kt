package de.westnordost.streetcomplete.aviv.shell

import android.content.pm.ApplicationInfo
import org.koin.android.ext.koin.androidContext
import org.koin.core.scope.Scope

actual fun Scope.isDebuggableBuild(): Boolean =
    (androidContext().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
