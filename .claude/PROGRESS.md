# AVIV ScoutRoute KMP port: progress log

Read this first when resuming. The full plan is
`/Users/rajeshkantipudi/work-vindago/GoInfoGame/Android/GoInfoGame-Android/.claude/KMP_PORT_PLAN.md`
(§0 = decisions). The list of places we touch upstream code is in `UPSTREAM_TOUCHPOINTS.md` (next to this file).

## Setup (done 2026-11-18)
- Repo: this StreetComplete clone. **Local only, never push.** Branch `kmp-port`, created from tag `v64.1` (`f8a754b16`).
  `master` = untouched upstream mirror.
- Remotes (push disabled on both via `no_push`):
  - `origin` = upstream streetcomplete (fetch only, for the monthly merges)
  - `asr` = local path to GoInfoGame-Android; reference branch **`aviv-dev-latest`** (`a27e216fc2`, includes Panoramax)
- Decisions D1–D6 are all settled (see the plan's §0): iOS in scope, feature freeze on `aviv-dev-latest`,
  KartaView dropped, clean start / re-login OK, one developer, base `v64.1`.
- Build: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :androidApp:assembleDebug`
  (JDK 25, ~1.5 min clean). Unchanged upstream builds fine.
- Unit tests (fastest = desktop JVM):
  `./gradlew :app:desktopTest --tests 'de.westnordost.streetcomplete.aviv.longform.*'`
  Results: `app/build/test-results/desktopTest/`.

## Phase 0 spikes

### (a) Long form as an upstream `Form()` quest: CODE DONE, device check in progress
New package `app/src/commonMain/kotlin/de/westnordost/streetcomplete/aviv/longform/`:
- `LongFormSchema.kt`: immutable @Serializable schema (same JSON keys as the old app). Single-or-array
  dependency / required_value handled by `JsonTransformingSerializer`s, unquoted values read as strings.
- `LongFormAnswers.kt`: pure logic. `LongFormAnswers = Map<questionId, List<String>>`. seedAnswers (pre-fill
  from tags), visibleQuestionIds (fixed point, hiding cascades), numericError (min defaults to 0), hasErrors,
  tagChanges (= port of the old `computeLongFormSubmission` without photos: only changed answers; cleared or
  hidden → tag removed; "recheck" resubmits everything when nothing changed and all visible are answered; off in
  multi-select), hasUnansweredQuestions.
  - Deliberate change vs the old app: questions without a tag or of an unknown type don't count as unanswered
    (in the old app they would keep the pin on the map forever).
- `LongFormContent.kt`: the composable (plain Column, because the bottom sheet already scrolls). Uses upstream
  RadioGroup / CheckboxGroup / TextField2. Error strings are hard-coded English (TODO F14).
- `AddLongForm.kt`: `OsmElementQuestType<LongFormAnswer>`, one instance per workspace element type.
  `name` = element_type. Form = upstream `QuestForm` + LongFormContent.
- `SpikeLongForm.kt`: hard-coded sample schema (Sidewalks, all question kinds). Delete when real workspace data exists.
- Tests: `app/src/commonTest/.../aviv/longform/LongFormTest.kt`: **13/13 passing**.
- Not in the spike: photos / choice follow-ups, remote images (needs an image loader, upstream has none:
  coil3 is likely), custom icons, multi-select, analytics, translated strings.

Device verification status:
- Temporarily registered in `QuestTypesRegistry.kt` as `1000 to AddLongForm(SPIKE_LONG_FORM...)` (marked
  `TODO PHASE 0 SPIKE ONLY - remove`).
- On the emulator: "Sidewalks: Found 235 quests" in logcat, and the pins render. **Tapping a pin did nothing.**
  Cause: upstream `ObjectTypeRegistry` keyed quest types by class simpleName, but quests are stored and looked up by
  `EditType.name` ("Sidewalks"). Fixed in `data/ObjectTypeRegistry.kt` (use `EditType.name`, which defaults to
  the simpleName, so no change for upstream quests; this also allows several AddLongForm instances).
- **VERIFIED on the emulator (2026-11-18, 16:42 build):** tapping a pin opens the form. Existing tags pre-fill
  answers (surface=concrete). Dependent questions show and hide (Other → "Describe the surface"; an obstruction
  checked → severity question). Numeric validation shows "Value should be at least 12" and hides OK. Submitting
  creates one edit: the undo dialog lists exactly `surface concrete→other`, `+ext:gig_surface_other=gravel`,
  `+width=48`, with no tag for the unanswered obstructions question. The star counter goes up.
  - Seen once, not reproduced: the sheet closed right after a checkbox tap. Most likely the tap landed while the
    sheet was still animating open (coordinates shifted). Watch for it.
  - Known: the title is the upstream sidewalk title as a placeholder (TODO F14).
- **Spike (a) is DONE.** Next: spike (b).

### (b) Custom-icon quest pins in maplibre-compose: NOT STARTED (research done)
Findings:
- Upstream pins: `screens/main/map/layers/Pin.kt` (icon = `DrawableResource`, image name `"pin_" + icon.id`),
  `MapImages.addPins(Map<DrawableResource, Painter>)` draws a `PinPainter` → `ResolvedStyleImage` →
  `map.style.images`. `PinsLayers.kt` uses `iconImage = image(feature["icon-image"])`.
  `MapQuestPinsSource.toPins` uses `type.icon`.
- The old app's `CustomIconCache` (androidMain, java.io + BitmapFactory) downloads workspace "custom-icons" URLs
  and caches them by URL hash. Needs a KMP rewrite (Ktor + kotlinx-io or okio).
- Plan: let a Pin carry an image name (or a custom-icon key) as well as a DrawableResource; quest types with a
  custom icon URL expose it; download bytes → `decodeToImageBitmap()` / `decodeToSvgPainter()` (compose
  resources, commonMain) → `PinPainter` → register as `"pin_custom_<hash>"`. Keep the upstream touchpoints
  minimal (Pin, MapQuestPinsSource.toPins, PinsLayers/MapImages).

### (c) Opening the old DB: dropped (clean start decided).

## Gotchas learned
- **Emulator:** API 36 images force software rendering ("API level 36 requires GLES 3.1, forcing software
  rendering"). The map is then too slow and pins / the app misbehave. Use AVD `ci_repro_api34_gapis` with `-gpu host`
  (renders on the M4 Pro). Emulator location: `adb emu geo fix -122.3127 47.6587` (UW Seattle, lots of
  `footway=sidewalk`). Upstream shows a 4-page tutorial on first run (tap Next ×3, "Let's go").
- App id of the debug build: `de.westnordost.streetcomplete.debug`, launcher activity
  `de.westnordost.streetcomplete.screens.main.MainActivity` (launch with `monkey -p <id> -c android.intent.category.LAUNCHER 1`).
- `monkey` sometimes doesn't start the app. Use `adb shell am start -W -n de.westnordost.streetcomplete.debug/de.westnordost.streetcomplete.screens.main.MainActivity`.
- For tapping on the device, get exact coordinates from `adb shell uiautomator dump` (Compose text nodes include
  bounds) and wait about 4 s after opening a quest: the bottom sheet animates, so coordinates taken too early are wrong.
- Two `adb` binaries exist (`/opt/homebrew/bin/adb` and the SDK one); use the SDK one consistently.
- Don't run several gradle builds in parallel: they clash and silently leave an old APK. Check the APK timestamp.
- Android Studio's Compose preview rendering fails for this KMP module (even upstream's own previews), so
  check UI on a device.
- Kotlin test names in commonTest: no commas in backticked names (illegal on some targets).

## Uncommitted state on `kmp-port` (nothing committed yet)
- `settings.gradle.kts`: foojay toolchain-resolver plugin (added by Android Studio)
- the new `aviv/longform/*` files + test
- `data/ObjectTypeRegistry.kt` fix
- `quests/QuestTypesRegistry.kt`: temporary spike registration
- this file and `UPSTREAM_TOUCHPOINTS.md`
