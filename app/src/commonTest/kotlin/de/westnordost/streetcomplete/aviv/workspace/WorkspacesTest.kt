package de.westnordost.streetcomplete.aviv.workspace

import de.westnordost.streetcomplete.aviv.auth.TdeiSession
import de.westnordost.streetcomplete.aviv.auth.TdeiAuthException
import de.westnordost.streetcomplete.aviv.longFormQuestTypeRegistry
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.io.IOException
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import dev.mokkery.answering.calls
import dev.mokkery.mock
import dev.mokkery.matcher.any
import dev.mokkery.every
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/* No request leaves the test: every HttpClient here runs on a MockEngine. */

private val ENV = Environment.DEV

private fun element(type: String?, query: String? = "ways with highway = footway") = """
    {"element_type":${type?.let { "\"$it\"" } ?: "null"},"quest_query":${query?.let { "\"$it\"" } ?: "null"},
     "quests":[{"quest_id":1,"quest_type":"TextEntry","quest_tag":"note","quest_title":"Note?"}]}
""".trimIndent()

private fun details(longForm: String?) =
    """{"id":42,"title":"Seattle sidewalks","createdAt":"x","unknownField":1,"overrideConflicts":true,
       "longFormQuestDef":${longForm ?: "null"}}"""

class WorkspacesApiTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun api(status: HttpStatusCode = HttpStatusCode.OK, body: String = "[]") =
        WorkspacesApi(HttpClient(MockEngine { request ->
            requests += request
            if (status == HttpStatusCode.OK) respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
            else respondError(status)
        }))

    @Test fun `my workspaces`() = runBlocking {
        val list = api(body = """[{"id":1,"title":"A","type":"osw","extra":"x"},{"id":2,"title":"B"}]""")
            .getMyWorkspaces(ENV, 47.5, -122.3)
        assertEquals(listOf(1L, 2L), list.map { it.id })
        val url = requests.single().url
        assertEquals(ENV.workspaceBaseUrl + "/mine", url.toString().substringBefore('?'))
        assertEquals("47.5", url.parameters["lat"])
        assertEquals("-122.3", url.parameters["lon"])
        assertEquals("20000", url.parameters["radius"])
        assertEquals("true", url.parameters["gig_only"])
    }

    @Test fun `user project groups`() = runBlocking {
        val groups = api(body = """[{"tdei_project_group_id":"g1","project_group_name":"Group 1","roles":["member"],"x":1}]""")
            .getUserProjectGroups(ENV, "user-1")
        assertEquals(listOf(UserProjectGroup("g1", "Group 1", listOf("member"))), groups)
        val url = requests.single().url
        assertEquals(ENV.tdeiBaseUrl + "/project-group-roles/user-1", url.toString().substringBefore('?'))
        assertEquals("100", url.parameters["page_size"])
        assertEquals("1", url.parameters["page_no"])
    }

    @Test fun `workspace details returns the body to store`() = runBlocking {
        val body = details("[" + element("Sidewalks") + "]")
        val (parsed, raw) = api(body = body).getWorkspaceDetails(ENV, 42)
        assertEquals(42, parsed.id)
        assertEquals(true, parsed.overrideConflicts)
        assertEquals(body, raw)
        assertEquals(ENV.workspaceBaseUrl + "/42", requests.single().url.toString())
    }

    @Test fun failures(): Unit = runBlocking {
        assertFailsWith<TdeiAuthException.HttpError> { api(HttpStatusCode.NotFound).getWorkspaceDetails(ENV, 1) }
        assertFailsWith<TdeiAuthException.Unavailable> { api(HttpStatusCode.BadGateway).getMyWorkspaces(ENV, 0.0, 0.0) }
        assertFailsWith<TdeiAuthException.UnexpectedResponse> { api(body = "{}").getMyWorkspaces(ENV, 0.0, 0.0) }
        assertFailsWith<TdeiAuthException.UnexpectedResponse> { api(body = """{"id":1}""").getWorkspaceDetails(ENV, 1) }
        assertFailsWith<TdeiAuthException.NoConnection> {
            WorkspacesApi(HttpClient(MockEngine { throw IOException("offline") })).getMyWorkspaces(ENV, 0.0, 0.0)
        }
    }
}

class WorkspaceLongFormTest {
    @Test fun `current shape`() {
        val longForm = parseWorkspaceDetails(details("""
            {"version":"3.2.0","recency_period":30,"elements":[${element("Sidewalks")}],
             "custom-icons":[{"name":"x","url":"https://example.org/x.svg","type":"quest"}]}
        """)).parseLongForm()!!
        assertEquals(30, longForm.recencyPeriodInDays)
        assertEquals(listOf("Sidewalks"), longForm.elements.map { it.elementType })
        assertEquals(1, longForm.customIcons.size)
    }

    @Test fun `old shape is just the elements with 90 days recency`() {
        val longForm = parseWorkspaceDetails(details("[" + element("Sidewalks") + "]")).parseLongForm()!!
        assertEquals(90, longForm.recencyPeriodInDays)
        assertEquals(listOf("Sidewalks"), longForm.elements.map { it.elementType })
    }

    @Test fun `no long form`() {
        assertNull(parseWorkspaceDetails(details(null)).parseLongForm())
        assertNull(parseWorkspaceDetails(details("[]")).parseLongForm())
        assertNull(parseWorkspaceDetails(details("""{"version":"3.2.0","elements":[]}""")).parseLongForm())
    }

    @Test fun `invalid long form`() {
        assertFailsWith<TdeiAuthException.UnexpectedResponse> {
            parseWorkspaceDetails(details("\"just a string\"")).parseLongForm()
        }
        assertFailsWith<TdeiAuthException.UnexpectedResponse> {
            parseWorkspaceDetails(details("""{"elements":[]}""")).parseLongForm() // no version
        }
    }

    @Test fun `registry skips broken element types`() {
        val longForm = parseWorkspaceDetails(details("[" + listOf(
            element("Sidewalks"),
            element("Sidewalks"), // duplicate
            element(null), // no name
            element("Kerbs", query = null), // no query
            element("Crossings", query = "this is not a query"),
            element("Kerbs"),
        ).joinToString(",") + "]")).parseLongForm()
        val registry = longFormQuestTypeRegistry(longForm)
        assertEquals(listOf("Sidewalks", "Kerbs"), registry.map { it.name })
        assertEquals(listOf(1, 2), registry.map { registry.getOrdinalOf(it) })
    }

    @Test fun `empty registry without long form`() {
        assertEquals(0, longFormQuestTypeRegistry(null).size)
    }
}

class WorkspaceDetailsStoreTest {
    private val dir = Path(SystemTemporaryDirectory, "aviv_workspaces_test_" + Random.nextLong().toULong())
    private val store = WorkspaceDetailsStore(SystemFileSystem, dir)

    @AfterTest fun deleteDir() {
        if (SystemFileSystem.exists(dir)) {
            SystemFileSystem.list(dir).forEach { SystemFileSystem.delete(it) }
            SystemFileSystem.delete(dir)
        }
    }

    @Test fun `stores per workspace`() {
        val ws1 = WorkspaceRef(Environment.DEV, 42)
        val ws2 = WorkspaceRef(Environment.PROD, 42)
        assertNull(store.get(ws1))
        store.put(ws1, details("[" + element("Sidewalks") + "]"))
        assertEquals("Seattle sidewalks", store.get(ws1)?.title)
        assertNull(store.get(ws2))
    }

    @Test fun `put says whether the long form changed`() {
        val ws = WorkspaceRef(Environment.DEV, 7)
        val sidewalks = details("[" + element("Sidewalks") + "]")
        assertTrue(store.put(ws, sidewalks)) // nothing stored before
        assertFalse(store.put(ws, sidewalks))
        // other details, same long form
        assertFalse(store.put(ws, sidewalks.replace("Seattle sidewalks", "Renamed")))
        assertTrue(store.put(ws, details("[" + element("Crossings") + "]")))
    }

    @Test fun `other details are stored also when the long form did not change`() {
        val ws = WorkspaceRef(Environment.DEV, 8)
        val sidewalks = details("[" + element("Sidewalks") + "]")
        store.put(ws, sidewalks)
        assertEquals(true, store.get(ws)?.overrideConflicts)
        val changesBefore = store.changes.value

        assertFalse(store.put(ws, sidewalks.replace("\"overrideConflicts\":true", "\"overrideConflicts\":false")))

        assertEquals(false, store.get(ws)?.overrideConflicts)
        assertEquals(changesBefore + 1, store.changes.value)
    }

    @Test fun `long form changed flag is per workspace and read once`() {
        val settings = fakeSettings()
        val workspaceStore = CurrentWorkspaceStore(settings)
        val switcher = WorkspaceSwitcher(workspaceStore) {}
        val ws1 = WorkspaceRef(Environment.DEV, 1)
        val ws2 = WorkspaceRef(Environment.DEV, 2)
        switcher.switchTo(ws1, "ann")
        switcher.onLongFormChanged(ws2)
        assertFalse(workspaceStore.consumeLongFormChanged())
        switcher.switchTo(ws2, "ann")
        assertTrue(workspaceStore.consumeLongFormChanged())
        assertFalse(workspaceStore.consumeLongFormChanged())
        // bob's quests are in another database
        switcher.switchTo(ws2, "bob")
        assertTrue(workspaceStore.consumeLongFormChanged())
        assertFalse(workspaceStore.consumeLongFormChanged())
        // and again when it changes once more
        switcher.onLongFormChanged(ws2)
        assertTrue(workspaceStore.consumeLongFormChanged())
    }

    @Test fun `each user has an own database and photo folder`() {
        val store = CurrentWorkspaceStore(fakeSettings())
        val ws = WorkspaceRef(Environment.DEV, 1)
        store.set(ws, "ann")
        assertEquals("aviv_ws_dev_1.db", store.databaseName)
        assertEquals("ws_dev_1", store.photosFolderName)
        store.set(ws, "b/ob")
        assertEquals("aviv_ws_dev_1_u_b_ob.db", store.databaseName)
        assertEquals("ws_dev_1_u_b_ob", store.photosFolderName)
        // the first user stays the first, also in workspaces that bob opened first
        store.set(WorkspaceRef(Environment.DEV, 2), "b/ob")
        assertEquals("aviv_ws_dev_2_u_b_ob.db", store.databaseName)
        store.set(ws, "ann")
        assertEquals("aviv_ws_dev_1.db", store.databaseName)
        store.clear()
        assertEquals("aviv_no_workspace.db", store.databaseName)
        assertNull(store.currentUserId)
    }

    @Test fun `data of before there were databases per user is the logged in user's`() {
        val settings = fakeSettings()
        settings.putString("aviv.current_workspace", "DEV:1") // as the previous version stored it
        val ann = TdeiSession(Environment.DEV, "a", "r", 1, 1, "ann", null, "ann@example.org")
        val bob = ann.copy(userId = "bob")

        val store = CurrentWorkspaceStore(settings)
        assertFalse(store.isOpenFor(ann))
        store.onStart(null)
        assertNull(store.currentUserId)
        store.onStart(ann)
        assertTrue(store.isOpenFor(ann))
        assertEquals("aviv_ws_dev_1.db", store.databaseName)

        store.onStart(bob) // must not take it over
        assertFalse(store.isOpenFor(bob))
        assertFalse(store.isOpenFor(ann.copy(environment = Environment.PROD)))
        assertTrue(store.isOpenFor(ann))
    }

    @Test fun `reopen restarts also with the same workspace`() {
        var restarts = 0
        val workspaceStore = CurrentWorkspaceStore(fakeSettings())
        val switcher = WorkspaceSwitcher(workspaceStore) { restarts++ }
        val ws = WorkspaceRef(Environment.DEV, 1)
        switcher.switchTo(ws, "ann")
        switcher.switchTo(ws, "ann")
        assertEquals(1, restarts)
        workspaceStore.consumeJustOpened()
        switcher.reopen()
        assertEquals(2, restarts)
        assertTrue(workspaceStore.consumeJustOpened())
    }

    @Test fun `unreadable file counts as missing`() {
        val ws = WorkspaceRef(Environment.DEV, 1)
        store.put(ws, "not json")
        assertNull(store.get(ws))
    }
}

/** a Settings in memory, enough for CurrentWorkspaceStore */
private fun fakeSettings(): com.russhwolf.settings.Settings {
    val values = HashMap<String, Any>()
    val settings = mock<com.russhwolf.settings.Settings>()
    every { settings.getStringOrNull(any()) } calls { (k: String) -> values[k] as String? }
    every { settings.putString(any(), any()) } calls { (k: String, v: String) -> values[k] = v }
    every { settings.getBoolean(any(), any()) } calls { (k: String, d: Boolean) -> values[k] as Boolean? ?: d }
    every { settings.putBoolean(any(), any()) } calls { (k: String, v: Boolean) -> values[k] = v }
    every { settings.remove(any()) } calls { (k: String) -> values.remove(k); Unit }
    return settings
}
