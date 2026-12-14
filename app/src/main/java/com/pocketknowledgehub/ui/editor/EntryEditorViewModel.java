package com.pocketknowledgehub.ui.editor;

import android.app.Application;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;

import com.pocketknowledgehub.AppContainer;
import com.pocketknowledgehub.PocketKnowledgeApplication;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.repository.KnowledgeRepository;
import com.pocketknowledgehub.storage.attachment.FileStorageManager;

import java.util.List;

/**
 * ViewModel for EntryEditorActivity.
 *
 * Attachment state is stored in SavedStateHandle so the chosen file name
 * survives rotation without re-copying the file.  The actual file is copied
 * to private storage in importAttachment(); after that only the relative path
 * is kept in memory.
 *
 * Keys stored in SavedStateHandle:
 *   KEY_ATTACH_PATH  — relative path  e.g. "attachments/uuid.pdf"
 *   KEY_ATTACH_NAME  — display name   e.g. "report.pdf"
 *   KEY_ATTACH_MIME  — MIME type      e.g. "application/pdf"
 */
public class EntryEditorViewModel extends AndroidViewModel {

    public static final String EXTRA_ENTRY_ID = "entryId";

    // SavedStateHandle keys for attachment state
    private static final String KEY_ATTACH_PATH = "attachPath";
    private static final String KEY_ATTACH_NAME = "attachName";
    private static final String KEY_ATTACH_MIME = "attachMime";

    private final AppContainer     app;
    private final SavedStateHandle state;

    /** Set once when editing an existing entry — pre-fills the form. */
    public final MutableLiveData<KnowledgeEntry> loaded = new MutableLiveData<>();

    /** true = save ok, false = save failed, null = not started. */
    public final MutableLiveData<Boolean> saveResult = new MutableLiveData<>();

    /**
     * Set while the attachment is being copied to private storage.
     * The editor disables the pick and save buttons while this is true.
     */
    public final MutableLiveData<Boolean> attachBusy = new MutableLiveData<>(false);

    /**
     * One-shot attachment error — set when importAttachment fails.
     * The Activity shows a Toast and then sets this back to null.
     */
    public final MutableLiveData<FileStorageManager.ImportError> attachError =
            new MutableLiveData<>();

    /** Live category names for the AutoCompleteTextView. */
    public final LiveData<List<String>> categoryNames;

    private boolean savingInProgress = false;

    public EntryEditorViewModel(@NonNull Application application,
                                @NonNull SavedStateHandle state) {
        super(application);
        this.app   = ((PocketKnowledgeApplication) application).getContainer();
        this.state = state;
        categoryNames = app.categories.observeNames();
    }

    // -------------------------------------------------------------------------
    // Entry load / save
    // -------------------------------------------------------------------------

    /** Loads an existing entry and posts it to {@link #loaded}. */
    public void loadEntry(String id) {
        app.repository.load(id, loaded::postValue);
    }

    /**
     * Saves the entry.  Attachment fields are injected from SavedStateHandle
     * before calling the repository so the editor form does not need to track them.
     */
    public void save(String id, KnowledgeEntry draft) {
        if (savingInProgress) return;
        savingInProgress = true;

        // Inject attachment state from SavedStateHandle into the draft.
        draft.attachmentPath     = state.get(KEY_ATTACH_PATH);
        draft.attachmentName     = state.get(KEY_ATTACH_NAME);
        draft.attachmentMimeType = state.get(KEY_ATTACH_MIME);

        app.repository.save(id, draft, ok -> {
            savingInProgress = false;
            saveResult.postValue(ok);
        });
    }

    // -------------------------------------------------------------------------
    // Attachment
    // -------------------------------------------------------------------------

    /**
     * Imports the file at {@code uri} into private storage on the background
     * thread.  On success, stores the result in SavedStateHandle.
     * On failure, sets {@link #attachError} so the UI can show a message.
     */
    public void importAttachment(Uri uri) {
        attachBusy.setValue(true);
        app.repository.importAttachment(uri, (info, error) -> {
            attachBusy.setValue(false);
            if (info != null) {
                // Persist in SavedStateHandle so it survives rotation.
                state.set(KEY_ATTACH_PATH, info.relativePath);
                state.set(KEY_ATTACH_NAME, info.displayName);
                state.set(KEY_ATTACH_MIME, info.mimeType);
            } else {
                attachError.setValue(error);
            }
        });
    }

    /** Clears the chosen attachment (user tapped "Remove"). */
    public void clearAttachment() {
        state.set(KEY_ATTACH_PATH, (String) null);
        state.set(KEY_ATTACH_NAME, (String) null);
        state.set(KEY_ATTACH_MIME, (String) null);
    }

    /** Returns the display name of the current attachment, or null if none. */
    public String getAttachmentName() { return state.get(KEY_ATTACH_NAME); }

    /** True when an attachment has been selected. */
    public boolean hasAttachment()    { return state.get(KEY_ATTACH_PATH) != null; }

    /**
     * Pre-loads attachment state from an existing entry that is being edited.
     * Called once after {@link #loadEntry} delivers the entry.
     */
    public void setAttachmentFromEntry(KnowledgeEntry entry) {
        if (entry.attachmentPath != null) {
            state.set(KEY_ATTACH_PATH, entry.attachmentPath);
            state.set(KEY_ATTACH_NAME, entry.attachmentName);
            state.set(KEY_ATTACH_MIME, entry.attachmentMimeType);
        }
    }
}
