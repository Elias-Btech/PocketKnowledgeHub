package com.pocketknowledgehub.data.repository;

import android.content.ContentResolver;
import android.net.Uri;
import android.text.TextUtils;

import com.pocketknowledgehub.data.database.AppDatabase;
import com.pocketknowledgehub.data.entity.Category;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.model.ImportResult;
import com.pocketknowledgehub.storage.csv.CsvManager;
import com.pocketknowledgehub.storage.json.JsonManager;
import com.pocketknowledgehub.storage.json.EntryDto;
import com.pocketknowledgehub.utils.executors.AppExecutors;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Handles JSON and CSV import and export via the Storage Access Framework.
 *
 * Threading: every method dispatches to AppExecutors.diskIO() and delivers
 * its result back on the main thread via the callback.  No I/O happens on
 * the calling (UI) thread.
 *
 * Export: reads all live entries from Room, converts to DTO, writes to the
 * URI that the system SAF CreateDocument picker returned.
 *
 * Import merge rule (newer-wins):
 *   same id, newer lastUpdated  → UPDATE the existing row
 *   same id, same  lastUpdated  → SKIP (tie — no meaningful change)
 *   same id, older lastUpdated  → SKIP (local copy is more recent)
 *   new  id                     → INSERT
 *   unparseable row             → counted as "failed", import continues
 *
 * Attachments are never exported or imported (file paths are device-local).
 *
 * Per-record validation on import: id required; category falls back to
 * "Uncategorized" if blank; searchText is rebuilt from text fields.
 */
public class TransferRepository {

    private final AppDatabase      db;
    private final AppExecutors     executors;
    private final ContentResolver  resolver;

    public TransferRepository(AppDatabase db,
                               AppExecutors executors,
                               ContentResolver resolver) {
        this.db       = db;
        this.executors = executors;
        this.resolver  = resolver;
    }

    // =========================================================================
    // Export
    // =========================================================================

    /** Exports all live entries as JSON to the SAF URI. */
    public void exportJson(Uri uri, Consumer<Boolean> callback) {
        executors.diskIO().execute(() -> {
            boolean ok = false;
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out != null) {
                    List<KnowledgeEntry> entries = db.entryDao().allLive();
                    JsonManager.write(entries, out);
                    ok = true;
                }
            } catch (Exception ignored) { }
            final boolean result = ok;
            executors.mainThread(() -> callback.accept(result));
        });
    }

    /** Exports all live entries as CSV to the SAF URI. */
    public void exportCsv(Uri uri, Consumer<Boolean> callback) {
        executors.diskIO().execute(() -> {
            boolean ok = false;
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out != null) {
                    List<KnowledgeEntry> entries = db.entryDao().allLive();
                    CsvManager.write(entries, out);
                    ok = true;
                }
            } catch (Exception ignored) { }
            final boolean result = ok;
            executors.mainThread(() -> callback.accept(result));
        });
    }

    // =========================================================================
    // Import
    // =========================================================================

    /** Imports entries from a JSON SAF URI using the newer-wins merge rule. */
    public void importJson(Uri uri, Consumer<ImportResult> callback) {
        executors.diskIO().execute(() -> {
            ImportResult result;
            try (InputStream in = resolver.openInputStream(uri)) {
                if (in == null) {
                    result = new ImportResult(0, 0, 0, 0, 1);
                } else {
                    JsonManager.ParseResult parsed = JsonManager.read(in);
                    result = mergeJson(parsed);
                }
            } catch (Exception e) {
                result = new ImportResult(0, 0, 0, 0, 1);
            }
            final ImportResult r = result;
            executors.mainThread(() -> callback.accept(r));
        });
    }

    /** Imports entries from a CSV SAF URI using the newer-wins merge rule. */
    public void importCsv(Uri uri, Consumer<ImportResult> callback) {
        executors.diskIO().execute(() -> {
            ImportResult result;
            try (InputStream in = resolver.openInputStream(uri)) {
                if (in == null) {
                    result = new ImportResult(0, 0, 0, 0, 1);
                } else {
                    CsvManager.ParseResult parsed = CsvManager.read(in);
                    result = mergeCsv(parsed);
                }
            } catch (Exception e) {
                result = new ImportResult(0, 0, 0, 0, 1);
            }
            final ImportResult r = result;
            executors.mainThread(() -> callback.accept(r));
        });
    }

    // =========================================================================
    // Merge logic (shared between JSON and CSV paths)
    // =========================================================================

    private ImportResult mergeJson(JsonManager.ParseResult parsed) {
        int inserted = 0, updated = 0, skipped = 0, failed = parsed.parseFailed;
        int total = parsed.dtos.size() + parsed.parseFailed;

        for (EntryDto dto : parsed.dtos) {
            try {
                KnowledgeEntry incoming = JsonManager.toEntity(dto);
                MergeOutcome   outcome  = mergeOne(incoming);
                switch (outcome) {
                    case INSERTED: inserted++; break;
                    case UPDATED:  updated++;  break;
                    case SKIPPED:  skipped++;  break;
                    case FAILED:   failed++;   break;
                }
            } catch (Exception e) {
                failed++;
            }
        }
        return new ImportResult(total, inserted, updated, skipped, failed);
    }

    private ImportResult mergeCsv(CsvManager.ParseResult parsed) {
        int inserted = 0, updated = 0, skipped = 0, failed = parsed.parseFailed;
        int total = parsed.entries.size() + parsed.parseFailed;

        for (KnowledgeEntry incoming : parsed.entries) {
            try {
                MergeOutcome outcome = mergeOne(incoming);
                switch (outcome) {
                    case INSERTED: inserted++; break;
                    case UPDATED:  updated++;  break;
                    case SKIPPED:  skipped++;  break;
                    case FAILED:   failed++;   break;
                }
            } catch (Exception e) {
                failed++;
            }
        }
        return new ImportResult(total, inserted, updated, skipped, failed);
    }

    enum MergeOutcome { INSERTED, UPDATED, SKIPPED, FAILED }

    /**
     * Applies the newer-wins merge rule for a single entry.
     * Also validates per-record (id required, category falls back to Uncategorized).
     * Rebuilds searchText and sets isSynced = false before writing.
     */
    /**
     * Applies the newer-wins merge rule for a single entry.
     * Package-private so instrumented tests can call it directly.
     */
    MergeOutcome mergeOne(KnowledgeEntry incoming) {
        // Per-record validation: id is mandatory.
        if (incoming.id == null || incoming.id.trim().isEmpty()) return MergeOutcome.FAILED;

        // Category fallback.
        if (incoming.category == null || incoming.category.trim().isEmpty()) {
            incoming.category = Category.UNCATEGORIZED;
        }
        incoming.category = incoming.category.trim();

        // Ensure the category row exists (IGNORE on conflict).
        db.categoryDao().insert(new Category(incoming.category));
        String storedCat = db.categoryDao().findByName(incoming.category);
        if (storedCat != null) incoming.category = storedCat;

        // Rebuild the search text from the imported text fields.
        incoming.searchText = buildSearchText(
                incoming.title, incoming.tags, incoming.summary, incoming.detailedNotes);

        // Mark as pending so the sync worker will push this record.
        incoming.isSynced      = false;
        incoming.syncError     = null;
        incoming.localRevision = 1;

        // Look up the existing row.
        KnowledgeEntry existing = db.entryDao().findById(incoming.id);

        if (existing == null) {
            // New id — insert.
            if (incoming.createdAt  == 0) incoming.createdAt  = System.currentTimeMillis();
            if (incoming.lastUpdated == 0) incoming.lastUpdated = incoming.createdAt;
            db.entryDao().insert(incoming);
            return MergeOutcome.INSERTED;
        }

        // Same id — apply newer-wins.
        if (incoming.lastUpdated > existing.lastUpdated) {
            // Keep the existing attachment (attachments are never in the file).
            incoming.attachmentPath     = existing.attachmentPath;
            incoming.attachmentName     = existing.attachmentName;
            incoming.attachmentMimeType = existing.attachmentMimeType;
            incoming.localRevision      = existing.localRevision + 1;
            incoming.createdAt          = existing.createdAt; // preserve original
            db.entryDao().update(incoming);
            return MergeOutcome.UPDATED;
        }

        // Same or older timestamp — skip.
        return MergeOutcome.SKIPPED;
    }

    private static String buildSearchText(String title, String tags,
                                           String summary, String notes) {
        return TextUtils.join(" ", new String[]{
                nvl(title), nvl(tags), nvl(summary), nvl(notes)
        }).toLowerCase(Locale.ROOT);
    }

    private static String nvl(String s) { return s == null ? "" : s; }
}
