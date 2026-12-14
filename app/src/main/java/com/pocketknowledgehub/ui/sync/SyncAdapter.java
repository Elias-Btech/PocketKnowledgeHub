package com.pocketknowledgehub.ui.sync;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.pocketknowledgehub.data.entity.KnowledgeEntry;

/**
 * RecyclerView adapter that shows entries with a permanent sync error.
 *
 * Each row displays:
 *   line 1 — entry title
 *   line 2 — the syncError message recorded by SyncWorker
 */
public class SyncAdapter
        extends ListAdapter<KnowledgeEntry, SyncAdapter.SyncHolder> {

    public SyncAdapter() {
        super(new DiffUtil.ItemCallback<KnowledgeEntry>() {
            @Override public boolean areItemsTheSame(
                    @NonNull KnowledgeEntry a, @NonNull KnowledgeEntry b) {
                return a.id.equals(b.id);
            }
            @Override public boolean areContentsTheSame(
                    @NonNull KnowledgeEntry a, @NonNull KnowledgeEntry b) {
                // Rebind if the error message changed.
                String ea = a.syncError == null ? "" : a.syncError;
                String eb = b.syncError == null ? "" : b.syncError;
                return ea.equals(eb) && a.localRevision == b.localRevision;
            }
        });
    }

    @NonNull @Override
    public SyncHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        // Use Android's built-in two-line list item — no custom layout needed.
        View v = LayoutInflater.from(parent.getContext())
                .inflate(android.R.layout.simple_list_item_2, parent, false);
        return new SyncHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull SyncHolder h, int pos) {
        KnowledgeEntry e = getItem(pos);
        h.text1.setText(e.title);
        h.text2.setText(e.syncError != null ? e.syncError : "");
    }

    static class SyncHolder extends RecyclerView.ViewHolder {
        final TextView text1, text2;
        SyncHolder(@NonNull View v) {
            super(v);
            text1 = v.findViewById(android.R.id.text1);
            text2 = v.findViewById(android.R.id.text2);
        }
    }
}
