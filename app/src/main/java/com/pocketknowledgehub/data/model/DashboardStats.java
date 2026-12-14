package com.pocketknowledgehub.data.model;

/**
 * Aggregated counts shown in the dashboard bar at the top of MainActivity.
 *
 * Room maps the four columns returned by the aggregate SELECT in
 * KnowledgeEntryDao.observeStats() directly onto these public fields.
 * The field names must exactly match the column aliases in the SQL query.
 */
public class DashboardStats {

    /** Total live (not soft-deleted) entries. */
    public int total;

    /** Live entries where isPinned = 1. */
    public int pinned;

    /** Live entries where isSynced = 0 (waiting to be uploaded). */
    public int pending;

    /** Total rows in the categories table. */
    public int categories;
}
