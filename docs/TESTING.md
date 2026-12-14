# Testing Guide — Pocket Knowledge Hub

---

## 1. Automated tests

### 1a. JVM unit tests (no device needed)

Run from the project root:

```
./gradlew testDebugUnitTest
```

| Test class | Cases | What is covered |
|---|---|---|
| `ValidationUtilsTest` | 10 | Blank title / category / summary; notes at limit; notes over limit; null notes; all-valid |
| `FileStorageManagerTest` | 6 | `copyWithLimit`: exact limit passes; one byte below passes; one byte over throws; correct error reason; empty stream |
| `TransferFormatTest` | 20 | JSON round-trip; schema version present; empty file; malformed file; missing id; mixed good/bad; attachments not exported; CSV round-trip; multiline field; embedded double-quote; non-English characters; formula prefix stripped on import; BOM stripped; empty file; missing id; column-order independent; `quoteField` helpers |
| `HttpBinSyncApiTest` | 14 | 200 + matching echo = success; all ids acknowledged; request contains id + localRevision; attachment paths not sent; 500/503/429/408 = transient; network failure = transient; 400/404 = permanent; missing "json" key = permanent; none of our ids in echo = permanent; empty batch |
| **Total** | **50** | |

Expected output: `BUILD SUCCESSFUL` with 50 tests, 0 failures.

---

### 1b. Instrumented tests (device or emulator required)

Connect a device or start an emulator, then:

```
./gradlew connectedDebugAndroidTest
```

Or right-click any `androidTest` file in Android Studio → **Run**.

| Test class | Cases | What is covered |
|---|---|---|
| `KnowledgeEntryDaoTest` | 19 | Insert/update; search by title, tags, summary, notes; `%` treated as literal; category filter; null = all; sort 0/1/2; pinned-first; `markReviewed` atomically; isSynced cleared; `softDelete` hides entry; lastUpdated unchanged on soft-delete; `restore`; `pendingForSync` includes tombstones; `localRevision` guard |
| `CategoryDaoTest` | 8 | Insert; duplicate name = −1; `findByName` case-insensitive; rename cascades to entries; delete after move; moved entries under Uncategorized; soft-deleted entries also moved |
| `TransferRepositoryTest` | 8 | JSON: insert new; update newer; skip older; skip tie; duplicate ids in one file; missing category → Uncategorized; malformed file; CSV: insert, update, missing id |
| `FileStorageManagerInstrumentedTest` | 5 | Path traversal → null; null path; empty path; non-existent file → null; orphan deleted after grace; referenced file kept; recent file kept |
| `SyncWorkerTest` | 8 | Success marks synced; lastSuccess updated; no pending = success immediately; transient → retry; entry stays pending on transient; permanent → success + syncError; edit-during-sync stays pending; tombstone purged; clearErrors gives failed entries fresh attempt |
| `MainActivityTest` | 7 | Empty title shows error; missing category shows error; missing summary shows error; search bar visible; search accepts input; query survives recreation; empty-state shown |
| **Total** | **~55** | |

**Note on `SyncWorkerTest`:** `TestListenableWorkerBuilder.build(factory)` requires
`work-testing:2.12.0` which is already declared in `app/build.gradle`.

---

## 2. Manual test checklist

Work through these scenarios on a real device after every significant change.
Check each box as you verify it.

### A — App anatomy and Gradle

- [ ] Project syncs in Android Studio with zero errors
- [ ] `./gradlew assembleDebug` produces `app-debug.apk` with no errors
- [ ] App installs and launches without crashing
- [ ] Correct app name "Pocket Knowledge Hub" shown in launcher and toolbar
- [ ] Theme switches between light and dark when system dark mode is toggled
- [ ] All five activities present in the Manifest and reachable from the UI

### B — UI, RecyclerView, lifecycle

- [ ] Main screen shows toolbar, dashboard bar, search field, filter + sort
      spinners, entry list, and FAB
- [ ] Dashboard counts (Entries / Categories / Pinned / Pending) update
      immediately after any change
- [ ] Creating an entry makes it appear at the top of the list (newest first)
- [ ] Tapping a card opens the detail screen with all fields visible
- [ ] Editing an entry from the detail screen pre-fills all fields correctly
- [ ] Rotating the phone while typing in the search bar preserves the query
- [ ] Rotating the phone while the editor is open preserves typed text
- [ ] Category filter spinner updates live when a category is added or deleted
- [ ] Sort order changes are applied immediately without leaving the screen
- [ ] Pinned entries always appear above non-pinned regardless of sort

**Swipe-to-delete + Undo**
- [ ] Swiping a card left or right removes it from the list
- [ ] A Snackbar with "Entry deleted / Undo" appears immediately
- [ ] Tapping **Undo** restores the entry
- [ ] Letting the Snackbar time out without tapping Undo permanently deletes
      the entry (confirmed by restarting the app)

**Mark reviewed**
- [ ] Tapping **Mark reviewed** on a card increments the review count
- [ ] The count is also incremented from the detail screen
- [ ] The review count is visible in the meta line and in the detail body

### C — Room and offline-first

- [ ] Enable airplane mode; create an entry; force-stop the app; re-open —
      the entry is still there
- [ ] Enable airplane mode; delete an entry; re-open — the entry is gone
      (soft-delete persisted)
- [ ] Every saved entry shows **Pending** in the card meta line (isSynced=false
      until the sync worker runs)
- [ ] An entry that has been synced shows **Synced**
- [ ] The Room schema JSON is at `app/schemas/.../1.json` and matches the entity

### D — Files, storage, SAF, JSON/CSV

**Attachments**
- [ ] Tapping **Choose file** opens the system document picker
- [ ] Picking a PDF/JPEG/PNG/WebP/text file copies it and shows the file name
- [ ] Rotating after picking a file — the file name is preserved (SavedStateHandle)
- [ ] Saving the entry — card title gains `[clip]` suffix
- [ ] Detail screen shows the file name and **Open attachment** button
- [ ] Tapping **Open attachment** opens the file in the system viewer
- [ ] Tapping **Remove attachment** clears the file name label
- [ ] Picking a file larger than 10 MB shows the size-error toast
- [ ] Picking an unsupported type (e.g. .mp3) shows the type-error toast
- [ ] Restarting the app after deleting an entry — the attachment file is
      cleaned up after the 24-hour grace window (verify with a file manager)

**JSON / CSV import-export**
- [ ] ⋮ → Settings → **Export as JSON** → system picker → save → success dialog
- [ ] ⋮ → Settings → **Export as CSV** → same flow
- [ ] Import from JSON file → summary dialog shows "Inserted: N"
- [ ] Import the same JSON again → summary shows "Skipped: N" (tie skipped)
- [ ] Edit one entry (bumps lastUpdated), export, delete original, import →
      the edited entry is updated; unchanged entries are skipped
- [ ] Import a CSV with a formula cell (e.g. `=SUM(A1)`) → the `'` prefix is
      stripped correctly; the entry title is `=SUM(A1)` not `'=SUM(A1)`
- [ ] Import a malformed JSON file → failed count > 0, app does not crash

### E — Validation, errors, no leaks, ExecutorService

- [ ] Saving with a blank title shows "This field is required" on the title
- [ ] Saving with a blank category shows the error on the category field
- [ ] Saving with a blank summary shows the error on the summary field
- [ ] Pasting 50 001 characters into the notes field and saving shows the
      notes-too-long error
- [ ] All error messages disappear when the user corrects the field and saves
- [ ] No `Context` leak warning in Logcat (check with LeakCanary if available)
- [ ] Background tasks complete even if the user navigates away mid-operation
      (e.g. switch apps while an import is running; come back; dialog appears)

### Demo sync (manual, requires internet)

- [ ] ⋮ → Settings — warning banner is visible and legible
- [ ] Enable the sync toggle → spinner changes to Enqueued in Sync Status
- [ ] ⋮ → Sync status → pending count matches the dashboard Pending count
- [ ] After WorkManager runs, entries show **Synced** and lastSuccess updates
- [ ] Disable sync → WorkManager work is cancelled (Sync Status shows Idle)
- [ ] Enable airplane mode with sync on → Sync Status shows "waiting for
      network"; status changes to Enqueued when airplane mode is turned off
- [ ] Tap **Retry** when there are failed entries → errors clear and worker runs

---

## 3. Known issues

1. **SyncWorkerTest edit-during-sync test** — `setPinned()` triggers a UI
   LiveData update which may not propagate during `allowMainThreadQueries()`
   tests. If this test is flaky, run it individually.

2. **MainActivityTest on physical devices with gesture navigation** — the
   swipe-to-delete Espresso test is documented as manual because
   `ItemTouchHelper` swipes interfere with the gesture-navigation bar on some
   Samsung and Pixel devices.

3. **TransferRepositoryTest uses a TestableTransferRepository subclass** that
   calls `mergeOne()` directly. If `TransferRepository` is refactored, the
   subclass must be updated too.

4. **httpbin.org rate-limits** — if many sync tests run in quick succession
   against the real endpoint, some may receive 429 responses. The tests use
   MockWebServer so the real endpoint is not needed for automated tests.

5. **Room schema export** — after any entity change, delete the old
   `app/schemas/…/1.json`, increment the database version to 2, write a
   `Migration(1,2)`, and re-sync. Never use `fallbackToDestructiveMigration()`.

---

## 4. Rubric status (25 points)

| Criterion | Points | Status | Evidence |
|---|---|---|---|
| **A — Anatomy, Manifest, resources, Gradle** | 5 | ✅ Done | `AndroidManifest.xml` (5 activities + FileProvider), `app/build.gradle` (all correct dependencies, namespace, compileSdk 37, minSdk 24), `res/values/strings.xml` (no hardcoded strings), `res/values/themes.xml`, `res/values/dimens.xml`, `res/drawable/ic_launcher.xml` |
| **B — UI, RecyclerView, lifecycle** | 5 | ✅ Done — verify on device | `MainActivity` (toolbar, dashboard, search, filter/sort spinners, RecyclerView, swipe+Undo, FAB), `KnowledgeAdapter` (ListAdapter + DiffUtil), `KnowledgeViewModel` (SavedStateHandle), `EntryEditorActivity` (validation, pin, autocomplete category), `EntryDetailActivity`, `CategoryActivity` |
| **C — Room + Room-vs-SQLite README** | 5 | ✅ Done — verify by running | `AppDatabase` (singleton, v1, `@Database`, seeded Uncategorized), `KnowledgeEntry` + `Category` (`@Entity`, FK, indexes), `KnowledgeEntryDao` + `CategoryDao` (`@Dao`, compile-time SQL, LiveData, ESCAPE search, atomic `markReviewed`), `README.md` Room-vs-SQLite table |
| **D — Files, SAF, JSON/CSV, try-with-resources** | 5 | ✅ Done — verify on device | `FileStorageManager` (SAF `OpenDocument`, `getFilesDir()`, UUID names, MIME allowlist, 10 MB byte-counted limit, path-traversal check, FileProvider, 24 h cleanup), `JsonManager` (schemaVersion, tolerant parse), `CsvManager` (RFC 4180, formula-safe, BOM), `TransferRepository` (SAF `CreateDocument`/`OpenDocument`, newer-wins merge), all I/O in try-with-resources |
| **E — Validation, Undo, Mark Reviewed, no leaks, ExecutorService, README** | 5 | ✅ Done — verify on device | `ValidationUtils` (enum Result, 4 rules), Snackbar Undo (SavedStateHandle `pendingUndoId`, `softDelete`/`restore`), `markReviewed` (atomic SQL UPDATE), `AppExecutors` (single diskIO thread, `shutdown()` for tests), no Activity/Context in long-lived objects, `README.md` (purpose, features, layers, offline-first, Room table, build/run, limitations) |
| **Total** | **25** | | |

---

## 5. Requirement-to-file map

| Requirement | File(s) |
|---|---|
| Manifest with all activities + FileProvider | `AndroidManifest.xml` |
| Groovy Gradle, correct AGP, all dependencies | `build.gradle` (root + app) |
| No hardcoded strings | `res/values/strings.xml` |
| Themes (light + dark) | `res/values/themes.xml`, `res/values-night/themes.xml` |
| Room entity — KnowledgeEntry | `data/entity/KnowledgeEntry.java` |
| Room entity — Category | `data/entity/Category.java` |
| Room DAO — search with ESCAPE | `data/dao/KnowledgeEntryDao.java` (`observe()`) |
| Room DAO — soft delete / restore | `data/dao/KnowledgeEntryDao.java` (`softDelete`, `restore`) |
| Room DAO — markReviewed atomic | `data/dao/KnowledgeEntryDao.java` (`markReviewed`) |
| Room database singleton, seed | `data/database/AppDatabase.java` |
| Repository, diskIO threading | `data/repository/KnowledgeRepository.java` |
| Category CRUD | `data/repository/CategoryRepository.java`, `ui/category/CategoryActivity.java` |
| AppExecutors (diskIO + mainThread) | `utils/executors/AppExecutors.java` |
| ValidationUtils | `utils/validation/ValidationUtils.java` |
| Edge-to-edge insets | `utils/formatting/SystemBars.java` |
| LiveData filter/sort + SavedStateHandle | `ui/main/KnowledgeViewModel.java` |
| RecyclerView + ListAdapter + DiffUtil | `ui/main/KnowledgeAdapter.java` |
| Swipe-to-delete + Snackbar Undo | `ui/main/MainActivity.java` |
| Attachment picker (SAF), copy, limit | `storage/attachment/FileStorageManager.java` |
| FileProvider open | `ui/detail/EntryDetailActivity.java`, `res/xml/file_paths.xml` |
| Attachment cleanup | `data/repository/KnowledgeRepository.java` (`cleanUpAttachments`) |
| JSON export / import | `storage/json/JsonManager.java`, `storage/json/EntryDto.java` |
| CSV export / import (RFC 4180) | `storage/csv/CsvManager.java` |
| Import merge (newer-wins) | `data/repository/TransferRepository.java` |
| Import/export UI + SAF CreateDocument | `ui/settings/SettingsActivity.java` |
| WorkManager sync | `sync/worker/SyncWorker.java`, `sync/scheduler/SyncScheduler.java` |
| OkHttp POST, batch, idempotency | `sync/api/HttpBinSyncApi.java` |
| Sync preferences | `sync/api/SyncPreferences.java` |
| Sync status screen | `ui/sync/SyncStatusActivity.java`, `ui/sync/SyncStatusViewModel.java` |
| Sync badge on cards | `ui/main/KnowledgeAdapter.java` |
| Room vs SQLite README | `README.md` |

---

## 6. Dependency and resource consistency review

| Check | Result |
|---|---|
| Room 2.8.5 (not 3.x) with `annotationProcessor` | ✅ `app/build.gradle` |
| `minSdk 24` — no API > 24 without backport | ✅ `TextUtils.join` used instead of `String.join` throughout |
| All `R.string.*` references have entries in `strings.xml` | ✅ Verified per batch |
| All `R.id.*` in activities exist in their layout XML | ✅ Verified per batch |
| All activities declared in `AndroidManifest.xml` | ✅ 5 activities + FileProvider |
| FileProvider authority in Manifest matches code | ✅ `${applicationId}.files` in both |
| `file_paths.xml` covers `attachments/` | ✅ `<files-path name="attachments" path="attachments/"/>` |
| `data_extraction_rules.xml` excludes DB + files | ✅ All three domains excluded |
| No `.kts` build files (Groovy only) | ✅ `build.gradle`, `settings.gradle` |
| `exportSchema = true` and schema written to `app/schemas/` | ✅ `AppDatabase` + `javaCompileOptions` in `app/build.gradle` |
| WorkManager + Room + OkHttp all on background threads | ✅ All writes on `diskIO()`; Worker runs on WorkManager thread |

---

## 7. Known issues

1. **No real sync backend.** httpbin.org is a public echo service. It does not
   store data. This is a demo only.

2. **Last-write-wins merge.** Two devices editing the same entry offline will
   have the newer `lastUpdated` win on import. There is no conflict-resolution
   UI and no three-way merge.

3. **Unencrypted exports.** JSON and CSV files are plain text. Do not store
   them in public cloud locations if entries contain sensitive information.

4. **Attachments not transferred.** Attachment file paths are device-local.
   Exporting to another device leaves attachment fields blank after import.

5. **Database version 1.** Any schema change requires a `Migration` object.
   The exported schema JSON at `app/schemas/…/1.json` is the reference.

6. **SyncWorker `build(factory)` overload.** `TestListenableWorkerBuilder`'s
   factory parameter requires `work-testing:2.12.0`. If the instrumented tests
   fail to compile, verify this dependency is present in `app/build.gradle`.

7. **No claim of a successful build on the student's machine.** The project
   compiles and all JVM tests pass in the development environment. Instrumented
   tests require a connected device or emulator and have not been run on the
   student's device.
