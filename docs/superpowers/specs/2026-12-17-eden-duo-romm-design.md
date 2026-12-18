# Eden Duo RomM: design

## Intent

Play the Switch games in a RomM library on the AYN Thor through Eden Duo, streamed on demand,
with the same RomM integration dolphin-romm has: RomM games in the normal game grid, saves synced
with RomM, a save picker, a streaming stats panel and its own app ID. The RomM code that does not
depend on the emulator moves into one shared Android library, so dolphin-romm, Eden Duo and later
emulators all use the same code.

The fork is `ThePrismSystem/eden-duo-romm` (public, forked from `igawa6/eden-duo`, which itself
merges Eden nightlies). Nothing goes upstream.

## Goals

- RomM Switch games appear in Eden Duo's library next to local games, with RomM names and covers.
- A RomM game boots by streaming its file through RomM-On-Demand. Updates and DLC stored in the
  game's RomM folder are streamed the same way.
- Two caches, both configurable: a RAM cache and a storage cache on a drive the player picks.
- In-game saves sync with RomM: pulled before boot, uploaded on quit, with the same save picker
  rules as dolphin-romm.
- A "RomM Streaming Stats" overlay toggle.
- Own app ID and name, so it installs beside Eden Duo; the in-app updater follows this fork.
- The shared library builds inside both dolphin-romm and eden-duo-romm, and dolphin-romm moves to
  it with no change in behavior.

## Non-goals

- Keys and firmware from RomM. The player installs them in the app as in stock Eden Duo.
- Save states (Eden has none).
- Pick-any-folder for the storage cache.
- Read-pattern prefetch (see Later).
- Any PR to igawa6/eden-duo, Eden, Dolphin or joonboi/RomM-On-Demand.

## Anti-goals

- Upstream merges getting harder: fork code lives in new files, and upstream files get one-line
  hooks marked `// RomM` (Kotlin, C++) or `# RomM` (CMake, Gradle).
- Changing emulated console behavior (Dolphin's AGENTS.md; same rule here).
- Changing Eden's or Dolphin's Gradle, Kotlin or AGP versions to suit the shared library.
- A corrupted or stale cache block ever reaching the game.
- The storage cache filling the drive.

## Constraints

- RomM-On-Demand supports arm64-v8a only; `libromm.so` needs API 26. Eden's `minSdk` goes from
  24 to 26 (Eden Duo already requires Android 13).
- Toolchains differ and stay as they are:
  - eden-duo-romm: AGP 8.13, Kotlin 1.9.20, Java 17, Views UI, no Compose compiler,
    kotlinx-serialization 1.6.3, Coil 2.2.2, OkHttp 4.12, ktlint.
  - dolphin-romm: AGP 9.2 (built-in Kotlin), Kotlin 2.4, Compose, kotlinx-serialization 1.11,
    Coil 2.7.
- The Thor: 16 GB RAM; internal storage 44 GB free, SD card 214 GB free (as of 2026-12-17).
  Eden Duo 1.4.1 is installed as `dev.igawa6.edenduo`.
- RomM stores a game's updates and DLC in the game's folder. The engine catalog already records
  each file's RomM `category` (`update`, `dlc`, ...), `size_bytes`, `last_modified`,
  `updated_at` and hashes.
- Global rules: TDD, Conventional Commits, no emojis or AI mentions in commits and PRs, the RomM
  server address and credentials never appear in code, logs or commits.

## Approaches

**Bringing the RomM code to Eden.**
1. Copy dolphin-romm's RomM code into Eden and adapt it. Quickest, but every fix to login, the
   API client or the save rules has to be copied by hand.
2. A shared library used by both apps (chosen). One fix reaches both apps, and the next
   emulator only writes its glue. Costs a rework of dolphin-romm and a library that compiles
   under two toolchains.

The player chose 2, because it also serves later emulators.

**Storage.**
1. Stream only, RAM cache. Nothing on the Thor; every launch downloads again.
2. RAM cache plus a bounded storage cache (chosen, for testing).
3. Full download before play. Not streaming.

The player first chose stream only, then asked for both caches to be configurable for testing:
RAM 1 to 8 GB, storage 1 to 20 GB with a custom value, and a choice of drive.

## Design

The work is three parts, built and shipped in this order. Each part ends with an install on the
Thor.

### Part 1: storage cache in the engine (RomM-On-Demand fork)

Reads go RAM cache, then storage cache, then network.

- **Settings.** New engine settings under `cache.disk`: `path` (directory) and `max_size_mib`.
  The RAM cache stays `cache.max_size_mib`. The storage cache is always on; its minimum is 1 GiB.
  App defaults: RAM 2 GB (as today), storage 4 GB on internal storage.
- **Writes.** Every block downloaded (foreground or background) is also written to the storage
  cache, off the thread that waits for the read. The RAM cache keeps the hot set.
- **Persistence.** The storage cache survives restarts. On start the engine rebuilds its index
  from what is on disk and drops anything incomplete.
- **Identity.** Cached data belongs to a RomM file by file id plus `size_bytes` plus
  `updated_at` (or `last_modified` when absent). When the catalog shows a file changed, its
  cached data is deleted.
- **Eviction.** When over `max_size_mib`, the data read longest ago is deleted first, at a
  granularity well below a game's size, so a 1 GiB cache still helps a 16 GiB game.
- **Safety.** A block is only served from storage once it was written completely. Writes stop
  while the drive has under 1 GiB free. If the directory is missing or unwritable (SD card
  removed), the engine runs with the RAM cache alone and reports it in stats.
- **Clearing.** A new C API call deletes the storage cache. Changing `path` deletes the cache at
  the old path.
- **Background full download.** Runs only when the file fits in the RAM cache or in the
  storage cache (the dolphin-romm rule, extended). With a 1 GiB storage cache a Switch game
  never fully downloads, so pure streaming can still be tested.
- **Stats.** `romm_engine_file_stats` adds `disk_cached_bytes`; totals add
  `total_disk_bytes`, `max_disk_bytes`, `disk_hits` and whether the storage cache is usable.

### Part 2: shared Android library, and Eden Duo on top of it

#### 2a. The shared library ("RomM kit")

Lives in the RomM-On-Demand fork under `android/`, so an emulator adds one submodule and gets
both the engine and the kit.

- `android/kit/`: a Gradle library module, namespace and Kotlin package
  `io.github.theprismsystem.romm`. Each host includes it from its submodule path in
  `settings.gradle.kts`. Its build script declares no plugin versions (the host's apply) and
  works with AGP 8 + `kotlin-android` and with AGP 9 built-in Kotlin. Kotlin source stays
  compatible with Kotlin 1.9. UI is Android Views with Material Components, themed by the host's
  theme; no Compose.
- `android/native/`: JNI glue for `io.github.theprismsystem.romm.RomMNative`, the shared native
  helpers (engine install, `romm://` path parsing, known files, opened-file tracking, timed
  reads, streaming stats and its panel lines), and a CMake file the host includes to compile
  them into its own native library and link `libromm.so`. One engine instance per process, owned
  by the host's native library.
- `android/build-libromm.sh`: moved from dolphin-romm, with the output directory as an argument.
- Moves from dolphin-romm into the kit, with Dolphin types replaced by a host interface:
  engine lifecycle and connection, sign-in and credentials, prefs, catalog listing and library
  logic (filtered to the platforms the host names by RomM slug), covers (authenticated download
  and disk cache; the host's image loader shows them), the RomM API client, save sync rules,
  sync state, the save picker logic and dialog, the boot gate, the streaming stats logic, and
  the RomM settings screen. The API client keeps using `HttpURLConnection`, so the kit adds no
  HTTP library.
- **The host interface** supplies: RomM platform slugs, the app's data directory, a callback to
  refresh the game list, and a save adapter per game (where the save lives, how to pack it for
  upload and unpack it on pull, and whether save states exist).
- **Settings screen** (shared, so dolphin-romm gets it too): server and sign-in, refresh
  library, RAM cache choices 1, 2, 4, 6, 8 GB; storage cache choices 1, 4, 8, 12, 16, 20 GB plus
  a custom field accepting whole GB from 1 to 20; storage location chosen from the device's
  drives (internal storage, SD card) as listed by `getExternalFilesDirs`, each showing free
  space; "Clear storage cache".
- The kit carries its own unit tests (moved with the code). The RomM integration test runs
  against a test RomM server with `ROMM_TEST_URL`, `ROMM_TEST_USER`, `ROMM_TEST_PASSWORD`.

#### 2b. Eden Duo integration (eden-duo-romm)

- **Identity.** Application ID `io.github.theprismsystem.edenduoromm` (`.debug` for debug),
  name "Eden Duo RomM". `DuoUpdate`/`DuoUpdater` point at `ThePrismSystem/eden-duo-romm`
  releases and this app ID. `minSdk` 26, arm64-v8a only.
- **Native hook.** Paths `romm://<file id>/<file name>`. One hook where Eden's VFS opens a path
  returns a `RomMVfsFile` (a `FileSys::VfsFile` that reads through the kit's timed read). That one
  hook serves booting, update and DLC registration, and metadata reads.
- **Library.** RomM Switch games join Eden's game list with RomM names and covers as soon as
  the catalog is loaded. A game's playable file is the RomM file in category `game` (or with no
  category) at the folder root, of a type Eden's game list accepts (`Game.extensions`). The
  title ID comes from
  `[0100XXXXXXXXXXXX]` in the file name when present, else from reading the game's header in the
  background, which needs keys. Until then the game shows without companion badge. A slim
  progress bar shows that background read, as in dolphin-romm.
- **Games in both places.** A game in a local game folder and in RomM shows once: the local
  entry, which plays its base game from local storage. It is linked to the RomM game by title ID,
  so its saves sync with RomM, it can use the RomM cover, and the RomM game's updates and DLC are
  streamed and registered next to any local ones (see below). A RomM game whose
  title ID is not known yet shows until the ID is read. This is how dolphin-romm already works
  (matching on game ID, revision and disc number); the matching and linking logic moves into the
  kit with the key supplied by the host.
- **Updates and DLC.** RomM files in categories `update` and `dlc` are registered with Eden's
  content provider when that game boots and when its Add-ons screen opens, not during library
  scans. This applies to RomM games and to local games linked to a RomM game, so a local base
  game can run with an update or DLC that exists only in RomM. Eden Duo's external content index caches each parsed container afterwards. Eden's
  Add-ons screen still decides which update is active (companions need exact versions).
- **Saves.** Eden's save folder for the active user profile,
  `nand/user/save/0000000000000000/<user id>/<TITLEID>/`, is zipped in Eden's per-game export
  layout (`<TITLEID>/...`, which `SaveZipImport` reads) and uploaded on quit; pulled and
  unpacked before boot. The save picker uses the dolphin-romm rules: shown on first launch with
  no save on the device or when RomM's save is newer, and from the game's long-press properties
  as "RomM saves". In-game saves only.
- **Stats.** A "RomM Streaming Stats" toggle among Eden's performance overlay options; its lines
  appear in Eden's overlay while a RomM game runs, including storage cache use.
- **Settings entry.** Eden's settings get an entry that opens the kit's RomM settings screen.
- **Launchers.** Launching local games from Cocoon or ES-DE works as in stock Eden Duo. A
  `romm://` launch from outside waits for the engine, as in dolphin-romm.
- **CI.** Build the APK on pull requests and follow `igawa6/eden-duo` releases, the way
  dolphin-romm follows Dolphin's. Signing secrets are never printed.

### Part 3: dolphin-romm moves to the kit

dolphin-romm's `romm` package and `jni/RomM` code are replaced by the kit plus Dolphin glue
(GameFileCache hookup, BlobReader adapter, GameCube and Wii save adapters, the ImGui stats panel,
the scan bar). Prefs keys, the stored sign-in and the synced-save state carry over, so nothing
has to be set up again. Behavior is unchanged except: the RomM settings screen is the kit's Views
screen, and the storage cache exists (4 GB on internal storage by default) with its settings.
Existing tests move with their code and keep passing.

## Decisions taken without the player (check these)

1. The kit lives in the RomM-On-Demand fork under `android/`, so each emulator adds one
   submodule.
2. Shared screens use Android Views, not Compose, because Eden cannot build Compose without
   toolchain changes. dolphin-romm's RomM settings screen will look slightly different.
3. Order: engine, then kit with Eden as its first user, then dolphin-romm. The dolphin-romm
   build on the Thor stays untouched until Part 3.
4. The storage cache stops writing under 1 GiB free and falls back to RAM only when its drive
   is gone.
5. Updates and DLC are registered at boot and on the Add-ons screen, not during scans.
6. Saves sync for Eden's active user profile.
7. App name "Eden Duo RomM", ID `io.github.theprismsystem.edenduoromm`; the updater follows
   this fork's releases.

## Left to the builder

- Storage cache file layout, index format and eviction granularity.
- How the kit's Gradle script detects AGP 9 built-in Kotlin.
- Exact names in the host interface and the kit's package layout.
- Where Eden's VFS hook sits (`GetGameFileFromPath` or `RealVfsFilesystem`), as long as it is
  one hook that covers boot, add-ons and metadata.
- Settings screen layout.

## Review focus

- SD card removed while the storage cache is on it: no crash, RAM-only, settings say so.
- App killed mid-write: next start never serves the half-written block.
- Game file replaced on RomM: old cached data is never read.
- No keys installed: RomM games still list with RomM names and covers; booting shows Eden's
  usual missing-keys message.
- A RomM game folder with several update files: all register; Eden's Add-ons screen lists them.
- A local game and a RomM game with the same title ID: one entry, booting reads the local file,
  the RomM update and DLC show on its Add-ons screen and load streamed, quitting uploads the
  save to the RomM game.

## Later

- **Read-pattern prefetch.** Record which byte ranges a game reads in its first minute, store
  the pattern (locally, or with the game in RomM), and download those ranges first on the next
  launch. Works for any platform and needs no keys.
- Other emulators on the kit.
