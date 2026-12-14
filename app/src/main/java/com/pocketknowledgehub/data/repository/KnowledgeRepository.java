package com.pocketknowledgehub.data.repository;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;

import androidx.lifecycle.LiveData;

import com.pocketknowledgehub.data.database.AppDatabase;
import com.pocketknowledgehub.data.entity.Category;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.model.DashboardStats;
import com.pocketknowledgehub.storage.attachment.FileStorageManager;
import com.pocketknowledgehub.storage.attachment.FileStorageManager.AttachmentImportException;
import com.pocketknowledgehub.storage.attachment.FileStorageManager.AttachmentInfo;
import com.pocketknowledgehub.utils.executors.AppExecutors;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Single source of truth for KnowledgeEntry data.
 *
 * Threading rules:
 *   • All writes run on AppExecutors.diskIO() (single background thread).
 *   • Callbacks that deliver results to the UI are posted via mainThread().
 *   • LiveData reads are returned directly — Room posts to the main thread.
 *
 * isSynced / localRevision rules (spec):
 *   Every write sets isSynced = false and increments localRevision.
 *   Soft-delete and Undo do NOT change lastUpdated.
 */
public class KnowledgeRepository {

    private final AppDatabase        db;
    private final AppExecutors       executors;
    private final FileStorageManager fileStorage;

    public KnowledgeRepository(AppDatabase db,
                                AppExecutors executors,
                                FileStorageManager fileStorage) {
        this.db          = db;
        this.executors   = executors;
        this.fileStorage = fileStorage;
    }

    // =========================================================================
    // Live queries
    // =========================================================================

    public LiveData<List<KnowledgeEntry>> search(String query,
                                                  String category,
                                                  int sort) {
        String term = query.trim()
                .toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%",  "\\%")
                .replace("_",  "\\_");
        return db.entryDao().observe(category, term, sort);
    }

    public LiveData<KnowledgeEntry>  observeEntry(String id)  { return db.entryDao().observeById(id); }
    public LiveData<DashboardStats>  stats()                   { return db.entryDao().observeStats(); }
    public LiveData<List<String>>    recentTitles()            { return db.entryDao().observeRecentTitles(); }

    // Sync status LiveData — used by SyncStatusActivity.
    public LiveData<List<KnowledgeEntry>> observePending() { return db.entryDao().observePending(); }
    public LiveData<List<KnowledgeEntry>> observeFailed()  { return db.entryDao().observeFailed();  }

    // =========================================================================
    // One-shot reads
    // =========================================================================

    public void load(String id, Consumer<KnowledgeEntry> cb) {
        executors.diskIO().execute(() -> {
            KnowledgeEntry e = db.entryDao().findById(id);
            executors.mainThread(() -> cb.accept(e));
        });
    }

    // =========================================================================
    // Entry writes — each sets isSynced=false and bumps localRevision
    // =========================================================================

    /**
     * Creates (id == null) or updates an existing entry in one transaction.
     *
     * Attachment fields in the draft are copied as-is — the editor sets them
     * after a successful importAttachment() call.
     */
    public void save(String id, KnowledgeEntry draft, Consumer<Boolean> cb) {
        executors.diskIO().execute(() -> {
            boolean ok = true;
            try {
                db.runInTransaction(() -> {
                    long now = System.currentTimeMillis();

                    String catName = (draft.category == null || draft.category.trim().isEmpty())
                            ? Category.UNCATEGORIZED
                            : draft.category.trim();
                    db.categoryDao().insert(new Category(catName));
                    String storedCat = db.categoryDao().findByName(catName);
                    if (storedCat == null) storedCat = catName;

                    KnowledgeEntry e;
                    if (id == null) {
                        e           = new KnowledgeEntry();
                        e.id        = UUID.randomUUID().toString();
                        e.createdAt = now;
                    } else {
                        e = db.entryDao().findById(id);
                        if (e == null) throw new IllegalStateException("not found: " + id);
                    }

                    e.title         = nvl(draft.title).trim();
                    e.category      = storedCat;
                    e.tags          = normalizeTags(draft.tags);
                    e.summary       = nvl(draft.summary).trim();
                    e.detailedNotes = draft.detailedNotes;
                    e.isPinned      = draft.isPinned;

                    // Attachment: copy from draft (editor already called importAttachment).
                    e.attachmentPath     = draft.attachmentPath;
                    e.attachmentName     = draft.attachmentName;
                    e.attachmentMimeType = draft.attachmentMimeType;

                    e.lastUpdated   = now;
                    e.isSynced      = false;
                    e.syncError     = null;
                    e.localRevision++;
                    e.searchText    = buildSearchText(e.title, e.tags,
                                                      e.summary, e.detailedNotes);

                    if (id == null) db.entryDao().insert(e);
                    else            db.entryDao().update(e);
                });
            } catch (Exception ex) {
                ok = false;
            }
            final boolean result = ok;
            executors.mainThread(() -> cb.accept(result));
        });
    }

    public void delete(String id) {
        executors.diskIO().execute(() ->
            db.entryDao().softDelete(id, System.currentTimeMillis()));
    }

    public void restore(String id) {
        executors.diskIO().execute(() -> db.entryDao().restore(id));
    }

    public void markReviewed(String id) {
        executors.diskIO().execute(() ->
            db.entryDao().markReviewed(id, System.currentTimeMillis()));
    }

    public void setPinned(String id, boolean pinned) {
        executors.diskIO().execute(() ->
            db.entryDao().setPinned(id, pinned, System.currentTimeMillis()));
    }

    // =========================================================================
    // Attachment operations (Batch 5)
    // =========================================================================

    /**
     * Copies the file at {@code uri} into private storage on the diskIO thread
     * and delivers the result to the UI via the callback.
     *
     * On success  : callback receives an {@link AttachmentInfo} and null error.
     * On failure  : callback receives null info and the import error reason.
     *
     * @param uri      URI from the system document picker
     * @param callback (AttachmentInfo, ImportError) — one will be null
     */
    public void importAttachment(Uri uri,
                                 AttachmentCallback callback) {
        executors.diskIO().execute(() -> {
            try {
                AttachmentInfo info = fileStorage.importFile(uri);
                executors.mainThread(() -> callback.onResult(info, null));
            } catch (AttachmentImportException e) {
                executors.mainThread(() -> callback.onResult(null, e.reason));
            }
        });
    }

    /**
     * Resolves a stored relative path to a File, checking for path traversal.
     * Runs on diskIO; delivers the result (or null) on the main thread.
     */
    public void resolveAttachment(String relativePath,
                                  Consumer<File> callback) {
        executors.diskIO().execute(() -> {
            File file = fileStorage.resolve(relativePath);
            executors.mainThread(() -> callback.accept(file));
        });
    }

    /**
     * Deletes orphaned attachment files.
     * Called once per app start from AppContainer.
     */
    public void cleanUpAttachments() {
        executors.diskIO().execute(() -> {
            long cutoff = System.currentTimeMillis() - FileStorageManager.UNDO_GRACE_MS;
            List<String> refs = db.entryDao().referencedAttachmentPaths(cutoff);
            fileStorage.cleanUpOrphans(refs);
        });
    }

    /** Callback for importAttachment() — exactly one parameter will be non-null. */
    public interface AttachmentCallback {
        void onResult(AttachmentInfo info,
                      FileStorageManager.ImportError error);
    }

    // =========================================================================
    // Sync helpers — called from SyncWorker on the WorkManager thread
    // =========================================================================

    /**
     * Returns pending entries synchronously (WorkManager thread only).
     * SyncWorker calls dao directly, but this method is here for
     * convenience in tests that go through the repository.
     */
    public List<KnowledgeEntry> pendingForSyncSync(int limit) {
        return db.entryDao().pendingForSync(limit);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private static String normalizeTags(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        List<String> tokens = new ArrayList<>();
        for (String t : raw.split(",")) {
            String s = t.trim();
            if (!s.isEmpty()) tokens.add(s);
        }
        return TextUtils.join(", ", tokens);
    }

    private static String buildSearchText(String title, String tags,
                                           String summary, String notes) {
        return TextUtils.join(" ", new String[]{
                nvl(title), nvl(tags), nvl(summary), nvl(notes)
        }).toLowerCase(Locale.ROOT);
    }

    private static String nvl(String s) { return s == null ? "" : s; }
}
