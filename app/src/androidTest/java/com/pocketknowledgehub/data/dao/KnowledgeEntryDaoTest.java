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
 * Instrumented tests for KnowledgeEntryDao.
 *
 * Uses an in-memory Room database so tests are isolated and fast.
 * InstantTaskExecutorRule makes LiveData deliver synchronously.
 *
 * Run from Android Studio: right-click → Run, or:
 *   ./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4.class)
public class KnowledgeEntryDaoTest {

    @Rule
    public InstantTaskExecutorRule instantTaskRule = new InstantTaskExecutorRule();

    private AppDatabase        db;
    private KnowledgeEntryDao  entryDao;
    private CategoryDao        categoryDao;

    @Before
    public void setUp() {
        Context ctx = ApplicationProvider.getApplicationContext();
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase.class)
                 .allowMainThreadQueries()   // only for tests
                 .build();
        entryDao    = db.entryDao();
        categoryDao = db.categoryDao();
        // Seed Uncategorized so the FK constraint is satisfied.
        categoryDao.insert(new Category("Uncategorized"));
        categoryDao.insert(new Category("Science"));
        categoryDao.insert(new Category("History"));
    }

    @After
    public void tearDown() { db.close(); }

    // =========================================================================
    // Insert / update
    // =========================================================================

    @Test
    public void insert_andFindById_returnsEntry() {
        KnowledgeEntry e = entry("t1", "Science", "Tags", "Summary", "Notes");
        entryDao.insert(e);
        KnowledgeEntry found = entryDao.findById(e.id);
        assertNotNull(found);
        assertEquals("t1", found.title);
    }

    @Test
    public void update_changesFields() {
        KnowledgeEntry e = entry("Original", "Science", "", "Sum", "");
        entryDao.insert(e);
        e.title = "Updated";
        entryDao.update(e);
        assertEquals("Updated", entryDao.findById(e.id).title);
    }

    // =========================================================================
    // Search — LIKE with ESCAPE
    // =========================================================================

    @Test
    public void search_byTitle_findsEntry() throws Exception {
        KnowledgeEntry e = entry("Unique Title ABC", "Science", "", "Sum", "");
        e.searchText = "unique title abc  sum ";
        entryDao.insert(e);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "unique", 0));
        assertEquals(1, results.size());
        assertEquals("Unique Title ABC", results.get(0).title);
    }

    @Test
    public void search_byTags_findsEntry() throws Exception {
        KnowledgeEntry e = entry("T", "Science", "java,android", "Sum", "");
        e.searchText = "t java,android sum ";
        entryDao.insert(e);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "android", 0));
        assertEquals(1, results.size());
    }

    @Test
    public void search_bySummary_findsEntry() throws Exception {
        KnowledgeEntry e = entry("T", "Science", "", "CriticalSummary", "");
        e.searchText = "t  criticalsummary ";
        entryDao.insert(e);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "criticalsummary", 0));
        assertEquals(1, results.size());
    }

    @Test
    public void search_byNotes_findsEntry() throws Exception {
        KnowledgeEntry e = entry("T", "Science", "", "Sum", "DeepNoteContent");
        e.searchText = "t  sum deepnotecontent";
        entryDao.insert(e);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "deepnotecontent", 0));
        assertEquals(1, results.size());
    }

    @Test
    public void search_percentInQuery_treatedAsLiteral() throws Exception {
        // A query containing "%" must not act as a wildcard.
        KnowledgeEntry e = entry("T", "Science", "", "Sum", "");
        e.searchText = "t  sum ";
        entryDao.insert(e);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "%", 0));
        // Should match nothing because the literal "%" is not in searchText.
        assertEquals(0, results.size());
    }

    // =========================================================================
    // Category filter
    // =========================================================================

    @Test
    public void filter_byCategory_returnsOnlyMatchingEntries() throws Exception {
        KnowledgeEntry sci  = entry("Science entry", "Science",  "", "S", "");
        KnowledgeEntry hist = entry("History entry", "History",  "", "S", "");
        sci.searchText  = "science entry  s ";
        hist.searchText = "history entry  s ";
        entryDao.insert(sci);
        entryDao.insert(hist);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe("Science", "", 0));
        assertEquals(1, results.size());
        assertEquals("Science entry", results.get(0).title);
    }

    @Test
    public void filter_nullCategory_returnsAllEntries() throws Exception {
        KnowledgeEntry e1 = entry("A", "Science", "", "S", "");
        KnowledgeEntry e2 = entry("B", "History", "", "S", "");
        e1.searchText = "a  s ";
        e2.searchText = "b  s ";
        entryDao.insert(e1);
        entryDao.insert(e2);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "", 0));
        assertEquals(2, results.size());
    }

    // =========================================================================
    // Sort orders
    // =========================================================================

    @Test
    public void sort0_newestFirst_pinnedAlwaysTop() throws Exception {
        long now = System.currentTimeMillis();
        KnowledgeEntry old   = entry("Old",    "Science", "", "S", "");
        old.lastUpdated      = now - 2000;
        old.searchText       = "old  s ";

        KnowledgeEntry newer = entry("Newer",  "Science", "", "S", "");
        newer.lastUpdated    = now - 1000;
        newer.searchText     = "newer  s ";

        KnowledgeEntry pinned = entry("Pinned","Science", "", "S", "");
        pinned.lastUpdated   = now - 3000; // oldest, but pinned
        pinned.isPinned      = true;
        pinned.searchText    = "pinned  s ";

        entryDao.insert(old);
        entryDao.insert(newer);
        entryDao.insert(pinned);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "", 0));
        assertEquals("Pinned should be first", "Pinned", results.get(0).title);
        assertEquals("Newer second",           "Newer",  results.get(1).title);
        assertEquals("Old last",               "Old",    results.get(2).title);
    }

    @Test
    public void sort1_oldestFirst() throws Exception {
        long now = System.currentTimeMillis();
        KnowledgeEntry a = entry("A", "Science", "", "S", "");
        a.lastUpdated = now - 2000; a.searchText = "a  s ";
        KnowledgeEntry b = entry("B", "Science", "", "S", "");
        b.lastUpdated = now - 1000; b.searchText = "b  s ";
        entryDao.insert(a);
        entryDao.insert(b);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "", 1)); // sort = 1 oldest
        assertEquals("A", results.get(0).title); // A is older
        assertEquals("B", results.get(1).title);
    }

    @Test
    public void sort2_mostReviewedFirst() throws Exception {
        KnowledgeEntry few  = entry("Few",  "Science", "", "S", "");
        few.reviewCount     = 1; few.searchText = "few  s ";
        KnowledgeEntry many = entry("Many", "Science", "", "S", "");
        many.reviewCount    = 10; many.searchText = "many  s ";
        entryDao.insert(few);
        entryDao.insert(many);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "", 2)); // sort = 2 most reviewed
        assertEquals("Many", results.get(0).title);
    }

    // =========================================================================
    // markReviewed — atomic SQL UPDATE
    // =========================================================================

    @Test
    public void markReviewed_incrementsCountAtomically() {
        KnowledgeEntry e = entry("T", "Science", "", "S", "");
        e.reviewCount = 5;
        entryDao.insert(e);
        entryDao.markReviewed(e.id, System.currentTimeMillis());
        assertEquals(6, entryDao.findById(e.id).reviewCount);
    }

    @Test
    public void markReviewed_setsIsSyncedFalse() {
        KnowledgeEntry e = entry("T", "Science", "", "S", "");
        e.isSynced = true;
        entryDao.insert(e);
        entryDao.markReviewed(e.id, System.currentTimeMillis());
        assertFalse(entryDao.findById(e.id).isSynced);
    }

    // =========================================================================
    // softDelete / restore
    // =========================================================================

    @Test
    public void softDelete_hidesEntryFromLiveList() throws Exception {
        KnowledgeEntry e = entry("T", "Science", "", "S", "");
        e.searchText = "t  s ";
        entryDao.insert(e);
        entryDao.softDelete(e.id, System.currentTimeMillis());

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "", 0));
        assertEquals(0, results.size());
    }

    @Test
    public void softDelete_doesNotChangeLastUpdated() {
        KnowledgeEntry e = entry("T", "Science", "", "S", "");
        long before = e.lastUpdated;
        entryDao.insert(e);
        entryDao.softDelete(e.id, System.currentTimeMillis());
        // findById includes soft-deleted rows.
        assertEquals(before, entryDao.findById(e.id).lastUpdated);
    }

    @Test
    public void restore_makesEntryVisibleAgain() throws Exception {
        KnowledgeEntry e = entry("T", "Science", "", "S", "");
        e.searchText = "t  s ";
        entryDao.insert(e);
        entryDao.softDelete(e.id, System.currentTimeMillis());
        entryDao.restore(e.id);

        List<KnowledgeEntry> results = LiveDataTestUtil.getOrAwaitValue(
                entryDao.observe(null, "", 0));
        assertEquals(1, results.size());
    }

    // =========================================================================
    // Sync helpers
    // =========================================================================

    @Test
    public void pendingForSync_includesTombstones() {
        KnowledgeEntry live = entry("Live", "Science", "", "S", "");
        live.isSynced = false; live.searchText = "live  s ";
        entryDao.insert(live);

        KnowledgeEntry dead = entry("Dead", "Science", "", "S", "");
        dead.isSynced  = false; dead.searchText = "dead  s ";
        dead.deletedAt = System.currentTimeMillis();
        entryDao.insert(dead);

        List<KnowledgeEntry> pending = entryDao.pendingForSync(100);
        assertEquals(2, pending.size());
    }

    @Test
    public void markSyncedIfRevisionMatches_onlyMatchesExactRevision() {
        KnowledgeEntry e = entry("T", "Science", "", "S", "");
        e.isSynced      = false;
        e.localRevision = 3L;
        entryDao.insert(e);

        // Wrong revision — should NOT be marked synced.
        entryDao.markSyncedIfRevisionMatches(e.id, 99L);
        assertFalse(entryDao.findById(e.id).isSynced);

        // Correct revision — should be marked synced.
        entryDao.markSyncedIfRevisionMatches(e.id, 3L);
        assertTrue(entryDao.findById(e.id).isSynced);
    }

    // =========================================================================
    // Helper
    // =========================================================================

    private KnowledgeEntry entry(String title, String category,
                                  String tags, String summary, String notes) {
        KnowledgeEntry e = new KnowledgeEntry();
        e.id            = UUID.randomUUID().toString();
        e.title         = title;
        e.category      = category;
        e.tags          = tags;
        e.summary       = summary;
        e.detailedNotes = notes;
        e.createdAt     = System.currentTimeMillis();
        e.lastUpdated   = System.currentTimeMillis();
        e.localRevision = 1L;
        e.isSynced      = false;
        e.searchText    = (title + " " + tags + " " + summary + " " + notes)
                            .toLowerCase();
        return e;
    }
}
