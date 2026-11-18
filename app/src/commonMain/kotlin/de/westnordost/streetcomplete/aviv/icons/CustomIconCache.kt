package de.westnordost.streetcomplete.aviv.icons

import de.westnordost.streetcomplete.util.logs.Log
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.readByteArray
import org.kotlincrypto.hash.sha2.SHA256

/** Downloads workspace custom icons (the "custom-icons" of the long-form schema) and keeps them
 *  on disk, keyed by a hash of the URL. Each URL is downloaded at most once: if a workspace admin
 *  changes an icon's URL, the new URL is simply a new entry. Replaces the old app's
 *  `CustomIconCache` (java.io + BitmapFactory) with kotlinx-io, so it works on all platforms.
 *
 *  Responses that aren't an image (e.g. an expired file-sharing link that answers 200 with an
 *  HTML page) are never stored, so they are retried next time. */
class CustomIconCache(
    private val httpClient: HttpClient,
    private val fileSystem: FileSystem,
    private val dir: Path,
) {
    private val mutex = Mutex()
    private val inFlight = mutableMapOf<String, Deferred<ByteArray?>>()

    /** The icon's bytes from disk, or null if not downloaded yet */
    suspend fun getCached(url: String): ByteArray? = withContext(Dispatchers.IO) {
        val file = fileFor(url)
        try {
            if (!fileSystem.exists(file)) return@withContext null
            val bytes = fileSystem.source(file).buffered().use { it.readByteArray() }
            if (bytes.isImage()) {
                bytes
            } else {
                Log.w(TAG, "Deleting cached custom icon that is not an image: $url")
                fileSystem.delete(file, mustExist = false)
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read cached custom icon: $url", e)
            null
        }
    }

    /** The icon's bytes, downloading them first if needed. Null if the download fails. */
    suspend fun get(url: String): ByteArray? {
        getCached(url)?.let { return it }

        // concurrent requests for the same URL share one download
        val (deferred, isOwner) = mutex.withLock {
            inFlight[url]?.let { it to false }
                ?: CompletableDeferred<ByteArray?>().also { inFlight[url] = it }.let { it to true }
        }
        if (!isOwner) return deferred.await()

        deferred as CompletableDeferred
        try {
            return download(url).also { deferred.complete(it) }
        } finally {
            // also when cancelled, so that nobody waits forever for this download
            deferred.complete(null)
            withContext(NonCancellable) { mutex.withLock { inFlight.remove(url) } }
        }
    }

    private suspend fun download(url: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val response = httpClient.get(url)
            if (!response.status.isSuccess()) {
                Log.w(TAG, "Downloading custom icon failed with ${response.status}: $url")
                return@withContext null
            }
            val bytes = response.readRawBytes()
            if (!bytes.isImage()) {
                Log.w(TAG, "Custom icon URL did not return an image: $url")
                return@withContext null
            }
            fileSystem.createDirectories(dir, mustCreate = false)
            // write to a temp file first, so a partial write is never taken for a cached icon
            val file = fileFor(url)
            val tmp = Path(dir, file.name + ".tmp")
            fileSystem.sink(tmp).buffered().use { it.write(bytes) }
            fileSystem.atomicMove(tmp, file)
            bytes
        } catch (e: Exception) {
            Log.w(TAG, "Downloading custom icon failed: $url", e)
            null
        }
    }

    private fun fileFor(url: String): Path = Path(dir, customIconKey(url))

    companion object {
        private const val TAG = "CustomIconCache"
    }
}

/** A stable key for the icon at [url], usable as a file name and in a map style image name */
fun customIconKey(url: String): String =
    SHA256().digest(url.encodeToByteArray())
        .take(16)
        .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

/** Whether these bytes look like an image the app can display: PNG, JPEG, GIF, WebP or SVG. */
internal fun ByteArray.isImage(): Boolean = isSvg() || isRasterImage()

internal fun ByteArray.isSvg(): Boolean {
    if (isEmpty()) return false
    val head = decodeToString(0, minOf(size, 1024)).trimStart().lowercase()
    return head.startsWith("<svg") || (head.startsWith("<?xml") || head.startsWith("<!--")) && "<svg" in head
}

private fun ByteArray.isRasterImage(): Boolean =
    startsWith(0x89, 0x50, 0x4E, 0x47) || // PNG
    startsWith(0xFF, 0xD8, 0xFF) || // JPEG
    startsWith(0x47, 0x49, 0x46, 0x38) || // GIF
    (startsWith(0x52, 0x49, 0x46, 0x46) && size >= 12 && // RIFF....WEBP
        this[8] == 0x57.toByte() && this[9] == 0x45.toByte() &&
        this[10] == 0x42.toByte() && this[11] == 0x50.toByte())

private fun ByteArray.startsWith(vararg bytes: Int): Boolean =
    size >= bytes.size && bytes.indices.all { this[it] == bytes[it].toByte() }
