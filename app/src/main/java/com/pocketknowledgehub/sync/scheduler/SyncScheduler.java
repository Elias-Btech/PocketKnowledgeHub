package com.pocketknowledgehub.sync.scheduler;

import android.content.Context;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.pocketknowledgehub.sync.api.SyncPreferences;
import com.pocketknowledgehub.sync.worker.SyncWorker;

import java.util.concurrent.TimeUnit;

/**
 * Enqueues and cancels the sync work in WorkManager.
 *
 * Design decisions
 * ----------------
 * OneTimeWorkRequest (not periodic): the worker re-enqueues itself only when
 * there is still pending data, so the device is not woken unnecessarily.
 *
 * Exponential backoff: WorkManager retries automatically on transient failures
 * with a 30-second initial delay that doubles on each attempt.
 *
 * APPEND_OR_REPLACE policy on normal calls: safe to call after every local
 * change without flooding the queue.
 *
 * REPLACE on manual retry: immediately replaces any blocked or failed work so
 * the user gets a fresh run. Also passes clearErrors=true so the worker clears
 * permanent errors before querying the database.
 *
 * When sync is triggered
 * ----------------------
 * scheduleIfEnabled() is called after every local change and on app start.
 * It is a no-op when the user has not enabled demo sync.
 */
public class SyncScheduler {

    /** Unique WorkManager work name — also used as the tag for status queries. */
    public static final String WORK_NAME = "pkh_sync";

    private static final long BACKOFF_SECONDS = 30;

    private final WorkManager    workManager;
    private final SyncPreferences prefs;

    public SyncScheduler(Context context, SyncPreferences prefs) {
        this.workManager = WorkManager.getInstance(context.getApplicationContext());
        this.prefs       = prefs;
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * Enqueues a sync run if demo sync is enabled.
     * Safe to call after every mutation — APPEND_OR_REPLACE will not
     * interrupt a run already in flight.
     */
    public void scheduleIfEnabled() {
        if (!prefs.isDemoSyncEnabled()) return;
        enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE, false);
    }

    /**
     * Enqueues an immediate retry run, replacing any queued or blocked work.
     * Passes clearErrors=true so the worker clears permanent errors first.
     * Always runs regardless of the demo-sync toggle (user clicked Retry).
     */
    public void scheduleRetry() {
        enqueue(ExistingWorkPolicy.REPLACE, true);
    }

    /**
     * Re-enqueues on app start if the user had sync enabled.
     * Uses KEEP so an already-running job is not interrupted.
     */
    public void scheduleOnStart() {
        if (prefs.isDemoSyncEnabled()) {
            enqueue(ExistingWorkPolicy.KEEP, false);
        }
    }

    /** Cancels any pending or enqueued sync work. */
    public void cancel() {
        workManager.cancelUniqueWork(WORK_NAME);
    }

    // -------------------------------------------------------------------------

    private void enqueue(ExistingWorkPolicy policy, boolean clearErrors) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        Data inputData = new Data.Builder()
                .putBoolean(SyncWorker.KEY_CLEAR_ERRORS, clearErrors)
                .build();

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SyncWorker.class)
                .setConstraints(constraints)
                .setInputData(inputData)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,
                        BACKOFF_SECONDS, TimeUnit.SECONDS)
                .addTag(WORK_NAME)
                .build();

        workManager.enqueueUniqueWork(WORK_NAME, policy, request);
    }
}
