package com.pocketknowledgehub.ui.editor;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

import com.pocketknowledgehub.R;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.storage.attachment.FileStorageManager;
import com.pocketknowledgehub.utils.formatting.SystemBars;
import com.pocketknowledgehub.utils.validation.ValidationUtils;

/**
 * Create / edit entry screen.
 *
 * Batch 5 additions:
 *   • SAF OpenDocument launcher to pick an attachment
 *   • Progress bar while the file is being copied to private storage
 *   • Attachment name label + Remove button
 *   • Attachment fields passed into the draft before saving
 *
 * The SAF launcher is registered via registerForActivityResult() in the
 * field initialiser — this must happen before onCreate() so it survives
 * the Activity being recreated by the system before the first resume.
 *
 * No READ_EXTERNAL_STORAGE permission is needed; SAF grants temporary
 * read access to exactly the file the user selected.
 */
public class EntryEditorActivity extends AppCompatActivity {

    public static final String EXTRA_ENTRY_ID = "entryId";

    private EntryEditorViewModel viewModel;

    // Form views
    private EditText             etTitle, etTags, etSummary, etNotes;
    private AutoCompleteTextView etCategory;
    private CheckBox             cbPinned;
    private TextView             tvAttachName;
    private Button               btnAttach, btnRemove, btnSave;
    private ProgressBar          progress;

    private boolean formFilled = false;

    // SAF document picker — returns a URI or null if the user cancelled.
    private final ActivityResultLauncher<String[]> pickFileLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.OpenDocument(),
                    uri -> {
                        if (uri != null) viewModel.importAttachment(uri);
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);
        SystemBars.applyInsets(findViewById(R.id.root));

        viewModel = new ViewModelProvider(this).get(EntryEditorViewModel.class);

        // ---- Bind views -----------------------------------------------------
        etTitle      = findViewById(R.id.title);
        etCategory   = findViewById(R.id.category);
        etTags       = findViewById(R.id.tags);
        etSummary    = findViewById(R.id.summary);
        etNotes      = findViewById(R.id.notes);
        cbPinned     = findViewById(R.id.pinned);
        tvAttachName = findViewById(R.id.attachmentName);
        progress     = findViewById(R.id.progress);
        btnAttach    = findViewById(R.id.attach);
        btnRemove    = findViewById(R.id.remove);
        btnSave      = findViewById(R.id.save);
        Button btnCancel = findViewById(R.id.cancel);

        // Show all attachment views now that Batch 5 is active.
        tvAttachName.setVisibility(View.VISIBLE);
        btnAttach.setVisibility(View.VISIBLE);

        // ---- Category autocomplete ------------------------------------------
        viewModel.categoryNames.observe(this, names -> {
            if (names == null) return;
            etCategory.setAdapter(new ArrayAdapter<>(
                    this,
                    android.R.layout.simple_dropdown_item_1line,
                    names));
        });

        // ---- Load existing entry (edit mode) --------------------------------
        String entryId = getIntent().getStringExtra(EXTRA_ENTRY_ID);
        if (entryId != null && savedInstanceState == null) {
            viewModel.loadEntry(entryId);
        }

        viewModel.loaded.observe(this, entry -> {
            if (entry == null || formFilled) return;
            formFilled = true;
            etTitle.setText(entry.title);
            etCategory.setText(entry.category);
            etTags.setText(entry.tags);
            etSummary.setText(entry.summary);
            etNotes.setText(entry.detailedNotes);
            cbPinned.setChecked(entry.isPinned);
            // Restore attachment state from the existing entry into SavedStateHandle.
            viewModel.setAttachmentFromEntry(entry);
        });

        // ---- Attachment name label ------------------------------------------
        // Refresh whenever the ViewModel's SavedStateHandle changes.
        // We observe attachBusy as a proxy because it always fires after
        // importAttachment() finishes (success or error), and we also need to
        // show the name immediately after loading an existing entry.
        viewModel.attachBusy.observe(this, busy -> updateAttachmentLabel());
        viewModel.loaded.observe(this, entry -> updateAttachmentLabel());

        // ---- Attachment busy (progress bar + button disabling) --------------
        viewModel.attachBusy.observe(this, busy -> {
            progress.setVisibility(busy ? View.VISIBLE : View.GONE);
            btnAttach.setEnabled(!busy);
            btnSave.setEnabled(!busy);
        });

        // ---- Attachment error -----------------------------------------------
        viewModel.attachError.observe(this, error -> {
            if (error == null) return;
            int msgRes;
            switch (error) {
                case TYPE_NOT_ALLOWED: msgRes = R.string.attach_error_type;    break;
                case TOO_LARGE:        msgRes = R.string.attach_error_size;    break;
                default:               msgRes = R.string.attach_error_generic; break;
            }
            Toast.makeText(this, msgRes, Toast.LENGTH_LONG).show();
            viewModel.attachError.setValue(null); // consume
        });

        // ---- Pick file button -----------------------------------------------
        btnAttach.setOnClickListener(v ->
                pickFileLauncher.launch(FileStorageManager.allowedMimeTypes()));

        // ---- Remove attachment button ---------------------------------------
        btnRemove.setOnClickListener(v -> {
            viewModel.clearAttachment();
            updateAttachmentLabel();
        });

        // ---- Save -----------------------------------------------------------
        btnSave.setOnClickListener(v -> attemptSave(entryId));

        // ---- Cancel ---------------------------------------------------------
        btnCancel.setOnClickListener(v -> finish());

        // ---- Save result ----------------------------------------------------
        viewModel.saveResult.observe(this, ok -> {
            if (ok == null) return;
            if (ok) finish();
            else Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
        });
    }

    // -------------------------------------------------------------------------

    private void attemptSave(String entryId) {
        String title    = etTitle.getText().toString();
        String category = etCategory.getText().toString();
        String summary  = etSummary.getText().toString();
        String notes    = etNotes.getText().toString();

        ValidationUtils.Result result =
                ValidationUtils.validate(title, category, summary, notes);

        switch (result) {
            case TITLE_EMPTY:
                etTitle.setError(getString(R.string.required));
                etTitle.requestFocus();
                return;
            case CATEGORY_EMPTY:
                etCategory.setError(getString(R.string.required));
                etCategory.requestFocus();
                return;
            case SUMMARY_EMPTY:
                etSummary.setError(getString(R.string.required));
                etSummary.requestFocus();
                return;
            case NOTES_TOO_LONG:
                etNotes.setError(getString(R.string.too_long));
                etNotes.requestFocus();
                return;
            default:
                break;
        }

        KnowledgeEntry draft = new KnowledgeEntry();
        draft.title         = title;
        draft.category      = category;
        draft.tags          = etTags.getText().toString();
        draft.summary       = summary;
        draft.detailedNotes = notes;
        draft.isPinned      = cbPinned.isChecked();
        // Attachment fields are injected by the ViewModel from SavedStateHandle.

        viewModel.save(entryId, draft);
    }

    /** Refreshes the attachment label and Remove button visibility. */
    private void updateAttachmentLabel() {
        String name = viewModel.getAttachmentName();
        if (name != null) {
            tvAttachName.setText(getString(R.string.attachment_label, name));
            btnRemove.setVisibility(View.VISIBLE);
        } else {
            tvAttachName.setText(R.string.no_attachment);
            btnRemove.setVisibility(View.GONE);
        }
    }
}
