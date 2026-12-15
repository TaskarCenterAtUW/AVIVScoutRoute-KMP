package de.westnordost.streetcomplete.aviv.telemetry

/** Nothing on desktop. On iOS, Swift sets [AvivTelemetry.instance] to Firebase at app start
 *  (`iosApp/iosApp/FirebaseTelemetry.swift`), so that the Firebase SDK stays a Swift package. */
actual fun createPlatformTelemetry(): Telemetry = NoTelemetry
