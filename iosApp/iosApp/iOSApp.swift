import StreetComplete
import SwiftUI

@main
struct iOSApp: App {
    private let links = IosAppLinks()
    // AVIV: the PointNMap camera for AutoCapture questions, kept alive for the app's lifetime
    private static let autoCaptureLauncher = PointNMapAutoCaptureLauncher()

    init() {
        // AVIV: Firebase (F13), before Koin so that Kotlin code finds it
        FirebaseTelemetry.install()
        // AVIV: debug builds show the environment selector on the login screen
        #if DEBUG
        KoinKt.doInitKoin(debuggable: true, autoCaptureLauncher: Self.autoCaptureLauncher)
        #else
        KoinKt.doInitKoin(debuggable: false, autoCaptureLauncher: Self.autoCaptureLauncher)
        #endif
    }

    var body: some Scene {
        WindowGroup {
            ContentView(links: links)
                .onOpenURL { links.openUri(uri: $0.absoluteString) }
        }
    }
}
