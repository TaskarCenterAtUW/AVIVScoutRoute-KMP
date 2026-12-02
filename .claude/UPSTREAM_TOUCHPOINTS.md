# Upstream touchpoints

Every place where our port changes upstream StreetComplete files (our own code lives in `…/aviv/…`).
Keep this list short and up to date: these are the places to check during each upstream merge.

| File | Change | Why | Permanent? |
|---|---|---|---|
| `settings.gradle.kts` | foojay toolchain-resolver plugin | lets Gradle provision the JDK toolchain | yes, unless upstream adds it |
| `app/src/commonMain/.../data/ObjectTypeRegistry.kt` | register by `EditType.name` instead of `::class.simpleName`; allow an empty registry (`maxOfOrNull`) | one quest class (`AddLongForm`) is registered once per workspace element type; quests are looked up by `EditType.name` | yes |
| `gradle/libs.versions.toml`, `app/build.gradle.kts` | `androidsvg` library (androidMain) | SVG custom icons on Android | yes (or replaced by coil3 later) |
| `app/src/commonMain/.../CommonModule.kt` | `includes(avivModule)`; `QuestTypeRegistry` → `avivQuestTypeRegistry()` and `OverlayRegistry` → empty when `hideUpstreamFeatures`; `UserLoginSource`/`UserAccessTokenSource` → `TdeiLoginController`; shared `HttpClient` gets `installTdeiAuth`; the 5 OSM API clients get `workspaceOsmApiUrl(OSM_API_URL)`; 2 imports | our Koin module; F16; F3 TDEI login; F2 per-workspace OSM proxy | yes |
| `app/src/commonMain/.../screens/main/map/layers/Pin.kt` | `customIconUrl` field + `icon-image-custom` feature property | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/layers/PinsLayers.kt` | `CustomPinIconsEffect(...)` call; `iconImage = coalesce(custom, default)` | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/MapImages.kt` | `add` generic over the key; `addCustomPins`; `createPin` extracted | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/sources/MapQuestPinsSource.kt` | `toPins` passes `HasCustomPinIcon.customPinIconUrl` | custom quest pin icons | yes |
| `androidApp/build.gradle.kts` | AVIV block **appended at the end**: applicationId `net.opentoall.aviv.scoutroute` (debug keeps upstream's `.debug` suffix), versionCode/Name from `gradle.properties` | F1 branding; appended so upstream's own lines merge cleanly | yes |
| `androidApp/src/main/AndroidManifest.xml` | `icon`/`roundIcon`/`label` → `@mipmap/aviv_launcher_icon(_round)`, `@string/aviv_app_name` (our new res files) | F1 branding | yes |
| `app/src/commonMain/.../screens/MainNavViewModel.kt` | `shouldShowIntroTutorial` false when `hideUpstreamFeatures` | F16: no tutorial | yes |
| `app/src/commonMain/.../screens/main/MainViewModelImpl.kt` | `ensureLoggedIn` skipped when `hideUpstreamFeatures` | F16: no automatic OSM login prompt (TDEI login in Phase 2) | until Phase 2 decides |
| `app/src/commonMain/.../screens/main/MainMenuDialog.kt` | profile/login, about, team mode entries hidden when `hideUpstreamFeatures` | F16: menu = Settings + Download, like the old app | yes |
| `app/src/commonMain/.../screens/main/controls/MainScreenControls.kt` | stars counter and messages button hidden when `hideUpstreamFeatures` | F16 (the main screen gets reworked in F9, Phase 4) | yes |
| `gradle.properties` | `aviv.versionName` / `aviv.versionCode` appended | F1: one source for our version | yes |
| `app/build.gradle.kts` | AVIV block **appended at the end**: `avivSecret()`, BuildKonfig `VERSION_NAME` override (our version → user agent), `PANORAMAX_{DEV,STAGE,PROD}_ACCESS_TOKEN` | F1 version + secrets (git-ignored `secrets.properties`, see `secrets.properties.example`) | yes |
| `.gitignore` | `/secrets.properties` | F1 secrets | yes |
| `app/src/commonMain/.../ApplicationConstants.kt` | `NAME = "AVIV ScoutRoute Android"`, `MAX_DOWNLOADABLE_AREA_IN_SQKM = 3.0`, `ERROR_REPORTS_EMAIL = "helpdesk@tdei.us"` (old app's values) | F1: user agent / changeset tags / behaviour like the old app | yes |
| `app/src/commonMain/.../ui/theme/Theme.kt` | colors → `AvivLightColors` / `AvivDarkColors` (`aviv/theme/AvivColors.kt`) | F1 brand colors (upstream is Material 2; the old app was Material 3) | yes |
| `app/src/commonMain/.../screens/settings/SettingsScreen.kt` | Quests category, language, messages, restore hidden quests hidden when `hideUpstreamFeatures` | F16: settings like the old app (sync; theme, zoom buttons, keep screen on; delete cache) | yes |
| `app/src/commonMain/.../data/upload/Uploader.kt` | skip `VersionIsBannedChecker` (StreetComplete's server) when `hideUpstreamFeatures` | F16: no requests to streetcomplete.app; force update comes with F4 | yes |
| `app/src/commonTest/.../OpenChangesetsManagerTest.kt` | expects `QUESTTYPE_TAG_KEY` instead of the literal `"StreetComplete:quest_type"` | F1 changed `ApplicationConstants.NAME` | yes |
| `app/src/androidMain/.../AndroidModule.kt`, `app/src/iosMain/.../IosModule.kt`, `app/src/desktopMain/.../DesktopModule.kt` | database file name = `workspaceDatabaseName(CurrentWorkspaceStore.current)` instead of `ApplicationConstants.DATABASE_NAME` (one line each) | F2: one database per workspace | yes |
| `androidApp/src/main/kotlin/.../StreetCompleteApplication.kt` | `AvivCleanStart.runIfNeeded(this)` before `startKoin` | F19: delete the old app's data once after the update | yes |
| `androidApp/src/main/AndroidManifest.xml`, `app/src/androidMain/.../ui/util/photo/PhotosUtils.android.kt` | FileProvider authority `${applicationId}.files` instead of `.fileprovider` | the old app's debug build hard-coded `net.opentoall.aviv.scoutroute.debug.fileprovider`, which blocked installing our `.debug` build next to it | yes |
| `app/src/commonMain/.../data/quest/VisibleQuestsSource.kt` | note quests hidden when `hideUpstreamFeatures` (`isHiddenNoteQuest`, both visibility paths) | F16: upstream filters note quests only by hidden/team mode, not by type, so the empty registry didn't hide them; the old app showed none | yes |
| `app/src/commonMain/.../data/user/UserUpdater.kt` | `update()` returns early when `hideUpstreamFeatures` | F16: no OSM user details / avatar / StreetComplete statistics after a TDEI login | yes |
| `app/src/commonTest/.../data/quest/VisibleQuestsSourceTest.kt` | sets `AvivFeatures.hideUpstreamFeatures = false` in setUp, back to true after | tests upstream's (note quest) behaviour; the flag is a `var` for this | yes |
| `app/src/commonMain/.../App.kt` | `MainNavHost` wrapped in `AvivShell { }` when `hideUpstreamFeatures` | F3/F4: login + workspace list before the main screen, without new upstream routes | yes |
| `app/src/commonMain/.../screens/main/MainMenuDialog.kt` (again) | "Switch workspace" entry (instead of team mode) → `AvivShellNavigator.showWorkspaceList()` | F4 | yes |
| `app/src/commonMain/.../screens/main/controls/MainScreenControls.kt` (again) | new optional param `avivTopControls`; when set it is drawn outside the insets padding instead of upstream's top controls | F9: the old app's top bar | yes |
| `app/src/commonMain/.../screens/main/MainScreen.kt` | passes `avivTopControls = AvivTopControls(...)` (unsynced count, upload/download handlers, settings) | F9 | yes |
| `app/src/commonMain/.../screens/settings/SettingsEntries.kt` | `Route.Settings` shows `AvivProfileScreen` (old "My Profile") | F12 | yes |
| `app/src/commonMain/.../data/preferences/Preferences.kt` | `showZoomButtons` default (and its listener default) = `hideUpstreamFeatures` (on) | F12: on by default like the old app | yes |
| `iosApp/iosApp/Info.plist` | `CFBundleDisplayName` = `AVIV ScoutRoute` (PRODUCT_NAME / bundle id still upstream's) | F1 branding on iOS | yes (bundle id, icon in Phase 6) |
| `iosApp/iosApp/iOSApp.swift`, `app/src/iosMain/.../Koin.kt` | `initKoin(debuggable:)` from Swift `#if DEBUG` → `iosDebuggableBuild`; Koin start split into `startAppKoin()` + `restartKoin()` (clears `Log.instances`, stop/start Koin), background task registered only on the first start | environment selector in iOS Debug builds (`Platform.isDebugBinary` was false); in-process restart when a workspace is opened (iOS can't relaunch itself) | yes |
| `app/src/iosMain/.../MainViewController.kt` | `App(...)` wrapped in `RestartableContent { }` (`aviv/workspace/AppRestarter.ios.kt`) | in-process restart (`aviv/workspace/InProcessAppRestart.kt`): "opening workspace" screen, clear view models, restart Koin, fade the app in under a new key | yes |
| `androidApp/.../screens/main/MainActivity.kt` | content wrapped in `RestartableActivityContent(this) { }` (`aviv/workspace/InProcessAppRestart.android.kt`) | in-process restart on Android too (no process kill): "opening workspace" screen, clear view models, restart Koin, `recreate()` the activity, fade in | yes |
| `androidApp/.../StreetCompleteApplication.kt` | implements `KoinRestartable` (`restartKoin()`: clear `Log.instances`, stop/start Koin, initialize); `cacheTrimmer`/`applicationInitializer` via `get()` instead of `by inject()` | in-process restart; the lazies would keep the old Koin's objects | yes |
| `app/src/iosMain/.../IosModule.kt` | `IosPeriodicCleaner { KoinPlatform.getKoin().get<Cleaner>()... }` instead of the module scope's `get()` | the background task (registered once) must use the current Koin after a restart | yes |
| `iosApp/iosApp.xcodeproj/project.pbxproj` | "Compile Kotlin Framework" script: after Gradle, delete the linked app binaries when the Kotlin framework is newer | the framework is autolinked, so Xcode never relinked after Kotlin-only changes (stale Kotlin code in the app) | until upstream fixes it |
