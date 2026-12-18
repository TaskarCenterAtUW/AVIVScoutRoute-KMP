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
- **Selected quest (2026-12-14): DONE**: its pin and the off-screen pointer show the custom icon too
  (`rememberCustomPinIconPainter`), like the old app. Built-in icon while loading / on failure.
- **Everywhere else (2026-12-14, user: undo and Manage Quests still showed the sidewalk icon): DONE**, beyond the
  old app: edit history row + map pins + selected edit pin, Manage Quests (upstream row and AVIV's list), conflict
  sheet, "quest solved" animation. `customPinIconUrlOf(type|edit)`, `QuestTypeIcon`. Form header and statistics
  are hidden in AVIV. Earlier note:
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
- **F1 branding: DONE** (`7e405e57dc`, `3775582d76`). applicationId `net.opentoall.aviv.scoutroute`; debug builds KEEP
  upstream's `.debug` suffix (user decision 2026-11-18: install next to production; the plan's "debug installs over
  production" no longer applies). Version 2.0.0 / 23 in `gradle.properties` (old app ended at 22 / 1.2.12) (`aviv.versionName/Code`), also used for
  `BuildConfig.VERSION_NAME` (user agent). Launcher icon + "AVIV ScoutRoute". Constants like the old app
  (`NAME = "AVIV ScoutRoute Android"` → user agent, changeset `created_by` and `<NAME>:quest_type`; 3 km² max download;
  helpdesk@tdei.us). Brand colors `aviv/theme/AvivColors.kt` (Material 2 versions of the old M3 scheme).
  Panoramax tokens in BuildConfig from env vars or git-ignored `secrets.properties` (copied the three Panoramax lines
  from the old repo's file; see `secrets.properties.example`).
  Left for later: Firebase/google-services (F13, Phase 2; note: a google-services.json must then also contain the
  `.debug` package), ~~`avivscr://` login deep link (F3)~~ (done 2026-12-14, see below), release signing (upstream's keystore.properties mechanism,
  file not copied), composeResources `app_name` (F14).
- **F16 hide upstream features: DONE** (`93763673dc`, `0e3a580813`). `aviv/AvivFeatures.hideUpstreamFeatures` (one flag,
  nothing deleted). Hidden: upstream quests (our registry `aviv/AvivQuestTypeRegistry.kt`) and overlays, tutorial,
  automatic OSM login prompt, menu profile/about/team mode (menu = Settings + Download), stars counter, messages
  button, settings Quests category/language/messages/restore hidden (settings = auto upload; theme, zoom buttons,
  keep screen on; delete cache — same as the old app), the banned-versions request to streetcomplete.app.
  Kept like the old app: upstream deep link `streetcomplete://`. The `http(s)://streetcomplete.app/s` intent filter was
  removed 2026-12-15 (user): Play Console flagged it on the old app (autoVerify fails, we don't own the domain).
  Open: statistics from streetcomplete.app (only after OSM login, which is hidden; decide with TDEI login in Phase 2),
  note photos via streetcomplete.app (only from "leave note", decide in F5), map tiles = upstream's JawgMaps setup
  (check whether we may use it / need our own key).
- **F2 workspace data layer: DESIGN = ONE DATABASE PER WORKSPACE (user, 2026-11-18). Foundation DONE.**
  Why: element ids may NOT be unique across workspaces (user), so map data must be separated too. The old app's
  `workspace_id`-in-every-query approach would have to cover nodes/ways/relations/geometry/tiles/notes/changesets as
  well (most upstream DAOs, and any missed filter leaks data). Old app behaviour kept: each workspace's data
  (incl. unsynced edits) stays; only the CURRENT workspace's edits are shown/uploaded (old app filtered every query
  by the current workspace_id, same result).
  Code (`aviv/workspace/`):
  - `Environment` (ported enum: DEV/STAGE/PROD URLs, Panoramax base URL + token), `WorkspaceRef(environment, id)`
    stored as "DEV:42" (`parseWorkspaceRef`), `workspaceDatabaseName` → `aviv_ws_dev_42.db`, no workspace →
    `aviv_no_workspace.db` (never the old app's `aviv.db` / `aviv_v2.db`).
  - `CurrentWorkspaceStore`: Android uses its own SharedPreferences file `aviv_settings` (was `aviv_workspace`) with commit=true (upstream's
    settings use apply(), which could be lost when the process ends right after).
  - UPDATE 2026-11-30: opening a workspace now restarts IN-PROCESS on Android and iOS (`InProcessAppRestart`: "Opening
    workspace…" screen → app composition disposed → view models cleared → `Log.instances` cleared → stopKoin/startKoin →
    Android `recreate()`s MainActivity, iOS re-keys the root → fade in). The earlier process-kill restart looked bad. Every
    app start shows the workspace list (no back button) except the start right after opening one
    (`CurrentWorkspaceStore.consumeJustOpened`). Verified on the emulator: two switches in one process, a new DB each time.
  - (original) `WorkspaceSwitcher.switchTo(ws)`: store + `AppRestarter.restart()`. Android: start launcher activity with
    NEW_TASK|CLEAR_TASK, then `Runtime.exit(0)` (in-process Koin reload rejected: Application fields, `Log.instances`
    (DatabaseLogger), AutoSyncer etc. would keep the old DB). Desktop: quits. iOS: TODO Phase 6 (Koin reload + root UI).
  - The 3 platform modules open `store.databaseName` (since 2026-12-14 one database per workspace AND user).
  - Verified on the emulator: fresh start → `aviv_no_workspace.db`; store DEV:42 → `aviv_ws_dev_42.db` with its own
    downloaded data, the other DB untouched; switchTo(DEV:7) (temporary menu hook, reverted) → process restarted
    (pid 12065 → 12208), MainActivity back on top, `aviv_ws_dev_7.db` created; switching to the same workspace is a
    no-op. Tests `WorkspaceRefTest` 4/4; full suite 2502/0. iOS simulator target compiles (`:app:compileKotlinIosSimulatorArm64`).
  Still to do for F2 (with Phase 2, where workspaces get selected): per-workspace OSM API URL + `X-Workspace` header +
  token for MapDataApiClient / ChangesetApiClient / NotesApiClient (old `WorkspaceConfigProvider`), the long-form quest
  types per workspace (registry built at startup from the current workspace's schema, which needs to be stored
  per workspace), and what "no workspace" shows (Phase 2: login / workspace list instead of the map).
  The old app's in-DB workspace tables (`WorkSpaceTable`/`WorkspaceDao`) are probably not needed: check in Phase 2.
- **F19 clean start: DONE** (`2c0bef9a42`). `aviv/AvivCleanStart` (androidMain), called first in
  `StreetCompleteApplication.onCreate` (before Koin). Deletes once (marker `aviv_app.xml` / `clean_start_done_version`):
  `aviv.db`, `aviv_v2.db`, default prefs file (same name upstream uses!), `secure_prefs` + Keystore alias
  `my_app_secure_key`, `files/custom_icons`, the cache dir, `no_backup/androidx.work.workdb*`. Keeps Firebase's files
  (same project later, F13). Verified with the REAL old APK 1.2.12 (`GoInfoGame-Android/app/build/outputs/apk/debug/
  app-debug.apk`, Nov 10): installed the new app over it (temporary no-suffix build), exactly those were deleted,
  fresh start, second start deletes nothing. iOS (replacing GoInfoGame-iOS, same bundle id): own clean start in Phase 6.
  Found + fixed: the old DEBUG build hard-coded FileProvider authority `net.opentoall.aviv.scoutroute.debug.fileprovider`
  = our debug build's `${applicationId}.fileprovider` → INSTALL_FAILED_CONFLICTING_PROVIDER for testers with the old
  debug build. Ours is now `${applicationId}.files`.
- **F14 strings: DONE** (`f8477fa52e`). `composeResources/values/aviv_strings.xml`, all keys `aviv_`-prefixed (no clash
  with future upstream keys), the old app's ~60 added strings (English only; it had none translated). Long-form errors
  and titles use them (titles like the old app: sidewalks/crossings upstream titles, else "Is there a curb here?").
  Not done: hard-coded English inside the old Kotlin code gets moved into this file as each feature is ported.
  Visible upstream text still saying "StreetComplete": crash dialog ("Oh no, StreetComplete crashed last time!") →
  decide with Crashlytics in F13.
- F16 addition (`f8477fa52e`): note quests ("?" pins) hidden in `VisibleQuestsSource` (they bypass the registry).
- **Phase 1 DONE** (2026-11-18), apart from the items noted above as later-phase.

## Phase 2: Auth & shell (started 2026-11-18)
Read first: the old repo's project memory `project_session_expired_logout.md` (7 causes) and `feedback_never_hit_real_osm_in_tests.md`.
- **F3 TDEI auth data layer: DONE** (`6b3e33abed`, `84917dd504`). `aviv/auth/`:
  - `TdeiAuthApi` (authenticate, refresh with retryOnTransientHttpFailure, user profile), own plain HttpClient
    `named("tdeiAuthClient")`. Typed `TdeiAuthException`: InvalidCredentials, Rejected (= session over), Unavailable
    (5xx/429), NoConnection, UnexpectedResponse, HttpError. UI maps them to the old app's texts (aviv_strings).
  - `TdeiSession` (bound to its Environment; access/refresh token + absolute expiry times, userId/name, email) in
    `SettingsTdeiSessionStore` (one JSON value, synchronously written `aviv_settings`).
  - `TdeiLoginController` = upstream's `UserLoginSource`/`UserAccessTokenSource` (bound in CommonModule): login stores
    nothing unless the profile call succeeds; `refreshProactively` ends the session only on Rejected;
    `refreshAfterUnauthorized` ends it on any failure (old app's decision 09-24); `checkSessionOnStart` (refresh token
    expired); `sessionExpired` SharedFlow (replay 1, consume after showing); logs tag `AuthExpiry`.
  - `installTdeiAuth` on upstream's shared HttpClient: Bearer + `X-Workspace` ONLY for the session environment's TDEI
    hosts (old app sent the token to every host but GitHub); 401 → refresh once → repeat.
  - upstream's 5 OSM API clients: base URL `workspaceOsmApiUrl()` = current workspace env's `osmUrl`; no workspace →
    `https://no-workspace.invalid/api/0.6/` (never real OSM). `UserUpdater` disabled (no OSM user/statistics).
  - Tests (MockEngine only, no real network): TdeiAuthApiTest 9, JwtTest 2, TdeiLoginControllerTest 10,
    TdeiHttpAuthTest 7 (incl. 401 → refresh → retry with expectSuccess).
  - NOT yet: biometric "save credentials" (old SecureCredentialStorage + BiometricHelper; expect/actual Keystore /
    Keychain), ~~deep link login~~ (done 2026-12-14), proactive refresh timer while the app runs (now: at shell
    start if the access token expires within 60 s; afterwards the 401 path refreshes).
- **F4 workspaces + app shell: DONE except end-to-end check** (`3fdf68bbb2`, `2d6488c8bd`, `37cddae788`).
  - `WorkspacesApi` (`/mine?lat&lon&radius=20000&gig_only=true`, details `/{id}`), `parseLongForm` (object with
    "version" or old plain array → 90 days recency), `WorkspaceDetailsStore` (raw details JSON per workspace in
    `avivFilesDir()/workspaces`, persistent), registry built at start from the stored long form (broken element types
    skipped). Tests: 11.
  - `aviv/shell/`: `AvivShell` wraps upstream's `MainNavHost` (App.kt): Login → WorkspaceList → Main.
    `AvivShellViewModel` (screen state, login, workspaces, open workspace = fetch details, check long form, store,
    `WorkspaceSwitcher.switchTo` → restart). `AvivShellNavigator` singleton (main menu "Switch workspace").
    Environment dropdown only in debuggable builds (`isDebuggableBuild()` expect/actual; old app: debug mode). Default
    environment PROD (old default). Location via maplibre `rememberDefaultLocationProvider()`.
  - Verified on the emulator: login screen at start; offline login shows the no-connection text; no OSM traffic while
    no workspace is open.
  - **END-TO-END VERIFIED on STAGE (2026-11-19, user's account, workspace STAGE:371, mock location Hyderabad):**
    login → workspace list → open (restart into `aviv_ws_stage_371.db`) → map data through the proxy (1417 nodes,
    1372 ways) → quest types from the workspace schema (Sidewalks 1343, Kerb 3, Crossings 2) → user answered one →
    changeset #365 created, `UpdateElementTagsAction` uploaded; checked on the server: changeset tags `created_by=AVIV
    ScoutRoute Android 2.0.0`, `AVIV ScoutRoute Android:quest_type=Sidewalks`, `comment=Changes to Sidewalks`, way
    2643036 v4 in changeset 365.
  - Server issues found (report to the TDEI/backend team):
    1. The OSM workspaces proxy answers 406 to `Accept-Encoding: gzip,identity` (upstream's client) but accepts
       `gzip, identity` / `gzip`: header parsing bug. Worked around in `installTdeiAuth` (`1142d9a7ab`): TDEI hosts
       get `Accept-Encoding: gzip` (as the old app sent).
    2. DEV proxy: every `/map` query answers 500 "Lost connection to the database server." (capabilities 200), also
       with a correct header, i.e. a DEV database problem (2026-11-19 morning).
    3. Workspace 371's schema writes a tag key with a space: `ext: large_surface_cracks` (seen on way 2643036).
  - Emulator note: a second emulator (Medium_Phone_API_36, emulator-5556) was running; use `ANDROID_SERIAL=emulator-5554`.
  - NOT yet (rest of F4): force-update check (old `AppForceUpdateHandler`, `Environment.appUpdateVersionCheckUrl`),
    permission handling extras (old `PermissionHandler`), workspace card on the main screen (F9), imagery list (F8),
    `overrideConflicts` use (F6: done 2026-12-14), project-group-roles call (what was it for? check old WorkspaceListScreen).
- **F13 Firebase: DONE (2026-12-15, not committed yet)**. `aviv/telemetry/`: `Telemetry` facade (commonMain),
  `FirebaseTelemetry` (androidMain), `NoTelemetry` on iOS/desktop (Phase 6), global `AvivTelemetry.instance` (for
  quest types, like the old `FirebaseAnalyticsHelper`). Same data as the old app: user id (+ `environment` user
  property / Crashlytics key) via `TelemetryUserUpdater` (Koin `createdAtStart`, so also after a workspace restart),
  `quest_answered` {quest_type} in `AddLongForm.applyAnswerTo` (per element, also multi-select), HTTP metrics of the
  shared client (`installHttpMetrics`, query dropped). Crashlytics replaces upstream's crash dialog (user decision:
  handler not installed when `hideUpstreamFeatures`). google-services.json = old app's (has the `.debug` package:
  debug builds report as their own app). Left out: App Distribution SDK (old app never called it), the Perf Gradle
  plugin (only instruments OkHttp/URLConnection; we use Ktor CIO). BoM 35.3.0, google-services 4.6.0, crashlytics
  plugin 3.0.8. VERIFIED on emulator-5554: Firebase initializes, Crashlytics session has userId + environment, Perf
  logs `workspaces/mine` and `project-group-roles` requests. Not verified: a real crash report in the console,
  release build (no keystore here; its Crashlytics/google-services tasks configure). `HttpMetricsTest` (2).
  **iOS (same day, user asked)**: `iosApp/iosApp/FirebaseTelemetry.swift` implements the Kotlin `Telemetry` and is set
  as `AvivTelemetry.instance` before Koin (Firebase stays a Swift package, no cinterop). SPM firebase-ios-sdk 13.3.0+,
  Crashlytics dSYM upload phase (Release only). Plist = old GoInfoGame-iOS **Release** plist: our iOS bundle id is
  `tech.opentoall.aviv.scoutroute` in Debug too (the old Debug plist is for `com.vindago.goinfogame`), so iOS debug
  builds report into the production iOS app. HTTP metrics (user, same day): only our own requests, like Android:
  Info.plist `firebase_performance_instrumentation_enabled = NO` (no automatic NSURLSession timing, which also timed
  JawgMaps tiles; also turns off automatic screen traces, app start `_as` stays), Swift `startHttpMetric` uses
  `HTTPMetric`; on iOS/desktop the Coil image client also gets `installHttpMetrics` (long-form images, user: keep).
  Verified: only workspaces/mine + project-group-roles + `_as` logged after start; user id/environment in
  Crashlytics + Analytics (simulator, prod). Verified on the iPhone 17 simulator: builds, Firebase configures,
  Analytics + Crashlytics start. NOT verified on iOS: quest_answered (logged in to prod), a crash report. Kotlin/Native crashes reach Crashlytics as a signal crash with a poor
  Kotlin stack (CrashKiOS would improve that, not added). NOTE: the first pbxproj edit was silently reverted by
  something (no Xcode running, no git op); re-applied with scratchpad script, check `grep F13F13 project.pbxproj`.

## Commits on `kmp-port`
- `753b3b3aed` Phase 0a (long form spike). Backup bundles: `~/work-vindago/backups/streetcomplete-kmp-port-*.bundle`
  (`git bundle create <file> v64.1..kmp-port`).
- `fcf9007c09` Phase 0b (custom pin icons).
- `7e405e57dc` Phase 1 F1 part 1, `93763673dc` Phase 1 F16. Phase 1 rest: see Phase 1 above. Phase 2: see Phase 2 above.

## F9 / F12 (user asked 2026-11-19, ahead of the rest of Phase 2; Firebase LAST)
- **Main screen + "My Profile" like the old app: DONE** (`5a8fc22f28`). Reference: the REAL old app 1.2.12 installed
  next to the new debug build on emulator-5554 (package `net.opentoall.aviv.scoutroute`, user logged in to STAGE,
  workspace "Kondapur" 371), screenshots compared side by side.
  - `aviv/ui/AvivTopControls`: top bar (InitialsAvatar → Settings route = My Profile; "Workspace"/title →
    switch-workspace confirmation → `AvivShellNavigator.showWorkspaceList()`; upload button with pending count +
    progress; tune → "Manage Quests" sheet = `VisibleEditTypeController.setVisibility` per workspace quest type),
    download button below right. Slot `avivTopControls` in upstream `MainScreenControls`, drawn outside its insets
    padding so the bar's surface goes behind the status bar. Zoom buttons default ON (old default).
  - `aviv/ui/AvivProfileScreen` (Route.Settings in AVIV mode): header (avatar, email, name), card PREFERENCES (zoom
    buttons, keep screen on as compact switch rows; delete cache, theme via upstream SettingsViewModel), Debug
    (Show Quest Forms, debuggable builds), dashed line, LOGOUT, "Version x".
  - Old-app differences on purpose / not yet: screen reader mode button (F10), imagery list button (F8), biometric
    switch (F3), Low Bandwidth Mode (quest images, F5). Old app showed only Sidewalks in Manage Quests for this workspace
    (it seems to list only some types); ours lists every quest type of the workspace.
  - Old app asks for notification permission at start (POST_NOTIFICATIONS): port with uploads/sync notifications.
  - Gotcha: after adding compose drawables the incremental build can fail with "Unresolved reference
    '_collectCommonMainDrawable0Resources'" → `rm -rf app/build/generated/compose` and rebuild (and check the APK
    timestamp: a failed build leaves the old APK, which `adb install` happily installs).
  - Gotcha: on 2026-11-19 evening the machine load was ~50 (two emulators + gradle); the full suite took 1h12m and the
    real-network upstream test NotesApiClientImplTest timed out (passes on rerun).

## Long-form UI like the old app (2026-12-02, user asked before the rest of Phase 2)
Compared side by side with the REAL old app 1.2.11 on emulator-5554 (DEV, workspace "Rajesh Dev Kondapur New" 1765,
Sidewalks Way #6). Layout taken from the old `cell_long_form_item_image_grid` / `_input` / `_text_entry_item` /
`cell_labeled_image_select` / `dialog_full_image` / `quest_long_form_list`.
- `aviv/images/RemoteImage.kt`: coil3 image loader (one per process, disk cache `<cache>/image_cache`, 2%), spinner while
  loading, failures logged with tag `AvivImages`. Network: OkHttp on Android, Ktor elsewhere (expect/actual
  `addImageNetworkFetcher`). Cause of "images not loading": the emulator resolves raw.githubusercontent.com to an
  unreachable IPv6 address; Ktor CIO tries only that one → ConnectTimeoutException. NOTE: upstream's shared HttpClient is
  also CIO on Android, so the force-update check (also raw.githubusercontent.com) will hit the same problem: test it, maybe
  switch the shared client to OkHttp on Android.
- `LongFormContent.kt` rewritten: 3-column image tiles (150dp, outlined white label, 4dp accent frame when selected, label
  in the middle without image), question image 35% wide, numeric field (grey filled box, "Enter Value") vertically centered
  next to its image, text entry (min 140dp, 255 counter, 100dp image), follow-up prompt (gradient + camera icon), "Submit"
  button (half transparent with errors, toasts for errors / no changes). Long press on an image → full image dialog
  (`LongFormImageDialog.kt`). Plain text styles (the sheet's body1 letter spacing made descriptions wrap).
- Header: upstream bubble kept (user's decision: keep the bubble style and the system font, NOT the old flat sheet with
  Roboto Condensed); title "Sidewalks — Way #6", subtitle "Name : …" / "Intersection : …"; hide (confirmation) + close
  (discard confirmation when changed) via the new `headerActions` slot; no "Uh…" row (`showOtherAnswers = false`).
- `AvivPreferences.lowBandwidthMode` + "Low bandwidth mode" switch first in My Profile → no quest images.
- NOT yet: taking a photo from the follow-up prompt (shows "not available yet"; old camera + photo card + Panoramax, F5).
  Minor difference: the multi-line "Enter text" label sits at the top of the box (old: vertically centered).

## Long-form photos (F7 part 1, 2026-12-02): taking a photo on Android + iOS, upload to Panoramax
- Capture: upstream's FileKit camera launcher (`rememberTakePhotoLauncher`, Android + iOS), file in
  `<avivFilesDir>/photos/long_form_photo_<ms>.jpg`, compressed like the old app (1600px, quality 60) with
  `FileKit.compressImage`, capture time + camera bearing (`aviv/photos/PhotoCapture.kt`). Bearing: Android = port of the
  old CameraBearingSensor (+ declination from the element position); iOS = CoreMotion gravity + calibrated magnetic field,
  same math as Android's getRotationMatrix, declination from CLLocationManager heading — NOT verified on an iPhone yet
  (simulator has no sensors/camera). EXIF bearing: done 2026-12-16, see below.
- Form (`LongFormPhoto.kt`, `LongFormPhotoCard.kt`): old PhotoState transitions (retake keeps what it replaces, remove →
  undoable "marked for removal", orphan discard when no selected choice asks for a photo), old photo card (thumbnail →
  full screen dialog, retake, remove / UNDO). Discarding the form deletes a photo taken in it.
- DESIGN DIFFERENCE vs the old app (no photos table): the answer sets `ext:street_images` to a marker
  `aviv-pending-photo:{json}` (file name, bearing, time, question, quest_id). `PendingPhotoUploader` (hooked into upstream's
  ElementEditsUploader) uploads the photo right before the edit uploads, replaces the marker with the HD URL, persists the
  edit (ElementEditsDao.put) BEFORE deleting the file, and rewrites the marker in later unsynced edits' "value before"
  (retake/remove before the first sync would otherwise conflict). A failed Panoramax upload ends the upload run (later
  edits wait); the old app skipped only that edit + "stuck photo" notice after 3 failures (not ported).
- VERIFIED on the emulator (DEV, workspace 1765, way 6, "Other obstruction" → follow-up): camera opened, photo card shown,
  submit → upload set created/completed, changeset #75, way 6 v17 has `ext:street_images=<panoramax-dev>/api/pictures/
  260a8494-…/hd.jpg` (no marker leaked), the picture is served (200 image/jpeg), local file deleted.
  Not verified on a device: the "Photo from last visit" card, removal/undo submit, discard deleting the file, iOS.
- Tests: `LongFormPhotoTest` 9 (transitions, submission tag changes, marker round trip, preview URL). AVIV 73/73, upstream
  edits-upload 30/30, iOS compiles.
- NOT yet: stuck-photo notice, cleanup of orphaned photo files (edit undone before sync, app killed while the camera was
  open), photos for "Add feature" (ext:image_url1..). (All done later; low-bandwidth thumbnail 2026-12-16.)

## Imagery list (F8 part, 2026-12-02): layers button above the download button
- `aviv/imagery/`: `Imagery` model from the workspace's `imageryListDef` (editor-layer-index format), `availableAt`
  (old point-in-polygon on the map center; no extent = everywhere), `toTileSet` (xyz/tms: `{zoom}`→`{z}`, `{-y}` = TMS,
  `{switch:a,b}`; WMS in EPSG:3857; anything else e.g. Bing or a non-tile URL is left out), `attributionHtml` (shown in
  upstream's attribution button), `SelectedImageryController` (in memory, like the old app: a restart shows the
  default map). `ImageryListSheet` = old bottom sheet (Default + sources, radio, icon; layers icon when the icon is
  missing or fails to load), "Selected: X" toast, "Failed to load imagery list" toast if the definition can't be read.
- Map: raster layer below the roads + the same source again at 50 % above the roads (= old app's half-transparent roads)
  without touching upstream's `MapStyle`; labels hidden but street names (old app hid every non-road layer).
  Difference: the old app also hid barriers/boundaries/oneway arrows; here they show (half transparent).
- VERIFIED on the emulator (DEV workspace 186 "test-imagery-clone-Conconully_City_Test", which has Ohio imagery, map at
  the Ohio Statehouse): list = OSIP + Franklin County 2021/2023 (its "Bing" entry has `url: https://www.bing.com/maps`,
  not a tile URL → left out), Franklin 2023 and OSIP tiles shown with attribution, back to default removes both, outside
  Ohio only "Default imagery". The workspace's icon URLs are dead (404 / redirect to HTML) → fallback icon.
- Tests: `ImageryTest` 11. AVIV 84/84, iOS compiles.
- **BUG found (not from F8, from the in-process restart `8a8275ade6`)**: after opening a workspace, a location change
  crashed the app: `SQLException: connection is closed` in `DownloadedTilesDao.contains` ← `AVariableRadiusStrategy`
  ← coroutine `AutoSyncer` of the *previous* Koin instance (the old DB was closed, its AutoSyncer still ran). Happened
  once in 2 tries. Fix: stop/cancel the old AutoSyncer (and other location/connectivity listeners) before closing the DB
  on restart.
  **FIXED** (2026-12-02): `AutoSyncer.close()` + Koin `onClose`; reproduced 2 of 3 before, then 0 crashes in 3 cold
  workspace opens + 1 in-session switch with 3–4 location changes each.

## Notes from the long-press menu (F5/F7 part, 2026-12-02)
- Upstream's "Create new note" form + NoteEditsUploader kept. Changes: `NotesApiClientImpl.create` as a form body (the
  proxy answered **400** to the URL-parameter POST once the text contained a photo link; text-only notes worked either
  way), note photos to Panoramax (`aviv/photos/PanoramaxNotePhotos`, bound as `PhotoServiceApiClient`; position = the
  note's, time = the edit's, no bearing), "Attached photo:\n<url>" like the old app; a Panoramax failure is a
  `ConnectionException` so the note stays queued.
- `PanoramaxApiClient`: a **409 "same picture has already been sent"** now returns the earlier picture
  (`existing_item_id`) instead of failing; before, a note whose photo was uploaded but whose note POST failed was stuck
  forever (every retry: 409). Also protects the long-form photo retries.
- VERIFIED on the emulator (DEV 1765): text-only note → note #2; note with photo → first try 400 (old client), after
  the fixes the queued note uploaded → note #3 with the Panoramax HD URL (served, 200 image/jpeg).
- Tests: `PanoramaxNotePhotosTest` 2 + `PanoramaxDuplicatePictureTest` 2; upstream NoteEditsUploader 10/10, notes API
  tests pass; AVIV + notes 108/108.
- Note pins ("?") stay hidden (F16, as the old app).

## Add new feature from the long-press menu (F11, 2026-12-02)
- Long-press menu = the old app's: "Create new note", "Add new feature" (only if the workspace's long form has
  `feature-presets`); "Record track" and "Open location in another app" hidden.
- `aviv/createfeature/`: `FeaturePresetsSource` (presets + custom icons of the current workspace's long form),
  `AddFeaturePreset` edit type (one for all presets, as the old app; registered via `AvivEditTypeRegistry` in
  AllEditTypes), `CreateFeatureForm` = old two-step sheet: grid of presets (3 per row; icon = built-in drawable, iD-style
  name, workspace custom SVG, else marker) → "New feature: X", note ("ext:notes"), photos, "Add feature" / Cancel (back
  to the grid). The old app's red pushpin (`ic_aviv_pin_new`), needle tip = where the node goes (map moves under it).
  Close deletes photos taken in the form (not on dispose: activity recreation restores them).
- Photos: `ext:image_url1..n` = pending-photo markers (with `featureType`); `PendingPhotoUploader` now also handles
  `CreateNodeAction`: one upload set, semantics `source=new_feature`, `feature_type=<preset>`, markers → HD URLs (missing
  files left out). NOT ported: adding the new node id to the pictures afterwards (old `addElementIdToNewNodePhotos`).
- VERIFIED on the emulator (DEV 1765): menu, grid with all 4 presets (2 custom SVG icons), Bench + note + photo → node
  30 v1 with `amenity=bench`, `ext:notes`, `ext:image_url1=<panoramax-dev>/api/pictures/5733b0fc-…/hd.jpg` (served);
  closing a form with a photo deleted the file.
- Tests: `CreateFeatureTest` 6 (preset parsing, tags, icons, registry, photo upload via MockEngine, missing files).
  AVIV 94/94, edits/notes uploader tests pass, iOS compiles.
- Edit history shows these edits as "Add new feature" with the pushpin (the old app showed the preset's icon: not yet).

## F11/notes follow-ups (2026-12-03)
- New node id → its Panoramax pictures: `PanoramaxApiClient.addSemantics` (PATCH api/pictures/{id}, `element_id=node/<id>`),
  called by `PendingPhotoUploader.onUploaded` via a new optional `onUploadedEdit` hook of ElementEditsUploader; best
  effort (logged). VERIFIED (DEV 1765): Streetlight + photo → node 31; picture 39605cc0… has semantics element_id=node/31,
  feature_type=Streetlight, source=new_feature, workspace_id=1765 (GET /api/search?ids=…).
- Edit history: new features show their preset's icon (built-in or custom SVG, `findPresetFor` = most specific preset
  whose tags the node has), else the pushpin. VERIFIED (streetlight SVG in the sidebar). The map marker of the selected
  edit still shows the pushpin.
- Note photos with camera direction: NoteForm records `<photo>.aviv.json` (bearing via CameraBearingSensor, declination
  from the map position; time) right after the shot; `PanoramaxNotePhotos` sends both and deletes the sidecar after the
  Panoramax upload. VERIFIED: note #4, picture ce8aec11… azimuth 287 (sidecar 286.7), capture time from the sidecar.
  (Emulator: its virtual sensors give a bearing.)
- Tests: CreateFeatureTest 9, NotePhotoMetadataTest 2; AVIV + uploaders 112/112; iOS compiles.
- (user, 2026-12-03) Long-press: the old app's red pin (`aviv/ui/LongPressPin`, 48dp, ground shadow) at the pressed
  point while the menu is open (gone on dismiss); the menu moved 28dp right so it doesn't cover it. Edit history: a
  custom SVG preset icon was blurry (rememberAsyncImagePainter decoded it at its intrinsic size) → `FeatureEditIcon`
  uses AsyncImage, which decodes at the shown size. Both VERIFIED on the emulator.
- (user) The map pin of the selected edit (and its off-screen pointer) showed the pushpin for a new feature: now the
  preset's icon (`rememberFeatureEditPinIcon`; custom SVGs via `rememberCustomIconPainter` = vector painter from
  CustomIconCache). VERIFIED (streetlight pin).

## Login + workspace list exactly like the old app (2026-12-07, user asked)
- Copied the old `WorkspaceLoginScreen` / `WorkspaceListScreen` layouts in `aviv/shell/AvivShell.kt`, in **Material 3**
  (new dependency `compose-material3` 1.9.0 = the old app's Jetpack material3 1.4.0) with the old theme
  (`aviv/theme/AvivMaterial3Theme.kt`: old color scheme, typography, 10dp shapes; light/dark follows upstream's theme
  setting) and the old ProximaNova font (`composeResources/font/aviv_proximanova_*.otf`) for the word mark. The old
  round logo PNG replaced our squircle `aviv_logo.webp`.
- Login: grey header (logo + "AVIV ScoutRoute"), outlined fields with password visibility toggle, "Environment : X"
  in debug mode, pill "Login", "Forgot password?", "I'm a new user" / "Questions? Contact Us" / "Looking for AccessMap
  Route?", "Exit debug mode", "Version x" (7 taps → enable debug mode dialog). Errors as an indefinite snackbar,
  empty fields → toast. Insets like the old Scaffold: status bar height as top padding of header, form and version
  separately. VERIFIED pixel-identical to the old app 1.2.12 on emulator-5554 (screenshots side by side).
- Debug mode = `AvivPreferences.debugMode` (on by default in debuggable builds, unlike the old app); off → PROD. The
  profile's "Show Quest Forms" now also follows it.
  (Changed 2026-12-16, user: the Debug section with "Show Quest Forms" is always shown in the main screen's profile;
  the "Simulate Panoramax unreachable" switch is commented out and not in effect, `AvivModule` passes `{ false }`.)
- Workspace list: toolbar (avatar → profile, word mark, search), "Please select a workspace to continue", project group
  filter (new `WorkspacesApi.getUserProjectGroups` = old `project-group-roles/{userId}?page_size=100&page_no=1`, that
  was what the call was for), cards "title / Created MMM d, yyyy", pull to refresh, "Loading project groups..." /
  "Loading workspace details...", errors with Retry (snackbar "Error: …" for project groups / opening). Filtered like
  the old app (`externalAppAccess == 1 && type == "osw"`), newest first. Avatar opens our `AvivProfileScreen` (logout
  there); system back closes the profile / the list when opened from the map.
- Fixed: the "Session expired" dialog could not be closed (`collectAsState` of the replaying SharedFlow kept the value
  after `consumeSessionExpired`). Now `AvivShellViewModel.isSessionExpiredShown`.

## Restore hidden quests in Manage Quests (2026-12-09, user: "the UI to unhide the quest is missing")
- The old app's "Hidden Elements" section under the quest types of Manage Quests (old `HiddenQuestsSection` in
  `QuestSelectionBottomSheet`): "ID: <element id>" + quest type, restore button each, "Restore All" with upstream's
  confirmation. `aviv/ui/HiddenQuestsSection.kt` (+ `rememberHiddenQuests`, listens to `QuestsHiddenController`),
  shown in `ManageQuestsSheet` (AvivTopControls). Upstream's settings "Restore hidden quests" stays hidden (F16).
- VERIFIED on the emulator (DEV 1765): the earlier hidden way 4 (Sidewalks) was listed; restore removed it and the
  section.
- Workspace list VERIFIED on DEV with the user's login: cards, dates ("Created Nov 9, 2026"), project group filter,
  search icon. `AvivShellViewModel` now logs load failures (tag AvivShell). Seen: project-group-roles connect/request
  timeouts on emulator-5554 = the emulator's network (1 of 5 TCP connects to the same host fail from the emulator,
  0 from the Mac), not the app.

## No on-site pop-up, Submit only when there is something to submit (2026-12-09, user)
- Upstream's "Are you sure you checked this on-site?" confirmation (MainBottomSheet, when the user is far from the
  element) is off in AVIV mode: `MainBottomSheetViewModel.isSurvey` returns true. The edit's `isNearUserLocation`
  still comes from the real SurveyChecker.
- Long form (user, same day: "disable it instead of hiding it"): the Submit button is always shown but enabled only if
  a submit would apply something (`tagChanges` + photo changes are
  non-empty); this includes the recheck case (all answered, resurfaced by the recency period → resubmit unchanged),
  so that one keeps its Submit. The "no changes" toast can't happen any more. Errors: button stays, half
  transparent, with the "fix errors" toast (unchanged).
- VERIFIED via Debug → Show Quest Forms (Sidewalks): Submit greyed out before answering, enabled after "No".
- (user) "Discard input?" on close although nothing changed: `hasChanges` compared the raw form state
  (`answers != seeded`), which differs after e.g. selecting + deselecting a choice (empty list vs. no entry) or
  typing + deleting text. Now `tagChanges(seeded, answers, recheckEnabled = false).isNotEmpty()` || photo changed.
  Test `an answer emptied again is no change`. VERIFIED: select + deselect "No" → ✕ closes without the dialog.
  The on-site pop-up removal not seen on a real quest (no quest pins downloaded on DEV 1765 that day).

## Show Quest Forms lists names like Manage Quests (2026-12-09, user)
- Debug → Show Quest Forms showed upstream's question title ("Does this street have a sidewalk?"); now the quest
  type's name ("Sidewalks") in AVIV mode, also for its search. VERIFIED on the emulator.
- Same for the undo dialog (EditDetails, the only place the edit history shows a title): `Edit.longFormTitle`
  for long form edits and hidings, else upstream's title. VERIFIED: "Undo the following edit?" shows "Sidewalks".

## Upload button badge like the old app (2026-12-09, user)
- The unsynced-edits count was drawn inside the 48dp round button, which clips to its circle: cut off and on top of
  the sync icon / progress spinner. Now `RoundBarButton(badgeCount)` draws it outside the circle as the old
  WorkspaceCard did: 20dp red circle (grows for long numbers), offset 6dp up/right, 11sp bold white.
  VERIFIED offline on the emulator (edit made, "1" badge seen, edit undone).

## Material 2 + 3 side by side: decided to keep (2026-12-09, user)
- Upstream (292 files) and most AVIV screens are Material 2; login + workspace list are Material 3 (copied from the
  old app, which was all M3). Considered migrating AVIV's own screens to M3; user: leave it, both in parallel is fine.
  New AVIV screens: either works; M3 ones go inside `AvivMaterial3Theme` (colours derived from AvivColors).

## Screen Reader Mode (old app's accessibility mode) (2026-12-09, user)
- Old app: `screens/main/accessibility/FollowModeScreen.kt`, `UndoEditsScreen.kt`, `UndoChangesBottomSheet.kt`
  (aviv-dev-latest; ArrivedBottomSheet + AccessibilityOverlayView were unused there, not ported), opened from a
  toolbar button between upload and manage quests.
- Port: `aviv/accessibility/ScreenReaderMode.kt` (M3, inside AvivMaterial3Theme, old layout and texts) +
  `NearbyQuests.kt` (pure: 5 nearest visible quests within 250 m, tested in NearbyQuestsTest). Top bar button
  `ic_aviv_accessibility_24` ("Open Screen Reader Mode"). Card → sheet Start answering (opens the quest form over
  the list) / Hide this quest (no confirmation, as the old app) / Not now. Undo Edits: by day, newest first,
  "Type: Sidewalks", sheet with upstream EditDescription + Revert Changes (disabled if not undoable).
- Differences to the old app, on purpose: the direction is from the user TO the quest (old: the user's own
  heading, the same for every quest); the list also refreshes when quests change (answered/hidden/downloaded);
  back closes undo edits → mode; strings are resources.
- VERIFIED on the emulator (geo fix 78.3770 17.4583 next to DEV 1765's sidewalks): list of 5 with plausible
  distances/directions, start answering opens Way #2's form over the list, back closes the form then the mode,
  undo edits list + sheet. Hide this quest and Revert not tried (would change the user's data). iOS compiles.

## Location permission + location on, on app start (2026-12-09, user)
- Old app (WorkSpaceActivity + PermissionHandler): on every start, before login, asks location (+ notifications)
  itself; refused → "Access denied" + "Grant Permission" (asks again, or app settings when the system won't ask);
  location off → "…needs location to be enabled…" + "Enable location"; re-checked on resume.
- Port: `aviv/shell/LocationGate.kt` around Login and WorkspaceList in AvivShell (M3, old texts). Uses
  maplibre-compose's LocationProvider (`permission`, `NotGranted.canRequest`, `requestPermission`), the
  `ServicesDisabled` location event (collection restarted on each ON_RESUME) and `rememberSystemSettingsLauncher`.
  Main screen: upstream's own handling as before.
- Notifications: NOT asked (user agreed). The old app's only notification is WorkManager's sync progress one,
  shown only on Android < 12 (expedited work as foreground service), where there is no such permission; its
  "share feedback" reason matched no code. Background work doesn't need it (Android 13+: missing permission only
  hides a foreground service's notification). Add with F13 Firebase if that brings feedback / push.
- VERIFIED on the emulator: reset permission → system dialog on start; deny → Access denied; Grant → dialog;
  deny again → Grant opens app settings; grant + back → workspace list; location off → Enable location opens
  location settings; on + back → list loads. iOS compiles.
- iOS (maplibre-compose location sources): never asked = NotGranted(canRequest=true) → asked on start; denied =
  canRequest=false → Grant opens the app's Settings page (iOS asks only once anyway). Two differences handled:
  location services off globally reports the permission as DENIED → the gate collects the location updates also
  without permission (`ServicesDisabled` when CLLocationManager.locationServicesEnabled() is false) and shows the
  "turn it on" screen first; iOS can't open the Location Services settings (canOpenLocationServicesSettings =
  false) → hint text "Settings → Privacy & Security → Location Services" instead of the button. Info.plist has
  NSLocationWhenInUseUsageDescription. Android re-verified after this change (all cases incl. off/on on resume).

## F6 conflict resolution (2026-12-14, user: "start with F6 conflict resolution")
Port of the old app's design (GoInfoGame-Android `panoramax-implementation`: PendingTagConflict, HeldForConflictResolution,
Resolve Conflicts sheet, DiscardedEditNotice). Code in `aviv/conflicts/` + `aviv/data/AvivDatabaseConfigurator.kt`.
- DB: `AvivDatabaseConfigurator` wraps upstream's; stored version = upstream*100 + AVIV (2201 now); < 100 = upstream
  only, AVIV 0. Tables `aviv_pending_tag_conflicts`, `aviv_discarded_edit_notices`. Used in the 3 platform modules.
- Upload (`ElementEditUploader`, optional `TagConflictHandler`): tag edits are built on the element fetched from the
  server. Deleted / geometry changed a lot = ConflictException (dropped, as upstream). Tag conflicts:
  workspace `overrideConflicts == true` → our values win (rebuilt against the server value); else the edit is
  HELD (`HeldForConflictResolutionException`, local data refreshed). Non-conflicting concurrent changes merge.
- Held edits: skipped by the upload queue (`ElementEditsDao` gets `EDIT_NOT_HELD` SQL condition), still unsynced
  (counted, on the map, undoable; undo deletes their conflicts).
- UI (`ConflictsUi.kt`, from MainScreen when hideUpstreamFeatures): M3 "Resolve conflicts" sheet, one held edit at
  a time, per tag the question title (`AddLongForm.questionTitle`) + key, radio rows "Your answer" (default) /
  "Existing value". Confirm → resolve (keep mine = rebuilt against theirs, keep theirs = drop; all theirs = undo
  the edit) then upload. Cancel postpones until the count changes or the upload button is tapped
  (`ConflictReviewRequests`). Dropped edits → "Answer could not be saved" dialog with the reason.
- Tests: `aviv/conflicts/PendingTagConflictsTest.kt` (+ version test), `TagConflictUploadTest.kt`: 18/18 passing;
  upstream edits tests still pass.
- NOT yet checked on a device (needs a concurrent edit on DEV: change a tag in another client after answering offline).

## Fresh element on quest tap, long form fetched on every workspace open (2026-12-14, user)
- `aviv/quests/QuestFreshCheck.kt`: before a quest form opens (`MainBottomSheetViewModelImpl.getBottomSheet`), the
  element is fetched (node / way complete / relation, 30 s timeout like the old app) and stored with
  `mapDataController.updateAll`. Sheet "Fetching latest details…" (not dismissable) while loading; if the quest type
  does not apply anymore: "already answered by another user" + OK, form not opened. Offline / error / timeout →
  form opens with local data. Old app: `checkGigQuestNotAlreadyAnswered` + `QuestCheckBottomSheet`.
- Workspace list: tapping a workspace always fetches its details, also the open one. `WorkspaceDetailsStore.put`
  returns whether the long form changed. Same workspace + unchanged → back to the map; changed → app restarts
  (`WorkspaceSwitcher.reopen`) and `LongFormChangeRefresh` marks downloaded tiles outdated (re-download → quests
  anew; old app: `downloadedTilesController.invalidateAll()`). Flag per workspace, so it also works for a
  workspace opened later. Offline, the open workspace now shows the error instead of going back to the map.
- The whole details are stored on every open, not only the long form: `overrideConflicts` is read from the store on
  each upload and the imagery list on each tap, so new values apply without a restart; the top bar title is read
  again via `WorkspaceDetailsStore.changes`. Only the long form (quest types, feature presets) needs the restart.
- Tests: `QuestFreshCheckTest` 4, `WorkspaceDetailsStoreTest` +4. AVIV 137/137.

## Photo improvements (2026-12-14, user)
- A failed photo upload no longer stops the run (`aviv/photos/PhotoUploadQueue.kt`, hooked into upstream's
  `ElementEditsUploader` + the `ElementEditsDao` queue condition, now a lambda): that edit is skipped for the run,
  and so are later edits of the same element and edits referring to new (negative id) elements once anything was
  skipped. Panoramax unreachable → the other photo edits wait for this run, edits without photos go on.
- Failures per edit counted in `aviv_photo_upload_failures` (AVIV DB version 2). After 3 in a row: "Photo upload
  failed" dialog (`StuckPhotoUploads.kt`, hosted in `AvivConflictNotices` after the conflict sheet and the
  discarded notice): Keep trying (count anew) / Remove photo (answer uploaded without it; an answer that was only
  the photo is deleted; a later retake's "value before" is rewritten).
- Photo files: one folder per workspace `photos/ws_<env>_<id>/` (edits are per workspace DB). On start: photos of
  unsynced edits move out of the old shared `photos/` folder; unneeded photos older than 24 h are deleted (younger:
  maybe an open form). Photos of undone / dropped edits are deleted right away unless another edit needs them.
- Background upload: Android = upstream's WorkManager upload (photos upload inside it). iOS = upstream's
  `beginBackgroundTask` (~30 s after leaving the app); BGTaskScheduler not done.
- Tests: `PhotoUploadQueueTest` 8, `PhotoUploadLoopTest` 1 (real upload loop), `PhotoFilesTest` 7.
- Not verified on a device.

## Multi-select (2026-12-14, user: "lets start with multi-select")
Port of the old app's multi-select (MainActivity `onLongClickedQuest` / `MultiSelectOptionsFragment` /
`AbstractOsmQuestForm.applyAnswer` with `mutableMultiSelectQuests`). Branch `kmp-port-multi-select`.
- `aviv/multiselect/MultiSelectController` (Koin single): `selection` (quest type + quests), `onLongPress`,
  `onClick` (toggle, same type only; none left → off), `clear`, `isFormOpen`, `submit`: one edit per element,
  only the tags that differ on that element; a KartaView URL is removed per element as for a single answer.
- **Photo uploaded ONCE (user, 2026-12-14)**, unlike the old app (which copied it per edit and uploaded it N
  times): all edits get the same pending marker. `PendingPhotoUploader.uploadStreetImage` uploads it with the
  first edit, then `shareUploadedPhoto` puts the URL into every other unsynced edit with that marker. The
  picture's semantics name only the first element (user: other ids not needed). `removePendingPhotos`
  and `deletePhotosOf` keep a file another unsynced edit still needs (undo of the first edit: the next one
  uploads it). If the shared photo is stuck, each edit asks on its own.
- `aviv/multiselect/MultiSelectUi`: `MultiSelectPinsLayer` (quest icon + green tick, custom icon too; tapping a
  ticked pin deselects it), `filterPinsForMultiSelect` (other quest types hidden while selecting; old app:
  disabled), `MultiSelectBar` (not modal: "Select SIDEWALKS : 3 Sidewalks selected", Dismiss / Answer Quests,
  back = dismiss), `MultiSelectEndEffect` (form closed or something else opened → off).
- `AddLongForm.Form` in multi-select: not pre-filled (seeded from no tags), no recheck, title
  "Sidewalks — 3 selected", no hide button; submit → `submit` + close.
- Form of a multi-selection: the camera fits all selected pins above the form (`MultiSelection.pinsGeometry`,
  `CameraInspectionEffect`), ticked pins stay, no outline / plain pin of the first element (`MainMapContent`).
- `AddLongForm` no longer highlights the other elements of its type (light pink lines) for ANY quest form
  (user, 2026-12-14: clutter).
- Opening any quest: pins stay and the camera stays until the form has loaded (after QuestFreshCheck
  fetched the latest data), `MainScreen` pinsMode (user, 2026-12-14: map view unchanged while loading).
- While the multi-select form is open (user, 2026-12-14): pins of the type stay (`pinsMode`), a tap adds or
  removes one (`onMapClick` passes the tap to the pins instead of closing the form; a tap elsewhere does
  nothing), the title count is live, the last pin can't be removed, and the elements are taken on submit.
  The camera fits the selection but never zooms in (`animateTo(zoomIn = false)`), so other pins stay in reach.
- Differences from the old app: other types hidden instead of disabled; the fresh-element check runs for the
  first quest only (the old app ran none); a 0-selected state ends multi-select.
- Tests: `MultiSelectControllerTest` (6), `SharedPhotoTest` (3). Tried on the emulator (API 36): long press, add/remove, form title,
  close, back, map menu still on empty map. NOT tried: submitting (would upload real answers to the workspace).

## EXIF camera direction + low-bandwidth photo thumbnail (2026-12-16, user)
- Camera direction: the camera app's EXIF `GPSImgDirection` (magnetic `M` corrected by the declination at the
  photo's position) is preferred over our compass reading, like the old app (`aviv/photos/ExifCameraBearing.kt`,
  Android = androidx.exifinterface 1.4.2; iOS/desktop = null: the iOS camera picker gives no location data).
  Read BEFORE the photo is scaled down (that drops EXIF): `rememberPhotoCapture` (long form, Add feature) and the
  note photo recorder (NoteForm calls it before `compressPhotoAndOverwrite`). Panoramax gets it as before via
  `override_Exif.GPSInfo.GPSImgDirection`.
- Low bandwidth mode: the long form's "Photo from last visit" card no longer downloads the Panoramax thumbnail
  (camera icon instead); tapping it still opens the photo (the user asks for it then). Local photos still show.
- Tests: `ExifCameraBearingTest` 4. NOT verified on a device: no camera app at hand that writes GPSImgDirection,
  and the emulator's session had expired.

## Next step (resume here, 2026-11-20)
Continue the rest of Phase 2 in this order (user, 2026-11-19; Firebase LAST):
1. ~~Proactive token refresh while the app runs~~ **DROPPED (user, 2026-12-07)**: the TDEI hosts answer an expired
   token with 401 (not 403), and `installTdeiAuth` already refreshes once and repeats the request on 401. Kept: the
   check at shell start (`refreshIfAccessTokenExpiresSoon`). If a server ever answers 403 for an expired token,
   add 403 to the reactive check in `TdeiHttpAuth.kt` (today a 403 passes through without a refresh).
2. **Force-update check: SKIPPED for now (user, 2026-12-07)**, notes kept below for later. (Nothing coded yet.) Old app: `AppForceUpdateHandler.kt` +
   `WorkspaceViewModel.getAppUpdateInfo()` + `WorkspaceApiService.getForceUpdateInfo()`:
   - GET `Environment.appUpdateVersionCheckUrl` (raw.githubusercontent.com/TaskarCenterAtUW/asr-config/.../
     app-force-update.json), cached 6 h in prefs (`configJson`, `configLastFetchTime`; parse before caching).
   - JSON `{"android":{"prod"|"stage"|"dev":{"latest_version","min_required_version"}}, "ios":{…}}`
     (currently all 1.2.12, so our 2.0.0 is newer: nothing shows).
   - pick the session environment's entry; compare dotted versions (leading digits of each part, missing = 0):
     current < min_required → blocking "Update required … Please update to continue using the app." (Update only);
     current < latest → "A new version of the app is available. Would you like to update now?" (Update / Later).
     Update opens `Environment.firebaseUpdateUrl` (App Distribution tester page). Errors: old app toasted them.
   - shown on the workspace list screen (old WorkSpaceActivity onResume). Port into AvivShell (common code).
   - NOTE for later: our versionCode/Name scheme (2.0.0) vs the config: whoever bumps the config must use 2.x.
3. **`avivscr://login?code=<refresh token>&env=<dev|stage|prod>` deep-link login** (old WorkSpaceActivity
   `checkForIntent`, WorkspaceLoginFlowTest): switch environment, log in with the refresh token, keep the stale-extra
   lesson (Session Expired cause 6: don't re-show dialogs from an old intent on recreate). Manifest intent filter for
   scheme `avivscr` (upstream manifest touchpoint) + upstream `MainActivity.handleIntent` / `App(uri)` path.
4. ~~Biometric login~~ **DONE (2026-12-14)**: `aviv/auth/biometric/` (`BiometricLogin` = flags + saved logins,
   `BiometricVault` = expect/actual storage, `BiometricSwitch` = profile). Unlike the old apps the secret is bound to
   the enrolled biometrics (Keystore CryptoObject / Keychain `biometryCurrentSet`), no PIN fallback. "Not now" is
   remembered per environment. Tested with a mock login server on an API 36 emulator (fingerprint) and iOS 26.5
   simulators (Face ID, Touch ID); NOT on real devices, Android face recognition or Android 8.1 and older.
   Original notes: **Biometric saved credentials** + "Enable biometric authentication" switch in My Profile (old
   `SecureCredentialStorage` (Keystore AES/GCM, prefs `secure_prefs`), `BiometricHelper`, save-credentials dialog after
   login, per environment). expect/actual: Android Keystore + androidx.biometric; iOS Keychain + LocalAuthentication
   (Phase 6 stub).
5. Then F13 Firebase facade, then Phase 3.
Environment notes: use `ANDROID_SERIAL=emulator-5554` (ci_repro_api34_gapis). It has BOTH apps: new debug
`net.opentoall.aviv.scoutroute.debug` (logged in STAGE, workspace STAGE:371) and the OLD app 1.2.12
`net.opentoall.aviv.scoutroute` (logged in STAGE, for UI comparison). A second emulator (Medium_Phone_API_36,
emulator-5556) was also running and the machine load was ~50: close it if builds are slow.

## Login links and switching accounts (2026-12-14)
- Login links (`aviv/auth/LoginLink.kt`): `https://portal[-dev|-stage].tdei.us/app-link/?code=&env=` and `avivscr://`.
  `env` must match the host. A link of the logged in account only renews its tokens; one of another account switches to it
  right away (user, 2026-12-15: no confirmation; safe because the edits are per user, see below). A link opened during another login or the restart is handled afterwards.
- **Unsynced edits belong to a user**: each user has their own database and photo folder per workspace
  (`CurrentWorkspaceStore.databaseName`). The first user per environment keeps the names without a user
  (`aviv_ws_dev_42.db`), others get `aviv_ws_dev_42_u_<user id>.db`, so nothing had to be renamed.
- Every login (password, biometrics, link) goes through `AvivShellViewModel.startSession`: if another user's workspace is
  open (also after a logout), it is closed and the app restarts in-process. Before that the old `TdeiLoginController` is
  retired: its requests to TDEI are cancelled, so a running upload (Android: WorkManager) can't go on as the new user.
- Checked on an API 36 emulator with a mock server: switch during an upload, edits stay with their user. iOS: only compiled.
- Open: the portals don't serve `/.well-known/assetlinks.json` yet, so on Android the https links open the browser.
- Links of the Workspaces website (2026-12-18): `https://workspaces[-dev|-stage].sidewalks.washington.edu/app-link/` (iOS)
  and `avivscr://` (Android), with `client` and `workspace_id` in addition. `client` is stored in `TdeiSession` and every
  refresh then sends `{"refreshToken","clientId"}` in the body instead of the `refresh_token` header. The workspace is
  opened after the login (also after the restart of an account switch); if it can't be, the workspace list is shown with
  the error. Opening the workspace works with a real portal-dev link (user, 2026-12-18, without
  `client`); `client` is only unit tested (it must be the one that issued the token, its `azp`). Open: prod doesn't serve its apple-app-site-association; unknown whether a refresh in the
  app ends the browser's session.
