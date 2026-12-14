package com.pocketknowledgehub.ui.main;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;
import androidx.lifecycle.Transformations;

import com.pocketknowledgehub.AppContainer;
import com.pocketknowledgehub.PocketKnowledgeApplication;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.model.DashboardStats;

import java.util.List;

/**
 * ViewModel for MainActivity.
 *
 * All filter state (query, category, sort) is stored in SavedStateHandle so
 * it survives both rotation and process death.
 *
 * Live search pattern:
 *   filterTrigger is bumped whenever any filter changes.
 *   entries is derived via switchMap — Room cancels the old query and starts
 *   a new one each time filterTrigger emits.
 */
public class KnowledgeViewModel extends AndroidViewModel {

    private static final String KEY_QUERY    = "query";
    private static final String KEY_CATEGORY = "category";
    private static final String KEY_SORT     = "sort";
    private static final String KEY_UNDO_ID  = "undoId";

    private final AppContainer     app;
    private final SavedStateHandle state;

    private final MutableLiveData<Integer> filterTrigger = new MutableLiveData<>(0);

    /** Live filtered + sorted entry list. */
    public final LiveData<List<KnowledgeEntry>> entries;

    /** Dashboard aggregate counts (total/categories/pinned/pending). */
    public final LiveData<DashboardStats> stats;

    /** Up to 3 recent entry titles for the dashboard bar. */
    public final LiveData<List<String>> recentTitles;

    /** Live category name list for the filter spinner. */
    public final LiveData<List<String>> categoryNames;

    /** Non-null while a deletion is awaiting Undo. */
    public final LiveData<String> pendingUndoId;

    public KnowledgeViewModel(@NonNull Application application,
                              @NonNull SavedStateHandle state) {
        super(application);
        this.app   = ((PocketKnowledgeApplication) application).getContainer();
        this.state = state;

        entries = Transformations.switchMap(filterTrigger, ignored ->
                this.app.repository.search(getQuery(), getCategory(), getSort()));

        stats         = this.app.repository.stats();
        recentTitles  = this.app.repository.recentTitles();
        categoryNames = this.app.categories.observeNames();
        pendingUndoId = state.getLiveData(KEY_UNDO_ID);
    }

    // -------------------------------------------------------------------------
    // Filter state
    // -------------------------------------------------------------------------

    public String getQuery() {
        String q = state.get(KEY_QUERY);
        return q == null ? "" : q;
    }

    public void setQuery(String q) {
        state.set(KEY_QUERY, q == null ? "" : q);
        bumpFilter();
    }

    /** null = show all categories. */
    public String getCategory() { return state.get(KEY_CATEGORY); }

    public void setCategory(String c) {
        state.set(KEY_CATEGORY, c);
        bumpFilter();
    }

    public int getSort() {
        Integer s = state.get(KEY_SORT);
        return s == null ? 0 : s;
    }

    public void setSort(int s) {
        state.set(KEY_SORT, s);
        bumpFilter();
    }

    private void bumpFilter() {
        Integer v = filterTrigger.getValue();
        filterTrigger.setValue(v == null ? 1 : v + 1);
    }

    // -------------------------------------------------------------------------
    // Entry actions
    // -------------------------------------------------------------------------

    public void delete(String id) {
        app.repository.delete(id);
        state.set(KEY_UNDO_ID, id);
    }

    public void undoDelete() {
        String id = state.get(KEY_UNDO_ID);
        if (id != null) {
            app.repository.restore(id);
            state.set(KEY_UNDO_ID, (String) null);
        }
    }

    public void clearUndo() {
        state.set(KEY_UNDO_ID, (String) null);
    }

    public void markReviewed(String id) { app.repository.markReviewed(id); }

    public void setPinned(String id, boolean pinned) {
        app.repository.setPinned(id, pinned);
    }
}
