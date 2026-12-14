package com.pocketknowledgehub.ui.sync;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.work.WorkInfo;

import com.pocketknowledgehub.R;
import com.pocketknowledgehub.utils.formatting.SystemBars;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/**
 * Sync status screen.
 *
 * Shows:
 *   • Pending count  — entries waiting to be uploaded
 *   • Failed count   — entries permanently rejected by the server
 *   • Last attempt   — timestamp of the most recent sync run
 *   • Last success   — timestamp of the last run that completed cleanly
 *   • WorkManager state label (Idle / Enqueued / Running / Succeeded / …)
 *   • Retry button   — clears all errors and queues an immediate run
 *   • List of failed entries with their error messages
 */
public class SyncStatusActivity extends AppCompatActivity {

    private SyncStatusViewModel viewModel;
    private DateFormat          df;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sync_status);
        SystemBars.applyInsets(findViewById(R.id.root));

        viewModel = new ViewModelProvider(this).get(SyncStatusViewModel.class);
        df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);

        TextView     tvPending    = findViewById(R.id.pendingCount);
        TextView     tvFailed     = findViewById(R.id.failedCount);
        TextView     tvAttempt    = findViewById(R.id.lastAttempt);
        TextView     tvSuccess    = findViewById(R.id.lastSuccess);
        TextView     tvStatus     = findViewById(R.id.workerStatus);
        Button       btnRetry     = findViewById(R.id.retryButton);
        RecyclerView failedList   = findViewById(R.id.failedList);

        SyncAdapter adapter = new SyncAdapter();
        failedList.setLayoutManager(new LinearLayoutManager(this));
        failedList.setAdapter(adapter);

        // ---- Pending count --------------------------------------------------
        viewModel.pendingEntries.observe(this, entries ->
                tvPending.setText(getString(R.string.sync_pending_count,
                        entries == null ? 0 : entries.size())));

        // ---- Failed entries -------------------------------------------------
        viewModel.failedEntries.observe(this, entries -> {
            int count = entries == null ? 0 : entries.size();
            tvFailed.setText(getString(R.string.sync_failed_count, count));
            adapter.submitList(entries);
            failedList.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
            btnRetry.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        });

        // ---- WorkManager state + timestamps ---------------------------------
        viewModel.workInfos.observe(this, infos -> {
            tvStatus.setText(summarise(infos));
            updateTimestamps(tvAttempt, tvSuccess);
        });

        // ---- Retry button ---------------------------------------------------
        btnRetry.setOnClickListener(v -> viewModel.retryNow());
    }

    // -------------------------------------------------------------------------

    private void updateTimestamps(TextView tvAttempt, TextView tvSuccess) {
        long attempt = viewModel.getLastAttempt();
        long success = viewModel.getLastSuccess();

        tvAttempt.setText(attempt == 0
                ? getString(R.string.sync_never)
                : getString(R.string.sync_last_attempt,
                            df.format(new Date(attempt))));

        tvSuccess.setText(success == 0
                ? getString(R.string.sync_never)
                : getString(R.string.sync_last_success,
                            df.format(new Date(success))));
    }

    private String summarise(List<WorkInfo> infos) {
        if (infos == null || infos.isEmpty()) return getString(R.string.sync_state_idle);
        switch (infos.get(0).getState()) {
            case RUNNING:   return getString(R.string.sync_state_running);
            case ENQUEUED:  return getString(R.string.sync_state_enqueued);
            case SUCCEEDED: return getString(R.string.sync_state_succeeded);
            case FAILED:    return getString(R.string.sync_state_failed);
            case BLOCKED:   return getString(R.string.sync_state_blocked);
            case CANCELLED: return getString(R.string.sync_state_cancelled);
            default:        return getString(R.string.sync_state_idle);
        }
    }
}
