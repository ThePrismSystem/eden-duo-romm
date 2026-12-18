# Part 2: RomM Kit and Eden Duo Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A shared Android RomM library ("kit") inside the RomM-On-Demand fork, and Eden Duo RomM built on it: RomM Switch games in the library, streamed play with streamed updates/DLC (also for local games), synced saves with the picker, cache settings, the stats overlay, own app ID.

**Architecture:** The kit lives at `RomM-On-Demand/android/`: a Gradle library module (`android/kit`, Kotlin package `io.github.theprismsystem.romm`) and native sources (`android/native`) that the host compiles into its own JNI library next to `libromm.so`. Code moves from dolphin-romm with Dolphin types replaced by a `RomMHost` interface and a `SaveAdapter`. Eden gets the engine as submodule `externals/RomM-On-Demand`, one VFS opener hook in core, and `// RomM`-marked hooks in its Kotlin.

**Tech Stack:** Kotlin (must compile with Kotlin 1.9.20 and 2.4), Android Views + Material Components, kotlinx-serialization, coroutines, JUnit4; C++20 JNI; CMake; Gradle (AGP 8.13 and 9.2).

**Spec:** `/home/theprismsystem/git/eden-duo-romm/docs/superpowers/specs/2026-12-17-eden-duo-romm-design.md` (Part 2)

**Source of moved code:** `/home/theprismsystem/git/dolphin-romm/Source/Android/app/src/main/java/org/dolphinemu/dolphinemu/romm/` (Kotlin), `/home/theprismsystem/git/dolphin-romm/Source/Android/jni/RomM/` (native), tests under `.../app/src/test/java/org/dolphinemu/dolphinemu/romm/`. dolphin-romm itself is NOT changed in this part.

**Repos and branches:**
- Kit: `/home/theprismsystem/git/dolphin-romm/Externals/RomM-On-Demand`, branch `feat/android-kit` from `feat/storage-cache` (PR #3). PR into `ThePrismSystem/RomM-On-Demand` (`-R` always), base `main`, noting it stacks on #3.
- Eden: `/home/theprismsystem/git/eden-duo-romm`, branch `feat/romm-integration`. Submodule `externals/RomM-On-Demand` pinned to the kit branch head. PR into `ThePrismSystem/eden-duo-romm` base `main`.
- Build: `cd src/android && ./gradlew assembleMainlineRelease -PYUZU_ANDROID_ARGS="-DCMAKE_JOB_POOLS=compile=10 -DCMAKE_JOB_POOL_COMPILE=compile"`; unit tests `./gradlew testMainlineReleaseUnitTest --tests 'io.github.theprismsystem.romm.*' --tests 'org.yuzu.yuzu_emu.romm.*'` (kit tests run as `:romm-kit:testReleaseUnitTest`). Thor: `adb -s adb-dd5cb98-jXda14._adb-tls-connect._tcp`.

## Global Constraints

- Fork code in new files; upstream files get one-line hooks marked `// RomM` (Kotlin/C++/Gradle KTS) or `# RomM` (CMake). Never change Eden's or Dolphin's Gradle/Kotlin/AGP versions.
- Kit Kotlin compiles under Kotlin 1.9.20 and 2.4; kit UI uses Views + Material Components, no Compose; kit `minSdk` 26; kit dependency versions no higher than Eden's (`core-ktx 1.15.0`, `appcompat 1.7.0`, `material 1.12.0`, `fragment-ktx 1.8.6`, `kotlinx-serialization-json 1.6.3`); hosts' newer versions win by resolution.
- Kit build script declares no plugin versions; applies `org.jetbrains.kotlin.android` only when AGP major < 9; applies `org.jetbrains.kotlin.plugin.serialization`. Eden's root build adds `kotlin("plugin.serialization") version "1.9.20" apply false`.
- App ID `io.github.theprismsystem.edenduoromm` (debug `.debug`), name "Eden Duo RomM"; updater repo `ThePrismSystem/eden-duo-romm`, release package = the app ID.
- Paths `romm://<file id>/<file name>`. RomM platform slug `switch`.
- RAM cache choices 1, 2, 4, 6, 8 GB (default 2). Storage cache choices 1, 4, 8, 12, 16, 20 GB plus a custom whole-GB field bounded 1..20 (default 4). Storage location: one of `context.getExternalFilesDirs(null)` (non-null, mounted), default the first (internal); shown with free space. "Clear storage cache" button.
- Engine settings sent by the kit: `cache.max_size_mib` = RAM GB × 1024, `cache.disk.path` = `<location>/romm-cache`, `cache.disk.max_size_mib` = storage GB × 1024, plus the host's tuning JSON merged in.
- Saves: Eden save folder `Game.saveDir` (`NativeConfig.getSaveDir() + NativeLibrary.getSavePath(programId)`), archive entries `<TITLEID>/<relative path>`; RomM save file name `<TITLEID>.zip`; emulator tag `eden`. No save states for Eden.
- Local game + RomM game with the same title ID: one entry (local); saves sync to the RomM game; RomM `update`/`dlc` files of that game are registered for it.
- No secrets, server address or credentials in code, logs or commits. Conventional Commits, no emojis, no AI mentions.

## Review Focus

- RomM server unreachable at boot of a RomM game: the boot is not blocked forever; after the 20 s gate the player sees an error, not a hang (Task 8 test `BootGateTimesOut`, carried from dolphin-romm).
- Storage location on an SD card that is later removed: settings show the location as unavailable and the engine runs RAM-only (Task 5 test `LocationListDropsUnmountedVolumes`; engine side covered in Part 1).
- Custom storage field given "0", "21", "abc" or "": rejected with the range message; the stored value is unchanged (Task 5 test `CustomStorageSizeIsBoundedOneToTwenty`).
- A RomM game whose title ID is unknown and no keys installed: still listed with RomM name and cover; boot shows Eden's missing-keys message (verified on device, Task 11).
- Two RomM files in one game folder in category `update` (v1 and v2): both registered; Add-ons lists both (Task 9 test `AddOnsAreTheGamesUpdateAndDlcFiles`).

---

### Task 1: Kit scaffolding and build in Eden

**Files:**
- Create (kit repo): `android/kit/build.gradle.kts`, `android/kit/consumer-rules.pro`, `android/kit/src/main/AndroidManifest.xml`, `android/kit/src/test/java/io/github/theprismsystem/romm/KitSmokeTest.kt`, `android/native/RomMKit.cmake`, `android/build-libromm.sh` (moved from dolphin-romm `Source/Android/romm/build-libromm.sh`, takes `<abi> <output sdk dir>`), `android/README.md` (how a host includes the kit).
- Modify (Eden): `.gitmodules` + submodule `externals/RomM-On-Demand`; `src/android/settings.gradle.kts` (include `:romm-kit` from `../../externals/RomM-On-Demand/android/kit`); `src/android/build.gradle.kts` (serialization plugin apply false); `src/android/app/build.gradle.kts` (app ID, app name resValues, `implementation(project(":romm-kit"))`, jniLibs dir `../romm/sdk/lib`); `src/android/app/src/main/jni/CMakeLists.txt` (`include(.../RomMKit.cmake)` + `romm_kit_add(yuzu-android ...)`); `.gitignore` for `src/android/romm/`.

**Interfaces:**
- Produces: CMake `romm_kit_add(<target> <libromm.so path>)` adding the kit's native sources, include dirs (engine `include/`, `android/native`) and linking an imported `libromm.so`. Gradle project `:romm-kit`.

- [ ] **Step 1:** `KitSmokeTest.kitVersionIsSet` asserting `RomMKit.VERSION.isNotEmpty()`; run `./gradlew :romm-kit:testReleaseUnitTest` in Eden → fails (module missing).
- [ ] **Step 2:** Create the module (`object RomMKit { const val VERSION = "1" }`) and wiring; run again → passes.
- [ ] **Step 3:** `android/build-libromm.sh arm64-v8a <eden>/src/android/romm/sdk` builds `libromm.so`; full Eden release build succeeds; the APK contains `lib/arm64-v8a/libromm.so`.
- [ ] **Step 4:** Commit kit (`build(android): add the RomM kit module and native build`) and Eden (`build(romm): add the RomM-On-Demand submodule and kit`, `feat(romm): give the app its own ID and name`).

### Task 2: Pure library logic in the kit

**Files:** Create in `android/kit/src/main/java/io/github/theprismsystem/romm/`: `RomMPaths.kt`, `RomMCatalog.kt` (RomMFile + parse/encode, `playable(files, isSupported)` taking the host's extension test), `RomMGameList.kt` (generic over a key), `RomMServer.kt`, `LibraryScan.kt` (ScanProgress, ScanCounter, LibraryScan with a `String?` tab key), `RomMPlatforms.kt` (RemotePlatform; `libraryPlatformIds`), `CatalogAge.kt`, `RomMCoverPaths.kt`. Tests: move `RomMLibraryLogicTest` and adapt.

**Interfaces:**
- Produces: `RomMFile(fileId: Long, romId: Long, filename: String, sizeBytes: Long, folder: String, category: String? = null, romName: String? = null)` with `path`; `RomMGameList.hideRemoteDuplicates<T, K>(games, isRemote: (T)->Boolean, key: (T)->K?)`; `RomMGameList.linksByKey<T, K>(games, romIdOfFile, key, order: Comparator<T>)`: `Map<K, RomMGameLink>`.
- The `category` and `rom` name fields come from the engine listing (`category`, rom `name`); `RomMCatalog.parse` must accept listings without them.

- [ ] Steps: move tests first (adapted to the generic API, plus `HidesARemoteGameWhoseKeyMatchesALocalOne` and `KeepsRemoteGamesWithUnknownKeys`), watch them fail, move code, pass, commit `feat(android): move the RomM library rules into the kit`.

### Task 3: Sync logic, API client and prefs in the kit

**Files:** Create `sync/RomMSyncLogic.kt`, `sync/RomMApiClient.kt`, `RomMPrefs.kt` (+ `RomMCredentials`), `CacheSettings.kt`. Tests: move `SavePickerTest` and the other sync tests from dolphin-romm; new `CacheSettingsTest`.

**Interfaces:**
- Produces: `CacheSettings.RAM_CHOICES_GB = listOf(1, 2, 4, 6, 8)`, `STORAGE_CHOICES_GB = listOf(1, 4, 8, 12, 16, 20)`, `fun parseStorageGb(text: String): Int?` (whole number 1..20 else null), `fun engineJson(ramGb: Int, storageGb: Int, storageDir: String?, tuning: String): String` (merged JSON per Global Constraints). `RomMPrefs` adds `ramCacheGb` (default 2; migrates an old `cacheSizeMib`), `storageCacheGb` (default 4), `storageLocation: String?`.

- [ ] Steps: tests `CustomStorageSizeIsBoundedOneToTwenty` ("1"→1, "20"→20, "0","21","abc","","4.5"→null), `EngineJsonCarriesBothCaches`, `EngineJsonWithoutAStorageDirTurnsStorageOff` (path ""), `OldCacheSizeMigratesToGb` (Robolectric-free: test the pure migration function `ramGbFromMib(2048) == 2`, `3000 → 2`, `8192 → 8`); moved sync tests; fail, implement, pass, commit `feat(android): move save sync rules and cache settings into the kit`.

### Task 4: Native glue in the kit

**Files:** Create `android/native/RomMEngine.{h,cpp}` (InstallEngine/GetEngine, known files, ParseFileId, opened-file tracking, SetPlayedFile, `class OpenFile { static std::unique_ptr<OpenFile> Open(std::string_view path); u64 Size(); size_t Read(u64 offset, u8* out, size_t size); }` with read timing fed to stats), `android/native/RomMStreamStats.{h,cpp}` (moved; panel adds "Storage cache: X / Y GB" and "Storage cache: unavailable" when `disk_usable` is false), `android/native/RomMPanel.{h,cpp}` (`std::vector<Line> PanelLines()`), `android/native/RomMJni.cpp` (JNI for `io.github.theprismsystem.romm.RomMNative`: everything dolphin-romm's `RomMNative` has, plus `clearStorageCache(): Int` and `streamingPanel(): String?` returning lines joined by `\n`, colors dropped). Kotlin: `RomMNative.kt`. Tests: `android/native/tests/RomMStreamStatsTest.cpp` and `RomMEngineTest.cpp` (ParseFileId), compiled into the engine's CMake test build when `ROMM_BUILD_TESTS` (new optional block).

- [ ] Steps: move stats tests + add `PanelShowsStorageCacheUse`, `PanelSaysWhenStorageIsUnavailable`, `ParsesOnlyRomMPaths`; fail; implement; engine `ctest` passes; Eden release build links; commit `feat(android): add the kit's native engine glue`.

### Task 5: Engine lifecycle, covers and settings screen in the kit

**Files:** Create `RomMHost.kt`, `RomMManager.kt` (from dolphin-romm's, Dolphin parts behind `RomMHost`), `RomMCovers.kt` (cover file per rom id), `StorageLocations.kt`, `ui/RomMSettingsActivity.kt` + layouts + `values/strings.xml` (kit strings, "this device", never "Thor").

**Interfaces:**
- Produces:

```kotlin
interface RomMHost {
    val platformsJson: String              // e.g. """["switch"]"""
    val engineTuningJson: String           // merged into the engine settings
    fun userDirectory(): File              // the kit keeps its files in userDirectory()/RomM
    suspend fun awaitDirectories()         // returns once userDirectory() is usable
    fun requestLibraryRescan()
    fun isSupportedFileName(name: String): Boolean
    val supportsSaveStates: Boolean
}
object RomMManager { fun initialize(context: Context, host: RomMHost); val status: StateFlow<Status>; val scan: StateFlow<LibraryScan?>; val catalog: List<RomMFile>; suspend fun connect(): Boolean; suspend fun ensureConnected(): Boolean; suspend fun refreshLibrary(): Boolean; suspend fun signIn(c: RomMCredentials): Boolean; suspend fun signOut(); fun fileForPath(path: String): RomMFile?; fun clearStorageCache(); val prefs: RomMPrefs }
object StorageLocations { data class Location(val path: String, val label: String, val freeBytes: Long); fun list(context: Context): List<Location>; fun usable(dirs: List<File?>, mounted: (File) -> Boolean): List<File> }
```

- [ ] Steps: tests `LocationListDropsUnmountedVolumes` (pure `usable(...)`), `ManagerSendsBothCachesToTheEngine` (pure: settings JSON built from prefs via `CacheSettings.engineJson`); fail; implement; build; commit `feat(android): manage the engine and settings from the kit`.

### Task 6: Save sync engine, boot gate and picker in the kit

**Files:** Create `sync/SaveAdapter.kt`, `sync/RomMSaveSync.kt`, `sync/BootGate.kt`, `sync/RomMSavePickerDialog.kt` + layout + strings (moved; states section hidden when the adapter has no states).

**Interfaces:**
- Produces:

```kotlin
data class SaveTarget(val key: String, val romId: Long, val title: String, val baseName: String)
interface SaveAdapter {
    fun target(path: String): SaveTarget?                  // null: not a RomM-linked game
    fun saveRoot(target: SaveTarget): File                 // archive entry names are relative to this
    fun saveMembers(target: SaveTarget): List<SaveMember>  // the files that make up the save
    fun accepts(target: SaveTarget, entryName: String): Boolean
    fun stateFile(target: SaveTarget, slot: Int): File? = null
}
fun interface SavePickerHost { fun fragmentManager(): FragmentManager? }
object RomMSaveSync { fun install(adapter: SaveAdapter); fun holdBoot(path: String, host: SavePickerHost, resume: () -> Unit): Boolean; fun afterExit(path: String); fun canPick(path: String): Boolean; fun openPicker(path: String, host: SavePickerHost); suspend fun catchUp() }
```

- [ ] Steps: move dolphin-romm's sync tests that cover RomMSaveSync's pure parts; add `BootGateTimesOut`; fail; implement; pass; commit `feat(android): move save sync and the save picker into the kit`.

### Task 7: Eden native streaming hook

**Files:**
- Create (Eden): `src/core/file_sys/romm_files.{h,cpp}` (`namespace FileSys::RomM { using Opener = std::function<VirtualFile(std::string_view)>; void SetOpener(Opener); VirtualFile Open(std::string_view path); }`, returns nullptr when no opener or not `romm://`), `src/android/app/src/main/jni/romm/RomMVfsFile.{h,cpp}` (`FileSys::VfsFile` over the kit's `RomM::OpenFile`; read-only; `GetName` = file name, `GetContainingDirectory` = nullptr), `src/android/app/src/main/jni/romm/RomMEden.cpp` (installs the opener when the engine is installed).
- Modify: `src/core/CMakeLists.txt` (`# RomM` source lines), `src/core/file_sys/vfs/vfs_real.cpp` (`if (auto f = FileSys::RomM::Open(path_)) return f;  // RomM` at the top of `OpenFileFromEntry`), `src/android/app/src/main/jni/CMakeLists.txt`.

- [ ] Steps: Eden has no host test build to run here; this task is verified by Task 11's device check (booting a RomM game) and by the kit's native tests. Ledger that ruling. Build, commit `feat(romm): open romm:// game files through the streaming engine`.

### Task 8: Eden host, library and covers

**Files:** Create `src/android/app/src/main/java/org/yuzu/yuzu_emu/romm/EdenRomMHost.kt`, `RomMLibrary.kt` (RomM `Game`s, title IDs from `[0100…]` file names, background title-ID reads through `GameMetadata` for the rest, links local games by title ID), `RomMScanBar.kt` (slim progress bar in the games screen), tests `RomMLibraryTest.kt`.
- Modify: `YuzuApplication.kt` (initialize), `utils/GameHelper.kt` (`games.addAll(RomMLibrary.merge(games))` before caching), `duo/GameIconCache.kt` (RomM cover first for `romm://`), games fragment layout/fragment for the scan bar, `HomeSettingsFragment.kt` (a "RomM" entry opening the kit settings).

**Interfaces:** `RomMLibrary.titleIdFromFileName(name: String): String?` (16 hex, upper-cased); `RomMLibrary.merge(local: List<Game>): List<Game>`; `RomMLibrary.linkedRomId(programIdHex: String): Long?`.

- [ ] Steps: tests `ReadsTheTitleIdFromTheFileName`, `IgnoresFileNamesWithoutATitleId`, `LocalGameHidesTheRomMCopy`, `RomMGameWithoutATitleIdStaysListed`, `UpdateAndDlcFilesAreNotGames`; fail; implement; build; commit `feat(romm): list RomM Switch games in the library`.

### Task 9: Streamed updates and DLC

**Files:** Create `romm/RomMAddOns.kt` (`files(programIdHex: String): List<RomMFile>` = RomM files of the linked/played RomM game with category `update` or `dlc`; `register(programIdHex)` calls `NativeLibrary.addGameFolderFileToFilesystemProvider(path)` for each). Modify `fragments/EmulationFragment.kt` (register before `NativeLibrary.run` via the boot hold), `model/AddonViewModel.kt` (register before `getPatchesForFile`).

- [ ] Steps: test `AddOnsAreTheGamesUpdateAndDlcFiles` (two updates + one dlc + base + a manual → three); fail; implement; commit `feat(romm): stream a game's updates and DLC from RomM`.

### Task 10: Saves, picker entry and stats overlay in Eden

**Files:** Create `romm/EdenSaveAdapter.kt` + test `EdenSaveAdapterTest.kt` (entries `<TITLEID>/…`, accepts only that prefix), `romm/RomMStatsSetting.kt` (an `AbstractBooleanSetting` backed by kit prefs, key `romm_streaming_stats`). Modify `EmulationFragment.kt` (hold boot; `afterExit` when emulation stops; append `RomMNative.streamingPanel()` lines to the stats text when the setting is on), `GamePropertiesFragment.kt` ("RomM saves" item), `SettingsItem.kt` + `SettingsFragmentPresenter.kt` (the toggle after the other overlay options), strings.

- [ ] Steps: tests `ArchiveNamesStartWithTheTitleId`, `AcceptsOnlyThisGamesEntries`; fail; implement; build; commit `feat(romm): sync Switch saves with RomM and show streaming stats`.

### Task 11: Updater, CI, docs and device check

**Files:** Modify `duo/DuoUpdate.kt`/`DuoUpdater.kt` constants (repo, package); create `.github/workflows/build.yml` (PR build, uploads APK) and `.github/workflows/eden-duo-releases.yml` (scheduled check of `igawa6/eden-duo` releases, merge by URL into a branch and open a PR), README section.

- [ ] Steps: build; install on the Thor; sign in; verify: RomM Switch games listed with covers; a RomM game boots and plays; its RomM update shows on Add-ons; a local game linked to RomM shows one entry and the RomM update; quitting uploads the save (RomM shows it); the picker opens from long-press; the stats overlay shows the panel; storage cache fills and survives a relaunch (stats). Commit `ci: build Eden Duo RomM and follow Eden Duo releases`, push, open PRs (kit, Eden). Do not merge.
