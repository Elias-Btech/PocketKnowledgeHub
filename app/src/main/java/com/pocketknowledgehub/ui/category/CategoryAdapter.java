package com.pocketknowledgehub.ui.category;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

/**
 * RecyclerView adapter for the category list.
 *
 * Each row shows the category name. Tapping the row opens the rename/delete
 * dialog in CategoryActivity via the Listener callback.
 */
public class CategoryAdapter
        extends ListAdapter<String, CategoryAdapter.CategoryHolder> {

    /** Called when the user taps a category row. */
    public interface Listener {
        void onCategoryClick(String name);
    }

    private final Listener listener;

    public CategoryAdapter(@NonNull Listener listener) {
        super(DIFF);
        this.listener = listener;
    }

    private static final DiffUtil.ItemCallback<String> DIFF =
            new DiffUtil.ItemCallback<String>() {
        @Override
        public boolean areItemsTheSame(@NonNull String a, @NonNull String b) {
            return a.equalsIgnoreCase(b);
        }
        @Override
        public boolean areContentsTheSame(@NonNull String a, @NonNull String b) {
            return a.equals(b);
        }
    };

    @NonNull
    @Override
    public CategoryHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        // Use the built-in simple_list_item_1 layout — one TextView per row.
        View v = LayoutInflater.from(parent.getContext())
                .inflate(android.R.layout.simple_list_item_1, parent, false);
        return new CategoryHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull CategoryHolder h, int position) {
        String name = getItem(position);
        h.text.setText(name);
        h.itemView.setOnClickListener(v -> listener.onCategoryClick(name));
    }

    static class CategoryHolder extends RecyclerView.ViewHolder {
        final TextView text;
        CategoryHolder(@NonNull View v) {
            super(v);
            text = v.findViewById(android.R.id.text1);
        }
    }
}
