package com.pocketknowledgehub.ui.detail;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.lifecycle.ViewModelProvider;

import com.pocketknowledgehub.R;
import com.pocketknowledgehub.ui.editor.EntryEditorActivity;
import com.pocketknowledgehub.utils.formatting.SystemBars;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;

/**
 * Read-only detail screen for a single entry.
 *
 * Batch 5 additions:
 *   • Shows the attachment name when one is present
 *   • "Open attachment" button uses FileProvider to serve the private file
 *     to the system viewer without exposing the real file path
 *
 * FileProvider authority "${applicationId}.files" must match the value
 * declared in AndroidManifest.xml and res/xml/file_paths.xml.
 */
public class EntryDetailActivity extends AppCompatActivity {

    public static final String EXTRA_ENTRY_ID = "entryId";

    private EntryDetailViewModel viewModel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);
        SystemBars.applyInsets(findViewById(R.id.root));

        viewModel = new ViewModelProvider(this).get(EntryDetailViewModel.class);

        TextView tvTitle       = findViewById(R.id.title);
        TextView tvBody        = findViewById(R.id.body);
        TextView tvAttachName  = findViewById(R.id.attachmentName);
        Button   btnOpen       = findViewById(R.id.open);
        Button   btnEdit       = findViewById(R.id.edit);
        Button   btnReview     = findViewById(R.id.review);
        Button   btnPin        = findViewById(R.id.pin);
        Button   btnDelete     = findViewById(R.id.delete);

        viewModel.entry.observe(this, entry -> {
            if (entry == null) { finish(); return; }

            // ---- Title -------------------------------------------------------
            tvTitle.setText(entry.title);

            // ---- Body (all fields as formatted text) -------------------------
            DateFormat df = DateFormat.getDateTimeInstance(
                    DateFormat.MEDIUM, DateFormat.SHORT);
            String syncStatus;
            if (entry.syncError != null) {
                syncStatus = getString(R.string.sync_error_detail, entry.syncError);
            } else if (entry.isSynced) {
                syncStatus = getString(R.string.synced);
            } else {
                syncStatus = getString(R.string.pending);
            }
            tvBody.setText(getString(R.string.details,
                    entry.category,
                    entry.tags == null ? "" : entry.tags,
                    entry.summary,
                    entry.detailedNotes == null ? "" : entry.detailedNotes,
                    entry.reviewCount,
                    df.format(new Date(entry.createdAt)),
                    df.format(new Date(entry.lastUpdated)),
                    syncStatus));

            // ---- Attachment --------------------------------------------------
            if (entry.attachmentPath != null) {
                tvAttachName.setVisibility(View.VISIBLE);
                tvAttachName.setText(
                        getString(R.string.attachment_label, entry.attachmentName));
                btnOpen.setVisibility(View.VISIBLE);
                btnOpen.setOnClickListener(v ->
                        openAttachment(entry.attachmentPath, entry.attachmentMimeType));
            } else {
                tvAttachName.setVisibility(View.GONE);
                btnOpen.setVisibility(View.GONE);
            }

            // ---- Edit --------------------------------------------------------
            btnEdit.setOnClickListener(v -> {
                Intent i = new Intent(this, EntryEditorActivity.class);
                i.putExtra(EntryEditorActivity.EXTRA_ENTRY_ID, entry.id);
                startActivity(i);
            });

            // ---- Mark reviewed ----------------------------------------------
            btnReview.setOnClickListener(v -> viewModel.markReviewed(entry.id));

            // ---- Pin / Unpin -----------------------------------------------
            btnPin.setText(entry.isPinned ? R.string.unpin : R.string.pin);
            btnPin.setOnClickListener(v ->
                    viewModel.setPinned(entry.id, !entry.isPinned));

            // ---- Delete (confirmed) ----------------------------------------
            btnDelete.setOnClickListener(v ->
                    new AlertDialog.Builder(this)
                            .setMessage(R.string.confirm_delete)
                            .setPositiveButton(R.string.delete, (d, w) -> {
                                viewModel.delete(entry.id);
                                finish();
                            })
                            .setNegativeButton(R.string.cancel, null)
                            .show());
        });
    }

    // -------------------------------------------------------------------------

    /**
     * Opens an attachment file via FileProvider.
     *
     * FileProvider converts the private file path into a content:// URI that
     * grants the receiving app temporary read-only access.  The real path is
     * never exposed to the viewing app.
     *
     * If no app on the device can handle the MIME type, a Toast is shown
     * instead of letting an ActivityNotFoundException crash the app.
     */
    private void openAttachment(String relativePath, String mimeType) {
        viewModel.resolveAttachment(relativePath, file -> {
            if (file == null) {
                Toast.makeText(this, R.string.attach_missing, Toast.LENGTH_LONG).show();
                return;
            }
            Uri contentUri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".files",   // authority from Manifest
                    file);
            Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(contentUri, mimeType)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(intent);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.attach_no_viewer, Toast.LENGTH_LONG).show();
            }
        });
    }
}
