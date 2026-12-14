package com.pocketknowledgehub.data.database;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.pocketknowledgehub.data.dao.CategoryDao;
import com.pocketknowledgehub.data.dao.KnowledgeEntryDao;
import com.pocketknowledgehub.data.entity.Category;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;

/**
 * Room database — the single entry-point to the local SQLite database.
 *
 * Version history
 * ---------------
 * Version 1 — initial schema (Batch 2).
 * Any future schema change MUST increment the version number and provide a
 * Migration object. Never use fallbackToDestructiveMigration() — that would
 * destroy the user's data.
 *
 * Singleton pattern
 * -----------------
 * getInstance() uses double-checked locking to create the database exactly
 * once per process lifetime. The Application class calls this during onCreate()
 * and stores it in AppContainer so every repository shares the same instance.
 *
 * Room vs raw SQLite (for the README / rubric)
 * --------------------------------------------
 * Room generates type-safe DAO implementations at compile time, so SQL errors
 * are caught before the app ships. It also integrates with LiveData so queries
 * automatically re-run when the underlying table changes, eliminating the
 * manual "notify and refresh" code that raw SQLite requires.
 */
@Database(
    entities  = { KnowledgeEntry.class, Category.class },
    version   = 1,
    exportSchema = true        // writes schemas/1.json for migration checks
)
public abstract class AppDatabase extends RoomDatabase {

    private static volatile AppDatabase instance;

    // Abstract methods — Room generates the implementations at compile time.
    public abstract KnowledgeEntryDao entryDao();
    public abstract CategoryDao       categoryDao();

    /**
     * Returns the singleton database instance, creating it if necessary.
     *
     * @param context  any Context; getApplicationContext() is called internally
     *                 so there is no Activity/Context leak.
     */
    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room
                        .databaseBuilder(
                            context.getApplicationContext(),
                            AppDatabase.class,
                            "knowledge.db"
                        )
                        .addCallback(new Callback() {
                            /**
                             * onCreate() runs once, the very first time the database
                             * file is created. We seed the "Uncategorized" category so
                             * that every new entry has a valid foreign key to fall back
                             * to when its category is deleted.
                             */
                            @Override
                            public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                // execSQL runs directly on the SQLite connection —
                                // safe here because we are inside the Room callback
                                // which already runs on a background thread.
                                db.execSQL(
                                    "INSERT INTO categories (name) VALUES (?)",
                                    new Object[]{ Category.UNCATEGORIZED }
                                );
                            }
                        })
                        .build();
                }
            }
        }
        return instance;
    }
}
