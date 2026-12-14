package com.pocketknowledgehub.data.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.model.DashboardStats;

import java.util.List;

/**
 * Data-access object for the "entries" table.
 *
 * Key design decisions
 * --------------------
 * Search: uses a pre-computed searchText column (lowercased title+tags+summary+notes)
 * and a LIKE … ESCAPE '\' query so that %, _ and \ in user input are treated as
 * literals, not wildcards.
 *
 * Sort parameter values (matches the sort_options string-array index):
 *   0 = newest first  (lastUpdated DESC)
 *   1 = oldest first  (lastUpdated ASC)
 *   2 = most reviewed (reviewCount DESC)
 * Pinned entries always appear before non-pinned regardless of sort order.
 *
 * Soft delete: deletedAt is null for live entries and an epoch-ms timestamp
 * for deleted ones. All list queries filter with "deletedAt IS NULL".
 */
@Dao
public interface KnowledgeEntryDao {

    // =========================================================================
    // Queries — return LiveData so the UI updates automatically
    // =========================================================================

    /**
     * Live, filtered, sorted entry list for MainActivity.
     *
     * @param category  category name filter, or null to show all categories.
     * @param term      lowercased search term (empty string matches everything).
     * @param sort      0 = newest, 1 = oldest, 2 = most reviewed.
     */
    @Query("SELECT * FROM entries "
            + "WHERE deletedAt IS NULL "
            + "AND (:category IS NULL OR category = :category) "
            + "AND searchText LIKE '%' || :term || '%' ESCAPE '\\' "
            + "ORDER BY isPinned DESC, "
            + "CASE WHEN :sort = 2 THEN reviewCount END DESC, "
            + "CASE WHEN :sort = 1 THEN lastUpdated END ASC, "
            + "lastUpdated DESC")
    LiveData<List<KnowledgeEntry>> observe(String category, String term, int sort);

    /**
     * Live single-entry stream used by EntryDetailActivity and EntryEditorActivity.
     * Delivers null if the entry is soft-deleted or does not exist.
     */
    @Query("SELECT * FROM entries WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    LiveData<KnowledgeEntry> observeById(String id);

    /**
     * Dashboard aggregate counts.
     * COALESCE converts NULL (returned when the table is empty) to 0.
     */
    @Query("SELECT "
            + "COUNT(*) AS total, "
            + "COALESCE(SUM(isPinned), 0) AS pinned, "
            + "COALESCE(SUM(CASE WHEN isSynced = 0 THEN 1 ELSE 0 END), 0) AS pending, "
            + "(SELECT COUNT(*) FROM categories) AS categories "
            + "FROM entries WHERE deletedAt IS NULL")
    LiveData<DashboardStats> observeStats();

    /**
     * Up to 3 most-recently-updated entry titles for the dashboard "Recent" line.
     */
    @Query("SELECT title FROM entries "
            + "WHERE deletedAt IS NULL "
            + "ORDER BY lastUpdated DESC "
            + "LIMIT 3")
    LiveData<List<String>> observeRecentTitles();

    /**
     * Live list of entries pending sync (isSynced = 0, not deleted).
     * Used by SyncStatusActivity.
     */
    @Query("SELECT * FROM entries "
            + "WHERE isSynced = 0 AND deletedAt IS NULL "
            + "ORDER BY lastUpdated DESC")
    LiveData<List<KnowledgeEntry>> observePending();

    /**
     * Live list of entries that have a permanent sync error.
     * Used by SyncStatusActivity to show what went wrong.
     */
    @Query("SELECT * FROM entries "
            + "WHERE syncError IS NOT NULL AND deletedAt IS NULL "
            + "ORDER BY lastUpdated DESC")
    LiveData<List<KnowledgeEntry>> observeFailed();

    // =========================================================================
    // One-shot reads — run on diskIO, NOT on the main thread
    // =========================================================================

    /** Single synchronous load used by EntryEditorActivity to pre-fill the form. */
    @Query("SELECT * FROM entries WHERE id = :id LIMIT 1")
    KnowledgeEntry findById(String id);

    /**
     * All live entries ordered newest-first.
     * Used by TransferRepository to build the export file.
     */
    @Query("SELECT * FROM entries WHERE deletedAt IS NULL ORDER BY lastUpdated DESC")
    List<KnowledgeEntry> allLive();

    /**
     * Entries that need to be pushed to the server:
     * isSynced = 0 AND syncError IS NULL (includes tombstones so the server
     * learns about deletions).
     *
     * @param limit  batch size (20 in production, smaller in tests).
     */
    @Query("SELECT * FROM entries "
            + "WHERE isSynced = 0 AND syncError IS NULL "
            + "ORDER BY lastUpdated ASC "
            + "LIMIT :limit")
    List<KnowledgeEntry> pendingForSync(int limit);

    /**
     * Attachment paths that must NOT be deleted by the cleanup job.
     * Includes entries soft-deleted after the cutoff so the file is still
     * available during the Undo window.
     *
     * @param undoCutoff  epoch-ms; entries deleted before this may be purged.
     */
    @Query("SELECT attachmentPath FROM entries "
            + "WHERE attachmentPath IS NOT NULL "
            + "AND (deletedAt IS NULL OR deletedAt > :undoCutoff)")
    List<String> referencedAttachmentPaths(long undoCutoff);

    // =========================================================================
    // Writes
    // =========================================================================

    /** Inserts a brand-new entry (called with a freshly built KnowledgeEntry). */
    @Insert
    void insert(KnowledgeEntry entry);

    /** Replaces all columns of an existing entry. */
    @Update
    void update(KnowledgeEntry entry);

    // -------------------------------------------------------------------------
    // Targeted SQL updates — faster than a full @Update and document intent
    // -------------------------------------------------------------------------

    /**
     * Toggles the pin flag and marks the entry Pending.
     * lastUpdated is intentionally updated here because pinning is a
     * user-visible change that should affect the "newest first" sort.
     */
    @Query("UPDATE entries SET "
            + "isPinned = :pinned, "
            + "lastUpdated = :now, "
            + "isSynced = 0, "
            + "localRevision = localRevision + 1 "
            + "WHERE id = :id AND deletedAt IS NULL")
    void setPinned(String id, boolean pinned, long now);

    /**
     * Increments the review counter and marks the entry Pending.
     * This is one atomic SQL statement — it cannot race with concurrent reads
     * the way a read-modify-write in Java would.
     */
    @Query("UPDATE entries SET "
            + "reviewCount = reviewCount + 1, "
            + "lastUpdated = :now, "
            + "isSynced = 0, "
            + "localRevision = localRevision + 1 "
            + "WHERE id = :id AND deletedAt IS NULL")
    void markReviewed(String id, long now);

    /**
     * Soft-deletes an entry.
     * Sets deletedAt but does NOT change lastUpdated (spec requirement).
     */
    @Query("UPDATE entries SET "
            + "deletedAt = :now, "
            + "isSynced = 0, "
            + "localRevision = localRevision + 1 "
            + "WHERE id = :id AND deletedAt IS NULL")
    void softDelete(String id, long now);

    /**
     * Restores a soft-deleted entry (Undo).
     * Clears deletedAt but does NOT change lastUpdated (spec requirement).
     */
    @Query("UPDATE entries SET "
            + "deletedAt = NULL, "
            + "isSynced = 0, "
            + "localRevision = localRevision + 1 "
            + "WHERE id = :id AND deletedAt IS NOT NULL")
    void restore(String id);

    /**
     * Moves all entries (including soft-deleted ones) from one category to
     * another and marks them Pending so the server learns about the change.
     * Called by CategoryRepository.rename() and CategoryRepository.delete().
     */
    @Query("UPDATE entries SET "
            + "category = :toCategory, "
            + "lastUpdated = :now, "
            + "isSynced = 0, "
            + "localRevision = localRevision + 1 "
            + "WHERE category = :fromCategory")
    void moveCategory(String fromCategory, String toCategory, long now);

    /**
     * Marks an entry synced ONLY when its localRevision has not changed since
     * SyncWorker read it. If the entry was edited during the HTTP call the
     * WHERE clause will not match, the entry stays Pending, and it will be
     * re-uploaded with its new content on the next sync run.
     */
    @Query("UPDATE entries SET "
            + "isSynced = 1, "
            + "syncError = NULL "
            + "WHERE id = :id AND localRevision = :revision")
    void markSyncedIfRevisionMatches(String id, long revision);

    /**
     * Records a permanent sync error on a single entry.
     * The entry stays Pending (isSynced = 0) so it appears in the error list.
     */
    @Query("UPDATE entries SET syncError = :error WHERE id = :id")
    void setSyncError(String id, String error);

    /**
     * Clears all sync errors so every failed entry gets a fresh attempt on
     * the next manual retry.
     */
    @Query("UPDATE entries SET syncError = NULL WHERE syncError IS NOT NULL")
    void clearAllSyncErrors();

    /**
     * Physically removes tombstones (soft-deleted AND synced entries).
     * Called by SyncWorker after the server has acknowledged the deletion.
     */
    @Query("DELETE FROM entries WHERE deletedAt IS NOT NULL AND isSynced = 1")
    void purgeAcknowledgedTombstones();
}
