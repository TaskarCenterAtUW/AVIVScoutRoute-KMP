# Upstream touchpoints

Every place where our port changes upstream StreetComplete files (our own code lives in `…/aviv/…`).
Keep this list short and up to date: these are the places to check during each upstream merge.

| File | Change | Why | Permanent? |
|---|---|---|---|
| `settings.gradle.kts` | foojay toolchain-resolver plugin | lets Gradle provision the JDK toolchain | yes, unless upstream adds it |
| `app/src/commonMain/.../data/ObjectTypeRegistry.kt` | register by `EditType.name` instead of `::class.simpleName` | one quest class (`AddLongForm`) is registered once per workspace element type; quests are looked up by `EditType.name` | yes |
| `app/src/commonMain/.../quests/QuestTypesRegistry.kt` | `1000 to AddLongForm(SPIKE_LONG_FORM…)` | Phase 0 spike only | **no: remove** (replaced by the workspace-driven registry in Phase 1/3) |
