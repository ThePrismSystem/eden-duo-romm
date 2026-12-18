# Part 3: dolphin-romm on the RomM kit — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** dolphin-romm uses the shared RomM kit (Kotlin + native glue) instead of its own copy, gains the storage cache and the kit's settings screen, and keeps every behavior and stored setting.

**Architecture:** dolphin-romm's `Externals/RomM-On-Demand` submodule moves to the kit branch. The `romm` package keeps only Dolphin glue: the host (`DolphinRomMHost`), the game-list rules (GameInfo keys, links, duplicate hiding), the GameCube/Wii save adapter and the tab scan bar. `jni/RomM` keeps only `RomMDolphin.cpp`: the `romm://` VirtualFile scheme and the ImGui stats provider over the kit's `RomM::OpenFile` and `RomM::PanelLines`.

**Tech Stack:** Kotlin (AGP 9, built-in Kotlin), Compose for the Dolphin-only scan bar, C++20, CMake, GoogleTest host tests.

**Spec:** `docs/superpowers/specs/2026-12-17-eden-duo-romm-design.md` (Part 3).

## Global Constraints

- Repo `ThePrismSystem/dolphin-romm`, branch `feat/romm-kit` from `master`; PR to the fork only, no merge. Commits/PRs: no AI mention and no emojis, as in the fork's earlier commits.
- Behavior unchanged except: the RomM settings screen is the kit's Views screen; the storage cache exists (4 GB, internal storage, by default) with its settings.
- Carried over untouched: prefs file `romm` (server, username, Keystore-encrypted password, sync switches, `cache_mib` → nearest RAM choice), `RomM/catalog.json`, `RomM/game-links.json`, `RomM/covers*`, `RomM/engine`, `RomM/sync-state.json`.
- Dolphin tuning JSON unchanged (`block_size_mib 0.25`, `foreground_slots 8`, `background_workers 4`, `read_ahead.maximum_blocks 256`, `progressive.minimum_open_seconds 5.0`, `minimum_read_calls 64`); emulator tag `dolphin`; 10 state slots; save file `<base>.saves.zip`.
- Upstream Dolphin files keep one-line `// RomM` hooks.

## Review Focus

- An old `sync-state.json` whose pending entries use `gameId`/`platform`: migrated, synced/declined hashes kept (test `MigratesTheOldSyncState`).
- A Wii save whose title folder doesn't exist yet: still restored under the right title type (moved tests).
- The `romm://` scheme registered before the game list's first scan, whatever the static init order (registered from `JNI_OnLoad`).
- Signed-in user updating from the old build: no sign-in prompt, library listed from the stored catalog before connecting (device check).

---

### Task 1: Kit and native glue in dolphin-romm

**Files:** submodule → kit branch head; `Source/Android/settings.gradle.kts` (`:romm-kit`), `app/build.gradle.kts` (dependency); `jni/CMakeLists.txt` (`include(RomMKit.cmake)`, `romm_kit_add(main …)`); create `jni/RomM/RomMDolphin.{h,cpp}`; hook `JNI_OnLoad` (`RomMDolphin::Install()`); delete `RomMNative.cpp`, `RomMStream.*`, `RomMStreamStats.*`, `RomM.cmake`, `Source/Android/romm/build-libromm.sh`, `host-test/RomMStreamStatsTest.cpp`; adapt `host-test/RomMStreamTest.cpp` and `RomMHostTest.cmake` to the kit sources; CI and README use `Externals/RomM-On-Demand/android/build-libromm.sh arm64-v8a Source/Android/romm/sdk`.

- [ ] Host tests (`RomMStreamTest` against the test RomM server) pass through the new glue; Android release build links; commit `refactor(romm): stream through the RomM kit's native glue`.

### Task 2: Kotlin on the kit

**Files:** delete the moved Kotlin (`RomMLibraryLogic.kt` minus Dolphin parts, `RomMNative.kt`, `RomMPrefs.kt`, `RomMCovers.kt`, `RomMManager.kt`, `RomMSettingsActivity.kt`, `sync/*`) and their moved tests; create `DolphinRomMHost.kt`, `DolphinRomMLibrary.kt` (GameInfo key, `onGamesScanned`, scan tracking from `GameFileCacheManager.isRescanning`, covers by GameFile), `sync/DolphinSaveAdapter.kt` + `sync/DolphinSaveSets.kt` (GC/Wii rules with their moved tests), `sync/SyncStateMigration.kt`; update the call sites (DolphinApplication, MainPresenter, CoilUtils, GameFileCacheManager, GameFileCache, GamePropertiesDialog, EmulationFragment, MainActivity scan bar); strings: keep Dolphin's overrides of kit strings, drop duplicates; manifest drops the old settings activity.

- [ ] Tests: `HidesRomMCopiesOfGamesThatAreOnTheDevice`, `MapsGameIdsToTheRomOfTheFirstDisc` (Dolphin keys over the kit rules), GC/Wii save set tests (moved), `MigratesTheOldSyncState`; fail; implement; all app unit tests pass; commit `refactor(romm): run dolphin-romm's RomM features on the shared kit`.

### Task 3: Device check and PR

- [ ] Install over the current build on the Thor (same signing key); verify: still signed in, library listed, a GameCube and a Wii game stream, save picker from long-press, saves upload on exit, settings screen shows RAM/storage/location and "Clear storage cache", stats panel shows the storage line, storage cache survives a relaunch.
- [ ] Push, open the PR (fork), do not merge.
