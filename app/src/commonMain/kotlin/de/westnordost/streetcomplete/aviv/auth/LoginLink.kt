package de.westnordost.streetcomplete.aviv.auth

import de.westnordost.streetcomplete.aviv.workspace.Environment
import io.ktor.http.parseQueryString

/** A link of the TDEI portal or the Workspaces website that opens the app and logs the user in:
 *  - `https://portal[-dev|-stage].tdei.us/app-link/?code=<refresh token>&env=<dev|stage|prod>`
 *    (iOS universal link, Android app link)
 *  - `https://workspaces[-dev|-stage].sidewalks.washington.edu/app-link/?…` (iOS universal link),
 *    additionally with `client` and `workspace_id`
 *  - `avivscr://?…` (Android: the button on the portal's /app-link page and on Workspaces)
 *
 *  The [code] is a credential: never log a link. */
sealed interface LoginLink {
    data class Valid(
        val environment: Environment,
        val code: String,
        /** The client the [code] was issued to, which TDEI needs to know to refresh it. null: the
         *  portal's, which doesn't have to be told */
        val client: String? = null,
        /** The workspace to open after logging in */
        val workspaceId: Long? = null,
    ) : LoginLink {
        override fun toString() =
            "Valid(environment=$environment, code=***, client=$client, workspaceId=$workspaceId)"
    }
    /** No code: the portal builds such links for "open the app" only */
    data object WithoutCode : LoginLink
    /** A login link, but not readable, with an unknown environment, or with another one than that of
     *  its host */
    data object Invalid : LoginLink
}

/** Whether [uri] is a login link (valid or not), i.e. for us and not for upstream's link handling */
fun isLoginLink(uri: String): Boolean = parseLoginLink(uri) != null

/** Returns null if [uri] is not a login link at all (e.g. a geo: URI) */
fun parseLoginLink(uri: String): LoginLink? {
    val scheme = uri.substringBefore("://", "").lowercase()
    val rest = uri.substringAfter("://", "").substringBefore('#')
    val query = rest.substringAfter('?', "")
    val hostAndPath = rest.substringBefore('?')

    val linkEnvironment = when (scheme) {
        // has no host that would tell the environment
        "avivscr" -> null
        "https" -> {
            val host = hostAndPath.substringBefore('/').lowercase()
            val path = "/" + hostAndPath.substringAfter('/', "")
            if (path != "/app-link" && !path.startsWith("/app-link/")) return null
            Environment.entries.find {
                it.tdeiWebUrl == "https://$host" || it.workspacesWebUrl == "https://$host"
            } ?: return null
        }
        else -> return null
    }

    val parameters = try {
        parseQueryString(query)
    } catch (_: Exception) {
        return LoginLink.Invalid // e.g. malformed % encoding
    }

    val code = parameters["code"]
    if (code.isNullOrBlank()) return LoginLink.WithoutCode

    val env = parameters["env"]
    val environment =
        if (env.isNullOrBlank()) linkEnvironment ?: Environment.PROD
        else Environment.entries.find { it.name.equals(env, ignoreCase = true) } ?: return LoginLink.Invalid
    // the code was issued by the host's environment: never send it to another one
    if (linkEnvironment != null && environment != linkEnvironment) return LoginLink.Invalid

    return LoginLink.Valid(
        environment = environment,
        code = code,
        client = parameters["client"]?.takeIf { it.isNotBlank() },
        // not readable: the login works anyway, the user selects the workspace
        workspaceId = parameters["workspace_id"]?.toLongOrNull(),
    )
}
