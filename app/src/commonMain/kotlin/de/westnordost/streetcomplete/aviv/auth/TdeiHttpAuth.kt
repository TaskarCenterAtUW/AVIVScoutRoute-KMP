package de.westnordost.streetcomplete.aviv.auth

import de.westnordost.streetcomplete.aviv.workspace.WorkspaceRef
import de.westnordost.streetcomplete.aviv.workspace.Environment
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException

/** Authenticates requests to the TDEI servers of the logged-in environment: adds the access token
 *  and, for the OSM workspaces proxy, the `X-Workspace` header of the current workspace. On a 401,
 *  refreshes the token once and repeats the request (see
 *  [TdeiLoginController.refreshAfterUnauthorized]: if that fails, the session ends).
 *
 *  Once another account takes over ([TdeiLoginController.retire]), requests to TDEI are cancelled:
 *  what is still running (e.g. an upload) belongs to the previous account.
 *
 *  Only requests to these hosts get the token. The old app's bearer plugin sent it with every
 *  request of the client (except to GitHub), i.e. also to third-party hosts. */
fun HttpClientConfig<*>.installTdeiAuth(
    loginController: TdeiLoginController,
    currentWorkspace: () -> WorkspaceRef?,
) {
    install(createClientPlugin("TdeiAuth") {
        on(Send) { request ->
            fun ensureNotRetired() {
                if (loginController.isRetired) throw CancellationException("Another account is taking over")
            }
            if (Environment.entries.any { request.url.host in it.tdeiHosts }) ensureNotRetired()

            val session = loginController.session
                ?: return@on proceed(request)
            val host = request.url.host
            if (host !in session.environment.tdeiHosts) return@on proceed(request)

            if (host == Url(session.environment.osmUrl).host) {
                val workspace = currentWorkspace()
                if (workspace != null && workspace.environment == session.environment) {
                    request.headers[X_WORKSPACE] = workspace.id.toString()
                }
            }

            // the OSM workspaces proxy rejects "gzip,identity" (what upstream's ContentEncoding sends)
            // with 406, but accepts "gzip, identity" or "gzip": a header parsing bug on the server.
            // The old app only sent "gzip".
            if (request.headers.contains(HttpHeaders.AcceptEncoding)) {
                request.headers[HttpHeaders.AcceptEncoding] = "gzip"
            }

            val token = session.accessToken
            request.headers[HttpHeaders.Authorization] = "Bearer $token"
            val call = proceed(request)
            if (call.response.status != HttpStatusCode.Unauthorized) return@on call

            ensureNotRetired()
            val newToken = loginController.refreshAfterUnauthorized(token)
                ?: return@on call
            ensureNotRetired()
            // the account was switched meanwhile: never repeat a request of the old one as the new one
            val current = loginController.session
            if (current?.userId != session.userId || current.environment != session.environment) return@on call
            request.headers[HttpHeaders.Authorization] = "Bearer $newToken"
            proceed(request)
        }
    })
}

const val X_WORKSPACE = "X-Workspace"

/** Hosts of this environment's TDEI services, which are sent the access token */
val Environment.tdeiHosts: Set<String> get() =
    setOf(Url(tdeiBaseUrl).host, Url(workspaceBaseUrl).host, Url(osmUrl).host)
