package com.pocketknowledgehub.ui.sync;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.pocketknowledgehub.AppContainer;
import com.pocketknowledgehub.PocketKnowledgeApplication;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.sync.scheduler.SyncScheduler;

import java.util.List;

/**
 * ViewModel for SyncStatusActivity.
 *
 * Exposes:
 *   pendingEntries  — live list of entries waiting to be uploaded
 *   failedEntries   — live list of entries with a permanent sync error
 *   workInfos       — WorkManager state for the PKH sync tag
 *
 * Actions:
 *   retryNow()  — clears all sync errors and schedules an immediate run
 */
public class SyncStatusViewModel extends AndroidViewModel {

    private final AppContainer app;

    public final LiveData<List<KnowledgeEntry>> pendingEntries;
    public final LiveData<List<KnowledgeEntry>> failedEntries;
    public final LiveData<List<WorkInfo>>        workInfos;

    public SyncStatusViewModel(@NonNull Application application) {
        super(application);
        app = ((PocketKnowledgeApplication) application).getContainer();

        pendingEntries = app.repository.observePending();
        failedEntries  = app.repository.observeFailed();
        workInfos      = WorkManager.getInstance(application)
                .getWorkInfosByTagLiveData(SyncScheduler.WORK_NAME);
    }

    /** Schedules an immediate retry; replaces any blocked/failed work. */
    public void retryNow() {
        app.syncScheduler.scheduleRetry();
    }

    // Timestamps from SyncPreferences for the status screen.
    public long   getLastAttempt() { return app.syncPreferences.getLastAttempt(); }
    public long   getLastSuccess() { return app.syncPreferences.getLastSuccess(); }
    public String getLastError()   { return app.syncPreferences.getLastError();   }
}
