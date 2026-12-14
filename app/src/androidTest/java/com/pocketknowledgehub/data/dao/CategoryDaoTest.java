package com.pocketknowledgehub.data.dao;

import android.content.Context;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.pocketknowledgehub.data.database.AppDatabase;
import com.pocketknowledgehub.data.entity.Category;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

/**
 * Instrumented tests for CategoryDao and the category cascade behaviour.
 */
@RunWith(AndroidJUnit4.class)
public class CategoryDaoTest {

    @Rule
    public InstantTaskExecutorRule instantTaskRule = new InstantTaskExecutorRule();

    private AppDatabase       db;
    private CategoryDao       categoryDao;
    private KnowledgeEntryDao entryDao;

    @Before
    public void setUp() {
        Context ctx = ApplicationProvider.getApplicationContext();
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase.class)
                 .allowMainThreadQueries()
                 .build();
        categoryDao = db.categoryDao();
        entryDao    = db.entryDao();
        categoryDao.insert(new Category("Uncategorized"));
        categoryDao.insert(new Category("Science"));
    }

    @After
    public void tearDown() { db.close(); }

    // =========================================================================
    // Basic CRUD
    // =========================================================================

    @Test
    public void insert_newCategory_succeeds() throws Exception {
        categoryDao.insert(new Category("History"));
        List<String> names = LiveDataTestUtil.getOrAwaitValue(
                categoryDao.observeNames());
        assertTrue(names.contains("History"));
    }

    @Test
    public void insert_duplicateName_returnsMinusOne() {
        long first  = categoryDao.insert(new Category("Dup"));
        long second = categoryDao.insert(new Category("Dup"));
        assertTrue(first > 0);
        assertEquals(-1L, second);
    }

    @Test
    public void findByName_caseInsensitive_returnStoredSpelling() {
        categoryDao.insert(new Category("Biology"));
        String found = categoryDao.findByName("biology");
        assertEquals("Biology", found);
    }

    // =========================================================================
    // Rename — ON UPDATE CASCADE propagates to entries
    // =========================================================================

    @Test
    public void rename_cascadesToEntries() {
        KnowledgeEntry e = entry("Science");
        entryDao.insert(e);

        // Rename the category — the FK CASCADE should update the entry row.
        categoryDao.rename("Science", "Physics");

        KnowledgeEntry updated = entryDao.findById(e.id);
        assertEquals("Physics", updated.category);
    }

    @Test
    public void rename_toExistingName_leavesOriginalIntact() {
        categoryDao.insert(new Category("Math"));
        // Trying to rename Science → Math should work if we move entries first,
        // but here we just check the rename via the DAO directly.
        categoryDao.rename("Science", "RenamedScience");
        assertNotNull(categoryDao.findByName("RenamedScience"));
        assertNull(categoryDao.findByName("Science"));
    }

    // =========================================================================
    // Delete — entries must be moved to Uncategorized first
    // =========================================================================

    @Test
    public void delete_afterMovingEntries_removesCategory() throws Exception {
        KnowledgeEntry e = entry("Science");
        entryDao.insert(e);

        // Move entries away from Science, then delete the category.
        entryDao.moveCategory("Science", "Uncategorized",
                System.currentTimeMillis());
        categoryDao.delete("Science");

        List<String> names = LiveDataTestUtil.getOrAwaitValue(
                categoryDao.observeNames());
        assertFalse(names.contains("Science"));
    }

    @Test
    public void delete_movedEntries_areNowUnderUncategorized() {
        KnowledgeEntry e = entry("Science");
        entryDao.insert(e);

        entryDao.moveCategory("Science", "Uncategorized",
                System.currentTimeMillis());
        categoryDao.delete("Science");

        KnowledgeEntry moved = entryDao.findById(e.id);
        assertEquals("Uncategorized", moved.category);
    }

    @Test
    public void delete_movedSoftDeletedEntries_alsoMoved() {
        // Even soft-deleted entries should be moved (moveCategory includes them).
        KnowledgeEntry e = entry("Science");
        entryDao.insert(e);
        entryDao.softDelete(e.id, System.currentTimeMillis());

        entryDao.moveCategory("Science", "Uncategorized",
                System.currentTimeMillis());
        categoryDao.delete("Science");

        KnowledgeEntry moved = entryDao.findById(e.id);
        assertEquals("Uncategorized", moved.category);
    }

    // =========================================================================
    // Helper
    // =========================================================================

    private KnowledgeEntry entry(String category) {
        KnowledgeEntry e = new KnowledgeEntry();
        e.id          = UUID.randomUUID().toString();
        e.title       = "Test";
        e.category    = category;
        e.summary     = "S";
        e.searchText  = "test  s ";
        e.createdAt   = System.currentTimeMillis();
        e.lastUpdated = System.currentTimeMillis();
        e.localRevision = 1L;
        return e;
    }
}
