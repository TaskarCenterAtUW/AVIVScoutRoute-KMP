package de.westnordost.streetcomplete.aviv.auth

import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceRef
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/* No request leaves the test: every HttpClient here runs on a MockEngine. */
class TdeiHttpAuthTest {
    private val env = Environment.DEV
    private val osmUrl = env.osmUrl + "map?bbox=1,2,3,4"

    private class Store(override var session: TdeiSession?) : TdeiSessionStore

    private fun session(access: String = "access0") =
        TdeiSession(env, access, "refresh0", Long.MAX_VALUE, Long.MAX_VALUE, "u", "ann", "ann@example.org")

    private val refreshResponse =
        """{"access_token":"access1","expires_in":300,"refresh_expires_in":1800,"refresh_token":"refresh1"}"""

    private class Setup(
        session: TdeiSession?,
        workspace: WorkspaceRef?,
        refreshStatus: HttpStatusCode,
        refreshBody: String,
        val respondTo: (HttpRequestData) -> HttpStatusCode,
    ) {
        val requests = mutableListOf<HttpRequestData>()
        val store = Store(session)
        private val authClient = HttpClient(MockEngine {
            if (refreshStatus == HttpStatusCode.OK) {
                respond(refreshBody, refreshStatus, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                respondError(refreshStatus)
            }
        })
        val login = TdeiLoginController(store, TdeiAuthApi(authClient, retryInitialDelayMillis = 1), now = { 0 })
        val client = HttpClient(MockEngine { request ->
            requests += request
            val status = respondTo(request)
            if (status == HttpStatusCode.OK) respond("ok") else respondError(status)
        }) {
            install(io.ktor.client.plugins.compression.ContentEncoding) { gzip(); identity() } // like upstream's client
            installTdeiAuth(login) { workspace }
        }
    }

    private fun setup(
        session: TdeiSession? = session(),
        workspace: WorkspaceRef? = WorkspaceRef(Environment.DEV, 42),
        refreshStatus: HttpStatusCode = HttpStatusCode.OK,
        respondTo: (HttpRequestData) -> HttpStatusCode = { HttpStatusCode.OK },
    ) = Setup(session, workspace, refreshStatus, refreshResponse, respondTo)

    @Test fun `adds token and workspace header to requests to the OSM proxy`() = runBlocking {
        val s = setup()
        s.client.get(osmUrl)
        val request = s.requests.single()
        assertEquals("Bearer access0", request.headers[HttpHeaders.Authorization])
        assertEquals("42", request.headers[X_WORKSPACE])
    }

    @Test fun `a request is not repeated as another user`() = runBlocking {
        lateinit var s: Setup
        s = setup(respondTo = {
            s.store.session = session(access = "other").copy(userId = "u2") // switched meanwhile
            HttpStatusCode.Unauthorized
        })
        s.client.get(osmUrl)
        assertEquals("Bearer access0", s.requests.single().headers[HttpHeaders.Authorization])
    }

    @Test fun `when another account takes over then nothing is sent to TDEI any more`() = runBlocking {
        val s = setup()
        s.login.retire()
        s.store.session = session(access = "other").copy(userId = "u2")
        assertFailsWith<CancellationException> { s.client.get(osmUrl) }
        assertFailsWith<CancellationException> { s.client.get(Environment.PROD.osmUrl) }
        assertTrue(s.requests.isEmpty())
        s.client.get("https://example.org/x") // others are not affected
        assertNull(s.requests.single().headers[HttpHeaders.Authorization])
    }

    @Test fun `a request that is running when another account takes over is not repeated`() = runBlocking {
        lateinit var s: Setup
        s = setup(respondTo = {
            s.login.retire()
            HttpStatusCode.Unauthorized
        })
        assertFailsWith<CancellationException> { s.client.get(osmUrl) }
        assertEquals("Bearer access0", s.requests.single().headers[HttpHeaders.Authorization])
        assertEquals("access0", s.store.session?.accessToken)
    }

    @Test fun `only gzip as accepted encoding for TDEI hosts`() = runBlocking {
        val s = setup()
        s.client.get(osmUrl)
        s.client.get("https://example.org/x")
        assertEquals("gzip", s.requests[0].headers[HttpHeaders.AcceptEncoding])
        assertEquals("gzip,identity", s.requests[1].headers[HttpHeaders.AcceptEncoding])
    }

    @Test fun `adds token but no workspace header to other TDEI hosts`() = runBlocking {
        val s = setup()
        s.client.get(env.workspaceBaseUrl + "/mine")
        s.client.get(env.tdeiBaseUrl + "/project-group-roles/u")
        for (request in s.requests) {
            assertEquals("Bearer access0", request.headers[HttpHeaders.Authorization])
            assertNull(request.headers[X_WORKSPACE])
        }
    }

    @Test fun `never sends the token to other hosts`() = runBlocking {
        val s = setup()
        s.client.get("https://api.openstreetmap.org/api/0.6/map?bbox=1,2,3,4")
        s.client.get("https://example.org/avatar.png")
        s.client.get(Environment.PROD.tdeiBaseUrl + "/user-profile") // another environment
        for (request in s.requests) {
            assertNull(request.headers[HttpHeaders.Authorization])
            assertNull(request.headers[X_WORKSPACE])
        }
    }

    @Test fun `no workspace header for a workspace of another environment`() = runBlocking {
        val s = setup(workspace = WorkspaceRef(Environment.PROD, 42))
        s.client.get(osmUrl)
        assertNull(s.requests.single().headers[X_WORKSPACE])
    }

    @Test fun `nothing added when logged out`() = runBlocking {
        val s = setup(session = null)
        s.client.get(osmUrl)
        assertNull(s.requests.single().headers[HttpHeaders.Authorization])
    }

    @Test fun `on 401 refreshes and repeats the request with the new token`() = runBlocking {
        val s = setup(respondTo = {
            if (it.headers[HttpHeaders.Authorization] == "Bearer access0") HttpStatusCode.Unauthorized else HttpStatusCode.OK
        })
        val response = s.client.get(osmUrl) { expectSuccess = true }
        assertEquals("ok", response.bodyAsText())
        assertEquals(listOf("Bearer access0", "Bearer access1"), s.requests.map { it.headers[HttpHeaders.Authorization] })
        assertEquals("42", s.requests.last().headers[X_WORKSPACE])
        assertEquals("access1", s.store.session?.accessToken)
    }

    @Test fun `on 401 with a failing refresh ends the session`() = runBlocking {
        val s = setup(refreshStatus = HttpStatusCode.ServiceUnavailable, respondTo = { HttpStatusCode.Unauthorized })
        assertFailsWith<ClientRequestException> { s.client.get(osmUrl) { expectSuccess = true } }
        assertEquals(1, s.requests.size)
        assertNull(s.store.session)
        assertEquals(1, s.login.sessionExpired.replayCache.size)
    }
}
