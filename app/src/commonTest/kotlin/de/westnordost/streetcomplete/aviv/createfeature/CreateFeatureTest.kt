package de.westnordost.streetcomplete.aviv.createfeature

import com.russhwolf.settings.Settings
import de.westnordost.streetcomplete.aviv.longform.CustomIcon
import de.westnordost.streetcomplete.aviv.longform.FeaturePreset
import de.westnordost.streetcomplete.aviv.longform.LongFormResponse
import de.westnordost.streetcomplete.aviv.longform.longFormJson
import de.westnordost.streetcomplete.aviv.photos.CapturedPhoto
import de.westnordost.streetcomplete.aviv.photos.PanoramaxApiClient
import de.westnordost.streetcomplete.aviv.photos.PendingPhotoUploader
import de.westnordost.streetcomplete.aviv.photos.parsePendingPhotoTagValue
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementEditsDao
import de.westnordost.streetcomplete.data.osm.edits.create.CreateNodeAction
import de.westnordost.streetcomplete.data.osm.geometry.ElementPointGeometry
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.preset_fas_dumpster
import de.westnordost.streetcomplete.resources.preset_temaki_bench
import dev.mokkery.answering.returns
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.mock
import de.westnordost.streetcomplete.data.osm.mapdata.ElementIdUpdate
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataUpdates
import io.ktor.client.request.HttpRequestData
import io.ktor.http.content.TextContent
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CreateFeatureTest {

    private val bench = FeaturePreset("Bench", "preset_temaki_bench", mapOf("amenity" to "bench"))

    @Test fun `feature presets are read from the long form`() {
        val longForm = longFormJson.decodeFromString<LongFormResponse>("""{
            "version": "3.2.0",
            "elements": [],
            "feature-presets": [
              {"name": "Trash Can", "icon": "preset_fas_dumpster", "tags": {"amenity": "waste_basket"}},
              {"name": "Solar Panel", "icon": "solar_panel", "tags": {"ext:power": "generator"}}
            ],
            "custom-icons": [{"name": "solar_panel", "url": "https://pinhead.ink/v25/bolt.svg", "type": "feature-preset"}]
        }""")
        assertEquals(
            listOf(
                FeaturePreset("Trash Can", "preset_fas_dumpster", mapOf("amenity" to "waste_basket")),
                FeaturePreset("Solar Panel", "solar_panel", mapOf("ext:power" to "generator")),
            ),
            longForm.featurePresets
        )
        assertEquals("https://pinhead.ink/v25/bolt.svg", longForm.customIcons.presetIconUrl("solar_panel"))
    }

    @Test fun `tags of a new feature`() {
        assertEquals(mapOf("amenity" to "bench"), bench.toNewNodeTags("  ", emptyList()))
        assertEquals(mapOf("amenity" to "bench", "ext:notes" to "broken"), bench.toNewNodeTags(" broken ", emptyList()))

        val tags = bench.toNewNodeTags("", listOf(CapturedPhoto("a.jpg", 90f, 1L), CapturedPhoto("b.jpg")))
        assertEquals(setOf("amenity", "ext:image_url1", "ext:image_url2"), tags.keys)
        val first = parsePendingPhotoTagValue(tags.getValue("ext:image_url1"))!!
        assertEquals(CapturedPhoto("a.jpg", 90f, 1L), first.photo)
        assertEquals("Bench", first.featureType)
        assertEquals("b.jpg", parsePendingPhotoTagValue(tags.getValue("ext:image_url2"))!!.photo.fileName)
    }

    @Test fun `preset icons`() {
        assertEquals(Res.drawable.preset_temaki_bench, presetIconDrawable("preset_temaki_bench"))
        assertEquals(Res.drawable.preset_temaki_bench, presetIconDrawable("temaki-bench"))
        assertEquals(Res.drawable.preset_fas_dumpster, presetIconDrawable("preset_fas_dumpster"))
        assertNull(presetIconDrawable("streetlight"))
        assertNull(presetIconDrawable(null))

        val icons = listOf(
            CustomIcon("streetlight", "https://x/lamp.svg", "feature-preset"),
            CustomIcon("streetlight", "https://x/quest-lamp.svg", "quest"),
        )
        assertEquals("https://x/lamp.svg", icons.presetIconUrl("streetlight"))
        assertNull(icons.presetIconUrl("bench"))
    }

    @Test fun `edit type is registered by name`() {
        assertEquals(AddFeaturePreset, AvivEditTypeRegistry().single { it.name == "AddFeaturePreset" })
    }

    /* ----------------------------- photos of a new feature upload ----------------------------- */

    private val dir = Path(SystemTemporaryDirectory, "aviv_create_feature_test_" + Random.nextLong().toULong())

    @AfterTest fun tearDown() {
        if (SystemFileSystem.exists(dir)) {
            SystemFileSystem.list(dir).forEach { SystemFileSystem.delete(it) }
            SystemFileSystem.delete(dir)
        }
    }

    @Test fun `photos of a new feature are uploaded and replaced by their URLs`(): Unit = runBlocking {
        SystemFileSystem.createDirectories(dir)
        for (name in listOf("a.jpg", "b.jpg")) {
            SystemFileSystem.sink(Path(dir, name)).buffered().use { it.writeString("jpeg $name") }
        }
        val requests = mutableListOf<String>()
        var pictureNo = 0
        val panoramax = PanoramaxApiClient(
            HttpClient(MockEngine { request ->
                val path = request.url.encodedPath
                requests += "${request.method.value} $path"
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                when {
                    path.endsWith("/upload_sets") -> respond("""{"id":"set1"}""", HttpStatusCode.OK, json)
                    path.endsWith("/files") -> respond("""{"picture_id":"pic${++pictureNo}"}""", HttpStatusCode.Accepted, json)
                    path.endsWith("/complete") -> respond("{}", HttpStatusCode.OK, json)
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }),
            CurrentWorkspaceStore(mock<Settings> { every { getStringOrNull(any()) } returns "DEV:1765" }),
        )
        val dao = mock<ElementEditsDao> { every { put(any()) } returns Unit }
        val uploader = PendingPhotoUploader(panoramax, dao, SystemFileSystem, dir)

        val position = LatLon(17.45, 78.36)
        val tags = bench.toNewNodeTags("broken", listOf(CapturedPhoto("a.jpg"), CapturedPhoto("b.jpg")))
        val edit = ElementEdit(1, AddFeaturePreset, ElementPointGeometry(position), "survey", 1000L, false, CreateNodeAction(position, tags), true)

        val uploaded = uploader.uploadPendingPhoto(edit)
        val newTags = (uploaded.action as CreateNodeAction).tags

        assertEquals("bench", newTags["amenity"])
        assertEquals("broken", newTags["ext:notes"])
        assertTrue(newTags.getValue("ext:image_url1").endsWith("api/pictures/pic1/hd.jpg"))
        assertTrue(newTags.getValue("ext:image_url2").endsWith("api/pictures/pic2/hd.jpg"))
        assertEquals(1, requests.count { it.endsWith("/upload_sets") }) // one upload set for both
        assertFalse(SystemFileSystem.exists(Path(dir, "a.jpg")))
        assertFalse(SystemFileSystem.exists(Path(dir, "b.jpg")))
    }

    @Test fun `missing photo files are left out`(): Unit = runBlocking {
        val panoramax = PanoramaxApiClient(HttpClient(MockEngine { error("no request expected") }), CurrentWorkspaceStore(mock<Settings>()))
        val uploader = PendingPhotoUploader(panoramax, mock<ElementEditsDao> { every { put(any()) } returns Unit }, SystemFileSystem, dir)
        val position = LatLon(17.45, 78.36)
        val tags = bench.toNewNodeTags("", listOf(CapturedPhoto("gone.jpg")))
        val edit = ElementEdit(1, AddFeaturePreset, ElementPointGeometry(position), "survey", 1000L, false, CreateNodeAction(position, tags), true)

        assertEquals(mapOf("amenity" to "bench"), (uploader.uploadPendingPhoto(edit).action as CreateNodeAction).tags)
    }

    @Test fun `the id of an uploaded new node is added to its photos`(): Unit = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val panoramax = PanoramaxApiClient(
            HttpClient(MockEngine { request ->
                requests += request
                respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }),
            CurrentWorkspaceStore(mock<Settings> { every { getStringOrNull(any()) } returns "DEV:1765" }),
        )
        val uploader = PendingPhotoUploader(panoramax, mock<ElementEditsDao>(), SystemFileSystem, dir)
        val base = de.westnordost.streetcomplete.aviv.workspace.Environment.DEV.panoramaxBaseUrl
        val position = LatLon(17.45, 78.36)
        val tags = mapOf(
            "amenity" to "bench",
            "ext:image_url1" to "${base}api/pictures/pic1/hd.jpg",
            "ext:image_url2" to "https://elsewhere.example/api/pictures/x/hd.jpg",
        )
        val edit = ElementEdit(1, AddFeaturePreset, ElementPointGeometry(position), "survey", 1000L, true, CreateNodeAction(position, tags), true)

        uploader.onUploaded(edit, MapDataUpdates(idUpdates = listOf(ElementIdUpdate(ElementType.NODE, -1, 30))))

        val request = requests.single()
        assertEquals("PATCH", request.method.value)
        assertTrue(request.url.toString().endsWith("api/pictures/pic1"))
        assertEquals("""{"semantics":[{"key":"element_id","value":"node/30"}]}""", (request.body as TextContent).text)
    }

    @Test fun `a failure to add the node id is not an error`(): Unit = runBlocking {
        val panoramax = PanoramaxApiClient(
            HttpClient(MockEngine { respond("down", HttpStatusCode.InternalServerError) }),
            CurrentWorkspaceStore(mock<Settings> { every { getStringOrNull(any()) } returns "DEV:1765" }),
        )
        val uploader = PendingPhotoUploader(panoramax, mock<ElementEditsDao>(), SystemFileSystem, dir)
        val base = de.westnordost.streetcomplete.aviv.workspace.Environment.DEV.panoramaxBaseUrl
        val position = LatLon(17.45, 78.36)
        val tags = mapOf("amenity" to "bench", "ext:image_url1" to "${base}api/pictures/pic1/hd.jpg")
        val edit = ElementEdit(1, AddFeaturePreset, ElementPointGeometry(position), "survey", 1000L, true, CreateNodeAction(position, tags), true)

        uploader.onUploaded(edit, MapDataUpdates(idUpdates = listOf(ElementIdUpdate(ElementType.NODE, -1, 30))))
    }

    @Test fun `preset of a new feature's tags`() {
        val lamp = FeaturePreset("Streetlight", "streetlight", mapOf("highway" to "street_lamp"))
        val solarLamp = FeaturePreset("Solar light", null, mapOf("highway" to "street_lamp", "ext:power" to "solar"))
        val presets = listOf(bench, lamp, solarLamp)
        assertEquals(bench, presets.findPresetFor(mapOf("amenity" to "bench", "ext:notes" to "x", "ext:image_url1" to "u")))
        assertEquals(lamp, presets.findPresetFor(mapOf("highway" to "street_lamp")))
        assertEquals(solarLamp, presets.findPresetFor(mapOf("highway" to "street_lamp", "ext:power" to "solar")))
        assertNull(presets.findPresetFor(mapOf("amenity" to "waste_basket")))
    }
}
