package com.pocketknowledgehub.sync.worker;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.pocketknowledgehub.AppContainer;
import com.pocketknowledgehub.PocketKnowledgeApplication;
import com.pocketknowledgehub.data.dao.KnowledgeEntryDao;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.sync.api.HttpBinSyncApi;
import com.pocketknowledgehub.sync.api.SyncApi;
import com.pocketknowledgehub.sync.api.SyncApi.BatchResult;
import com.pocketknowledgehub.sync.api.SyncPreferences;
import com.pocketknowledgehub.sync.scheduler.SyncScheduler;

import java.util.List;

/**
 * WorkManager Worker that pushes pending entries to httpbin.org/post.
 *
 * What counts as "pending"
 * ------------------------
 * Rows where isSynced = 0 AND syncError IS NULL, including tombstones
 * (deletedAt != null) so the server learns about deletions.
 *
 * Batch size
 * ----------
 * Up to 20 entries per HTTP POST. Smaller batches make progress even on
 * slow connections and avoid server request-size limits.
 *
 * Idempotency guard
 * -----------------
 * After a successful push we run:
 *   UPDATE … WHERE id = ? AND localRevision = ?
 * If the entry was edited while the HTTP call was in flight, its
 * localRevision will have increased. The WHERE clause won't match, so the
 * entry stays Pending and is re-uploaded with its new content next run.
 *
 * Retry vs. success
 * -----------------
 * Result.retry() is returned only when the ENTIRE batch failed for a
 * transient reason. WorkManager's exponential backoff re-runs the worker.
 * If even one entry was acknowledged we return success() and schedule
 * another immediate run so the remaining entries upload without waiting.
 *
 * Tombstone cleanup
 * -----------------
 * After a tombstone is marked synced it is physically deleted —
 * purgeAcknowledgedTombstones() — because the server already knows about
 * the deletion and we no longer need to tell it again.
 */
public class SyncWorker extends Worker {

    /** WorkManager tag — used for status queries in SyncStatusViewModel. */
    public static final String TAG = SyncScheduler.WORK_NAME;

    /** Maximum entries per batch POST. */
    public static final int BATCH_SIZE = 20;

    /**
     * Input data key: when true, clear all syncErrors before querying
     * (used by the manual Retry button).
     */
    public static final String KEY_CLEAR_ERRORS = "clearErrors";

    private final KnowledgeEntryDao dao;
    private final SyncApi           api;
    private final SyncPreferences   syncPrefs;
    private final SyncScheduler     scheduler;

    /** Production constructor used by WorkManager. */
    public SyncWorker(@NonNull Context context,
                      @NonNull WorkerParameters params) {
        super(context, params);
        AppContainer app =
                ((PocketKnowledgeApplication) context.getApplicationContext())
                        .getContainer();
        this.dao       = app.database.entryDao();
        this.syncPrefs = app.syncPreferences;
        this.scheduler = app.syncScheduler;
        this.api       = new HttpBinSyncApi();
    }

    /**
     * Test constructor — lets tests inject a fake SyncApi and DAO without
     * touching the network or starting a real WorkManager.
     */
    public SyncWorker(@NonNull Context context,
                      @NonNull WorkerParameters params,
                      KnowledgeEntryDao dao,
                      SyncApi api,
                      SyncPreferences syncPrefs,
                      SyncScheduler scheduler) {
        super(context, params);
        this.dao       = dao;
        this.api       = api;
        this.syncPrefs = syncPrefs;
        this.scheduler = scheduler;
    }

    @NonNull
    @Override
    public Result doWork() {
        syncPrefs.setLastAttempt(System.currentTimeMillis());

        // Manual retry sends KEY_CLEAR_ERRORS=true so permanently-failed
        // entries get a fresh attempt.
        if (getInputData().getBoolean(KEY_CLEAR_ERRORS, false)) {
            dao.clearAllSyncErrors();
        }

        List<KnowledgeEntry> pending = dao.pendingForSync(BATCH_SIZE);
        if (pending.isEmpty()) {
            syncPrefs.setLastSuccess(System.currentTimeMillis());
            syncPrefs.clearLastError();
            return Result.success();
        }

        BatchResult result = api.push(pending);

        if (result.transientFailure) {
            syncPrefs.setLastError("Network failure — will retry");
            return Result.retry();
        }

        if (result.permanentError != null) {
            // Record the error on each entry so the UI can show what went wrong.
            for (KnowledgeEntry e : pending) {
                dao.setSyncError(e.id, result.permanentError);
            }
            syncPrefs.setLastError(result.permanentError);
            return Result.success(); // don't retry; show error in UI
        }

        // Mark each acknowledged entry synced, guarded by localRevision.
        for (KnowledgeEntry e : pending) {
            if (result.acknowledgedIds.contains(e.id)) {
                dao.markSyncedIfRevisionMatches(e.id, e.localRevision);
            }
            // Entries not in the echo stay Pending and retry next run.
        }

        // Physically remove tombstones the server has confirmed.
        dao.purgeAcknowledgedTombstones();

        // If more pending work remains and we made progress, queue next batch.
        if (!dao.pendingForSync(1).isEmpty()
                && !result.acknowledgedIds.isEmpty()) {
            scheduler.scheduleIfEnabled();
        }

        syncPrefs.setLastSuccess(System.currentTimeMillis());
        syncPrefs.clearLastError();
        return Result.success();
    }
}
