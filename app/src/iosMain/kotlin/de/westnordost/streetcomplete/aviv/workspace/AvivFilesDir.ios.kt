package de.westnordost.streetcomplete.aviv.workspace

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.files.Path
import org.koin.core.scope.Scope
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

/** Application Support, like upstream's database */
@OptIn(ExperimentalForeignApi::class)
actual fun Scope.avivFilesDir(): Path {
    val appSupportUrl = NSFileManager.defaultManager.URLForDirectory(
        directory = NSApplicationSupportDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = true,
        error = null
    )!!
    return Path(appSupportUrl.path!!, "aviv")
}
