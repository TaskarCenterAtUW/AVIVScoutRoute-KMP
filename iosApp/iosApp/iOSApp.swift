import StreetComplete
import SwiftUI

@main
struct iOSApp: App {
    private let links = IosAppLinks()

    init() {
        // AVIV: debug builds show the environment selector on the login screen
        #if DEBUG
        KoinKt.doInitKoin(debuggable: true)
        #else
        KoinKt.doInitKoin(debuggable: false)
        #endif
    }

    var body: some Scene {
        WindowGroup {
            ContentView(links: links)
                .onOpenURL { links.openUri(uri: $0.absoluteString) }
        }
    }
}
