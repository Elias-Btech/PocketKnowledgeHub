package com.pocketknowledgehub.ui.settings;

import android.app.Application;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import com.pocketknowledgehub.AppContainer;
import com.pocketknowledgehub.PocketKnowledgeApplication;
import com.pocketknowledgehub.data.model.ImportResult;

/**
 * ViewModel for SettingsActivity.
 *
 * Manages import/export operations and the demo sync toggle.
 */
public class SettingsViewModel extends AndroidViewModel {

    private final AppContainer app;

    /** True while an export or import is running on the background thread. */
    public final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);

    /** Set to true/false when an export completes; null = not yet attempted. */
    public final MutableLiveData<Boolean> exportResult = new MutableLiveData<>();

    /** Set to an ImportResult when an import completes; null = not yet attempted. */
    public final MutableLiveData<ImportResult> importResult = new MutableLiveData<>();

    /**
     * Current state of the sync toggle — initialised from SyncPreferences
     * so the Switch shows the correct position when the screen opens.
     */
    public final MutableLiveData<Boolean> syncEnabled;

    public SettingsViewModel(@NonNull Application application) {
        super(application);
        app = ((PocketKnowledgeApplication) application).getContainer();
        syncEnabled = new MutableLiveData<>(app.syncPreferences.isDemoSyncEnabled());
    }

    // ---- Export -------------------------------------------------------------

    public void exportJson(Uri uri) {
        busy.setValue(true);
        app.transfers.exportJson(uri, ok -> { busy.postValue(false); exportResult.postValue(ok); });
    }

    public void exportCsv(Uri uri) {
        busy.setValue(true);
        app.transfers.exportCsv(uri, ok -> { busy.postValue(false); exportResult.postValue(ok); });
    }

    // ---- Import -------------------------------------------------------------

    public void importJson(Uri uri) {
        busy.setValue(true);
        app.transfers.importJson(uri, r -> { busy.postValue(false); importResult.postValue(r); });
    }

    public void importCsv(Uri uri) {
        busy.setValue(true);
        app.transfers.importCsv(uri, r -> { busy.postValue(false); importResult.postValue(r); });
    }

    // ---- Sync toggle --------------------------------------------------------

    /**
     * Called when the user flips the Switch.
     * Persists the preference, then schedules or cancels sync work.
     */
    public void setSyncEnabled(boolean enabled) {
        app.syncPreferences.setDemoSyncEnabled(enabled);
        if (enabled) {
            app.syncScheduler.scheduleIfEnabled();
        } else {
            app.syncScheduler.cancel();
        }
        syncEnabled.setValue(enabled);
    }
}
