package com.pocketknowledgehub.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Represents one row in the "categories" table.
 *
 * The name column is the primary key and is declared NOCASE so that
 * "science" and "Science" are treated as the same category everywhere
 * in the database, including the foreign-key relationship on "entries".
 *
 * "Uncategorized" is seeded in AppDatabase.onCreate() and is never
 * deleted or renamed (CategoryRepository enforces this).
 */
@Entity(tableName = "categories")
public class Category {

    /** The reserved name that every orphaned entry falls back to. */
    public static final String UNCATEGORIZED = "Uncategorized";

    /**
     * Category name — primary key, case-insensitive.
     * NOCASE means Room/SQLite compares names without regard to ASCII case.
     */
    @PrimaryKey
    @NonNull
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    public String name;

    /** Room needs a constructor that sets every @NonNull field. */
    public Category(@NonNull String name) {
        this.name = name;
    }
}
