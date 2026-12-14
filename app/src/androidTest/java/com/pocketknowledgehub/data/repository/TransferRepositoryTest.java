package com.pocketknowledgehub.data.repository;

import android.content.Context;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.pocketknowledgehub.data.database.AppDatabase;
import com.pocketknowledgehub.data.entity.Category;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.model.ImportResult;
import com.pocketknowledgehub.utils.executors.AppExecutors;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * Instrumented tests for the import merge logic in TransferRepository.
 *
 * We test the merge directly by writing JSON/CSV to a byte array, then
 * reading it back through the repository. The ContentResolver is not needed
 * because we bypass the SAF layer and call the parsers directly via a
 * helper that feeds an InputStream into the repository's internal merge.
 *
 * Since TransferRepository.importJson() / importCsv() use ContentResolver,
 * we test the merge logic by calling the parsers directly in a helper
 * and running the merge through a thin wrapper that accepts InputStream.
 */
@RunWith(AndroidJUnit4.class)
public class TransferRepositoryTest {

    @Rule
    public InstantTaskExecutorRule instantTaskRule = new InstantTaskExecutorRule();

    private AppDatabase  db;

    @Before
    public void setUp() {
        Context ctx = ApplicationProvider.getApplicationContext();
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase.class)
                 .allowMainThreadQueries()
                 .build();
        db.categoryDao().insert(new Category("Uncategorized"));
        db.categoryDao().insert(new Category("Science"));
    }

    @After
    public void tearDown() { db.close(); }

    // =========================================================================
    // JSON merge
    // =========================================================================

    @Test
    public void importJson_newEntry_isInserted() throws Exception {
        String json = singleEntryJson("new-id", "New Entry", 1000L);
        ImportResult result = mergeJson(json);

        assertEquals(1, result.total);
        assertEquals(1, result.inserted);
        assertEquals(0, result.updated);
        assertEquals(0, result.skipped);
        assertNotNull(db.entryDao().findById("new-id"));
    }

    @Test
    public void importJson_sameId_newerTimestamp_isUpdated() throws Exception {
        // Insert existing entry with an older timestamp.
        KnowledgeEntry existing = entry("upd-id", "Old Title", "Science", 1000L);
        db.entryDao().insert(existing);

        // Import the same id with a newer timestamp.
        String json = singleEntryJson("upd-id", "New Title", 2000L);
        ImportResult result = mergeJson(json);

        assertEquals(1, result.updated);
        assertEquals("New Title", db.entryDao().findById("upd-id").title);
    }

    @Test
    public void importJson_sameId_olderTimestamp_isSkipped() throws Exception {
        KnowledgeEntry existing = entry("skip-id", "Current", "Science", 5000L);
        db.entryDao().insert(existing);

        // Import with an older timestamp — should be skipped.
        String json = singleEntryJson("skip-id", "Stale", 1000L);
        ImportResult result = mergeJson(json);

        assertEquals(1, result.skipped);
        assertEquals("Current", db.entryDao().findById("skip-id").title);
    }

    @Test
    public void importJson_sameId_sameTimestamp_isSkipped() throws Exception {
        KnowledgeEntry existing = entry("tie-id", "Existing", "Science", 3000L);
        db.entryDao().insert(existing);

        String json = singleEntryJson("tie-id", "Tie", 3000L);
        ImportResult result = mergeJson(json);

        assertEquals(1, result.skipped);
    }

    @Test
    public void importJson_duplicateIdsInFile_onlyFirstInserted() throws Exception {
        // Two records with the same id in one file.
        String json = "[{\"id\":\"dup\",\"title\":\"First\",\"category\":\"Science\","
                + "\"lastUpdated\":1000},"
                + "{\"id\":\"dup\",\"title\":\"Second\",\"category\":\"Science\","
                + "\"lastUpdated\":2000}]";
        // Wrap in schema envelope.
        String full = "{\"schemaVersion\":1,\"entries\":" + json + "}";
        ImportResult result = mergeJson(full);

        // First one inserts, second one updates (it has a newer timestamp).
        assertEquals(2, result.total);
        // The final title should be "Second" because it has the newer timestamp.
        assertEquals("Second", db.entryDao().findById("dup").title);
    }

    @Test
    public void importJson_missingCategory_fallsBackToUncategorized() throws Exception {
        String json = "{\"schemaVersion\":1,\"entries\":["
                + "{\"id\":\"nocat\",\"title\":\"No Cat\",\"lastUpdated\":1000}"
                + "]}";
        mergeJson(json);
        assertEquals("Uncategorized", db.entryDao().findById("nocat").category);
    }

    @Test
    public void importJson_malformedFile_reportsFailed() throws Exception {
        ImportResult result = mergeJson("this is not json");
        assertEquals(1, result.failed);
        assertEquals(0, result.inserted);
    }

    // =========================================================================
    // CSV merge
    // =========================================================================

    @Test
    public void importCsv_newEntry_isInserted() throws Exception {
        String csv = csvHeader() + "csv-new,CSV Entry,Science,,Summary,,0,0,0,500\n";
        ImportResult result = mergeCsv(csv);

        assertEquals(1, result.inserted);
        assertNotNull(db.entryDao().findById("csv-new"));
    }

    @Test
    public void importCsv_sameId_newerTimestamp_isUpdated() throws Exception {
        db.entryDao().insert(entry("csv-upd", "Old", "Science", 100L));

        String csv = csvHeader() + "csv-upd,New Title,Science,,Summary,,0,0,0,999\n";
        ImportResult result = mergeCsv(csv);

        assertEquals(1, result.updated);
        assertEquals("New Title", db.entryDao().findById("csv-upd").title);
    }

    @Test
    public void importCsv_missingId_reportsFailed() throws Exception {
        // A row with an empty id column.
        String csv = csvHeader() + ",No Id,Science,,Summary,,0,0,0,500\n";
        ImportResult result = mergeCsv(csv);
        assertEquals(1, result.failed);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private ImportResult mergeJson(String json) throws Exception {
        // We bypass ContentResolver by calling the internal merge directly.
        // Build a simple in-process TransferRepository subclass that accepts
        // an InputStream directly.
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        return mergeJsonStream(new ByteArrayInputStream(bytes));
    }

    private ImportResult mergeCsv(String csv) throws Exception {
        byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
        return mergeCsvStream(new ByteArrayInputStream(bytes));
    }

    /** Calls JSON parsing and merge using the same logic as TransferRepository. */
    private ImportResult mergeJsonStream(InputStream in) throws Exception {
        // Reuse the parsers directly — they are public static methods.
        com.pocketknowledgehub.storage.json.JsonManager.ParseResult parsed =
                com.pocketknowledgehub.storage.json.JsonManager.read(in);

        // Run the merge using a test-only TransferRepository with null resolver
        // (we won't call exportJson/importJson via SAF in this test).
        TestableTransferRepository repo = new TestableTransferRepository(db);
        return repo.mergeJsonDirect(parsed);
    }

    private ImportResult mergeCsvStream(InputStream in) throws Exception {
        com.pocketknowledgehub.storage.csv.CsvManager.ParseResult parsed =
                com.pocketknowledgehub.storage.csv.CsvManager.read(in);
        TestableTransferRepository repo = new TestableTransferRepository(db);
        return repo.mergeCsvDirect(parsed);
    }

    private static String singleEntryJson(String id, String title, long updated) {
        return "{\"schemaVersion\":1,\"entries\":[{"
                + "\"id\":\"" + id + "\","
                + "\"title\":\"" + title + "\","
                + "\"category\":\"Science\","
                + "\"lastUpdated\":" + updated
                + "}]}";
    }

    private static String csvHeader() {
        return "id,title,category,tags,summary,detailedNotes,"
                + "isPinned,reviewCount,createdAt,lastUpdated\n";
    }

    private static KnowledgeEntry entry(String id, String title,
                                         String category, long updated) {
        KnowledgeEntry e = new KnowledgeEntry();
        e.id          = id;
        e.title       = title;
        e.category    = category;
        e.summary     = "S";
        e.searchText  = (title + " " + category + " S").toLowerCase();
        e.createdAt   = updated;
        e.lastUpdated = updated;
        e.localRevision = 1L;
        return e;
    }

    /**
     * Thin subclass that exposes the protected merge methods for testing.
     * Uses null ContentResolver because we never call the SAF methods.
     */
    private static class TestableTransferRepository extends TransferRepository {
        TestableTransferRepository(AppDatabase db) {
            super(db, new AppExecutors(), null);
        }

        ImportResult mergeJsonDirect(
                com.pocketknowledgehub.storage.json.JsonManager.ParseResult parsed) {
            int inserted = 0, updated = 0, skipped = 0,
                    failed = parsed.parseFailed;
            int total = parsed.dtos.size() + parsed.parseFailed;
            for (com.pocketknowledgehub.storage.json.EntryDto dto : parsed.dtos) {
                try {
                    com.pocketknowledgehub.data.entity.KnowledgeEntry incoming =
                            com.pocketknowledgehub.storage.json.JsonManager
                                    .toEntity(dto);
                    switch (mergeOne(incoming)) {
                        case INSERTED: inserted++; break;
                        case UPDATED:  updated++;  break;
                        case SKIPPED:  skipped++;  break;
                        default:       failed++;   break;
                    }
                } catch (Exception e) { failed++; }
            }
            return new ImportResult(total, inserted, updated, skipped, failed);
        }

        ImportResult mergeCsvDirect(
                com.pocketknowledgehub.storage.csv.CsvManager.ParseResult parsed) {
            int inserted = 0, updated = 0, skipped = 0,
                    failed = parsed.parseFailed;
            int total = parsed.entries.size() + parsed.parseFailed;
            for (KnowledgeEntry incoming : parsed.entries) {
                try {
                    switch (mergeOne(incoming)) {
                        case INSERTED: inserted++; break;
                        case UPDATED:  updated++;  break;
                        case SKIPPED:  skipped++;  break;
                        default:       failed++;   break;
                    }
                } catch (Exception e) { failed++; }
            }
            return new ImportResult(total, inserted, updated, skipped, failed);
        }
    }
}
