# iOS parity plan: GoInfoGame-iOS → AVIVScoutRoute-KMP

Goal: one codebase and one design for Android and iOS. The KMP port so far (`PROGRESS.md`) used the
**Android** app (`GoInfoGame-Android`, branch `aviv-dev-latest`) as its reference. This file lists what the
**iOS** app (`GoInfoGame-iOS`, v1.2.13, bundle id `tech.opentoall.aviv.scoutroute`) has, and what is still
missing in the KMP project.

Rule for everything below: shared code in `commonMain` (Compose Multiplatform); platform code only where the OS
forces it (`expect/actual`, or a Swift bridge for iOS-only SDKs).

## 1. Already covered by the KMP port (shared, works on both)

| iOS app feature | KMP status |
|---|---|
| TDEI login, DEV/STAGE/PROD (`PosmLogin`, `SessionManager`, `TokenRefresher`) | Done (F3). Proactive refresh timer missing (see §2) |
| Workspace list (`InitialView` / `WorkspacesListView`) | Done (F4), but **no search / project-group filter** (see §2) |
| Long-form quests (`LongForm`, `QuestOptions`, `LongFormViewModel`) | Done, incl. images, tiles, numeric, text, dependencies |
| Custom quest pin icons | Done |
| Photos → Panoramax (`PanoramaxUploader`, `PhotoUploadService`), direction + capture time, element id on new-node photos | Done (Android verified; **iOS bearing code not verified on a device**) |
| Notes from long press (`CreateNoteView`, `NotesSubmissionManager`) | Done |
| Add new feature (`AddFeatureView`, `FeatureSubmissionManager`) | Done |
| Imagery picker (`SatellitePickerSheet`, `WMTSServer`) | Done for xyz/tms/WMS. **WMTS: check** the iOS app's sources still work |
| Manage Quests (`ManageQuestsView`) | Done |
| My Profile (`UserProfileView`), Low bandwidth mode, Show Quest Forms (debug) | Done |
| Upload button with pending count (`QuestSyncButton`) | Done |
| Edit history / undo | Done (upstream sidebar). iOS has its own list in Accessibility Mode, see §3 |

## 2. Missing on both platforms (shared work, already on the Phase 2 list)

1. Proactive token refresh while the app runs.
2. Force-update check (iOS: `ForceUpdateManager` + `ForceUpdateViewModifier`; config JSON has an `ios` entry).
   The update URL differs per platform (App Store / TestFlight vs Firebase App Distribution).
3. `avivscr://login?code=…&env=…` deep-link login (iOS: `SceneDelegate` URL handling; needs the scheme in `Info.plist`).
4. Biometric login: iOS `BiometricAuthManager` + `KeychainManager` + `BiometricToggleView` + the
   "Enable Biometric Login" password popup (`PasswordAuthenticationPopupView`). expect/actual:
   Android Keystore + androidx.biometric / iOS Keychain + LocalAuthentication.
5. Workspace list: **search box and "Project Group" filter** (iOS `InitialViewModel.projectGroupDisplayName`,
   the project-group-roles call), "Created <date>" on each card, "Location Services Disabled" screen with
   "Open Settings".
6. Firebase (Analytics/Crashlytics): iOS has `GoogleService-Info.plist` for Debug and Release. Last, as planned.

## 3. iOS-only features not in the KMP project yet

7. **Accessibility Mode** (`UI/Map/Accessibility Mode/`): a list-based mode for screen reader users instead of the
   map: nearest quests within 250 m (`NearestQuestCard`, updates with location), "No quests near you", quest
   selection confirmation, an undo list of the user's edits with the changed tags (`UndoEditsView`, `EditedTagView`,
   confirmation). Shared Compose screen; data from upstream's `VisibleQuestsSource` and `EditHistorySource`.
   Also check the Android app's "screen reader mode" button (F10) and build one version for both.
8. **Auto-capture question type (`quest_type = autoCapture`, `auto_capture_attributes`)**: iOS opens the
   **PointNMap** SDK (LiDAR camera, `Frameworks/PointNMap` submodule, `AutoCaptureSession`) and turns its
   measurements into OSM tags (`key=value|key=value||…`, one CSV value per tag across captures). Only on LiDAR
   devices; otherwise the question is skipped/counted as answered (`LongFormElement+Completion`).
   - Schema + answer → tags logic: shared (`LongFormSchema`, `LongFormAnswers`).
   - Camera: iOS-only. PointNMap is a Swift SDK, so Kotlin can't call it directly. Plan: a small Kotlin
     interface (`AutoCaptureLauncher`) that the iOS app implements in Swift and hands to Kotlin at startup
     (`iosApp/iosApp`), presented over the Compose view. Android: not available (`isSupported = false`),
     same as non-LiDAR iPhones.
   - Includes the iOS app's temporary session-reuse workaround (`pointnmap-camera-teardown.patch`).
9. **French translation** (`fr.lproj`): the KMP project has English only in `aviv_strings.xml`. Add `values-fr`.
10. **iOS app identity**: KMP `iosApp` still uses `PRODUCT_BUNDLE_IDENTIFIER=app.streetcomplete`. To ship as an
    update of the current App Store app it must be `tech.opentoall.aviv.scoutroute` (same team/signing),
    version above 1.2.13, AVIV name/icon/launch screen, privacy manifest (`PrivacyInfo.xcprivacy`),
    camera/location/motion usage strings, and only the locales we support (the 60 upstream `.lproj` folders go).
11. **iOS clean start** (like F19 on Android): remove the old app's Realm DB, Keychain items,
    `QuestImageStorage` / `NoteImageStorage` / `FeatureImageStorage` files on first start of the new app.
12. **iOS in-process restart on workspace switch**: code exists (`8a8275ade6`), test on a device.
13. **Old onboarding / ARKit sidewalk measure** (`UI/Onboarding`, `UI/Camera/MeasureSidewalkView`): only reached from
    the old UIKit screens (`LoginViewController`, `MapViewController`). Looks unused; confirm, then skip.

## 4. Phases

| Phase | Content | Mostly |
|---|---|---|
| A | iOS app identity + clean start + first run on a real iPhone (10, 11, 12); verify photos/bearing, login, workspace switch | iOS |
| B | Rest of Phase 2 shared: refresh timer, force update, deep link, workspace search/filter (1, 2, 3, 5) | common |
| C | Biometric login (4) | common + expect/actual |
| D | Accessibility Mode (7) | common |
| E | Auto-capture via PointNMap (8) | common logic + Swift bridge |
| F | French strings (9), Firebase (6) | common + both |

Each phase: tests in `commonTest` (MockEngine, no real servers), verify on the Android emulator and on an iPhone,
update `PROGRESS.md` and `UPSTREAM_TOUCHPOINTS.md`.
