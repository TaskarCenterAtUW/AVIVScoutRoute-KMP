package de.westnordost.streetcomplete.aviv.telemetry

import de.westnordost.streetcomplete.aviv.auth.TdeiLoginController
import de.westnordost.streetcomplete.data.user.UserLoginSource

/** Keeps the user of [telemetry] the logged-in TDEI user (old app: setUserId after login). Started
 *  with the app; switching accounts restarts the app, which sets the new user here. */
class TelemetryUserUpdater(
    private val loginController: TdeiLoginController,
    private val telemetry: () -> Telemetry,
) {
    private val listener = object : UserLoginSource.Listener {
        override fun onLoggedIn() { update() }
        override fun onLoggedOut() { update() }
    }

    fun start() {
        update()
        loginController.addListener(listener)
    }

    fun stop() {
        loginController.removeListener(listener)
    }

    private fun update() {
        val session = loginController.session
        telemetry().setUser(session?.userId, session?.environment?.name?.lowercase())
    }
}
