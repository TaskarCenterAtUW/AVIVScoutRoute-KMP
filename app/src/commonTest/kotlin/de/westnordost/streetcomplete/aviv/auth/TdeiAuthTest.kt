package de.westnordost.streetcomplete.aviv.auth

import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.data.user.UserLoginSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.runBlocking
import kotlinx.io.IOException
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/* No request leaves the test: every HttpClient here runs on a MockEngine. */

private val ENV = Environment.DEV
private const val NOW = 1_000_000L

private fun jwt(email: String): String {
    val payload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        .encode("""{"email":"$email","sub":"x"}""".encodeToByteArray())
    return "eyJhbGciOiJIUzI1NiJ9.$payload.signature"
}

private fun tokensJson(access: String = jwt("ann@example.org"), refresh: String = "refresh1") =
    """{"access_token":"$access","expires_in":300,"refresh_expires_in":1800,"refresh_token":"$refresh","other":1}"""

private const val PROFILE_JSON = """{"id":"user-1","username":"ann","email":"ann@example.org","extra":true}"""

private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK): HttpResponseData =
    respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

private class Server(val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
    val requests = mutableListOf<HttpRequestData>()
    val client = HttpClient(MockEngine { request -> requests += request; handler(request) })
    val api = TdeiAuthApi(client, retryInitialDelayMillis = 1)
    fun count(path: String) = requests.count { it.url.encodedPath.endsWith(path) }
}

private class MemoryStore(override var session: TdeiSession? = null) : TdeiSessionStore

private fun session(access: String = "access0", refresh: String = "refresh0", refreshExpiresAt: Long = NOW + 10_000) =
    TdeiSession(ENV, access, refresh, NOW + 1000, refreshExpiresAt, "user-1", "ann", "ann@example.org")

class TdeiAuthApiTest {

    @Test fun `authenticate sends trimmed credentials and parses tokens`() = runBlocking {
        val server = Server { json(tokensJson()) }
        val tokens = server.api.authenticate(ENV, " ann@example.org ", " secret ")
        assertEquals("refresh1", tokens.refreshToken)
        assertEquals(300, tokens.expiresInSeconds)
        val request = server.requests.single()
        assertEquals(ENV.tdeiBaseUrl + "/authenticate", request.url.toString())
        val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        assertEquals("""{"username":"ann@example.org","password":"secret"}""", body)
    }

    @Test fun `authenticate with wrong credentials`() = runBlocking {
        for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            val server = Server { respondError(status) }
            assertFailsWith<TdeiAuthException.InvalidCredentials> { server.api.authenticate(ENV, "a", "b") }
        }
    }

    @Test fun `authenticate failures`(): Unit = runBlocking {
        assertFailsWith<TdeiAuthException.Unavailable> {
            Server { respondError(HttpStatusCode.ServiceUnavailable) }.api.authenticate(ENV, "a", "b")
        }
        assertFailsWith<TdeiAuthException.NoConnection> {
            Server { throw IOException("offline") }.api.authenticate(ENV, "a", "b")
        }
        assertFailsWith<TdeiAuthException.UnexpectedResponse> {
            Server { json("<html>maintenance</html>") }.api.authenticate(ENV, "a", "b")
        }
    }

    @Test fun `refresh sends the refresh token header and no authorization`() = runBlocking {
        val server = Server { json(tokensJson(refresh = "refresh2")) }
        assertEquals("refresh2", server.api.refresh(ENV, "refresh1").refreshToken)
        val request = server.requests.single()
        assertEquals(ENV.tdeiBaseUrl + "/refresh-token", request.url.toString())
        assertEquals("refresh1", request.headers["refresh_token"])
        assertNull(request.headers[HttpHeaders.Authorization])
    }

    @Test fun `refresh with a client sends both in the body`() = runBlocking {
        val server = Server { json(tokensJson(refresh = "refresh2")) }
        assertEquals("refresh2", server.api.refresh(ENV, "refresh1", "tdei-workspaces").refreshToken)
        val request = server.requests.single()
        assertEquals(ENV.tdeiBaseUrl + "/refresh-token", request.url.toString())
        val body = request.body as OutgoingContent.ByteArrayContent
        assertEquals("""{"refreshToken":"refresh1","clientId":"tdei-workspaces"}""", body.bytes().decodeToString())
        assertEquals("application/json", body.contentType?.toString())
        assertNull(request.headers["refresh_token"])
        assertNull(request.headers[HttpHeaders.Authorization])
    }

    @Test fun `refresh rejected only on non-transient 4xx`() = runBlocking {
        for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            val server = Server { respondError(status) }
            val e = assertFailsWith<TdeiAuthException.Rejected> { server.api.refresh(ENV, "r") }
            assertTrue(e.isSessionOver)
            assertEquals(1, server.count("/refresh-token")) // not retried
        }
    }

    @Test fun `refresh retries transient failures and then is not a rejection`() = runBlocking {
        for (status in listOf(HttpStatusCode.InternalServerError, HttpStatusCode.TooManyRequests)) {
            val server = Server { respondError(status) }
            val e = assertFailsWith<TdeiAuthException.Unavailable> { server.api.refresh(ENV, "r") }
            assertFalse(e.isSessionOver)
            assertEquals(3, server.count("/refresh-token"))
        }
        val offline = Server { throw IOException("offline") }
        val e = assertFailsWith<TdeiAuthException.NoConnection> { offline.api.refresh(ENV, "r") }
        assertFalse(e.isSessionOver)
        assertEquals(3, offline.count("/refresh-token"))
    }

    @Test fun `refresh succeeds after a transient failure`() = runBlocking {
        var calls = 0
        val server = Server { if (calls++ == 0) respondError(HttpStatusCode.BadGateway) else json(tokensJson()) }
        assertEquals("refresh1", server.api.refresh(ENV, "r").refreshToken)
        assertEquals(2, server.count("/refresh-token"))
    }

    @Test fun `user profile`() = runBlocking {
        val server = Server { json(PROFILE_JSON) }
        assertEquals("user-1", server.api.getUserProfile(ENV, "ann@example.org", "tok").id)
        val request = server.requests.single()
        assertEquals("ann@example.org", request.url.parameters["user_name"])
        assertEquals("Bearer tok", request.headers[HttpHeaders.Authorization])
    }

    @Test fun `user profile without id or not found fails`(): Unit = runBlocking {
        assertFailsWith<TdeiAuthException.UnexpectedResponse> {
            Server { json("""{"username":"ann"}""") }.api.getUserProfile(ENV, "a", "t")
        }
        assertFailsWith<TdeiAuthException.HttpError> {
            Server { json("""{"message":"not found"}""", HttpStatusCode.NotFound) }.api.getUserProfile(ENV, "a", "t")
        }
    }
}

class JwtTest {
    @Test fun `email claim`() {
        assertEquals("ann@example.org", jwtEmail(jwt("ann@example.org")))
    }

    @Test fun `invalid tokens`() {
        assertNull(jwtEmail("not a jwt"))
        assertNull(jwtEmail("a.b.c"))
        assertNull(jwtEmail(""))
    }
}

class TdeiLoginControllerTest {

    private class RecordingListener : UserLoginSource.Listener {
        val events = mutableListOf<String>()
        override fun onLoggedIn() { events += "in" }
        override fun onLoggedOut() { events += "out" }
    }

    private fun controller(store: MemoryStore, server: Server) =
        TdeiLoginController(store, server.api, now = { NOW })

    @Test fun `log in stores the session with expiry times and the profile`() = runBlocking {
        val server = Server { request ->
            if (request.url.encodedPath.endsWith("/authenticate")) json(tokensJson()) else json(PROFILE_JSON)
        }
        val store = MemoryStore()
        val listener = RecordingListener()
        val controller = controller(store, server).apply { addListener(listener) }

        val session = controller.getSessionForPassword(ENV, "ann@example.org", "pw")
        assertNull(store.session)
        controller.startSession(session)

        assertEquals(session, store.session)
        assertEquals(ENV, session.environment)
        assertEquals("user-1", session.userId)
        assertEquals("ann@example.org", session.email) // from the JWT
        assertEquals(NOW + 300_000, session.accessTokenExpiresAt)
        assertEquals(NOW + 1_800_000, session.refreshTokenExpiresAt)
        assertTrue(controller.isLoggedIn)
        assertEquals(session.accessToken, controller.accessToken)
        assertEquals(listOf("in"), listener.events)
    }

    @Test fun `failed profile request stores nothing`() = runBlocking {
        val server = Server { request ->
            if (request.url.encodedPath.endsWith("/authenticate")) json(tokensJson())
            else respondError(HttpStatusCode.InternalServerError)
        }
        val store = MemoryStore()
        assertFailsWith<TdeiAuthException> { controller(store, server).getSessionForPassword(ENV, "a", "b") }
        assertNull(store.session)
    }

    @Test fun `log in with the refresh token of a login link`() = runBlocking {
        val server = Server { request ->
            if (request.url.encodedPath.endsWith("/refresh-token")) json(tokensJson()) else json(PROFILE_JSON)
        }
        val store = MemoryStore()
        val listener = RecordingListener()
        val controller = controller(store, server).apply { addListener(listener) }

        val session = controller.getSessionForRefreshToken(ENV, "link-code")
        assertNull(store.session)
        controller.startSession(session)

        assertEquals(ENV.tdeiBaseUrl + "/refresh-token", server.requests.first().url.toString())
        assertEquals("link-code", server.requests.first().headers["refresh_token"])
        assertEquals(session, store.session)
        assertEquals(ENV, session.environment)
        assertEquals("user-1", session.userId)
        assertEquals("ann@example.org", session.email)
        assertEquals("refresh1", session.refreshToken) // the new one, not the link's
        assertEquals(listOf("in"), listener.events)
    }

    @Test fun `the client of a login link is kept and sent with every refresh`() = runBlocking {
        val server = Server { request ->
            if (request.url.encodedPath.endsWith("/refresh-token")) json(tokensJson()) else json(PROFILE_JSON)
        }
        val store = MemoryStore()
        val controller = controller(store, server)
        controller.startSession(controller.getSessionForRefreshToken(ENV, "link-code", "tdei-workspaces"))
        assertTrue(controller.refreshProactively())
        assertNotNull(controller.refreshAfterUnauthorized(store.session?.accessToken))

        assertEquals("tdei-workspaces", store.session?.client)
        val bodies = server.requests.filter { it.url.encodedPath.endsWith("/refresh-token") }
            .map { (it.body as OutgoingContent.ByteArrayContent).bytes().decodeToString() }
        assertEquals(listOf("link-code", "refresh1", "refresh1").map {
            """{"refreshToken":"$it","clientId":"tdei-workspaces"}"""
        }, bodies)

        // another login without a client replaces it
        controller.renewSession(controller.getSessionForRefreshToken(ENV, "portal-code"))
        assertNull(store.session?.client)
    }

    @Test fun `rejected login link stores nothing and isn't a session expiry`() = runBlocking {
        val store = MemoryStore()
        val controller = controller(store, Server { respondError(HttpStatusCode.Unauthorized) })
        assertFailsWith<TdeiAuthException.Rejected> { controller.getSessionForRefreshToken(ENV, "old") }
        assertNull(store.session)
        assertNull(controller.sessionExpired.replayCache.firstOrNull())
    }

    @Test fun `proactive refresh updates tokens`() = runBlocking {
        val store = MemoryStore(session())
        val ok = controller(store, Server { json(tokensJson(access = "access1", refresh = "refresh1")) })
            .refreshProactively()
        assertTrue(ok)
        assertEquals("access1", store.session?.accessToken)
        assertEquals("refresh1", store.session?.refreshToken)
        assertEquals("user-1", store.session?.userId)
    }

    @Test fun `proactive refresh keeps the session when the server is unavailable or unreachable`() = runBlocking {
        for (server in listOf(Server { respondError(HttpStatusCode.ServiceUnavailable) }, Server { throw IOException("offline") })) {
            val store = MemoryStore(session())
            val controller = controller(store, server)
            assertFalse(controller.refreshProactively())
            assertEquals(session(), store.session)
            assertNull(controller.sessionExpired.replayCache.firstOrNull())
        }
    }

    @Test fun `proactive refresh ends the session when rejected`() = runBlocking {
        val store = MemoryStore(session())
        val listener = RecordingListener()
        val controller = controller(store, Server { respondError(HttpStatusCode.BadRequest) }).apply { addListener(listener) }
        assertFalse(controller.refreshProactively())
        assertNull(store.session)
        assertEquals(listOf("out"), listener.events)
        assertNotNull(controller.sessionExpired.replayCache.firstOrNull())
        controller.consumeSessionExpired()
        assertNull(controller.sessionExpired.replayCache.firstOrNull())
    }

    @Test fun `refresh after 401 returns the new token`() = runBlocking {
        val store = MemoryStore(session())
        val token = controller(store, Server { json(tokensJson(access = "access1")) }).refreshAfterUnauthorized("access0")
        assertEquals("access1", token)
        assertEquals("access1", store.session?.accessToken)
    }

    @Test fun `refresh after 401 ends the session on any failure`() = runBlocking {
        for (server in listOf(Server { respondError(HttpStatusCode.ServiceUnavailable) }, Server { throw IOException("offline") })) {
            val store = MemoryStore(session())
            val controller = controller(store, server)
            assertNull(controller.refreshAfterUnauthorized("access0"))
            assertNull(store.session)
            assertNotNull(controller.sessionExpired.replayCache.firstOrNull())
        }
    }

    @Test fun `refresh after 401 with an outdated token doesn't refresh again`() = runBlocking {
        val server = Server { json(tokensJson(access = "access2")) }
        val store = MemoryStore(session(access = "access1"))
        assertEquals("access1", controller(store, server).refreshAfterUnauthorized("access0"))
        assertTrue(server.requests.isEmpty())
    }

    @Test fun `a refresh that ends after the account was switched changes nothing`() = runBlocking {
        val other = session(access = "other").copy(userId = "user-2")
        for (status in listOf(HttpStatusCode.OK, HttpStatusCode.Unauthorized)) {
            val store = MemoryStore(session())
            val server = Server {
                store.session = other // switched while the old session is being refreshed
                if (status == HttpStatusCode.OK) json(tokensJson()) else respondError(status)
            }
            controller(store, server).refreshAfterUnauthorized("access0")
            assertEquals(other, store.session)

            store.session = session()
            assertFalse(controller(store, server).refreshProactively())
            assertEquals(other, store.session)
        }
    }

    @Test fun `expired refresh token ends the session at start`() {
        val server = Server { error("no request expected") }
        val expired = MemoryStore(session(refreshExpiresAt = NOW - 1))
        controller(expired, server).checkSessionOnStart()
        assertNull(expired.session)

        val valid = MemoryStore(session())
        controller(valid, server).checkSessionOnStart()
        assertEquals(session(), valid.session)
    }

    @Test fun `log out`() {
        val store = MemoryStore(session())
        val listener = RecordingListener()
        val controller = controller(store, Server { error("no request expected") }).apply { addListener(listener) }
        controller.logOut()
        controller.logOut() // second time: nothing
        assertNull(store.session)
        assertEquals(listOf("out"), listener.events)
        assertNull(controller.sessionExpired.replayCache.firstOrNull()) // logging out isn't "expired"
    }
}
