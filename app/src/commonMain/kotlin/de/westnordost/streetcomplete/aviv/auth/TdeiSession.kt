package de.westnordost.streetcomplete.aviv.auth

import com.russhwolf.settings.Settings
import de.westnordost.streetcomplete.aviv.workspace.Environment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A TDEI login. Bound to the [environment] it was made in: a token of one environment is never
 *  sent to another (in the old app the tokens weren't scoped per environment, which caused 401s
 *  after switching the environment). Times are epoch milliseconds. */
@Serializable
data class TdeiSession(
    val environment: Environment,
    val accessToken: String,
    val refreshToken: String,
    val accessTokenExpiresAt: Long,
    val refreshTokenExpiresAt: Long,
    val userId: String,
    val userName: String?,
    val email: String,
    /** The client the tokens were issued to, sent with every refresh (see [TdeiAuthApi.refresh]).
     *  null for a login with a password or a link of the portal. */
    val client: String? = null,
)

/** Where the current [TdeiSession] is kept */
interface TdeiSessionStore {
    var session: TdeiSession?
}

/** Persists the [TdeiSession] as one JSON value, so it is always written as a whole. Uses the
 *  synchronously written AVIV settings (see createAvivSettings). */
class SettingsTdeiSessionStore(private val settings: Settings) : TdeiSessionStore {
    private val json = Json { ignoreUnknownKeys = true }

    override var session: TdeiSession?
        get() = settings.getStringOrNull(KEY)?.let {
            try {
                json.decodeFromString(TdeiSession.serializer(), it)
            } catch (e: Exception) {
                null // e.g. written by a newer/older app version with an incompatible format
            }
        }
        set(value) {
            if (value == null) settings.remove(KEY)
            else settings.putString(KEY, json.encodeToString(TdeiSession.serializer(), value))
        }

    private companion object {
        const val KEY = "aviv.tdei_session"
    }
}
