import FirebaseAnalytics
import FirebaseCore
import FirebaseCrashlytics
import FirebasePerformance
import StreetComplete

/// AVIV (F13): Firebase Analytics, Crashlytics and Performance for the Kotlin `Telemetry` facade
/// (`aviv/telemetry`), project `aviv-scoutroute` like the old iOS app and both Android apps.
/// Records the same as on Android: the TDEI user and environment, `quest_answered` events and
/// the duration of our own HTTP requests.
final class FirebaseTelemetry: Telemetry {

    /// Configures Firebase and makes Kotlin code use it. Call before Koin starts.
    static func install() {
        FirebaseApp.configure()
        AvivTelemetry.shared.instance = FirebaseTelemetry()
    }

    func setUser(userId: String?, environment: String?) {
        Analytics.setUserID(userId)
        Analytics.setUserProperty(environment, forName: "environment")
        Crashlytics.crashlytics().setUserID(userId)
        Crashlytics.crashlytics().setCustomValue(environment ?? "", forKey: "environment")
    }

    func logEvent(name: String, params: [String: String]) {
        Analytics.logEvent(name, parameters: params.isEmpty ? nil : params)
    }

    /// Our own requests only: the automatic timing of every NSURLSession request (map tiles, …) is
    /// off, see `firebase_performance_instrumentation_enabled` in Info.plist.
    func startHttpMetric(url: String, method: String) -> (any HttpMetric)? {
        guard let url = URL(string: url),
              let httpMethod = Self.httpMethods[method.uppercased()],
              let metric = FirebasePerformance.HTTPMetric(url: url, httpMethod: httpMethod)
        else { return nil }
        metric.start()
        return FirebaseHttpMetric(metric: metric)
    }

    private static let httpMethods: [String: FirebasePerformance.HTTPMethod] = [
        "GET": .get, "PUT": .put, "POST": .post, "DELETE": .delete, "HEAD": .head,
        "PATCH": .patch, "OPTIONS": .options, "TRACE": .trace, "CONNECT": .connect,
    ]
}

private final class FirebaseHttpMetric: HttpMetric {
    private let metric: FirebasePerformance.HTTPMetric

    init(metric: FirebasePerformance.HTTPMetric) {
        self.metric = metric
    }

    func stop(statusCode: KotlinInt?, contentType: String?) {
        // like Android and the old app: 500 for a request that failed without a response
        metric.responseCode = statusCode?.intValue ?? 500
        metric.responseContentType = contentType
        metric.stop()
    }
}
