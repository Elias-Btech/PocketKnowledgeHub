package com.pocketknowledgehub;

import android.content.Context;

import com.pocketknowledgehub.data.database.AppDatabase;
import com.pocketknowledgehub.data.repository.CategoryRepository;
import com.pocketknowledgehub.data.repository.KnowledgeRepository;
import com.pocketknowledgehub.data.repository.TransferRepository;
import com.pocketknowledgehub.storage.attachment.FileStorageManager;
import com.pocketknowledgehub.sync.api.SyncPreferences;
import com.pocketknowledgehub.sync.scheduler.SyncScheduler;
import com.pocketknowledgehub.utils.executors.AppExecutors;

/**
 * Manual dependency-injection container.
 *
 * Created once in PocketKnowledgeApplication.onCreate().
 * Every ViewModel and Worker obtains dependencies via:
 *   ((PocketKnowledgeApplication) getApplication()).getContainer()
 *
 * Fields added per batch:
 *   Batch 3 — executors, database, repository, categories
 *   Batch 5 — fileStorage
 *   Batch 6 — transfers
 *   Batch 7 — syncPreferences, syncScheduler
 */
public class AppContainer {

    public final AppExecutors        executors;
    public final AppDatabase         database;
    public final KnowledgeRepository repository;
    public final CategoryRepository  categories;
    public final FileStorageManager  fileStorage;
    public final TransferRepository  transfers;
    public final SyncPreferences     syncPreferences;   // Batch 7
    public final SyncScheduler       syncScheduler;     // Batch 7

    public AppContainer(Context appContext) {
        executors       = new AppExecutors();
        database        = AppDatabase.getInstance(appContext);
        fileStorage     = new FileStorageManager(appContext);
        repository      = new KnowledgeRepository(database, executors, fileStorage);
        categories      = new CategoryRepository(database, executors);
        transfers       = new TransferRepository(
                                database, executors,
                                appContext.getContentResolver());
        syncPreferences = new SyncPreferences(appContext);
        syncScheduler   = new SyncScheduler(appContext, syncPreferences);

        // Delete orphaned attachment files once per app start.
        repository.cleanUpAttachments();
    }
}
