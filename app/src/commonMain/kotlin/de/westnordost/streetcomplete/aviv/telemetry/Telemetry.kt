package de.westnordost.streetcomplete.aviv.telemetry

/** Analytics, crash reports and HTTP performance metrics (Firebase on Android, F13).
 *
 *  Common code only talks to this facade, so no Firebase dependency leaks into commonMain. Android:
 *  `FirebaseTelemetry` (androidMain). iOS: `FirebaseTelemetry.swift` in iosApp, set as
 *  [AvivTelemetry.instance] at app start. Desktop: nothing.
 *
 *  What is recorded is the same as in the old app: the TDEI user id, a `quest_answered` event per
 *  answered long-form quest and the duration of HTTP requests. Crashes are collected by
 *  Crashlytics on its own. */
interface Telemetry {
    /** The logged-in TDEI user (null: logged out) and their environment (dev / stage / prod),
     *  attached to analytics and crash reports. */
    fun setUser(userId: String?, environment: String?)

    /** Logs an analytics event. Names and parameter keys: letters, digits and underscores. */
    fun logEvent(name: String, params: Map<String, String> = emptyMap())

    /** Starts timing an HTTP request, or null if not recorded. */
    fun startHttpMetric(url: String, method: String): HttpMetric?
}

interface HttpMetric {
    /** [statusCode] is null if the request failed without a response */
    fun stop(statusCode: Int?, contentType: String?)
}

object NoTelemetry : Telemetry {
    override fun setUser(userId: String?, environment: String?) {}
    override fun logEvent(name: String, params: Map<String, String>) {}
    override fun startHttpMetric(url: String, method: String): HttpMetric? = null
}

/** The platform's telemetry */
expect fun createPlatformTelemetry(): Telemetry

/** Global access for code that isn't created by Koin (quest types, like the old app's
 *  FirebaseAnalyticsHelper). Tests may replace [instance]. */
object AvivTelemetry {
    private var current: Telemetry? = null
    var instance: Telemetry
        get() = current ?: createPlatformTelemetry().also { current = it }
        set(value) { current = value }

    /** A long-form quest of [elementType] (e.g. "Sidewalks") was answered (old app: same event) */
    fun questAnswered(elementType: String) {
        instance.logEvent("quest_answered", mapOf("quest_type" to elementType))
    }
}
