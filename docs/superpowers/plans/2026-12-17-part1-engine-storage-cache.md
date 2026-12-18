# Part 1: Engine Storage Cache Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** RomM-On-Demand keeps downloaded blocks in a bounded, persistent storage cache under the RAM cache, so reads go RAM, then storage, then network.

**Architecture:** A new `DiskCache` stores one file per block under `<path>/romm-cache-v1/`, keyed by a per-file identity directory, with an in-memory LRU index rebuilt at start and a writer thread. `BlockCache` consults it between RAM and network and writes every downloaded block through to it. `ProgressiveDownloader` sizes "fits in the cache" by the larger of the two caches and skips blocks already stored. Settings, the engine and the C API expose it.

**Tech Stack:** C++17, CMake, GoogleTest, `std::filesystem`.

**Spec:** `/home/theprismsystem/git/eden-duo-romm/docs/superpowers/specs/2026-12-17-eden-duo-romm-design.md` (Part 1)

**Repo:** `ThePrismSystem/RomM-On-Demand` at `/home/theprismsystem/git/dolphin-romm/Externals/RomM-On-Demand`, branch `feat/storage-cache` from `main`. Build and test in `~/.cache/dolphin-romm/romm-host-tests` (`cmake --build . && ctest --output-on-failure`).

## Global Constraints

- Reads go RAM cache, then storage cache, then network.
- Every downloaded block (foreground or background) is written to storage off the thread waiting for the read; foreground writes never block (dropped if the write queue is full), background writes wait.
- The storage cache survives restarts; on start the index is rebuilt from disk and anything incomplete is dropped.
- Cached data belongs to a RomM file by file id + `size_bytes` + `updated_at` (else `last_modified`) + block size. A changed identity deletes the old data.
- Eviction: the block read longest ago goes first; granularity is one block.
- Writes stop while the drive has under 1 GiB free.
- A missing or unwritable directory disables the storage cache (RAM only), reported as `disk_usable: false`.
- Only `<path>/romm-cache-v1` is ever deleted; nothing else under `<path>`.
- Background full download runs when the file fits in the RAM cache or in the storage cache.
- Settings: `cache.disk.path` (empty disables) and `cache.disk.max_size_mib` (default 4096).
- Conventional Commits, no emojis, no AI mentions. PRs target `ThePrismSystem/RomM-On-Demand` (`-R` always); never joonboi.

## Review Focus

- Storage directory removed (SD card pulled) after start: reads that hit a vanished block file fall back to the network, never crash (Task 2: `ReadFallsBackWhenAStoredBlockVanished`).
- A stored block whose length is wrong (truncated by power loss): treated as missing and deleted (Task 1: `IgnoresHalfWrittenBlocks`).
- `max_size_mib` lowered between runs: the next start trims to the new limit (Task 1: `RestartKeepsTheSizeLimit`).
- The server file replaced while the catalog still shows the old `updated_at`: a different ETag on the first response drops the stored data (Task 2: `ChangedETagDropsStoredData`).
- Settings path changed to another drive: the old drive's cache folder is deleted, the new one starts empty (Task 4: `NewDiskPathErasesTheOldCache`).

---

### Task 1: DiskCache

**Files:**
- Create: `src/disk_cache.hpp`, `src/disk_cache.cpp`
- Modify: `CMakeLists.txt` (add `src/disk_cache.cpp` to the engine library sources next to `src/streaming.cpp`; add `tests/test_disk_cache.cpp` to the C++ test list)
- Test: `tests/test_disk_cache.cpp`

**Interfaces:**
- Produces (namespace `romm`):

```cpp
class DiskCache {
  public:
    using Bytes = std::vector<unsigned char>;
    using Json = RomMApi::Json;
    using FreeSpace = std::function<std::uint64_t(const std::filesystem::path&)>;
    static constexpr const char* folder = "romm-cache-v1";
    DiskCache(std::filesystem::path directory, std::uint64_t max_bytes, std::size_t block_size,
              FreeSpace free_space = {}, std::uint64_t reserve_bytes = 1ULL << 30,
              std::size_t max_pending_bytes = 64u << 20);
    ~DiskCache();                       // finishes queued writes, stops the writer
    bool usable() const;
    void attach(const Json& file);      // resolves the identity; deletes other identities of that id
    bool contains(std::uint64_t id, std::uint64_t block);
    std::optional<Bytes> read(std::uint64_t id, std::uint64_t block);   // also refreshes LRU + mtime
    void write(std::uint64_t id, std::uint64_t block, Bytes data, bool wait);
    std::optional<std::string> etag(std::uint64_t id);
    void set_etag(std::uint64_t id, const std::string& tag);  // a different stored tag drops the data first
    void remove(std::uint64_t id);
    void clear();
    void flush();                       // returns once every queued write is on disk
    std::uint64_t file_bytes(std::uint64_t id);
    std::uint64_t total_bytes();
    const std::uint64_t max_bytes;
    static void erase_directory(const std::filesystem::path& directory);  // deletes directory/folder
};
```

- Layout: `<directory>/romm-cache-v1/f<id>-s<size>-b<block>-t<stamp>/<block>.blk`, written as `<block>.blk.tmp` then renamed; `etag` file per identity directory. `stamp` is the 64-bit FNV-1a of `updated_at` (or `last_modified`, or empty) as 16 lowercase hex digits. Default `free_space` uses `std::filesystem::space(...).available`. `write`/`read`/`contains` for an id never attached are no-ops / false.
- A block is valid only if its size is `min(block_size, size - block * block_size)`.

- [ ] **Step 1: Write the failing tests** in `tests/test_disk_cache.cpp`, each in a fresh temp directory removed in teardown (fixture `DiskCacheTest` with `dir = temp_directory_path() / ("romm-disk-" + unique)`; file JSON `{"file_id":7,"size_bytes":10,"updated_at":"2026-01-01T00:00:00"}`, block size 4):

```cpp
TEST_F(DiskCacheTest, StoresAndReadsABlock)            // write(7,0,"abcd"), flush → contains(7,0), read == "abcd"
TEST_F(DiskCacheTest, KeepsTheShortLastBlock)          // block 2 of a 10-byte file is 2 bytes; stored and read back
TEST_F(DiskCacheTest, SurvivesARestart)                // new DiskCache on dir, attach → contains + same bytes
TEST_F(DiskCacheTest, DropsDataWhenTheFileChanges)     // attach with updated_at changed → contains false, old dir gone
TEST_F(DiskCacheTest, EvictsTheBlockReadLongestAgo)    // max 8: write b0,b1; read b0; write b2 → b1 gone, b0 b2 kept
TEST_F(DiskCacheTest, RestartKeepsTheSizeLimit)        // 3 blocks stored with max 12; reopen with max 8 → total_bytes() <= 8
TEST_F(DiskCacheTest, IgnoresHalfWrittenBlocks)        // plant "0.blk.tmp" and a 1-byte "1.blk" → after reopen neither is contained, both files deleted
TEST_F(DiskCacheTest, StopsWritingWhenTheDriveIsNearlyFull)  // free_space returns reserve-1 → write ignored, contains false
TEST_F(DiskCacheTest, UnusableDirectoryDisablesTheCache)     // directory is an existing regular file → usable() false, write no-op, read nullopt
TEST_F(DiskCacheTest, DropsForegroundWritesWhenTheQueueIsFull) // max_pending 4, writer blocked by a free_space callback that waits on a latch; second write(…, false) returns immediately and is never stored
TEST_F(DiskCacheTest, SetEtagDropsDataWhenTheTagChanges)    // set_etag "a", store b0, set_etag "b" → contains false; etag() == "b"
TEST_F(DiskCacheTest, RemoveDropsOneFile)              // two ids stored; remove(7) → 7 gone, other kept
TEST_F(DiskCacheTest, ClearDeletesOnlyItsOwnFolder)    // sibling file dir/"keep.txt" survives clear(); total_bytes()==0
TEST_F(DiskCacheTest, EraseDirectoryRemovesTheCacheFolder)  // erase_directory(dir) → dir/"romm-cache-v1" absent, dir/"keep.txt" present
```

- [ ] **Step 2: Run them and see them fail**

Run: `cd ~/.cache/dolphin-romm/romm-host-tests && cmake --build . 2>&1 | tail -5`
Expected: build fails, `disk_cache.hpp` not found.

- [ ] **Step 3: Implement `DiskCache`** in `src/disk_cache.{hpp,cpp}`. Index: `std::map<std::pair<id,block>, Entry{path, size, lru iterator}>`, LRU `std::list`, per-id attached identity directory. Constructor creates `<directory>/romm-cache-v1` (failure → unusable), deletes `*.tmp` and wrong-length blocks, loads blocks ordered by `last_write_time`, then evicts to `max_bytes`. Writer thread drains a byte-bounded queue; evicted files are unlinked outside the lock. `read` that fails to open or reads a wrong length deletes the entry and returns `nullopt`.

- [ ] **Step 4: Run the tests**

Run: `cmake --build . && ctest --output-on-failure -R DiskCache`
Expected: all `DiskCacheTest.*` pass.

- [ ] **Step 5: Commit**

```bash
git add src/disk_cache.hpp src/disk_cache.cpp tests/test_disk_cache.cpp CMakeLists.txt
git commit -m "feat(cache): add a persistent block store on local storage"
```

### Task 2: BlockCache reads and writes through the storage cache

**Files:**
- Modify: `src/streaming.hpp`, `src/streaming.cpp`
- Test: `tests/test_streaming.cpp` (new `Stored` fixture: `Wide`'s server plus a `DiskCache` in a temp dir, block 4)

**Interfaces:**
- Consumes: `DiskCache` (Task 1).
- Produces:
  - `BlockCache(RomMApi&, RequestScheduler&, std::size_t block, std::size_t capacity, unsigned attempts, double delay, HttpOptions options = {}, DiskCache* disk = nullptr)`.
  - `std::uint64_t BlockCache::capacity() const` = `max(max_size, disk usable ? disk->max_bytes : 0)`.
  - `bool BlockCache::contains(Key)` is true for a block in RAM or in storage.
  - `stats()` adds `disk_hits`, `disk_bytes`, `disk_max_bytes`, `disk_usable`; `file_stats(id)` adds `disk_cached_bytes`, `disk_hits` (that file), `total_disk_bytes`, `max_disk_bytes`, `disk_usable`. Without a disk these are 0 / false.
- Behavior: `once()` attaches the file, then after a RAM miss tries `disk->read` for the block (hit → into RAM with normal eviction, counted as `disk_hits`, not as a network miss); `claim()` stops a run at a block in storage; after a 206 each block is written with `wait = bg`; the first response's ETag goes to `disk->set_etag`; `invalidate(id, …)` also calls `disk->remove(id)`.

- [ ] **Step 1: Write the failing tests**

```cpp
TEST(StoredStreaming, WritesDownloadedBlocksToStorage)   // read 0..31, disk.flush() → disk.contains(7,b) for b in 0..7
TEST(StoredStreaming, ReadsFromStorageBeforeTheNetwork)  // fill via cache A; fresh BlockCache B on same DiskCache dir → read 0..31 == expected, B's server saw 0 requests, stats()["disk_hits"] == 8
TEST(StoredStreaming, RunsSkipBlocksInStorage)           // blocks 2,3 stored → read 0..31 requests {"0-7","16-31"}
TEST(StoredStreaming, ReadFallsBackWhenAStoredBlockVanished) // store all, delete the romm-cache-v1 folder on disk, fresh cache reads 0..31 correctly over the network
TEST(StoredStreaming, ChangedETagDropsStoredData)        // disk.set_etag(7,"\"v0\"") with b5 stored; read b0 (server tag "\"v1\"") → disk.contains(7,5) false
TEST(StoredStreaming, IntegrityMismatchDropsStoredData)  // full read, wrong md5 in file JSON, verify throws → disk.contains(7,0) false
TEST(StoredStreaming, CapacityIsTheLargerCache)          // RAM 8, disk 64 → capacity()==64; disk unusable → 8
TEST(StoredStreaming, FileStatsReportStorage)            // after full read+flush: disk_cached_bytes 32, total_disk_bytes 32, max_disk_bytes 64, disk_usable true; second cache: disk_hits 8
```

- [ ] **Step 2: Run and see them fail** — `cmake --build .` fails on the new constructor argument.
- [ ] **Step 3: Implement** as in Interfaces. Disk reads happen outside `mutex_`; re-check `blocks_`/`pending_` after re-locking.
- [ ] **Step 4: Run** `ctest --output-on-failure -R 'Streaming|Progressive|DiskCache'` — all pass, existing `NativeStreaming.*` unchanged.
- [ ] **Step 5: Commit** `feat(cache): read and write blocks through the storage cache`

### Task 3: Downloads size themselves by both caches

**Files:**
- Modify: `src/progressive.hpp`
- Test: `tests/test_streaming.cpp`

**Interfaces:**
- Consumes: `BlockCache::capacity()`, `BlockCache::contains` (Task 2).
- Behavior: `rolling = size > cache_.capacity()`; `notify_read` follows a whole-file download when `total <= cache_.capacity()`; the worker skips blocks `contains` reports before calling `fetch_run`. The read-ahead window stays sized by the RAM cache.

- [ ] **Step 1: Write the failing tests**

```cpp
TEST(StoredProgressive, DownloadsAFileThatFitsOnlyInStorage) // RAM 8, disk 64, file 32: start(file) → wait idle, flush → all 8 blocks stored; downloading(7) false
TEST(StoredProgressive, SkipsBlocksAlreadyInStorage)        // all blocks stored; fresh cache + downloader start(file) → 0 requests, cache.stats()["cached_blocks"] == 0
TEST(StoredProgressive, RollsWhenTheFileFitsNeitherCache)   // RAM 8, disk 16, file 32: notify_read at 0 → never requests past the read-ahead window
```

- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the whole suite** `ctest --output-on-failure` — all pass.
- [ ] **Step 5: Commit** `feat(cache): fully download games that fit in the storage cache`

### Task 4: Settings, engine wiring and C API

**Files:**
- Modify: `src/settings.cpp`, `src/engine.cpp`, `include/romm/romm.h`, `src/exports.map` (only if the `romm_*` glob does not already cover the new symbol)
- Test: `tests/test_settings.cpp`, `tests/test_disk_cache.cpp`, `tests/test_c_api.c`

**Interfaces:**
- Consumes: `DiskCache`, the `BlockCache` constructor (Tasks 1, 2).
- Produces:
  - Settings: `cache.disk = {"path": "", "max_size_mib": 4096}`; when `path` is non-empty, `max_size_mib` must be finite and `>= block_size_mib` (else `invalid_argument("Invalid storage cache capacity")`).
  - Connect: a non-empty path creates `DiskCache(path, max_size_mib MiB, block size)` owned by the engine (destroyed after the cache and downloader) and passed to `BlockCache`.
  - `romm_engine_set_settings`: when the stored disk path is non-empty and the new one differs, `DiskCache::erase_directory(old)`.
  - `ROMM_API romm_result_t romm_engine_clear_disk_cache(romm_engine_t* engine);` connected → `disk->clear()`; not connected → `erase_directory(path)` when set; null engine → `ROMM_ERROR_INVALID_ARGUMENT`.
  - `romm_engine_file_stats` carries Task 2's fields.

- [ ] **Step 1: Write the failing tests**

```cpp
TEST(Settings, StorageCacheDefaults)              // default_settings()["cache"]["disk"] == {"path":"","max_size_mib":4096}
TEST(Settings, RejectsAStorageCacheSmallerThanABlock) // path "/x", max_size_mib 0.5 → throws invalid_argument
TEST(Settings, AllowsATinyLimitWhenStorageIsOff)  // path "", max_size_mib 0 → accepted
TEST(EngineDiskCache, NewDiskPathErasesTheOldCache) // engine in temp root; set path A, plant A/romm-cache-v1/x; set path B → A/romm-cache-v1 absent, A/keep present
TEST(EngineDiskCache, ClearWhileDisconnectedErasesTheFolder) // plant A/romm-cache-v1/x; romm_engine_clear_disk_cache → absent, returns ROMM_OK
```

and in `tests/test_c_api.c`: `romm_engine_clear_disk_cache(NULL) == ROMM_ERROR_INVALID_ARGUMENT`.

- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the whole suite five times** `for i in 1 2 3 4 5; do ctest --output-on-failure || break; done` — every run passes.
- [ ] **Step 5: Commit** `feat(engine): configure and clear the storage cache`

### Task 5: Ship Part 1

- [ ] **Step 1:** `git diff main --stat` and read the full diff once.
- [ ] **Step 2:** Push `feat/storage-cache` and open a PR with `gh pr create -R ThePrismSystem/RomM-On-Demand --base main` (humanized description, no emojis). Do not merge.
- [ ] **Step 3:** Note the head commit; Part 2 pins the submodule to it.
