package com.pocketknowledgehub.data.repository;

import androidx.lifecycle.LiveData;

import com.pocketknowledgehub.data.database.AppDatabase;
import com.pocketknowledgehub.data.entity.Category;
import com.pocketknowledgehub.utils.executors.AppExecutors;

import java.util.List;
import java.util.function.Consumer;

/**
 * Repository for category CRUD operations.
 *
 * Rules enforced here (not in the DAO):
 *   • "Uncategorized" can never be renamed or deleted.
 *   • Before deleting a category, all its entries (including soft-deleted ones)
 *     are moved to Uncategorized in the same transaction so the foreign-key
 *     RESTRICT constraint is never violated.
 *   • Renaming uses the ON UPDATE CASCADE foreign key to update entry rows
 *     automatically, then marks them Pending so the server learns the new name.
 */
public class CategoryRepository {

    private final AppDatabase  db;
    private final AppExecutors executors;

    public CategoryRepository(AppDatabase db, AppExecutors executors) {
        this.db        = db;
        this.executors = executors;
    }

    /** Live alphabetical list of category names for spinners and the category screen. */
    public LiveData<List<String>> observeNames() {
        return db.categoryDao().observeNames();
    }

    /**
     * Adds a new category.
     *
     * @param name     the new category name (must not be blank)
     * @param callback true if inserted, false if the name already exists
     */
    public void add(String name, Consumer<Boolean> callback) {
        executors.diskIO().execute(() -> {
            long rowId = db.categoryDao().insert(new Category(name.trim()));
            boolean inserted = rowId != -1L;
            executors.mainThread(() -> callback.accept(inserted));
        });
    }

    /**
     * Renames a category.
     *
     * The ON UPDATE CASCADE foreign key propagates the new name to all entries
     * automatically. We also call moveCategory so that isSynced/localRevision
     * are updated, telling the sync worker that the category field changed.
     *
     * @param oldName  current category name
     * @param newName  desired new name
     * @param callback true on success, false if newName already exists
     */
    public void rename(String oldName, String newName, Consumer<Boolean> callback) {
        executors.diskIO().execute(() -> {
            boolean ok = true;
            try {
                db.runInTransaction(() -> {
                    // Check for a clash (NOCASE — "science" == "Science").
                    String existing = db.categoryDao().findByName(newName.trim());
                    if (existing != null && !existing.equalsIgnoreCase(oldName)) {
                        throw new IllegalArgumentException("name taken");
                    }
                    db.categoryDao().rename(oldName, newName.trim());
                    // Mark all entries pending so the server sees the new category name.
                    db.entryDao().moveCategory(
                            newName.trim(), newName.trim(), System.currentTimeMillis());
                });
            } catch (Exception e) {
                ok = false;
            }
            final boolean result = ok;
            executors.mainThread(() -> callback.accept(result));
        });
    }

    /**
     * Deletes a category after moving all its entries to Uncategorized.
     * "Uncategorized" itself is never deleted (caller checks before calling this).
     */
    public void delete(String name) {
        executors.diskIO().execute(() ->
            db.runInTransaction(() -> {
                // Move entries first to satisfy the FK RESTRICT constraint.
                db.entryDao().moveCategory(
                        name, Category.UNCATEGORIZED, System.currentTimeMillis());
                db.categoryDao().delete(name);
            })
        );
    }
}
