package com.pocketknowledgehub.data.model;

/**
 * Summary returned to the UI after a JSON or CSV import operation.
 *
 * The import dialog in SettingsActivity displays all five counts so the user
 * can see exactly what happened to every record in the file.
 *
 * Merge rule (Batch 6):
 *   same id, newer lastUpdated  → updated
 *   same id, same lastUpdated   → skipped (tie)
 *   same id, older lastUpdated  → skipped
 *   new id                      → inserted
 *   unparseable row             → failed
 */
public class ImportResult {

    /** Number of records read from the file (header row excluded). */
    public final int total;

    /** Records that were inserted because their id was not in the database. */
    public final int inserted;

    /** Records that overwrote an existing entry (newer lastUpdated). */
    public final int updated;

    /** Records whose id already existed with an equal or newer lastUpdated. */
    public final int skipped;

    /** Records that could not be parsed or caused a database error. */
    public final int failed;

    public ImportResult(int total, int inserted, int updated, int skipped, int failed) {
        this.total    = total;
        this.inserted = inserted;
        this.updated  = updated;
        this.skipped  = skipped;
        this.failed   = failed;
    }
}
