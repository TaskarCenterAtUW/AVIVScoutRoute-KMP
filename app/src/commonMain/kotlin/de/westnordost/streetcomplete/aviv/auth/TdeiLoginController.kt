package de.westnordost.streetcomplete.aviv.auth

import de.westnordost.streetcomplete.aviv.workspace.Environment
import de.westnordost.streetcomplete.data.user.UserLoginSource
import de.westnordost.streetcomplete.util.Listeners
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import de.westnordost.streetcomplete.util.logs.Log
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** The TDEI login. Is upstream's [UserLoginSource] (and so its access token source): upstream's
 *  "is logged in" checks (e.g. before uploading), auto-upload on login and the bearer token of
 *  its OSM API calls then all work with the TDEI login.
 *
 *  Token refresh keeps the rules the old app arrived at after 7 "Session Expired" bugs (see the
 *  old repo's project memory "Session Expired logout bug"):
 *  - [refreshProactively] (while the access token may still be valid): only a rejected refresh
 *    token ends the session. No connection, 5xx or 429 keep it (causes 5 and 7).
 *  - [refreshAfterUnauthorized] (an API answered 401): ANY failure ends the session. Decided
 *    2026-09-24: without a new token every call fails anyway.
 *  - every decision is logged with tag [LOG_TAG] ("AuthExpiry"), so that a recurrence can be
 *    diagnosed from a log. */
class TdeiLoginController(
    private val store: TdeiSessionStore,
    private val api: TdeiAuthApi,
    private val now: () -> Long = ::nowAsEpochMilliseconds,
) : UserLoginSource {

    private val listeners = Listeners<UserLoginSource.Listener>()

    private val _sessionExpired = MutableSharedFlow<Unit>(
        replay = 1, extraBufferCapacity = 0, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    /** Emits when the session ended without the user logging out (show "Session expired" and the
     *  login screen). Replays the last event, call [consumeSessionExpired] once it was shown. */
    val sessionExpired: SharedFlow<Unit> = _sessionExpired.asSharedFlow()

    val session: TdeiSession? get() = store.session

    override val isLoggedIn: Boolean get() = store.session != null

    override val accessToken: String? get() = store.session?.accessToken

    /** Logs in: authenticate, then get the user profile. Nothing is stored unless both succeed
     *  (the old app rolled back a half-done login for the same reason). */
    suspend fun logIn(environment: Environment, username: String, password: String): TdeiSession {
        val tokens = api.authenticate(environment, username, password)
        return start(createSession(environment, tokens, email = jwtEmail(tokens.accessToken) ?: username.trim()))
    }

    /** Checks the password of the logged in user, without changing the session. Throws
     *  [TdeiAuthException.InvalidCredentials] if it is wrong. */
    suspend fun checkPassword(session: TdeiSession, password: String) {
        api.authenticate(session.environment, session.email, password)
    }

    /** Logs in with the code of a [LoginLink], which is a refresh token */
    suspend fun logInWithRefreshToken(environment: Environment, refreshToken: String): TdeiSession =
        start(getSessionForRefreshToken(environment, refreshToken))

    /** Gets the session for the code of a [LoginLink] without logging in yet. The current session (if
     *  any) is not touched, so it is still there if this fails. */
    suspend fun getSessionForRefreshToken(environment: Environment, refreshToken: String): TdeiSession {
        val tokens = api.refresh(environment, refreshToken)
        // no user name was entered, so only the token tells who this is
        val email = jwtEmail(tokens.accessToken) ?: throw TdeiAuthException.UnexpectedResponse()
        return createSession(environment, tokens, email)
    }

    /** Replaces the current session by that of another account. Deliberately doesn't tell the
     *  listeners: onLoggedIn would upload the edits made with the previous account (AutoSyncer) as
     *  the new user. The app must be restarted right after this, which loads everything anew. */
    fun replaceSession(session: TdeiSession) {
        store.session = session
        Log.i(LOG_TAG, "Switched account, now in ${session.environment.name}")
    }

    private fun start(session: TdeiSession): TdeiSession {
        store.session = session
        Log.i(LOG_TAG, "Logged in to ${session.environment.name}")
        listeners.forEach { it.onLoggedIn() }
        return session
    }

    private suspend fun createSession(environment: Environment, tokens: TdeiTokenResponse, email: String): TdeiSession {
        val profile = api.getUserProfile(environment, email, tokens.accessToken)
        val loginTime = now()
        return TdeiSession(
            environment = environment,
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            accessTokenExpiresAt = loginTime + tokens.expiresInSeconds * 1000,
            refreshTokenExpiresAt = loginTime + tokens.refreshExpiresInSeconds * 1000,
            userId = profile.id!!,
            // the person's name, like the old app showed it ("username" is the email)
            userName = listOfNotNull(profile.firstName, profile.lastName).joinToString(" ")
                .takeIf { it.isNotBlank() } ?: profile.username,
            email = email,
        )
    }

    fun logOut() {
        if (store.session == null) return
        store.session = null
        Log.i(LOG_TAG, "Logged out")
        listeners.forEach { it.onLoggedOut() }
    }

    /** At app start: a session whose refresh token has expired can't be refreshed any more. */
    fun checkSessionOnStart() {
        val session = store.session ?: return
        if (session.refreshTokenExpiresAt < now()) {
            Log.w(LOG_TAG, "Refresh token expired at ${session.refreshTokenExpiresAt}, ending session")
            expire()
        }
    }

    /** Refreshes the tokens ahead of time. Returns whether it worked; the session only ends if
     *  the server rejected the refresh token. */
    suspend fun refreshProactively(): Boolean {
        val session = store.session ?: return false
        return try {
            update(session, api.refresh(session.environment, session.refreshToken)) ?: return false
            Log.d(LOG_TAG, "Proactive refresh succeeded")
            true
        } catch (e: TdeiAuthException) {
            if (store.session != session) {
                Log.i(LOG_TAG, "Proactive refresh failed, but the session has changed meanwhile")
            } else if (e.isSessionOver) {
                Log.w(LOG_TAG, "Proactive refresh rejected (${e.message}), ending session")
                expire()
            } else {
                Log.w(LOG_TAG, "Proactive refresh failed (${e.message}), keeping session", e)
            }
            false
        }
    }

    /** An API call answered 401 with [failedAccessToken]: refresh and return the new access
     *  token, or end the session (any failure) and return null. If another refresh already
     *  replaced the token meanwhile, just returns the current one. */
    suspend fun refreshAfterUnauthorized(failedAccessToken: String?): String? {
        val session = store.session ?: return null
        if (failedAccessToken != null && session.accessToken != failedAccessToken) {
            return session.accessToken
        }
        return try {
            val newSession = update(session, api.refresh(session.environment, session.refreshToken))
                ?: return store.session?.accessToken
            Log.d(LOG_TAG, "Reactive refresh (after 401) succeeded")
            newSession.accessToken
        } catch (e: TdeiAuthException) {
            if (store.session != session) return store.session?.accessToken
            Log.w(LOG_TAG, "Reactive refresh (after 401) failed (${e.message}), ending session", e)
            expire()
            null
        }
    }

    fun consumeSessionExpired() {
        _sessionExpired.resetReplayCache()
    }

    /** Returns null if [session] was replaced (other account, logout) while it was refreshed: then the
     *  old one must not come back */
    private fun update(session: TdeiSession, tokens: TdeiTokenResponse): TdeiSession? {
        if (store.session != session) return null
        val time = now()
        val newSession = session.copy(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            accessTokenExpiresAt = time + tokens.expiresInSeconds * 1000,
            refreshTokenExpiresAt = time + tokens.refreshExpiresInSeconds * 1000,
        )
        store.session = newSession
        return newSession
    }

    private fun expire() {
        logOut()
        _sessionExpired.tryEmit(Unit)
    }

    override fun addListener(listener: UserLoginSource.Listener) { listeners.add(listener) }
    override fun removeListener(listener: UserLoginSource.Listener) { listeners.remove(listener) }

    companion object {
        const val LOG_TAG = "AuthExpiry"
    }
}
