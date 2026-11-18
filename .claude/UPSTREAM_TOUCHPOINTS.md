# Upstream touchpoints

Every place where our port changes upstream StreetComplete files (our own code lives in `…/aviv/…`).
Keep this list short and up to date: these are the places to check during each upstream merge.

| File | Change | Why | Permanent? |
|---|---|---|---|
| `settings.gradle.kts` | foojay toolchain-resolver plugin | lets Gradle provision the JDK toolchain | yes, unless upstream adds it |
| `app/src/commonMain/.../data/ObjectTypeRegistry.kt` | register by `EditType.name` instead of `::class.simpleName` | one quest class (`AddLongForm`) is registered once per workspace element type; quests are looked up by `EditType.name` | yes |
| `app/src/commonMain/.../quests/QuestTypesRegistry.kt` | `1000 to AddLongForm(SPIKE_LONG_FORM…)` | Phase 0 spike only | **no: remove** (replaced by the workspace-driven registry in Phase 1/3) |
| `gradle/libs.versions.toml`, `app/build.gradle.kts` | `androidsvg` library (androidMain) | SVG custom icons on Android | yes (or replaced by coil3 later) |
| `app/src/commonMain/.../CommonModule.kt` | `includes(avivModule)` | registers our Koin module | yes |
| `app/src/commonMain/.../screens/main/map/layers/Pin.kt` | `customIconUrl` field + `icon-image-custom` feature property | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/layers/PinsLayers.kt` | `CustomPinIconsEffect(...)` call; `iconImage = coalesce(custom, default)` | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/MapImages.kt` | `add` generic over the key; `addCustomPins`; `createPin` extracted | custom quest pin icons | yes |
| `app/src/commonMain/.../screens/main/map/sources/MapQuestPinsSource.kt` | `toPins` passes `HasCustomPinIcon.customPinIconUrl` | custom quest pin icons | yes |
| `androidApp/build.gradle.kts` | AVIV block **appended at the end**: applicationId `net.opentoall.aviv.scoutroute`, versionCode 100 / 2.0.0, no `.debug` suffix | F1 branding; appended so upstream's own lines merge cleanly | yes |
| `androidApp/src/main/AndroidManifest.xml` | `icon`/`roundIcon`/`label` → `@mipmap/aviv_launcher_icon(_round)`, `@string/aviv_app_name` (our new res files) | F1 branding | yes |
