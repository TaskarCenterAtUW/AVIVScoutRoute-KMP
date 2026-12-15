package de.westnordost.streetcomplete.aviv.update

import de.westnordost.streetcomplete.BuildConfig
import de.westnordost.streetcomplete.aviv.workspace.Environment
import org.koin.core.scope.Scope
import platform.Foundation.NSBundle

actual val appUpdatePlatformKey: String = "ios"

/** Xcode puts MARKETING_VERSION into the app's Info.plist (GENERATE_INFOPLIST_FILE) */
actual fun Scope.installedAppVersion(): String =
    NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
        ?: BuildConfig.VERSION_NAME

/** Like GoInfoGame-iOS: the App Store for an app installed from the App Store, else (TestFlight,
 *  Xcode) TestFlight. Independent of [environment]. */
actual fun appUpdateUrl(environment: Environment): String =
    if (isAppStoreInstall()) APP_STORE_URL else TESTFLIGHT_URL

/** An app from the App Store has a receipt named "receipt"; TestFlight and Xcode builds have
 *  "sandboxReceipt". (GoInfoGame-iOS asks StoreKit 2's AppTransaction, which is Swift only.) */
@Suppress("DEPRECATION")
private fun isAppStoreInstall(): Boolean =
    NSBundle.mainBundle.appStoreReceiptURL?.lastPathComponent == "receipt"

private const val APP_STORE_URL = "https://apps.apple.com/app/6749523895"
private const val TESTFLIGHT_URL = "https://testflight.apple.com/join/hpzSaUdQ"
