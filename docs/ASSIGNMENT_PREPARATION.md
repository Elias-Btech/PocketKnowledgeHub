# Mobile Application Development — Group Assignment 1
## Pocket Knowledge Hub & Offline Field Tracker (Java)
### Complete Preparation Guide

**First Draft Evaluation: December 13, 2026**
**Project Due Date: December 16, 2026**
**NB: Individual Performance will be evaluated**

---

---

# PART 1 — PRACTICAL CHAPTER SUMMARIES

---

## Chapter 1: Introduction to Mobile Computing

Mobile computing is building software for computers that move, lose signal, run on
batteries, and get interrupted constantly. Unlike a desktop app sitting on an AC outlet
and wired Ethernet, a mobile app operates in a constrained, dynamic runtime environment.

### The 5 Core Mobile Challenges

---

### 1. Network Drops Mid-Request
> *"Users frequently hit Save while entering an elevator or leaving coverage.
> Writing exclusively to a remote API causes lost work and endless loading spinners."*

**What we did in our app:**
Every Save writes to Room first. The sync to httpbin.org happens later in the background
via WorkManager. The user never waits for the network.

**Code evidence:**
```java
// KnowledgeRepository.java — save() writes to Room first
db.runInTransaction(() -> { /* write to Room */ });
// Then schedules sync AFTER the local write succeeds
syncScheduler.scheduleIfEnabled();
```

---

### 2. OS Process Death
> *"When users switch apps or lock the screen, Android can reclaim RAM by killing
> background processes. Screen state must survive configuration changes and process restarts."*

**What we did in our app:**
- `KnowledgeViewModel` uses `SavedStateHandle` so the search query and undo state
  survive both rotation AND process death.
- Room is the single source of truth — reopening the app reloads everything from SQLite.

**Code evidence:**
```java
// KnowledgeViewModel.java
public KnowledgeViewModel(@NonNull Application app,
                          @NonNull SavedStateHandle state) {
    // state survives process death
    entries = Transformations.switchMap(filterTrigger, ignored ->
        repository.search(getQuery(), getCategory(), getSort()));
}
```

---

### 3. Battery & Thermal Throttling
> *"Polling a server every few seconds or keeping GPS continuously active drains
> battery and triggers OS background restrictions."*

**What we did in our app:**
We use `OneTimeWorkRequest` (not periodic polling). The worker only runs when
`NetworkType.CONNECTED` — no wasted battery when offline.

**Code evidence:**
```java
// SyncScheduler.java
Constraints constraints = new Constraints.Builder()
    .setRequiredNetworkType(NetworkType.CONNECTED)
    .build();
OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SyncWorker.class)
    .setConstraints(constraints)
    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
    .build();
```

---

### 4. Context Leaks in Java
> *"Never store an Activity reference inside static fields, singletons, or long-running
> threads. Use getApplicationContext() for application-scoped components."*

**What we did in our app:**
- `AppContainer` stores `getApplicationContext()` — never an Activity
- `FileStorageManager` calls `context.getApplicationContext()` in its constructor
- `SyncPreferences` calls `context.getApplicationContext()`
- ViewModels extend `AndroidViewModel` — use `getApplication()`, never an Activity

**Code evidence:**
```java
// FileStorageManager.java
public FileStorageManager(Context context) {
    this.appContext = context.getApplicationContext(); // NOT the Activity
}

// AppContainer.java
AppContainer(Context appContext) {
    database = AppDatabase.getInstance(appContext); // application context only
}
```

---

### 5. Offline-First Architecture Rule
> *"Treat local storage (Room) as the single source of truth for the UI. User actions
> save locally first for immediate feedback, while background workers synchronize
> changes whenever connectivity returns."*

**What we did in our app:**

```
User taps Save
      ↓
Room write (immediate) → isSynced = false
      ↓
UI updates instantly via LiveData
      ↓
SyncScheduler.scheduleIfEnabled()
      ↓
WorkManager waits for NetworkType.CONNECTED
      ↓
SyncWorker POSTs to httpbin.org
      ↓
isSynced = true (card shows "Synced")
```

---

## Chapter 2: IDE Basics, Must-Know Features & Project Anatomy

> *"Android Studio acts as a build orchestrator, device emulator, and live runtime debugger."*

### Key IDE Tools

| Tool | What it does | When to use |
|---|---|---|
| **Logcat** | Filter by package + Error level; find 'Caused by:' line | App crashes |
| **Layout Inspector** | Inspect view hierarchies on a running app | Fix clipped/overlapping views |
| **Device Manager** | Test across screen sizes; enable Airplane Mode | Offline testing |
| **Gradle Sync** | Run after adding dependencies | After build.gradle changes |
| **Clean/Rebuild** | Run if generated R or Room classes stall | When R.id.* not found |

### Project Anatomy Table (from the assignment)

| Component / Path | Practical Role |
|---|---|
| `app/` module | Java source (`src/main/java/`), resources (`src/main/res/`), tests, build config |
| `AndroidManifest.xml` | Package identity, permissions (INTERNET, ACCESS_NETWORK_STATE), activities, FileProvider |
| `res/` | layout/, drawable/, values/ (strings, colors, themes, dimens) |
| `app/build.gradle` | namespace, applicationId, compileSdk, minSdk, targetSdk, Java compileOptions, dependencies |

### Our Project Structure

```
com.pocketknowledgehub/
├── AppContainer.java          ← dependency injection holder
├── PocketKnowledgeApplication.java
├── data/
│   ├── dao/        CategoryDao, KnowledgeEntryDao
│   ├── database/   AppDatabase (Room singleton, v1)
│   ├── entity/     KnowledgeEntry, Category
│   ├── model/      DashboardStats, ImportResult
│   └── repository/ KnowledgeRepository, CategoryRepository, TransferRepository
├── storage/
│   ├── attachment/ FileStorageManager
│   ├── json/       JsonManager, EntryDto
│   └── csv/        CsvManager
├── sync/
│   ├── api/        SyncApi, HttpBinSyncApi, SyncPreferences
│   ├── scheduler/  SyncScheduler
│   └── worker/     SyncWorker
├── ui/
│   ├── main/       MainActivity, KnowledgeViewModel, KnowledgeAdapter
│   ├── editor/     EntryEditorActivity, EntryEditorViewModel
│   ├── detail/     EntryDetailActivity, EntryDetailViewModel
│   ├── category/   CategoryActivity, CategoryViewModel, CategoryAdapter
│   ├── settings/   SettingsActivity, SettingsViewModel
│   └── sync/       SyncStatusActivity, SyncStatusViewModel, SyncAdapter
└── utils/
    ├── executors/  AppExecutors
    ├── formatting/ SystemBars
    └── validation/ ValidationUtils
```

---

## Chapter 3: UI Design, Layouts & Lifecycle Survival

### Key Rules (from the assignment)

#### ConstraintLayout
> *"Use ConstraintLayout for flat, responsive screens. Avoid deeply nested
> LinearLayouts that slow down measure/layout passes."*

**Our app:** Every activity uses `ConstraintLayout` as the root layout.
`activity_main.xml` has the toolbar, dashboard, search, spinners, RecyclerView,
and FAB all in one flat `ConstraintLayout` — no nesting.

#### RecyclerView for Lists
> *"Never load hundreds of items into a plain ScrollView. RecyclerView creates only
> enough ViewHolders to fill the screen and recycles views during scrolling."*

**Our app:** `KnowledgeAdapter` extends `ListAdapter` with `DiffUtil` so only
changed cards are redrawn. No ScrollView for the entry list.

#### Scalable Units (dp & sp)
> *"Use dp for margins, padding, and 48dp minimum touch targets;
> use sp for text so system accessibility font scaling works."*

**Our app:** `dimens.xml` defines `space_small=8dp`, `space_medium=16dp`,
`space_large=24dp`. All text uses sp. All buttons have `minHeight="48dp"`.

#### Externalized Strings
> *"Keep all UI text in res/values/strings.xml rather than hardcoding literals in Java."*

**Our app:** 60+ strings in `strings.xml`. Zero hardcoded text in any Java file.

#### Activity Lifecycle (Rotation)
> *"Screen rotation destroys and recreates an Activity. Preserve UI state via
> ViewModel, LiveData, onSaveInstanceState, or local Room persistence."*

**Our app:** `KnowledgeViewModel` uses `SavedStateHandle` for query, category,
sort, and undo id. All form fields in `EntryEditorActivity` are restored by the
Android View system (each has an id).

---

## Chapter 4: Storage

### 4.1 Local Databases — SQLite vs. Room

> From the assignment's own comparison table:

| Feature | Raw SQLite | Room (our app) |
|---|---|---|
| **Query & Schema Safety** | SQL strings checked only at runtime; column typos crash on user devices | SQL queries and table mappings verified at **compile time** via annotationProcessor |
| **Boilerplate Code** | Manual CREATE TABLE strings, ContentValues, Cursor iteration, and index lookups | Clean `@Entity` classes, `@Dao` interfaces, and `@Database` singleton |
| **UI Reactivity** | Manual background queries and manual UI refresh calls | Returns `LiveData<List<T>>` that **automatically updates UI** when data changes |
| **Practical Choice** | Legacy maintenance or low-level custom SQL control | **Recommended standard** for modern offline-first Android apps |

**Why we chose Room:**
Our DAO queries are verified at compile time. If we mistype a column name, the build
fails immediately — not on the user's device. LiveData means our entry list updates
automatically when Room data changes — no manual `notifyDataSetChanged()` calls.

**Our Room setup:**
```java
// KnowledgeEntry.java — @Entity with FK and indexes
@Entity(tableName = "entries",
    foreignKeys = @ForeignKey(entity = Category.class,
        parentColumns = "name", childColumns = "category",
        onUpdate = ForeignKey.CASCADE, onDelete = ForeignKey.RESTRICT),
    indices = { @Index("category"), @Index("lastUpdated") })
public class KnowledgeEntry { ... }

// KnowledgeEntryDao.java — compile-time SQL, LiveData return
@Query("SELECT * FROM entries WHERE deletedAt IS NULL " +
       "AND searchText LIKE '%' || :term || '%' ESCAPE '\\' " +
       "ORDER BY isPinned DESC, lastUpdated DESC")
LiveData<List<KnowledgeEntry>> observe(String category, String term, int sort);
```

### 4.2 File System & Scoped Storage

#### Golden Rule — Store Files on Disk, Paths in Room
> *"Never store large images, PDFs, or audio clips as raw BLOBs inside SQLite.
> Save the file in storage and store only its path/URI String in Room."*

**Our app:** `FileStorageManager` copies files to `getFilesDir()/attachments/`.
Only the relative path string (e.g. `"attachments/uuid.pdf"`) is stored in the
`attachmentPath` column. No BLOBs ever enter Room.

#### App-Specific Internal Storage
> *"Private to your app, requires zero runtime storage permissions,
> and is removed automatically on uninstall."*

**Our app:** `getFilesDir()/attachments/` — no READ_EXTERNAL_STORAGE needed.

#### Storage Access Framework (SAF)
> *"Use ActivityResultContracts.CreateDocument and OpenDocument to export/import
> user-accessible CSV or JSON files safely without broad storage permissions."*

**Our app:** `SettingsActivity` uses both:
```java
// Export — user picks where to save
ActivityResultContracts.CreateDocument("application/json")

// Import — user picks an existing file
ActivityResultContracts.OpenDocument()
```

---

---

# PART 2 — CONCEPT CHECKLIST

## How our app covers every concept

---

### 1. Mobile Computing Fundamentals

| Concept | In our app |
|---|---|
| Mobile vs. desktop constraints (battery, memory, intermittent networks) | Offline-first; WorkManager only runs with CONNECTED; exponential backoff |
| Offline-first architecture | Room is single source of truth; every write sets `isSynced=false` |
| Local source of truth | Room / SQLite — UI only reads from Room, never from the network directly |
| Process death survival | `SavedStateHandle` in every ViewModel |
| Background execution limits | `OneTimeWorkRequest` with `NetworkType.CONNECTED` constraint |

---

### 2. IDE Basics, Project Structure, Manifest & Build Scripts

| Concept | In our app |
|---|---|
| Module anatomy | `app/src/main/java/`, `app/src/main/res/`, `app/src/test/`, `app/src/androidTest/` |
| AndroidManifest.xml | INTERNET + ACCESS_NETWORK_STATE permissions, 5 activities, FileProvider |
| Resources (res/) | layout/ (7 layouts), drawable/ (ic_launcher), values/ (strings, colors, themes, dimens), xml/ (file_paths, data_extraction_rules) |
| Build scripts | `app/build.gradle`: namespace, compileSdk 37, minSdk 24, targetSdk 36, Room 2.8.5 annotationProcessor, all dependencies |

---

### 3. UI Design, Layouts & Core Components

| Concept | In our app |
|---|---|
| Widgets used | TextView, EditText, Button, CheckBox, Switch, MaterialToolbar, ExtendedFloatingActionButton, Snackbar |
| ConstraintLayout | Used in `activity_main.xml`, `activity_category.xml`, `activity_sync_status.xml`, `item_entry.xml` |
| RecyclerView | `KnowledgeAdapter` (ListAdapter + DiffUtil), `CategoryAdapter`, `SyncAdapter` |
| ScrollView | Used in `activity_editor.xml`, `activity_detail.xml`, `activity_settings.xml` |
| Units | All dp/sp — `dimens.xml` has `8dp`, `16dp`, `24dp`; buttons have `minHeight="48dp"` |
| String externalization | 60+ strings in `strings.xml`, zero hardcoded |
| Lifecycle + rotation | `SavedStateHandle` in `KnowledgeViewModel`, `EntryEditorViewModel` |
| ActivityResultLauncher | Used for SAF document picker and camera (attachments) |

---

### 4. Databases (Room vs. SQLite)

| Concept | In our app |
|---|---|
| Tables | `entries` table (18 fields), `categories` table (1 field) |
| Primary keys | `KnowledgeEntry.id` (UUID String), `Category.name` |
| Foreign keys | `entries.category` → `categories.name` (CASCADE update, RESTRICT delete) |
| Indexes | `category`, `lastUpdated` on entries table |
| CRUD | Insert, Update, softDelete (not hard delete), restore |
| Transactions | `db.runInTransaction()` in `KnowledgeRepository.save()` and `CategoryRepository` |
| `@Entity` | `KnowledgeEntry`, `Category` |
| `@Dao` | `KnowledgeEntryDao` (11 queries + 8 updates), `CategoryDao` (5 methods) |
| `@Database` | `AppDatabase` singleton, version 1, `exportSchema=true` |
| Compile-time verification | Room annotation processor verifies all SQL at build time |
| LiveData | `observe()`, `observeById()`, `observeStats()`, `observePending()`, `observeFailed()` |
| Off main thread | All writes on `AppExecutors.diskIO()` single-thread executor |

---

### 5. File System & Scoped Storage

| Concept | In our app |
|---|---|
| `getFilesDir()` | Attachment storage: `getFilesDir()/attachments/uuid.ext` |
| Zero storage permission | SAF grants temporary access — no READ_EXTERNAL_STORAGE needed |
| Storage Access Framework | `CreateDocument` for JSON/CSV export, `OpenDocument` for import and attachment pick |
| FileProvider | Configured in Manifest; used in `EntryDetailActivity` to open attachments in external apps |
| `try-with-resources` | Used in every I/O operation: `FileStorageManager`, `JsonManager`, `CsvManager`, `TransferRepository` |
| Path/URI in Room | `attachmentPath` column stores `"attachments/uuid.pdf"` — never a BLOB |
| Stream I/O | `FileInputStream`/`FileOutputStream` via `ContentResolver` in `FileStorageManager` |
| Path-traversal defence | `FileStorageManager.resolve()` canonicalises and verifies the path stays inside `attachments/` |
| 24-hour cleanup | `cleanUpOrphans()` deletes unreferenced files older than the undo grace window |

---

### 6. Essential Engineering & Must-Know Practices

| Concept | In our app |
|---|---|
| **Input validation** | `ValidationUtils`: title, category, summary required; notes ≤ 50,000 chars; enum `Result` to highlight the exact field |
| **Snackbar Undo** | Swipe-to-delete in `MainActivity` → `softDelete()` → Snackbar with Undo action → `restore()` |
| **Empty/loading/error states** | `emptyText` TextView in `activity_main.xml`; progress bar in editor and settings; sync error badge on cards |
| **Memory leak prevention** | No static Activity references anywhere; `AppContainer` uses `getApplicationContext()`; ViewModels use `AndroidViewModel` |
| **ExecutorService shutdown** | `AppExecutors.shutdown()` method exists for tests to call after the last test case |
| **Testing** | 50 JVM unit tests (ValidationUtils, FileStorageManager, TransferFormat, HttpBinSyncApi); 55 instrumented tests (DAO, Repository, SyncWorker, Espresso) |
| **Airplane Mode testing** | Covered in `docs/TESTING.md` manual checklist Section D |
| **Screen rotation testing** | `MainActivityTest.searchQuery_survivesProgrammaticRecreation()` — automated; also manual checklist |
| **Logcat inspection** | Documented in `docs/TESTING.md` |
| **README documentation** | `README.md` with architecture layers, package structure, offline-first flow, Room vs SQLite table, screenshots, limitations |

---

---

# PART 3 — PROJECT SPECIFICATION & RUBRIC

---

## The 6 Core Functional Requirements and Our Implementation

---

### Requirement 1: Knowledge Entry Management (CRUD)
> Create, view, edit, and delete entries containing **Title, Category, Tags, Summary,
> Detailed Notes, Optional Attachment Path, Pin status, Review Counter, and
> Last Updated timestamp.**

| Field | Column | Type |
|---|---|---|
| Title | `title` | String |
| Category | `category` | String (FK → categories.name, NOCASE) |
| Tags | `tags` | String (comma-separated, normalised) |
| Summary | `summary` | String |
| Detailed Notes | `detailedNotes` | String (max 50,000 chars) |
| Attachment Path | `attachmentPath` | String (relative path, never BLOB) |
| Pin status | `isPinned` | boolean |
| Review Counter | `reviewCount` | int |
| Last Updated | `lastUpdated` | long (epoch-ms) |

**Screens:** `EntryEditorActivity` (create/edit), `EntryDetailActivity` (view/delete/pin/review)

---

### Requirement 2: Fast Search, Category Filter & Pinning
> Filter entries live by keyword (matching title, tags, summary, or details) or by
> category, keeping pinned entries at the top.

**How it works:**
- Pre-computed `searchText` column = lowercased title + tags + summary + notes
- `LIKE '%' || :term || '%' ESCAPE '\'` — user input can't accidentally act as a wildcard
- `ORDER BY isPinned DESC` — pinned entries always first
- Category filter Spinner + Sort Spinner in `MainActivity`
- `KnowledgeViewModel` uses `switchMap` + `SavedStateHandle` — live, rotation-safe

---

### Requirement 3: Easy Data Manipulation & UX Safety
> Input validation for required fields, 'Mark Reviewed' action, Snackbar 'Undo' on delete.

**Validation — `ValidationUtils.java`:**
```
title blank     → Result.TITLE_EMPTY
category blank  → Result.CATEGORY_EMPTY
summary blank   → Result.SUMMARY_EMPTY
notes > 50,000  → Result.NOTES_TOO_LONG
all valid       → Result.OK
```

**Mark Reviewed — atomic SQL:**
```java
@Query("UPDATE entries SET reviewCount = reviewCount + 1, " +
       "lastUpdated = :now, isSynced = 0, localRevision = localRevision + 1 " +
       "WHERE id = :id AND deletedAt IS NULL")
void markReviewed(String id, long now);
```

**Snackbar Undo — `MainActivity.java`:**
```
Swipe card → softDelete() → isSynced=false, deletedAt=now
Snackbar appears: "Entry deleted / UNDO"
Tap Undo → restore() → deletedAt=null
Snackbar times out → entry permanently gone
```

---

### Requirement 4: File Attachment & JSON/CSV Export-Import
> Copy attached files into `getFilesDir()` or export/import entries as JSON/CSV via SAF,
> storing only file paths/URIs in Room.

**Attachment flow:**
```
User taps "Choose file" → SAF OpenDocument picker
ContentResolver copies bytes → getFilesDir()/attachments/uuid.ext
Path string "attachments/uuid.ext" stored in Room
FileProvider serves the file for opening in external apps
```

**Export flow:**
```
User taps "Export as JSON" → SAF CreateDocument picker
TransferRepository reads all live entries from Room
JsonManager.write() serialises to UTF-8 JSON
Written to user-chosen file location
```

**Import merge rule (newer-wins):**
```
same id + newer lastUpdated  → UPDATE existing row
same id + same lastUpdated   → SKIP (tie)
same id + older lastUpdated  → SKIP
new id                       → INSERT
unparseable row              → failed count++
```

---

### Requirement 5: Offline-First Background Sync (WorkManager)
> Save locally with `isSynced=false`, enqueue WorkManager with `NetworkType.CONNECTED`,
> POST to https://httpbin.org/post, mark `isSynced=true` on HTTP 200.

**Full sync flow:**
```
Every local write → isSynced=false, localRevision++
SyncScheduler.scheduleIfEnabled() → OneTimeWorkRequest (APPEND_OR_REPLACE)
Constraint: NetworkType.CONNECTED
Backoff: EXPONENTIAL, 30s initial

SyncWorker.doWork():
  1. Load up to 20 pending rows (isSynced=0 AND syncError IS NULL)
  2. POST JSON array to https://httpbin.org/post
  3. httpbin echoes back — verify our ids appear in the echo
  4. Mark each acknowledged entry with:
     UPDATE WHERE id=? AND localRevision=?  ← edit-during-upload guard
  5. Purge acknowledged tombstones
  6. If more pending, re-enqueue immediately

Transient failure (5xx/IOException/408/429) → Result.retry()
Permanent failure (other 4xx) → record syncError → show in SyncStatusActivity
```

---

### Requirement 6: README.md
> Include a concise 1-page architectural note.

**Our README.md covers:**
- Purpose and feature table
- Architecture layers diagram (Activities → ViewModels → Repositories → DAOs → SQLite)
- Full package structure tree
- Offline-first workflow (Pending → Synced)
- Room vs. SQLite comparison table (7 dimensions)
- Build and run instructions
- Screenshots (3 real phone screenshots)
- Limitations (httpbin demo, unencrypted exports, attachments not transferred)

---

## The 25-Point Rubric — Examiner Checklist

---

### A — Project Anatomy, Manifest, Resources & Gradle (5 pts)

| Check | Our evidence |
|---|---|
| Clean package structure | 6 top-level packages: `data`, `storage`, `sync`, `ui`, `utils` |
| Declared permissions | `INTERNET`, `ACCESS_NETWORK_STATE` in Manifest |
| All activities declared | 5 activities + FileProvider in `AndroidManifest.xml` |
| strings.xml — no hardcoded strings | 60+ strings, zero hardcoded in Java |
| dp/sp units only | `dimens.xml`: 8dp/16dp/24dp; all text in sp; buttons 48dp min height |
| Clean Gradle build | AGP 9.5, Room 2.8.5 annotationProcessor, Java 17, all deps pinned |

---

### B — UI Design, RecyclerView & Lifecycle Safety (5 pts)

| Check | Our evidence |
|---|---|
| Responsive ConstraintLayout | `activity_main.xml` root is ConstraintLayout with 8 constrained children |
| RecyclerView with status badges | `KnowledgeAdapter` shows Synced / Pending / Sync error on every card |
| Live search/filter | Search EditText → `setQuery()` → switchMap → new Room query |
| State preserved on rotation | `SavedStateHandle` in `KnowledgeViewModel`: query, category, sort, undoId |
| Synced vs Pending badges | Card meta line: `entry_meta` format string with `%5$s` = syncStatus |

---

### C — Room Database & SQLite Comparison (5 pts)

| Check | Our evidence |
|---|---|
| `@Entity` | `KnowledgeEntry.java` (18 fields, FK, 2 indexes), `Category.java` |
| `@Dao` | `KnowledgeEntryDao.java` (11 live queries + 8 write methods), `CategoryDao.java` |
| `@Database` singleton | `AppDatabase.java` double-checked locking, version=1, exportSchema=true |
| Off main thread | All writes on `AppExecutors.diskIO()` — Room throws if main-thread query attempted |
| Room vs SQLite in README | README.md table: Query Safety, Boilerplate, UI Reactivity, Practical Choice |

---

### D — File System & Scoped Storage (5 pts)

| Check | Our evidence |
|---|---|
| Safe attachment storage | `FileStorageManager`: `getFilesDir()/attachments/`, UUID names, path-traversal check |
| try-with-resources | Used in `FileStorageManager.importFile()`, `JsonManager.write/read()`, `CsvManager.write/read()` |
| Path/URI in Room | `attachmentPath` column = `"attachments/uuid.pdf"` — no BLOBs |
| JSON/CSV via SAF | `SettingsActivity` uses `CreateDocument` + `OpenDocument` |
| FileProvider | Declared in Manifest; used in `EntryDetailActivity.openAttachment()` |

---

### E — Error Handling, Code Quality & Documentation (5 pts)

| Check | Our evidence |
|---|---|
| Input validation | `ValidationUtils.validate()` checks title, category, summary, notes length |
| Snackbar Undo | Swipe → `softDelete()` → Snackbar → tap Undo → `restore()` |
| No Activity context leaks | `AppContainer`, `FileStorageManager`, `SyncPreferences` all use `getApplicationContext()` |
| ExecutorService shutdown | `AppExecutors.shutdown()` for test cleanup |
| Clear README | `README.md` + `docs/TESTING.md` with rubric, requirement-to-file map, known issues |

---

---

# QUICK REFERENCE — WHAT TO SAY AT THE EVALUATION

---

## "Explain your architecture"

> Our app follows the MVVM pattern required by Android Jetpack:
> Activities and Adapters observe LiveData from ViewModels.
> ViewModels call Repository methods.
> Repositories do all database and file work on a background thread (AppExecutors.diskIO).
> Room DAOs return LiveData which Room delivers on the main thread automatically.
> No Activity ever touches the database directly — this prevents both context leaks
> and main-thread violations.

---

## "Why Room instead of SQLite?"

> Raw SQLite checks SQL strings only at runtime — a column typo crashes on the
> user's device. Room verifies all SQL at compile time via annotationProcessor.
> Raw SQLite requires Cursor, ContentValues, and SQLiteOpenHelper boilerplate.
> Room uses clean @Entity and @Dao annotations. Most importantly, Room DAOs can
> return LiveData — the UI updates automatically when data changes with no manual
> refresh code.

---

## "How does offline-first work?"

> Every write — save, delete, review, pin — happens in Room first and returns
> immediately. isSynced is set to false. The user sees the result instantly with no
> network wait. SyncScheduler then enqueues a WorkManager OneTimeWorkRequest
> with NetworkType.CONNECTED. When the device has connectivity, SyncWorker
> POSTs the pending entries to httpbin.org and marks them synced. If the user edits
> an entry while the upload is in flight, the localRevision guard (WHERE id=? AND
> localRevision=?) means the edit is not lost — the entry stays Pending.

---

## "How do you prevent context leaks?"

> We never store an Activity reference in a long-lived object. AppContainer, which
> lives in the Application class, only holds getApplicationContext(). FileStorageManager
> and SyncPreferences both call context.getApplicationContext() in their constructors.
> ViewModels extend AndroidViewModel and use getApplication() — never a reference
> to the Activity that created them.

---

## "Show me the tests"

Run from the terminal inside Android Studio:
```bash
# JVM tests (no device needed) — 50 tests
./gradlew testDebugUnitTest

# Instrumented tests (device/emulator needed) — ~55 tests
./gradlew connectedDebugAndroidTest
```

**JVM test suites:**
- `ValidationUtilsTest` — 10 tests
- `FileStorageManagerTest` — 6 tests
- `TransferFormatTest` — 20 tests (JSON + CSV edge cases)
- `HttpBinSyncApiTest` — 14 tests (MockWebServer)

---

## GitHub Repository

**https://github.com/Elias-Btech/PocketKnowledgeHub**

Team members: Elias-Btech (owner), Bettyfn2, bh3544, tedrosweldegebriel465-eng

---

*Prepared from the official assignment document:*
*"Mobile Application Development — Group Assignment 1:*
*Practical Chapter Summaries, Complete Concept Checklist, Java Reference Implementation"*
