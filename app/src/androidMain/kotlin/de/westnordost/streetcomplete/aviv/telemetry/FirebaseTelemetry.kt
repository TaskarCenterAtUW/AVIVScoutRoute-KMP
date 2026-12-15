package de.westnordost.streetcomplete.aviv.telemetry

import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.perf.FirebasePerformance
import de.westnordost.streetcomplete.util.logs.Log

/** Firebase Analytics, Crashlytics and Performance (project `aviv-scoutroute`, the old app's; its
 *  google-services.json has both the release and the `.debug` package, so debug builds report to
 *  their own app in the console). */
class FirebaseTelemetry(app: FirebaseApp) : Telemetry {
    private val analytics = FirebaseAnalytics.getInstance(app.applicationContext)
    private val crashlytics = FirebaseCrashlytics.getInstance()
    private val performance = FirebasePerformance.getInstance()

    override fun setUser(userId: String?, environment: String?) {
        analytics.setUserId(userId)
        analytics.setUserProperty(ENVIRONMENT, environment)
        crashlytics.setUserId(userId.orEmpty())
        crashlytics.setCustomKey(ENVIRONMENT, environment.orEmpty())
    }

    override fun logEvent(name: String, params: Map<String, String>) {
        val bundle = Bundle().apply { for ((key, value) in params) putString(key, value) }
        analytics.logEvent(name, bundle)
    }

    override fun startHttpMetric(url: String, method: String): HttpMetric {
        val metric = performance.newHttpMetric(url, method)
        metric.start()
        return object : HttpMetric {
            override fun stop(statusCode: Int?, contentType: String?) {
                // like the old app: 500 for a request that failed without a response
                metric.setHttpResponseCode(statusCode ?: 500)
                contentType?.let { metric.setResponseContentType(it) }
                metric.stop()
            }
        }
    }

    private companion object {
        const val ENVIRONMENT = "environment"
    }
}

/** Firebase is initialized by its content provider before the Application starts. Without it
 *  (unit tests, a build without google-services.json) nothing is recorded. */
actual fun createPlatformTelemetry(): Telemetry =
    try {
        FirebaseTelemetry(FirebaseApp.getInstance())
    } catch (e: Exception) {
        Log.w("Telemetry", "Firebase not available, nothing is recorded: ${e.message}")
        NoTelemetry
    }
