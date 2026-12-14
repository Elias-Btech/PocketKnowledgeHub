package com.pocketknowledgehub.sync;

import android.content.Context;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.ListenableWorker.Result;
import androidx.work.WorkerParameters;
import androidx.work.testing.TestListenableWorkerBuilder;

import com.pocketknowledgehub.data.database.AppDatabase;
import com.pocketknowledgehub.data.entity.Category;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.sync.api.SyncApi;
import com.pocketknowledgehub.sync.api.SyncApi.BatchResult;
import com.pocketknowledgehub.sync.api.SyncPreferences;
import com.pocketknowledgehub.sync.scheduler.SyncScheduler;
import com.pocketknowledgehub.sync.worker.SyncWorker;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

/**
 * Instrumented tests for SyncWorker using TestListenableWorkerBuilder.
 *
 * We inject a fake SyncApi so the network is never touched.
 * Run with: ./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4.class)
public class SyncWorkerTest {

    @Rule
    public InstantTaskExecutorRule instantTaskRule = new InstantTaskExecutorRule();

    private Context       ctx;
    private AppDatabase   db;
    private SyncPreferences syncPrefs;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        db  = Room.inMemoryDatabaseBuilder(ctx, AppDatabase.class)
                  .allowMainThreadQueries()
                  .build();
        db.categoryDao().insert(new Category("Uncategorized"));
        db.categoryDao().insert(new Category("Test"));
        syncPrefs = new SyncPreferences(ctx);
        syncPrefs.setDemoSyncEnabled(true);
        syncPrefs.clearLastError();
    }

    @After
    public void tearDown() { db.close(); }

    // =========================================================================
    // Success path
    // =========================================================================

    @Test
    public void doWork_allAcknowledged_returnsSuccess() throws Exception {
        KnowledgeEntry e = pendingEntry();
        db.entryDao().insert(e);

        // Fake API acknowledges the entry.
        SyncApi fakeApi = entries -> new BatchResult(List.of(e.id));

        Result result = buildWorker(fakeApi).doWork();

        assertEquals(Result.success(), result);
        assertTrue("Entry should be marked synced",
                db.entryDao().findById(e.id).isSynced);
    }

    @Test
    public void doWork_success_updatesLastSuccess() throws Exception {
        syncPrefs.setLastSuccess(0L);
        KnowledgeEntry e = pendingEntry();
        db.entryDao().insert(e);

        SyncApi fakeApi = entries -> new BatchResult(List.of(e.id));
        buildWorker(fakeApi).doWork();

        assertTrue("lastSuccess should be updated",
                syncPrefs.getLastSuccess() > 0L);
    }

    @Test
    public void doWork_noPendingEntries_returnsSuccessImmediately() throws Exception {
        // No pending entries — worker should exit cleanly.
        SyncApi fakeApi = entries -> { throw new RuntimeException("Should not be called"); };
        Result result = buildWorker(fakeApi).doWork();
        assertEquals(Result.success(), result);
    }

    // =========================================================================
    // Transient failure → retry()
    // =========================================================================

    @Test
    public void doWork_transientFailure_returnsRetry() throws Exception {
        db.entryDao().insert(pendingEntry());
        SyncApi fakeApi = entries -> BatchResult.transient_();

        Result result = buildWorker(fakeApi).doWork();

        assertEquals(Result.retry(), result);
    }

    @Test
    public void doWork_transientFailure_entryStaysPending() throws Exception {
        KnowledgeEntry e = pendingEntry();
        db.entryDao().insert(e);
        SyncApi fakeApi = entries -> BatchResult.transient_();

        buildWorker(fakeApi).doWork();

        assertFalse(db.entryDao().findById(e.id).isSynced);
        assertNull(db.entryDao().findById(e.id).syncError);
    }

    // =========================================================================
    // Permanent failure
    // =========================================================================

    @Test
    public void doWork_permanentFailure_returnsSuccess_notRetry() throws Exception {
        db.entryDao().insert(pendingEntry());
        SyncApi fakeApi = entries -> BatchResult.permanent("HTTP 400");

        Result result = buildWorker(fakeApi).doWork();

        // Worker returns success (not retry) for permanent errors —
        // the error is shown in the UI instead of retrying forever.
        assertEquals(Result.success(), result);
    }

    @Test
    public void doWork_permanentFailure_recordsSyncError() throws Exception {
        KnowledgeEntry e = pendingEntry();
        db.entryDao().insert(e);
        SyncApi fakeApi = entries -> BatchResult.permanent("HTTP 400");

        buildWorker(fakeApi).doWork();

        assertEquals("HTTP 400", db.entryDao().findById(e.id).syncError);
    }

    // =========================================================================
    // Edit-during-sync stays Pending (localRevision guard)
    // =========================================================================

    @Test
    public void doWork_editDuringSync_entryStaysPending() throws Exception {
        KnowledgeEntry e = pendingEntry();
        e.localRevision = 1L;
        db.entryDao().insert(e);

        // The fake API acknowledges the entry, but we simulate a concurrent
        // edit by bumping the localRevision BEFORE the worker marks it synced.
        SyncApi fakeApi = entries -> {
            // Simulate edit: increment localRevision while HTTP call is "in flight".
            db.entryDao().setPinned(entries.get(0).id, true,
                    System.currentTimeMillis());
            // Worker read localRevision=1, but now it's 2 — the WHERE won't match.
            return new BatchResult(List.of(entries.get(0).id));
        };

        buildWorker(fakeApi).doWork();

        // Entry should still be pending because localRevision changed.
        assertFalse("Entry edited during sync should stay Pending",
                db.entryDao().findById(e.id).isSynced);
    }

    // =========================================================================
    // Tombstone cleanup
    // =========================================================================

    @Test
    public void doWork_acknowledgeTombstone_purgesTombstone() throws Exception {
        KnowledgeEntry dead = pendingEntry();
        dead.deletedAt = System.currentTimeMillis();
        db.entryDao().insert(dead);

        SyncApi fakeApi = entries -> new BatchResult(List.of(dead.id));
        buildWorker(fakeApi).doWork();

        // After purgeAcknowledgedTombstones() the row should be gone.
        assertNull("Tombstone should be purged after sync",
                db.entryDao().findById(dead.id));
    }

    // =========================================================================
    // Clear errors (manual retry)
    // =========================================================================

    @Test
    public void doWork_clearErrors_givesFailedEntriesAFreshAttempt() throws Exception {
        KnowledgeEntry e = pendingEntry();
        e.syncError = "HTTP 400"; // previously failed
        db.entryDao().insert(e);

        // Worker with clearErrors=true should clear the error and re-attempt.
        SyncApi fakeApi = entries -> new BatchResult(List.of(e.id));
        SyncWorker worker = buildWorkerWithClearErrors(fakeApi);
        worker.doWork();

        assertTrue(db.entryDao().findById(e.id).isSynced);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private KnowledgeEntry pendingEntry() {
        KnowledgeEntry e = new KnowledgeEntry();
        e.id            = UUID.randomUUID().toString();
        e.title         = "Test";
        e.category      = "Test";
        e.summary       = "S";
        e.searchText    = "test  s ";
        e.createdAt     = System.currentTimeMillis();
        e.lastUpdated   = System.currentTimeMillis();
        e.localRevision = 1L;
        e.isSynced      = false;
        e.syncError     = null;
        return e;
    }

    private SyncWorker buildWorker(SyncApi fakeApi) {
        // SyncScheduler with a no-op WorkManager context.
        SyncScheduler scheduler = new SyncScheduler(ctx, syncPrefs);
        return TestListenableWorkerBuilder
                .from(ctx, SyncWorker.class)
                .build(params -> new SyncWorker(ctx, params,
                        db.entryDao(), fakeApi, syncPrefs, scheduler));
    }

    private SyncWorker buildWorkerWithClearErrors(SyncApi fakeApi) {
        SyncScheduler scheduler = new SyncScheduler(ctx, syncPrefs);
        androidx.work.Data input = new androidx.work.Data.Builder()
                .putBoolean(SyncWorker.KEY_CLEAR_ERRORS, true)
                .build();
        return TestListenableWorkerBuilder
                .from(ctx, SyncWorker.class)
                .setInputData(input)
                .build(params -> new SyncWorker(ctx, params,
                        db.entryDao(), fakeApi, syncPrefs, scheduler));
    }
}
