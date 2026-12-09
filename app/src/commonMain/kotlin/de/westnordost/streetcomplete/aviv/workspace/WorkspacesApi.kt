package de.westnordost.streetcomplete.aviv.workspace

import de.westnordost.streetcomplete.aviv.auth.TdeiAuthException
import de.westnordost.streetcomplete.aviv.auth.isTransientFailure
import de.westnordost.streetcomplete.aviv.longform.LongFormResponse
import de.westnordost.streetcomplete.aviv.longform.LongFormElement
import de.westnordost.streetcomplete.aviv.longform.longFormJson
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** The TDEI workspaces API (ported from the old app's `WorkspaceApiService`). Must be given the
 *  shared HttpClient with installTdeiAuth, which adds the access token. Failures are thrown as
 *  [TdeiAuthException] (NoConnection, Unavailable, HttpError, UnexpectedResponse). */
class WorkspacesApi(private val httpClient: HttpClient) {

    /** The user's workspaces around the given position (same parameters as the old app) */
    suspend fun getMyWorkspaces(environment: Environment, latitude: Double, longitude: Double): List<Workspace> {
        val response = call {
            httpClient.get(environment.workspaceBaseUrl + "/mine") {
                parameter("lat", latitude)
                parameter("lon", longitude)
                parameter("radius", 20000)
                parameter("gig_only", true)
            }
        }
        if (response.status != HttpStatusCode.OK) throw response.statusException()
        return response.parse(ListSerializer(Workspace.serializer()))
    }

    /** The user's project groups (of the old app's workspace list filter). The old app asked for
     *  the first 100. */
    suspend fun getUserProjectGroups(environment: Environment, userId: String): List<UserProjectGroup> {
        val response = call {
            httpClient.get("${environment.tdeiBaseUrl}/project-group-roles/$userId") {
                parameter("page_size", 100)
                parameter("page_no", 1)
            }
        }
        if (response.status != HttpStatusCode.OK) throw response.statusException()
        return response.parse(ListSerializer(UserProjectGroup.serializer()))
    }

    /** The workspace's details incl. its long form. Also returns the response body as it is, to
     *  be stored (see [WorkspaceDetailsStore]). */
    suspend fun getWorkspaceDetails(environment: Environment, id: Long): Pair<WorkspaceDetails, String> {
        val response = call { httpClient.get("${environment.workspaceBaseUrl}/$id") }
        if (response.status != HttpStatusCode.OK) throw response.statusException()
        val body = response.bodyAsText()
        return parseWorkspaceDetails(body) to body
    }

    private suspend fun call(block: suspend () -> HttpResponse): HttpResponse =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw TdeiAuthException.NoConnection(e)
        }

    private suspend fun <T> HttpResponse.parse(serializer: KSerializer<T>): T =
        try {
            longFormJson.decodeFromString(serializer, bodyAsText())
        } catch (e: IllegalArgumentException) { // incl. SerializationException
            throw TdeiAuthException.UnexpectedResponse(e)
        }

    private fun HttpResponse.statusException(): TdeiAuthException = when {
        status.isTransientFailure() -> TdeiAuthException.Unavailable(status.value)
        status == HttpStatusCode.Unauthorized -> TdeiAuthException.Rejected(status.value)
        else -> TdeiAuthException.HttpError(status.value)
    }
}

/** Parses a workspace details response. Throws [TdeiAuthException.UnexpectedResponse] if it
 *  isn't one (the old app: "Workspace is not configured properly"). */
fun parseWorkspaceDetails(body: String): WorkspaceDetails =
    try {
        longFormJson.decodeFromString(WorkspaceDetails.serializer(), body)
    } catch (e: IllegalArgumentException) {
        throw TdeiAuthException.UnexpectedResponse(e)
    }

/** A workspace as listed by `/mine` */
@Serializable
data class Workspace(
    val id: Long,
    val title: String,
    val type: String? = null,
    val externalAppAccess: Int = 0,
    val overrideConflicts: Boolean = false,
    val createdAt: String? = null,
    val createdByName: String? = null,
    val tdeiProjectGroupId: String? = null,
)

/** A project group of the user, as listed by `project-group-roles` */
@Serializable
data class UserProjectGroup(
    @SerialName("tdei_project_group_id") val tdeiProjectGroupId: String,
    @SerialName("project_group_name") val projectGroupName: String,
    val roles: List<String> = emptyList(),
)

/** Details of one workspace. Only what the app uses; the imagery list stays raw JSON until it
 *  is ported (F8). */
@Serializable
data class WorkspaceDetails(
    val id: Long,
    val title: String,
    val description: String? = null,
    val type: String? = null,
    val externalAppAccess: Int = 0,
    /** false/missing: conflicts are resolved by the user, true: the app's own values win (F6) */
    val overrideConflicts: Boolean? = null,
    val imageryListDef: JsonElement? = null,
    val longFormQuestDef: JsonElement? = null,
    val tdeiProjectGroupId: String? = null,
)

/** The workspace's long form, or null if it has none (no elements). Accepts both shapes the
 *  old app accepted: the current one (an object with a "version") and the old one (just the
 *  array of elements, recency period 90 days). Throws [TdeiAuthException.UnexpectedResponse] if
 *  it's neither. */
fun WorkspaceDetails.parseLongForm(): LongFormResponse? {
    val definition = longFormQuestDef ?: return null
    val response = try {
        when {
            definition is JsonObject && "version" in definition ->
                longFormJson.decodeFromJsonElement(LongFormResponse.serializer(), definition)
            definition is JsonArray ->
                LongFormResponse(
                    recencyPeriodInDays = DEFAULT_RECENCY_PERIOD_DAYS,
                    elements = longFormJson.decodeFromJsonElement(ListSerializer(LongFormElement.serializer()), definition),
                )
            else -> throw IllegalArgumentException("Unexpected long form structure")
        }
    } catch (e: IllegalArgumentException) {
        throw TdeiAuthException.UnexpectedResponse(e)
    }
    return response.takeIf { it.elements.isNotEmpty() }
}

/** The old app's default when the long form doesn't say */
const val DEFAULT_RECENCY_PERIOD_DAYS = 90
