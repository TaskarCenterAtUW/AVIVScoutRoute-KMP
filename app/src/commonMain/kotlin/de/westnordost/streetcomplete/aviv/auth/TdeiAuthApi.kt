package de.westnordost.streetcomplete.aviv.auth

import de.westnordost.streetcomplete.aviv.workspace.Environment
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The TDEI authentication API. Ported from the old app's `WorkspaceApiService` (login, refresh,
 *  user profile). Unlike the old code, failures are typed ([TdeiAuthException]) instead of
 *  generic exceptions with an English message: the UI maps them to (translatable) strings, and
 *  callers can tell "the server rejected this" apart from "the server couldn't be reached",
 *  which is what decides whether a failed token refresh logs the user out
 *  (see project memory: Session Expired, causes 5 and 7). */
class TdeiAuthApi(
    private val httpClient: HttpClient,
    /** first delay between retries of a token refresh, see [retryOnTransientHttpFailure] */
    private val retryInitialDelayMillis: Long = 500,
) {

    private val json = Json { ignoreUnknownKeys = true }

    /** Logs in. Throws [TdeiAuthException.InvalidCredentials] on 401/403. */
    suspend fun authenticate(environment: Environment, username: String, password: String): TdeiTokenResponse {
        val response = call {
            httpClient.post(environment.tdeiBaseUrl + "/authenticate") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(Credentials.serializer(), Credentials(username.trim(), password.trim())))
            }
        }
        return when {
            response.status == HttpStatusCode.OK -> response.parse(TdeiTokenResponse.serializer())
            response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden ->
                throw TdeiAuthException.InvalidCredentials()
            else -> throw response.statusException()
        }
    }

    /** Gets new tokens. Short transient failures are retried. Throws
     *  [TdeiAuthException.Rejected] only if the server actually rejected the refresh token
     *  (a non-transient 4xx): only that means the session is over.
     *
     *  [client]: the client the token was issued to, if it isn't the portal's (see
     *  [LoginLink.Valid.client]). Without it, TDEI rejects the token with 401. */
    suspend fun refresh(environment: Environment, refreshToken: String, client: String? = null): TdeiTokenResponse {
        val response = call {
            retryOnTransientHttpFailure(initialDelayMillis = retryInitialDelayMillis) {
                httpClient.post(environment.tdeiBaseUrl + "/refresh-token") {
                    // deliberately no bearer token: this runs exactly when the access token is
                    // (nearly) expired. The API takes the refresh token in this header (body
                    // empty), or together with the client in the body.
                    if (client == null) {
                        header("refresh_token", refreshToken)
                    } else {
                        contentType(ContentType.Application.Json)
                        setBody(json.encodeToString(RefreshRequest.serializer(), RefreshRequest(refreshToken, client)))
                    }
                }
            }
        }
        return when {
            response.status == HttpStatusCode.OK -> response.parse(TdeiTokenResponse.serializer())
            response.status.isTransientFailure() -> throw TdeiAuthException.Unavailable(response.status.value)
            else -> throw TdeiAuthException.Rejected(response.status.value)
        }
    }

    /** The profile of the user with the given [email] (the login name). */
    suspend fun getUserProfile(environment: Environment, email: String, accessToken: String): TdeiUserProfile {
        val response = call {
            httpClient.get(environment.tdeiBaseUrl + "/user-profile") {
                bearerAuth(accessToken)
                parameter("user_name", email)
            }
        }
        // every field is nullable, so a non-OK JSON body would parse "successfully" into an
        // all-null profile: check the status, and that there is an id (old app, same reason)
        if (response.status != HttpStatusCode.OK) throw response.statusException()
        val profile = response.parse(TdeiUserProfile.serializer())
        if (profile.id.isNullOrBlank()) throw TdeiAuthException.UnexpectedResponse()
        return profile
    }

    private suspend fun call(block: suspend () -> HttpResponse): HttpResponse =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: TdeiAuthException) {
            throw e
        } catch (e: Exception) {
            // no response at all: no connection, DNS failure, timeout, …
            throw TdeiAuthException.NoConnection(e)
        }

    private suspend fun <T> HttpResponse.parse(serializer: kotlinx.serialization.KSerializer<T>): T =
        try {
            json.decodeFromString(serializer, bodyAsText())
        } catch (e: SerializationException) {
            throw TdeiAuthException.UnexpectedResponse(e)
        } catch (e: IllegalArgumentException) {
            throw TdeiAuthException.UnexpectedResponse(e)
        }

    private fun HttpResponse.statusException(): TdeiAuthException = when {
        status.isTransientFailure() -> TdeiAuthException.Unavailable(status.value)
        status == HttpStatusCode.Unauthorized -> TdeiAuthException.Rejected(status.value)
        status.isSuccess() -> TdeiAuthException.UnexpectedResponse()
        else -> TdeiAuthException.HttpError(status.value)
    }

    @Serializable
    private class Credentials(val username: String, val password: String)

    @Serializable
    private class RefreshRequest(val refreshToken: String, val clientId: String)
}

/** Why a TDEI auth call failed */
sealed class TdeiAuthException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** Wrong username or password */
    class InvalidCredentials : TdeiAuthException("Invalid username or password")
    /** The server rejected the token: the session is over, the user has to log in again */
    class Rejected(val status: Int) : TdeiAuthException("Rejected with HTTP $status")
    /** The server is (temporarily) unavailable (5xx, 429): try again later, keep the session */
    class Unavailable(val status: Int) : TdeiAuthException("Server unavailable: HTTP $status")
    /** The server couldn't be reached at all: keep the session */
    class NoConnection(cause: Throwable) : TdeiAuthException("No connection", cause)
    /** The server answered something unexpected */
    class UnexpectedResponse(cause: Throwable? = null) : TdeiAuthException("Unexpected response", cause)
    /** Another HTTP error */
    class HttpError(val status: Int) : TdeiAuthException("HTTP $status")

    /** Whether this means the session is definitely over (as opposed to "try again later") */
    val isSessionOver: Boolean get() = this is Rejected
}

@Serializable
data class TdeiTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresInSeconds: Long,
    @SerialName("refresh_expires_in") val refreshExpiresInSeconds: Long,
    @SerialName("refresh_token") val refreshToken: String,
)

@Serializable
data class TdeiUserProfile(
    val id: String? = null,
    val username: String? = null,
    val email: String? = null,
    val firstName: String? = null,
    val lastName: String? = null,
)
