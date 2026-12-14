package com.pocketknowledgehub.data.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.pocketknowledgehub.data.entity.Category;

import java.util.List;

/**
 * Data-access object for the "categories" table.
 *
 * All queries run on the diskIO executor thread managed by AppExecutors;
 * LiveData queries are observed on the main thread automatically by Room.
 */
@Dao
public interface CategoryDao {

    /**
     * Inserts a new category.
     * OnConflictStrategy.IGNORE means trying to insert a duplicate name is a
     * no-op; the return value is -1 when the row already exists, or the new
     * rowid on success.
     *
     * @return  new rowid, or -1 if the name already exists.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insert(Category category);

    /**
     * Returns all category names in alphabetical order as a LiveData stream.
     * The UI observes this so the category spinner stays up-to-date without
     * any manual refresh calls.
     */
    @Query("SELECT name FROM categories ORDER BY name COLLATE NOCASE ASC")
    LiveData<List<String>> observeNames();

    /**
     * Renames a category.
     * Because the foreign key on "entries.category" is ON UPDATE CASCADE,
     * SQLite automatically updates every entry that references oldName.
     */
    @Query("UPDATE categories SET name = :newName WHERE name = :oldName")
    void rename(String oldName, String newName);

    /**
     * Deletes a category row.
     * The repository must move all entries away from this category first
     * (the foreign key is ON DELETE RESTRICT, so this will fail if any
     * entry still references the name).
     */
    @Query("DELETE FROM categories WHERE name = :name")
    void delete(String name);

    /**
     * Looks up the stored spelling of a name, ignoring ASCII case.
     * Used after inserting a new category to retrieve the canonical
     * capitalisation that Room stored.
     *
     * @return  the stored name, or null if not found.
     */
    @Query("SELECT name FROM categories WHERE name = :name COLLATE NOCASE LIMIT 1")
    String findByName(String name);
}
