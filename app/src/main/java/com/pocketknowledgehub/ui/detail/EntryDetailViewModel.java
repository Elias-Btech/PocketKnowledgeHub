package com.pocketknowledgehub.ui.detail;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.SavedStateHandle;

import com.pocketknowledgehub.PocketKnowledgeApplication;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.repository.KnowledgeRepository;

import java.io.File;
import java.util.function.Consumer;

/**
 * ViewModel for EntryDetailActivity.
 *
 * Observes a single entry live so the detail screen automatically reflects
 * any change made elsewhere (e.g. pin toggled, review incremented from the list).
 *
 * The entry id is received through SavedStateHandle so it survives rotation
 * and process death without re-reading the Intent.
 */
public class EntryDetailViewModel extends AndroidViewModel {

    public static final String EXTRA_ENTRY_ID = "entryId";

    private final KnowledgeRepository repo;

    /** Live entry — the Activity observes this to populate all views. */
    public final LiveData<KnowledgeEntry> entry;

    public EntryDetailViewModel(@NonNull Application application,
                                @NonNull SavedStateHandle state) {
        super(application);
        repo  = ((PocketKnowledgeApplication) application)
                    .getContainer().repository;
        String id = state.get(EXTRA_ENTRY_ID);
        entry = repo.observeEntry(id);
    }

    /** Increments reviewCount atomically. */
    public void markReviewed(String id) { repo.markReviewed(id); }

    /** Toggles the pin flag. */
    public void setPinned(String id, boolean pinned) { repo.setPinned(id, pinned); }

    /** Soft-deletes the entry; the Activity calls finish() immediately after. */
    public void delete(String id) { repo.delete(id); }

    /**
     * Resolves a stored relative path to a File on the background thread and
     * delivers the result on the main thread.
     * Returns null if the file does not exist or is outside the attachments dir.
     */
    public void resolveAttachment(String relativePath, Consumer<File> callback) {
        repo.resolveAttachment(relativePath, callback);
    }
}
