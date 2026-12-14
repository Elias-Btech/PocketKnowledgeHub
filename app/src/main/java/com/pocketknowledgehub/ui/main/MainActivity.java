package com.pocketknowledgehub.ui.main;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.pocketknowledgehub.R;
import com.pocketknowledgehub.ui.category.CategoryActivity;
import com.pocketknowledgehub.ui.detail.EntryDetailActivity;
import com.pocketknowledgehub.ui.editor.EntryEditorActivity;
import com.pocketknowledgehub.ui.settings.SettingsActivity;
import com.pocketknowledgehub.ui.sync.SyncStatusActivity;
import com.pocketknowledgehub.utils.formatting.SystemBars;

import java.util.ArrayList;
import java.util.List;

/**
 * Main screen: dashboard + live-search + category filter + sort + entry list.
 *
 * We do NOT call setSupportActionBar() here. MaterialToolbar manages its own
 * menu via inflateMenu() + setOnMenuItemClickListener(), which is the correct
 * pattern when using a NoActionBar theme. Calling setSupportActionBar() would
 * hand menu ownership to the AppCompat ActionBar lifecycle, which clears the
 * toolbar's own menu items after onCreateOptionsMenu() runs — causing the ⋮
 * button to appear briefly then vanish.
 */
public class MainActivity extends AppCompatActivity
        implements KnowledgeAdapter.Listener {

    private KnowledgeViewModel viewModel;
    private View                rootView;

    private boolean filterSpinnerReady = false;
    private boolean sortSpinnerReady   = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        rootView = findViewById(R.id.root);
        SystemBars.applyInsets(rootView);

        viewModel = new ViewModelProvider(this).get(KnowledgeViewModel.class);

        // ---- Toolbar --------------------------------------------------------
        // Use MaterialToolbar directly — do NOT call setSupportActionBar().
        // The menu is owned by the toolbar itself, not by the AppCompat
        // ActionBar framework.
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.inflateMenu(R.menu.menu_main);
        toolbar.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_categories) {
                startActivity(new Intent(this, CategoryActivity.class));
                return true;
            }
            if (id == R.id.action_settings) {
                startActivity(new Intent(this, SettingsActivity.class));
                return true;
            }
            if (id == R.id.action_sync) {
                startActivity(new Intent(this, SyncStatusActivity.class));
                return true;
            }
            return false;
        });

        // ---- Dashboard ------------------------------------------------------
        TextView tvStats  = findViewById(R.id.stats);
        TextView tvRecent = findViewById(R.id.recent);

        viewModel.stats.observe(this, s -> {
            if (s == null) return;
            tvStats.setText(getString(R.string.stats,
                    s.total, s.categories, s.pinned, s.pending));
        });

        viewModel.recentTitles.observe(this, titles -> {
            if (titles == null || titles.isEmpty()) {
                tvRecent.setVisibility(View.GONE);
                return;
            }
            tvRecent.setVisibility(View.VISIBLE);
            tvRecent.setText(getString(R.string.recent,
                    TextUtils.join(", ", titles)));
        });

        // ---- Search bar -----------------------------------------------------
        EditText search = findViewById(R.id.search);
        search.setText(viewModel.getQuery());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int i, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int i, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                viewModel.setQuery(s.toString());
            }
        });

        // ---- Category filter Spinner ----------------------------------------
        Spinner filterSpinner = findViewById(R.id.filterSpinner);
        viewModel.categoryNames.observe(this, names -> {
            List<String> items = new ArrayList<>();
            items.add(getString(R.string.all_categories));
            if (names != null) items.addAll(names);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(
                    this, android.R.layout.simple_spinner_item, items);
            adapter.setDropDownViewResource(
                    android.R.layout.simple_spinner_dropdown_item);
            filterSpinnerReady = false;
            filterSpinner.setAdapter(adapter);
            String sel = viewModel.getCategory();
            int pos = (sel != null) ? Math.max(0, items.indexOf(sel)) : 0;
            filterSpinner.setSelection(pos, false);
            filterSpinnerReady = true;
        });

        filterSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v,
                                                 int pos, long id) {
                if (!filterSpinnerReady) return;
                viewModel.setCategory(
                        pos == 0 ? null : (String) p.getItemAtPosition(pos));
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        // ---- Sort Spinner ---------------------------------------------------
        Spinner sortSpinner = findViewById(R.id.sortSpinner);
        ArrayAdapter<CharSequence> sortAdapter = ArrayAdapter.createFromResource(
                this, R.array.sort_options, android.R.layout.simple_spinner_item);
        sortAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);
        sortSpinnerReady = false;
        sortSpinner.setAdapter(sortAdapter);
        sortSpinner.setSelection(viewModel.getSort(), false);
        sortSpinnerReady = true;

        sortSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v,
                                                 int pos, long id) {
                if (!sortSpinnerReady) return;
                viewModel.setSort(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        // ---- RecyclerView ---------------------------------------------------
        KnowledgeAdapter adapter = new KnowledgeAdapter(this);
        RecyclerView list = findViewById(R.id.list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);

        TextView emptyText = findViewById(R.id.emptyText);
        viewModel.entries.observe(this, entries -> {
            adapter.submitList(entries);
            boolean empty = entries == null || entries.isEmpty();
            emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (empty) {
                boolean filtering = !viewModel.getQuery().isEmpty()
                        || viewModel.getCategory() != null;
                emptyText.setText(filtering
                        ? R.string.no_results
                        : R.string.empty_entries);
            }
        });

        // ---- Swipe-to-delete ------------------------------------------------
        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT) {
            @Override public boolean onMove(@NonNull RecyclerView rv,
                    @NonNull RecyclerView.ViewHolder a,
                    @NonNull RecyclerView.ViewHolder b) { return false; }
            @Override public void onSwiped(@NonNull RecyclerView.ViewHolder vh,
                                           int dir) {
                int pos = vh.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION) return;
                viewModel.delete(adapter.getCurrentList().get(pos).id);
                showUndoSnackbar();
            }
        }).attachToRecyclerView(list);

        // Restore the Snackbar after rotation if an undo is still pending.
        viewModel.pendingUndoId.observe(this, id -> {
            if (id != null) showUndoSnackbar();
        });

        // ---- FAB ------------------------------------------------------------
        ExtendedFloatingActionButton fab = findViewById(R.id.fab);
        fab.setOnClickListener(v -> openEditor(null));
    }

    // -------------------------------------------------------------------------
    // KnowledgeAdapter.Listener
    // -------------------------------------------------------------------------

    @Override public void onEntryClick(String id) {
        Intent i = new Intent(this, EntryDetailActivity.class);
        i.putExtra(EntryDetailActivity.EXTRA_ENTRY_ID, id);
        startActivity(i);
    }

    @Override public void onReviewClick(String id) {
        viewModel.markReviewed(id);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void openEditor(String id) {
        Intent i = new Intent(this, EntryEditorActivity.class);
        if (id != null) i.putExtra(EntryEditorActivity.EXTRA_ENTRY_ID, id);
        startActivity(i);
    }

    private void showUndoSnackbar() {
        Snackbar.make(rootView, R.string.deleted, Snackbar.LENGTH_LONG)
                .setAction(R.string.undo, v -> viewModel.undoDelete())
                .addCallback(new Snackbar.Callback() {
                    @Override public void onDismissed(Snackbar bar, int event) {
                        if (event != DISMISS_EVENT_ACTION) viewModel.clearUndo();
                    }
                }).show();
    }
}
