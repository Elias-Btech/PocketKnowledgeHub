package com.pocketknowledgehub.ui.category;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.pocketknowledgehub.R;
import com.pocketknowledgehub.data.entity.Category;
import com.pocketknowledgehub.utils.formatting.SystemBars;

/**
 * Category management screen.
 *
 * Shows a live list of all categories.
 * Tapping a row opens a dialog to rename or delete it.
 * "Add category" button opens a dialog to create a new one.
 *
 * "Uncategorized" is protected — the user can see it in the list but
 * cannot rename or delete it.
 */
public class CategoryActivity extends AppCompatActivity
        implements CategoryAdapter.Listener {

    private CategoryViewModel viewModel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_category);
        SystemBars.applyInsets(findViewById(R.id.root));

        viewModel = new ViewModelProvider(this).get(CategoryViewModel.class);

        // ---- RecyclerView ---------------------------------------------------
        CategoryAdapter adapter = new CategoryAdapter(this);
        RecyclerView list = findViewById(R.id.list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);

        viewModel.names.observe(this, adapter::submitList);

        // ---- Error event (name already taken) --------------------------------
        viewModel.errorEvent.observe(this, error -> {
            if (error == null || !error) return;
            Toast.makeText(this, R.string.name_taken, Toast.LENGTH_SHORT).show();
            viewModel.errorEvent.setValue(null); // consume so rotation doesn't re-fire
        });

        // ---- Add button ------------------------------------------------------
        findViewById(R.id.add).setOnClickListener(v -> showAddDialog());
    }

    // -------------------------------------------------------------------------
    // CategoryAdapter.Listener
    // -------------------------------------------------------------------------

    @Override
    public void onCategoryClick(String name) {
        if (Category.UNCATEGORIZED.equalsIgnoreCase(name)) {
            // "Uncategorized" is seeded and cannot be changed.
            Toast.makeText(this, R.string.protected_category, Toast.LENGTH_SHORT).show();
            return;
        }
        showEditDialog(name);
    }

    // -------------------------------------------------------------------------
    // Dialogs
    // -------------------------------------------------------------------------

    /** Dialog to create a new category. */
    private void showAddDialog() {
        EditText input = buildNameInput(null);
        new AlertDialog.Builder(this)
                .setTitle(R.string.add_category)
                .setView(input)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String name = input.getText().toString().trim();
                    viewModel.add(name);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Dialog to rename or delete an existing category. */
    private void showEditDialog(String current) {
        EditText input = buildNameInput(current);
        new AlertDialog.Builder(this)
                .setTitle(current)
                .setView(input)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String newName = input.getText().toString().trim();
                    if (!newName.equalsIgnoreCase(current)) {
                        viewModel.rename(current, newName);
                    }
                })
                .setNeutralButton(R.string.delete, (d, w) ->
                        confirmDelete(current))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Confirmation before deleting (entries move to Uncategorized). */
    private void confirmDelete(String name) {
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_category, name))
                .setPositiveButton(R.string.delete, (d, w) ->
                        viewModel.delete(name))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /**
     * Builds an EditText pre-filled with the current name (or empty for add).
     * We set the hint to the category_name string.
     */
    private EditText buildNameInput(String prefill) {
        EditText et = new EditText(this);
        et.setHint(R.string.category_name);
        et.setSingleLine(true);
        if (prefill != null) {
            et.setText(prefill);
            et.selectAll();
        }
        int pad = getResources().getDimensionPixelSize(R.dimen.space_medium);
        et.setPadding(pad, pad, pad, pad);
        return et;
    }
}
