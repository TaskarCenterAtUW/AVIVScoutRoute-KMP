# Upstream touchpoints

Every place where our port changes upstream StreetComplete files (our own code lives in `…/aviv/…`).
Keep this list short and up to date: these are the places to check during each upstream merge.

| File | Change | Why | Permanent? |
|---|---|---|---|
| `settings.gradle.kts` | foojay toolchain-resolver plugin | lets Gradle provision the JDK toolchain | yes, unless upstream adds it |
| `app/src/commonMain/.../data/ObjectTypeRegistry.kt` | register by `EditType.name` instead of `::class.simpleName`; allow an empty registry (`maxOfOrNull`) | one quest class (`AddLongForm`) is registered once per workspace element type; quests are looked up by `EditType.name` | yes |
| `gradle/libs.versions.toml`, `app/build.gradle.kts` | `androidsvg` library (androidMain) | SVG custom icons on Android | yes (or replaced by coil3 later) |
| `app/src/commonMain/.../CommonModule.kt` | `includes(avivModule)`; `QuestTypeRegistry` → `avivQuestTypeRegistry()` and `OverlayRegistry` → empty when `hideUpstreamFeatures` | our Koin module; F16 | yes |
| `app/src/commonMain/.../screens/main/map/layers/Pin.kt` | `customIconUrl` field + `icon-image-custom` feature property | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/layers/PinsLayers.kt` | `CustomPinIconsEffect(...)` call; `iconImage = coalesce(custom, default)` | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/MapImages.kt` | `add` generic over the key; `addCustomPins`; `createPin` extracted | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/sources/MapQuestPinsSource.kt` | `toPins` passes `HasCustomPinIcon.customPinIconUrl` | custom quest pin icons | yes |
| `androidApp/build.gradle.kts` | AVIV block **appended at the end**: applicationId `net.opentoall.aviv.scoutroute`, versionCode 100 / 2.0.0, no `.debug` suffix | F1 branding; appended so upstream's own lines merge cleanly | yes |
| `androidApp/src/main/AndroidManifest.xml` | `icon`/`roundIcon`/`label` → `@mipmap/aviv_launcher_icon(_round)`, `@string/aviv_app_name` (our new res files) | F1 branding | yes |
| `app/src/commonMain/.../screens/MainNavViewModel.kt` | `shouldShowIntroTutorial` false when `hideUpstreamFeatures` | F16: no tutorial | yes |
| `app/src/commonMain/.../screens/main/MainViewModelImpl.kt` | `ensureLoggedIn` skipped when `hideUpstreamFeatures` | F16: no automatic OSM login prompt (TDEI login in Phase 2) | until Phase 2 decides |
| `app/src/commonMain/.../screens/main/MainMenuDialog.kt` | profile/login, about, team mode entries hidden when `hideUpstreamFeatures` | F16: menu = Settings + Download, like the old app | yes |
| `app/src/commonMain/.../screens/main/controls/MainScreenControls.kt` | stars counter and messages button hidden when `hideUpstreamFeatures` | F16 (the main screen gets reworked in F9, Phase 4) | yes |
