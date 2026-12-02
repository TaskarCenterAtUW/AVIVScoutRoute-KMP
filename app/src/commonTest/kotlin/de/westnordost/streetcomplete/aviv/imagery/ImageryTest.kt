package de.westnordost.streetcomplete.aviv.imagery

import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetails
import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageryTest {

    private fun details(imageryListDef: String) = WorkspaceDetails(
        id = 1,
        title = "Test",
        imageryListDef = Json.parseToJsonElement(imageryListDef),
    )

    // as in the PROD workspaces 549 and 75 (polygon shortened)
    private val esri = """{
        "attribution": {"required": true, "text": "© OpenStreetMap contributors", "url": "https://www.openstreetmap.org/copyright"},
        "description": "OpenStreetMap Standard",
        "extent": {"max_zoom": 19, "polygon": [[[-123.0, 47.0], [-121.0, 47.0], [-121.0, 48.0], [-123.0, 48.0], [-123.0, 47.0]]]},
        "icon": "https://www.openstreetmap.org/assets/osm_logo.svg",
        "id": "EsriWorldImageryClarity",
        "name": "Esri World Imagery (Clarity) Beta",
        "type": "xyz",
        "url": "https://clarity.maptiles.arcgis.com/arcgis/rest/services/World_Imagery/MapServer/tile/{zoom}/{y}/{x}",
        "someFieldAddedLater": 1
    }"""

    private fun imagery(url: String, type: String? = "xyz") = Imagery(id = "a", name = "A", url = url, type = type)

    @Test fun `parses the workspace's imagery list`() {
        val list = details("[$esri]").parseImageryList()!!
        assertEquals(1, list.size)
        val imagery = list.single()
        assertEquals("EsriWorldImageryClarity", imagery.id)
        assertEquals(19, imagery.extent?.maxZoom)
        assertEquals("© OpenStreetMap contributors", imagery.attribution?.text)
    }

    @Test fun `no imagery list is an empty list`() {
        assertEquals(emptyList(), WorkspaceDetails(id = 1, title = "Test").parseImageryList())
        assertEquals(emptyList(), details("null").parseImageryList())
    }

    @Test fun `an unreadable imagery list is null`() {
        assertNull(details("""{"not": "a list"}""").parseImageryList())
        assertNull(details("""[{"id": "only an id"}]""").parseImageryList())
    }

    @Test fun `only imagery whose extent covers the position is available`() {
        val list = details("[$esri]").parseImageryList()!!
        assertEquals(list, list.availableAt(LatLon(47.6, -122.3))) // Seattle
        assertEquals(emptyList(), list.availableAt(LatLon(17.46, 78.36))) // Kondapur
    }

    @Test fun `imagery without extent is available everywhere, unsupported imagery nowhere`() {
        val everywhere = imagery("https://a.example/{z}/{x}/{y}.png")
        val bing = imagery("https://bing.example/{quadkey}", type = "bing")
        assertEquals(listOf(everywhere), listOf(everywhere, bing).availableAt(LatLon(0.0, 0.0)))
    }

    @Test fun `xyz url with zoom placeholder`() {
        val tileSet = details("[$esri]").parseImageryList()!!.single().toTileSet()!!
        assertEquals(
            listOf("https://clarity.maptiles.arcgis.com/arcgis/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"),
            tileSet.tiles
        )
        assertEquals(false, tileSet.isTms)
        assertEquals(256, tileSet.tileSize)
    }

    @Test fun `tms url with switch and flipped y`() {
        val tileSet = imagery("https://{switch:a, b,c}.tiles.example/{zoom}/{x}/{-y}.jpg", type = "tms").toTileSet()!!
        assertEquals(
            listOf(
                "https://a.tiles.example/{z}/{x}/{y}.jpg",
                "https://b.tiles.example/{z}/{x}/{y}.jpg",
                "https://c.tiles.example/{z}/{x}/{y}.jpg",
            ),
            tileSet.tiles
        )
        assertTrue(tileSet.isTms)
    }

    @Test fun `wms url in web mercator`() {
        val tileSet = imagery(
            "https://wms.example/?SERVICE=WMS&CRS={proj}&BBOX={bbox}&WIDTH={width}&HEIGHT={height}",
            type = "wms"
        ).toTileSet()!!
        assertEquals(
            listOf("https://wms.example/?SERVICE=WMS&CRS=EPSG:3857&BBOX={bbox-epsg-3857}&WIDTH=256&HEIGHT=256"),
            tileSet.tiles
        )
    }

    @Test fun `unsupported urls`() {
        assertNull(imagery("https://bing.example/{quadkey}", type = "bing").toTileSet())
        assertNull(imagery("https://a.example/tiles.png").toTileSet())
        assertNull(imagery("file:///{z}/{x}/{y}.png").toTileSet())
        assertNull(imagery("https://wms.example/?CRS=EPSG:4326&BBOX={bbox}", type = "wms").toTileSet())
    }

    @Test fun `attribution html`() {
        assertEquals(
            "<a href='https://www.openstreetmap.org/copyright'>© OpenStreetMap contributors</a>",
            details("[$esri]").parseImageryList()!!.single().attributionHtml()
        )
        assertEquals(
            "a &lt;b&gt; &amp; c",
            imagery("https://a/{z}/{x}/{y}").copy(attribution = ImageryAttribution(text = "a <b> & c")).attributionHtml()
        )
        assertNull(imagery("https://a/{z}/{x}/{y}").attributionHtml())
    }

    @Test fun `selection is in memory`() {
        val controller = SelectedImageryController()
        assertNull(controller.selected.value)
        val a = imagery("https://a/{z}/{x}/{y}")
        controller.select(a)
        assertEquals(a, controller.selected.value)
        controller.select(null)
        assertNull(controller.selected.value)
    }
}
