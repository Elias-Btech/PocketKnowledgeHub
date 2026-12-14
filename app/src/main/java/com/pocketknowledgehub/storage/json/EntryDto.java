package com.pocketknowledgehub.storage.json;

/**
 * Data-transfer object used when serialising a KnowledgeEntry to JSON.
 *
 * We use a separate DTO instead of annotating KnowledgeEntry directly so that:
 *   • The Room entity never has Gson annotations mixed in.
 *   • We can control exactly which fields are exported (attachments are excluded).
 *   • Adding or removing exported fields does not change the database schema.
 *
 * Fields intentionally excluded from export:
 *   attachmentPath / attachmentName / attachmentMimeType
 *     — file paths are device-local; they are meaningless on another device.
 *   syncError, isSynced, localRevision
 *     — internal sync bookkeeping; always reset on import.
 *   searchText
 *     — derived column; rebuilt on import.
 *   deletedAt
 *     — only live entries are exported.
 */
public class EntryDto {

    // ---- Schema version -----------------------------------------------------
    // Stored at the array level (see JsonManager), not per-object. Documented
    // here for reference.
    // Current version: 1

    // ---- Identity -----------------------------------------------------------
    public String id;           // UUID String, required

    // ---- Content ------------------------------------------------------------
    public String title;
    public String category;
    public String tags;
    public String summary;
    public String detailedNotes;

    // ---- State --------------------------------------------------------------
    public boolean isPinned;
    public int     reviewCount;

    // ---- Timestamps ---------------------------------------------------------
    public long createdAt;
    public long lastUpdated;    // used for newer-wins merge
}
