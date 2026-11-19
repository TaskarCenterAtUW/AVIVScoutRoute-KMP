package de.westnordost.streetcomplete.aviv.workspace

import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.filesDir
import io.github.vinceglb.filekit.path
import kotlinx.io.files.Path
import org.koin.core.scope.Scope

actual fun Scope.avivFilesDir(): Path = Path(FileKit.filesDir.path, "aviv")
