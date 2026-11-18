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
- **Spike (a) is DONE.**

### (b) Custom-icon quest pins in maplibre-compose: DONE (verified on the emulator 2026-11-18)
New package `aviv/icons/`:
- `CustomIconCache.kt`: KMP rewrite of the old cache (Ktor + kotlinx-io). The file name is a SHA-256 key of the URL
  (`customIconKey`). Concurrent requests share one download, non-images (HTML from an expired link) are never stored,
  temp file + atomicMove. Folder: `<platform cache dir>/aviv_custom_icons` (parent of `AvatarsCacheDirectory`,
  so no platform module changes). NOTE: the old app used filesDir (never evicted); the cache dir may be evicted
  by the OS, in which case icons are downloaded again. Revisit if offline-first matters here.
- `HasCustomPinIcon.kt`: quest types with `customPinIconUrl`. `AddLongForm` implements it: `element_type_icon` →
  built-in `quest_<name>` drawable first (via `Res.allDrawableResources`), else `custom-icons` entry with
  `type == "quest"` (same order as the old app). Schema: `LongFormResponse.customIcons` / `CustomIcon`.
- `CustomPinIcons.kt`: `CustomPinIconsEffect(urls, mapImages)` downloads, decodes (SVG or raster) and calls
  `MapImages.addCustomPins`. Retries missing icons after 30 s, 60 s, … (capped at 5 min).
- `SvgDecoder.kt` expect/actual: `nonAndroidMain` = compose-resources `decodeToSvgPainter` (Skia only);
  `androidMain` = AndroidSVG 1.4 rendered to a bitmap (new dependency `libs.androidsvg`).
- `aviv/AvivModule.kt`: our Koin module, included from `commonModule`.
- Map: `Pin.customIconUrl` → feature property `icon-image-custom`; the pins layer uses
  `coalesce(image(custom), image(default))`, so the built-in icon shows until the custom image is in the style.
- Tests: `CustomIconCacheTest` 7/7 (desktop JVM).
- Verified: custom SVG (pinhead lantern) pins render; offline with an empty cache → built-in icon; network back →
  pins switch to the custom icon without a restart (MapLibre does redraw when an image is added later); tapping a
  custom pin opens the form.
- Not done (F8): custom icon in the form header, edit history, statistics, quest settings list,
  "quest solved" animation. Those use `EditType.icon: DrawableResource` everywhere; needs a small
  `@Composable questIconPainter(type)` helper used in those places.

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

## Phase 1: Foundation (started 2026-11-18)
- **F1 branding, part 1: DONE** (`7e405e57dc`). applicationId `net.opentoall.aviv.scoutroute`, versionCode 100 / 2.0.0
  (old app: 1.2.12 / 21), debug build without `.debug` suffix (like the old app), launcher icon + "AVIV ScoutRoute"
  (the old app had that name only in debug; release said "StreetComplete"). All in an AVIV block appended at the end
  of `androidApp/build.gradle.kts`, plus new res files. Verified on the emulator.
  Still open in F1: compose theme/colours (reskin), BuildKonfig secrets (Panoramax tokens; needed in Phase 4),
  google-services/Firebase (F13, Phase 2), release signing (keystore.properties mechanism exists upstream),
  `avivscr://` login deep link (Phase 2, F3), app name in composeResources (`app_name`, F14).
- **F16 hide upstream features: DONE** (`93763673dc`). `aviv/AvivFeatures.hideUpstreamFeatures` (one flag, nothing
  deleted). Our registry `aviv/AvivQuestTypeRegistry.kt` (spike long form only); upstream `QuestTypesRegistry.kt`
  is unmodified again. Verified: fresh start → map directly, menu = Settings + Download, no stars/messages/overlays,
  pins open the form. Full desktop suite 2498/0.
  Not hidden yet (decide in F9/F12): settings screen entries (quest selection, overlays, …), upstream deep links
  (`streetcomplete.app`, `streetcomplete://`; the old app also kept them), the upload-without-login dialog
  (Phase 2 maps "logged in" to TDEI).
- **F2 workspace data layer: DECIDED "side by side, like the old app" (user, 2026-11-18). Design notes, not coded yet:**
  How the old app does it (read from `aviv-dev-latest`):
  - `Preferences.workspaceId` = the current workspace. DAOs read it implicitly at query time
    (`OsmQuestDao(db, preferences)`: put/get/delete/bbox all add `AND workspace_id = <current>`).
    `OsmQuestKey` got `var workspaceId`. 56 commonMain files mention workspace_id.
  - Network: `WorkspaceConfigProvider { osmBaseUrl, workspaceToken, workspaceId, userId }`; MapDataApiClient,
    ChangesetApiClient, NotesApiClient use `osmBaseUrl` + header `X-Workspace: <id>`, always the CURRENT workspace.
  - Quest types: the registry is mutable (`questTypeRegistry.addItem(...)` in MainActivity.doLongForm), plus
    `allEditTypes.unknownTypeFallback` (edits of element types no longer in the schema still load) and
    `visibleQuestsSource.clearAllCaches()` after switching. WorkSpaceActivity empties the registry when no workspace is open.
  Problems found, to fix rather than copy:
  1. `osm_quests` PRIMARY KEY doesn't include `workspace_id`: the same element+quest type in two workspaces
     overwrite each other. Include it in the PK (and in the hidden-quests PK).
  2. Map data tables (nodes/ways/relations/geometry) are NOT scoped by workspace, and nothing clears them on a
     switch. If element ids are not unique across TDEI workspaces, workspace B can show/edit workspace A's
     elements with the same id. OPEN QUESTION for the user/team: are ids unique across workspaces?
     If not: scope map data too, or clear map data on switch (pending edits keep their own element copies).
  3. Implicit global in DAOs makes tests and reasoning hard; prefer a `CurrentWorkspace` source injected
     where needed (same behaviour).
  Port approach: our schema additions via an AVIV-owned idempotent migration (check `PRAGMA table_info`,
  `ALTER TABLE ADD COLUMN`, `CREATE TABLE IF NOT EXISTS`), run after upstream's DatabaseInitializer, so we never
  claim upstream DB version numbers (their next release may add version 23 with other contents).
  Order: CurrentWorkspace source + prefs → osm_quests/hidden → edits (+ uploader filter) → notes → statistics.
  Conflicts / discarded notices / photos belong to F6/F7 and get their workspace_id then.
- F19 clean start, F14 strings: not started.

## Commits on `kmp-port`
- `753b3b3aed` Phase 0a (long form spike). Backup bundles: `~/work-vindago/backups/streetcomplete-kmp-port-*.bundle`
  (`git bundle create <file> v64.1..kmp-port`).
- `fcf9007c09` Phase 0b (custom pin icons).
- `7e405e57dc` Phase 1 F1 part 1, `93763673dc` Phase 1 F16.

## Next step
Get the user's answer on the F2 design (see Phase 1 above), then F2, F19, F14, and the rest of F1.
