package com.pocketknowledgehub.ui.main;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.pocketknowledgehub.R;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;

import java.text.DateFormat;
import java.util.Date;

/**
 * RecyclerView adapter for the entry list.
 *
 * DiffUtil ensures only changed cards are redrawn:
 *   same item  — ids match
 *   same content — localRevision, isSynced, syncError all match
 *
 * Title decorations (Batch 5):
 *   "[pin] "  prefix when isPinned = true
 *   " [clip]" suffix when an attachment is present
 *
 * Sync badge on the meta line:
 *   "Synced" / "Pending" / "Sync error"
 */
public class KnowledgeAdapter
        extends ListAdapter<KnowledgeEntry, KnowledgeAdapter.EntryHolder> {

    public interface Listener {
        void onEntryClick(String id);
        void onReviewClick(String id);
    }

    private final Listener listener;

    public KnowledgeAdapter(@NonNull Listener listener) {
        super(DIFF);
        this.listener = listener;
    }

    private static final DiffUtil.ItemCallback<KnowledgeEntry> DIFF =
            new DiffUtil.ItemCallback<KnowledgeEntry>() {
        @Override
        public boolean areItemsTheSame(@NonNull KnowledgeEntry a,
                                       @NonNull KnowledgeEntry b) {
            return a.id.equals(b.id);
        }
        @Override
        public boolean areContentsTheSame(@NonNull KnowledgeEntry a,
                                          @NonNull KnowledgeEntry b) {
            return a.localRevision == b.localRevision
                    && a.isSynced   == b.isSynced
                    && nullSafeEquals(a.syncError, b.syncError);
        }
        private boolean nullSafeEquals(String x, String y) {
            if (x == null && y == null) return true;
            if (x == null || y == null) return false;
            return x.equals(y);
        }
    };

    @NonNull
    @Override
    public EntryHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_entry, parent, false);
        return new EntryHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull EntryHolder h, int position) {
        KnowledgeEntry e   = getItem(position);
        Context        ctx = h.itemView.getContext();

        // ---- Title with pin prefix and attachment suffix -------------------
        String title = e.title == null ? "" : e.title;
        if (e.isPinned)              title = ctx.getString(R.string.pinned_prefix)    + title;
        if (e.attachmentPath != null) title = title + ctx.getString(R.string.attachment_suffix);
        h.title.setText(title);

        // ---- Summary -------------------------------------------------------
        h.summary.setText(e.summary);

        // ---- Meta line -----------------------------------------------------
        String syncBadge = e.syncError != null
                ? ctx.getString(R.string.sync_error_badge)
                : (e.isSynced ? ctx.getString(R.string.synced)
                              : ctx.getString(R.string.pending));

        String date = DateFormat.getDateInstance(DateFormat.SHORT)
                .format(new Date(e.lastUpdated));
        String tags = (e.tags == null || e.tags.isEmpty()) ? "—" : e.tags;

        h.meta.setText(ctx.getString(R.string.entry_meta,
                e.category, tags, e.reviewCount, date, syncBadge));

        // ---- Click listeners -----------------------------------------------
        h.itemView.setOnClickListener(v -> listener.onEntryClick(e.id));
        h.review.setOnClickListener(v -> listener.onReviewClick(e.id));
    }

    static class EntryHolder extends RecyclerView.ViewHolder {
        final TextView title, summary, meta;
        final Button   review;
        EntryHolder(@NonNull View v) {
            super(v);
            title   = v.findViewById(R.id.title);
            summary = v.findViewById(R.id.summary);
            meta    = v.findViewById(R.id.meta);
            review  = v.findViewById(R.id.review);
        }
    }
}
