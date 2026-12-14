# Pocket Knowledge Hub & Offline Field Tracker

A native Android note-taking app written in Java with XML layouts.
Designed for university coursework demonstrating Room, WorkManager,
SAF, LiveData, ViewModels, and offline-first architecture.

---

## Screenshots

| Main list | Editor | Settings & Sync |
|:---------:|:------:|:---------------:|
| ![Main list screen showing dashboard counts, search bar, category filter, sort spinner, entry cards with Pending/Synced badges and FAB](docs/screenshots/screen_main.png) | ![Editor screen showing Title, Category, Tags, Summary, Notes fields, attachment picker, pin checkbox, Save and Cancel buttons](docs/screenshots/screen_editor.png) | ![Settings screen showing Export/Import JSON and CSV buttons, demo sync warning banner, sync toggle and View sync status button](docs/screenshots/screen_settings.png) |

> Screenshots taken on a physical Android device running the debug build.

---

## Purpose and features

The app lets a user create, search, categorise, and review personal knowledge
entries — notes taken in the field or during study. Everything is stored
locally first; a demo sync to httpbin.org shows how WorkManager and OkHttp
work together without requiring a real server.

| Feature | Detail |
|---|---|
| Create / edit entries | Title, category, tags, summary, detailed notes (max 50 000 chars), pin to top |
| Attachments | Pick any PDF, JPEG, PNG, WebP or plain-text file via SAF; stored privately under `getFilesDir()/attachments/` |
| Search | Live search across title, tags, summary and notes; case-insensitive via pre-computed `searchText` column |
| Filter & sort | Filter by category; sort newest / oldest / most reviewed; pinned entries always first |
| Dashboard | Entry count, category count, pinned count, pending-sync count; 3 recent titles |
| Categories | Create, rename (cascades to entries), delete (entries move to Uncategorized) |
| Swipe-to-delete + Undo | Soft-delete with 24-hour Snackbar undo window |
| Mark reviewed | Atomic SQL `UPDATE reviewCount + 1` |
| JSON / CSV import-export | SAF `CreateDocument` / `OpenDocument`; RFC 4180 CSV; newer-wins merge on import |
| Demo sync | WorkManager `OneTimeWorkRequest`, `NetworkType.CONNECTED`, POST to httpbin.org, idempotency key `id+localRevision` |
| Sync status | Pending / Synced / Error badge on every card and in the detail screen |

---

## Architecture layers

```
Activities / Adapters
        ↓   (observe LiveData, call ViewModel methods)
ViewModels  (AndroidViewModel + SavedStateHandle)
        ↓   (call repository methods, receive callbacks)
Repositories  (KnowledgeRepository, CategoryRepository, TransferRepository)
        ↓   (DAO calls on diskIO thread)
Room DAOs  →  SQLite database  (knowledge.db)
        ↓
FileStorageManager  (attachment files in getFilesDir()/attachments/)
SyncWorker          (WorkManager, OkHttp → httpbin.org)
```

**Threading rule:** all database and file I/O runs on `AppExecutors.diskIO()`
(a single background thread). Results are posted back to the main thread via
`AppExecutors.mainThread()`. LiveData queries are delivered on the main thread
automatically by Room. No disk or network work ever runs on the main thread.

**No context leaks:** `AppContainer` holds only application-context objects.
ViewModels hold no Activity reference. `FileStorageManager` and
`SyncPreferences` store `context.getApplicationContext()`.

---

## Package structure

```
com.pocketknowledgehub/
├── AppContainer.java             dependency-injection holder
├── PocketKnowledgeApplication.java
│
├── data/
│   ├── dao/        CategoryDao, KnowledgeEntryDao
│   ├── database/   AppDatabase (Room singleton, v1, seeds Uncategorized)
│   ├── entity/     KnowledgeEntry, Category
│   ├── model/      DashboardStats, ImportResult
│   └── repository/ KnowledgeRepository, CategoryRepository, TransferRepository
│
├── storage/
│   ├── attachment/ FileStorageManager
│   ├── json/       JsonManager, EntryDto
│   └── csv/        CsvManager
│
├── sync/
│   ├── api/        SyncApi (interface), HttpBinSyncApi, SyncPreferences
│   ├── scheduler/  SyncScheduler
│   └── worker/     SyncWorker
│
├── ui/
│   ├── main/       MainActivity, KnowledgeViewModel, KnowledgeAdapter
│   ├── editor/     EntryEditorActivity, EntryEditorViewModel
│   ├── detail/     EntryDetailActivity, EntryDetailViewModel
│   ├── category/   CategoryActivity, CategoryViewModel, CategoryAdapter
│   ├── settings/   SettingsActivity, SettingsViewModel
│   └── sync/       SyncStatusActivity, SyncStatusViewModel, SyncAdapter
│
└── utils/
    ├── executors/  AppExecutors
    ├── formatting/ SystemBars
    └── validation/ ValidationUtils
```

---

## Offline-first workflow (Pending → Synced)

Every local write (save, review, pin, delete, restore, import, category rename
or delete) sets `isSynced = false` and increments `localRevision` on the
affected rows. This marks them **Pending**.

If the user has enabled demo sync, `SyncScheduler.scheduleIfEnabled()` is
called immediately after every write. WorkManager enqueues a
`OneTimeWorkRequest` with `NetworkType.CONNECTED`. When the device has a
connection, `SyncWorker.doWork()` runs:

1. Loads up to 20 pending rows (`isSynced = 0 AND syncError IS NULL`),
   including tombstones so the server learns about deletions.
2. POSTs a JSON array to `https://httpbin.org/post`.
3. httpbin echoes the body back; the worker verifies the echoed ids match what
   was sent.
4. Each acknowledged entry is marked synced with
   `UPDATE … WHERE id = ? AND localRevision = ?`.
   If the entry was edited while the HTTP call was in flight, `localRevision`
   will have changed and the WHERE clause will not match — the entry stays
   **Pending** and is uploaded again next run with its new content.
5. Acknowledged tombstones are physically deleted
   (`purgeAcknowledgedTombstones()`).
6. If more pending rows remain, the worker re-enqueues itself immediately.

**Failure classification:**
- IOException, 408, 429, 5xx → **transient** → `Result.retry()`, exponential backoff
- Other 4xx / bad echo → **permanent** → `syncError` recorded, shown in
  Sync Status screen; user taps Retry to clear and retry

**On app start:** `SyncScheduler.scheduleOnStart()` re-enqueues any pending
work that was interrupted when the process was killed.

---

## Room vs. SQLite

Room is an annotation-processor layer built on top of Android's SQLite API.

| Concern | Raw SQLite | Room |
|---|---|---|
| Boilerplate | Write `Cursor`, `ContentValues`, `SQLiteOpenHelper` by hand | Annotate a POJO with `@Entity`; Room generates the SQL |
| Type safety | Errors (wrong column name, wrong type) appear at **run time** | SQL is validated at **compile time**; mistakes are build errors |
| Structure | You manage `onCreate` / `onUpgrade` yourself | Declare `@Database`, list `entities`, set `version` |
| Live queries | You call `notifyDataSetChanged()` manually | DAO methods return `LiveData<T>`; Room re-runs the query on every write |
| Threading | Nothing stops you running queries on the main thread | Room throws if you query on the main thread (unless `allowMainThreadQueries()` is set for tests) |
| Migrations | Implement `onUpgrade`, write raw SQL | Declare `Migration` objects; Room verifies them against exported schema JSON |
| Maintainability | SQL scattered across the codebase | All SQL in DAO interfaces; easy to find, review, and test |

This project uses Room 2.8.5 with `annotationProcessor`. Room 3.x dropped Java
annotation processing support, so 2.8.5 is the correct version for a pure-Java
project.

---

## Build and run

**Requirements:** Android Studio (Ladybug or newer), JDK 17 (bundled with AS),
Android SDK with API 24–37, a device or emulator running API 24+.

```
# Clone / open the project in Android Studio
File → Open → D:\PocketKnowledgeHub

# Sync Gradle
File → Sync Project with Gradle Files

# Run on device
▶ Run (Shift+F10)

# JVM unit tests (no device needed)
./gradlew testDebugUnitTest

# Instrumented tests (device or emulator required)
./gradlew connectedDebugAndroidTest
```

If Android Studio shows "AGP version mismatch", let it upgrade or change
`9.5.0` in `build.gradle` to the version it generated for you.

---

## How to test key features manually

**Offline / data persistence**
1. Create an entry.
2. Enable airplane mode.
3. Force-stop the app.
4. Re-open — the entry is still there. Room persists to SQLite; nothing needs
   the network.

**Sync**
1. ⋮ → Settings → enable **"Enable demo background sync"**.
2. Create or edit an entry — card shows **Pending**.
3. Ensure the device has a Wi-Fi or mobile connection.
4. WorkManager runs `SyncWorker` within seconds (or tap ⋮ → Sync status →
   Retry to trigger immediately).
5. Card shows **Synced** once the worker completes.

**Attachments**
1. Create or edit an entry → tap **Choose file** → pick a PDF or image.
2. Save — the card title gains a `[clip]` suffix.
3. Open detail → tap **Open attachment** — the system viewer opens the file.
4. Try picking a file over 10 MB — an error toast appears.
5. Try picking an unsupported type (e.g. .mp3) — a type-error toast appears.

**Import / Export**
1. ⋮ → Settings → Export as JSON → save the file.
2. Delete all entries.
3. Import from JSON → dialog shows "Inserted: N".
4. Import again → dialog shows "Skipped: N" (same `lastUpdated`, tie skipped).

---

## Limitations

- **httpbin.org is a demo endpoint only.** It echoes POSTs back over HTTPS but
  does not store data. It is not a backup, not multi-device sync, and not
  suitable for any real use. Disable sync in Settings if you do not want data
  leaving the device.
- **Last-write-wins on import.** The merge rule uses `lastUpdated` as the
  conflict resolver. If two devices modify the same entry independently, the
  one with the newer timestamp wins when the files are merged. There is no
  three-way merge or conflict UI.
- **Exports are unencrypted.** JSON and CSV files written by SAF are plain
  text. Do not export sensitive data to untrusted locations.
- **Attachments are never exported.** File paths are device-local; they would
  be meaningless on another device. Only text fields are included in exports.
- **Database version 1.** Any schema change in a future version needs a Room
  `Migration` object. Never use `fallbackToDestructiveMigration()`.
