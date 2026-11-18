package de.westnordost.streetcomplete.aviv.icons

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.io.IOException
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomIconCacheTest {
    private val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 15 15"/>""".encodeToByteArray()
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
    private val html = "<html><body>This link has expired</body></html>".encodeToByteArray()

    private var requests = 0
    private val mockEngine = MockEngine { request ->
        requests++
        when (request.url.encodedPath) {
            "/icon.svg" -> { delay(100); respond(svg) }
            "/icon.png" -> respond(png)
            "/expired" -> respond(html)
            "/notfound" -> respondError(HttpStatusCode.NotFound)
            else -> throw IOException("Cannot connect")
        }
    }
    private val fileSystem = SystemFileSystem
    private val dir = Path(SystemTemporaryDirectory, "custom_icons_test_" + Random.nextLong().toULong())
    private val cache = CustomIconCache(HttpClient(mockEngine), fileSystem, dir)

    @AfterTest fun deleteDir() {
        if (fileSystem.exists(dir)) {
            fileSystem.list(dir).forEach { fileSystem.delete(it) }
            fileSystem.delete(dir)
        }
    }

    @Test fun `downloads an svg once and then reads it from disk`() = runBlocking {
        assertContentEquals(svg, cache.get("https://x.org/icon.svg"))
        assertContentEquals(svg, cache.get("https://x.org/icon.svg"))
        assertEquals(1, requests)
        // also a new cache instance (= after an app restart) finds it on disk
        val cache2 = CustomIconCache(HttpClient(mockEngine), fileSystem, dir)
        assertContentEquals(svg, cache2.getCached("https://x.org/icon.svg"))
        assertEquals(1, requests)
    }

    @Test fun `downloads a png`() = runBlocking {
        assertContentEquals(png, cache.get("https://x.org/icon.png"))
    }

    @Test fun `does not store a response that is not an image`() = runBlocking {
        assertNull(cache.get("https://x.org/expired"))
        assertNull(cache.getCached("https://x.org/expired"))
        assertNull(cache.get("https://x.org/expired"))
        assertEquals(2, requests) // retried
    }

    @Test fun `returns null on http error and connection error`() = runBlocking {
        assertNull(cache.get("https://x.org/notfound"))
        assertNull(cache.get("https://x.org/offline"))
    }

    @Test fun `concurrent requests for the same url share one download`() = runBlocking {
        val results = List(5) { async { cache.get("https://x.org/icon.svg") } }.awaitAll()
        results.forEach { assertContentEquals(svg, it) }
        assertEquals(1, requests)
    }

    @Test fun `key is stable and differs per url`() {
        assertEquals(customIconKey("https://x.org/a.svg"), customIconKey("https://x.org/a.svg"))
        assertNotEquals(customIconKey("https://x.org/a.svg"), customIconKey("https://x.org/b.svg"))
        assertTrue(customIconKey("https://x.org/a.svg").all { it in "0123456789abcdef" })
    }

    @Test fun `recognizes images`() {
        assertTrue(svg.isImage())
        assertTrue("""<?xml version="1.0"?><svg/>""".encodeToByteArray().isImage())
        assertTrue(png.isImage())
        assertTrue(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0).isImage())
        assertFalse(html.isImage())
        assertFalse(ByteArray(0).isImage())
    }
}
