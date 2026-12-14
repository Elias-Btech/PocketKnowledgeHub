package com.pocketknowledgehub.ui.settings;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ProgressBar;
import android.widget.Switch;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

import com.pocketknowledgehub.R;
import com.pocketknowledgehub.ui.sync.SyncStatusActivity;
import com.pocketknowledgehub.utils.formatting.SystemBars;

/**
 * Settings screen: import / export + demo sync toggle.
 *
 * Import / Export
 * ---------------
 * Four SAF buttons: Export JSON, Export CSV, Import JSON, Import CSV.
 * No READ_EXTERNAL_STORAGE permission needed — SAF grants temporary access
 * to exactly the file the user selected.
 *
 * Demo sync toggle
 * ----------------
 * The Switch persists the choice in SyncPreferences and immediately
 * schedules or cancels the WorkManager sync job.
 * A yellow warning banner makes it clear this is a demo-only service.
 */
public class SettingsActivity extends AppCompatActivity {

    private SettingsViewModel viewModel;

    // ---- SAF launchers (must be registered before onCreate) -----------------

    private final ActivityResultLauncher<String> createJsonLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("application/json"),
                    uri -> { if (uri != null) viewModel.exportJson(uri); });

    private final ActivityResultLauncher<String> createCsvLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("text/csv"),
                    uri -> { if (uri != null) viewModel.exportCsv(uri); });

    private final ActivityResultLauncher<String[]> openJsonLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.OpenDocument(),
                    uri -> { if (uri != null) viewModel.importJson(uri); });

    private final ActivityResultLauncher<String[]> openCsvLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.OpenDocument(),
                    uri -> { if (uri != null) viewModel.importCsv(uri); });

    // -------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        SystemBars.applyInsets(findViewById(R.id.root));

        viewModel = new ViewModelProvider(this).get(SettingsViewModel.class);

        Button      btnExportJson = findViewById(R.id.exportJson);
        Button      btnExportCsv  = findViewById(R.id.exportCsv);
        Button      btnImportJson = findViewById(R.id.importJson);
        Button      btnImportCsv  = findViewById(R.id.importCsv);
        ProgressBar progress      = findViewById(R.id.progress);

        // ---- Export / Import ------------------------------------------------
        btnExportJson.setOnClickListener(v ->
                createJsonLauncher.launch("knowledge_export.json"));
        btnExportCsv.setOnClickListener(v ->
                createCsvLauncher.launch("knowledge_export.csv"));
        btnImportJson.setOnClickListener(v ->
                openJsonLauncher.launch(new String[]{"application/json", "*/*"}));
        btnImportCsv.setOnClickListener(v ->
                openCsvLauncher.launch(new String[]{
                        "text/csv", "text/comma-separated-values", "*/*"}));

        // ---- Busy state -----------------------------------------------------
        viewModel.busy.observe(this, busy -> {
            progress.setVisibility(busy ? View.VISIBLE : View.GONE);
            btnExportJson.setEnabled(!busy);
            btnExportCsv.setEnabled(!busy);
            btnImportJson.setEnabled(!busy);
            btnImportCsv.setEnabled(!busy);
        });

        // ---- Export result --------------------------------------------------
        viewModel.exportResult.observe(this, ok -> {
            if (ok == null) return;
            viewModel.exportResult.setValue(null);
            new AlertDialog.Builder(this)
                    .setMessage(ok ? R.string.export_ok : R.string.export_failed)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        });

        // ---- Import result --------------------------------------------------
        viewModel.importResult.observe(this, result -> {
            if (result == null) return;
            viewModel.importResult.setValue(null);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.import_complete)
                    .setMessage(getString(R.string.import_summary,
                            result.total, result.inserted,
                            result.updated, result.skipped, result.failed))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        });

        // ---- Sync toggle ----------------------------------------------------
        Switch syncToggle = findViewById(R.id.syncToggle);

        // Set initial position from ViewModel without triggering the listener.
        viewModel.syncEnabled.observe(this, enabled -> {
            if (syncToggle.isChecked() != enabled) syncToggle.setChecked(enabled);
        });

        syncToggle.setOnCheckedChangeListener(
                (CompoundButton btn, boolean checked) ->
                        viewModel.setSyncEnabled(checked));

        // ---- View sync status button ----------------------------------------
        Button btnViewSync = findViewById(R.id.viewSyncStatus);
        btnViewSync.setEnabled(true);
        btnViewSync.setOnClickListener(v ->
                startActivity(new Intent(this, SyncStatusActivity.class)));
    }
}
