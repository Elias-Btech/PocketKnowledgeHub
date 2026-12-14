package com.pocketknowledgehub.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Represents one row in the "entries" table.
 *
 * Foreign key: category → categories.name
 *   ON UPDATE CASCADE  — if a category is renamed, all its entries are updated automatically.
 *   ON DELETE RESTRICT — a category cannot be deleted while entries still reference it;
 *                        the repository moves entries to Uncategorized first.
 *
 * Indexes:
 *   category    — speeds up the category-filter query.
 *   lastUpdated — speeds up the default "newest first" sort.
 *
 * Offline-first rules (enforced by the repository, not by the entity):
 *   • Every local write must set isSynced = false and increment localRevision.
 *   • Soft-delete sets deletedAt to the current epoch-ms; Undo sets it back to null.
 *     Neither operation changes lastUpdated.
 */
@Entity(
    tableName = "entries",
    foreignKeys = @ForeignKey(
        entity        = Category.class,
        parentColumns = "name",
        childColumns  = "category",
        onUpdate      = ForeignKey.CASCADE,
        onDelete      = ForeignKey.RESTRICT
    ),
    indices = {
        @Index("category"),
        @Index("lastUpdated")
    }
)
public class KnowledgeEntry {

    // ---- Identity -----------------------------------------------------------

    /** UUID primary key, e.g. "550e8400-e29b-41d4-a716-446655440000". */
    @PrimaryKey
    @NonNull
    public String id = "";

    // ---- User-visible content -----------------------------------------------

    public String title;

    /**
     * Foreign key to categories.name.
     * NOCASE so "science" and "Science" resolve to the same category.
     */
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    public String category;

    /** Comma-separated tags, normalised (trimmed, no empty tokens). */
    public String tags;

    public String summary;

    /** Free-form notes, capped at 50 000 characters by ValidationUtils. */
    public String detailedNotes;

    // ---- Attachment (optional) ----------------------------------------------

    /**
     * Relative path under getFilesDir(), e.g. "attachments/uuid.pdf".
     * Null when no attachment has been chosen.
     */
    public String attachmentPath;

    /** Original display name of the file (e.g. "report.pdf"). */
    public String attachmentName;

    /** MIME type as reported by the ContentResolver (e.g. "application/pdf"). */
    public String attachmentMimeType;

    // ---- State flags --------------------------------------------------------

    /** True when this entry appears at the top of the list regardless of sort. */
    public boolean isPinned;

    /**
     * False after every local write; set to true by SyncWorker after the
     * server acknowledges this exact revision.
     */
    public boolean isSynced;

    // ---- Counters -----------------------------------------------------------

    /** Incremented by one each time the user taps "Mark reviewed". */
    public int reviewCount;

    // ---- Timestamps (epoch-ms) ----------------------------------------------

    public long createdAt;

    /**
     * Updated on every save, pin/unpin, review, and category move.
     * NOT changed by soft-delete or Undo (spec requirement).
     */
    public long lastUpdated;

    /**
     * Incremented on every local write (save, pin, review, delete, restore).
     * SyncWorker uses "UPDATE … WHERE id=? AND localRevision=?" so that an
     * edit made while an upload is in flight stays Pending.
     */
    public long localRevision;

    // ---- Soft delete --------------------------------------------------------

    /**
     * Null while the entry is live.
     * Set to epoch-ms when the user deletes the entry; the Undo Snackbar
     * restores it to null within a few seconds.
     * SyncWorker syncs tombstones so the server learns about deletions, then
     * purges them from the local database.
     */
    public Long deletedAt;

    // ---- Sync metadata ------------------------------------------------------

    /**
     * Short human-readable description of the last permanent sync failure,
     * e.g. "HTTP 400". Null when the entry is synced or pending.
     */
    public String syncError;

    /**
     * Lower-cased concatenation of title + tags + summary + detailedNotes.
     * Written on every save so the LIKE search query in KnowledgeEntryDao
     * can run against a single pre-computed column instead of four separate ones.
     */
    public String searchText;
}
