package com.pocketknowledgehub.ui.category;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.pocketknowledgehub.PocketKnowledgeApplication;
import com.pocketknowledgehub.data.repository.CategoryRepository;

import java.util.List;

/**
 * ViewModel for CategoryActivity.
 *
 * Exposes:
 *   names       — live alphabetical list of category names
 *   errorEvent  — one-shot "name already taken" signal for the UI
 */
public class CategoryViewModel extends AndroidViewModel {

    private final CategoryRepository repo;

    /** Live alphabetical list — drives the RecyclerView. */
    public final LiveData<List<String>> names;

    /**
     * Set to true when add/rename fails because the name is already taken.
     * The Activity observes this, shows a Toast, then sets it back to null
     * so it is not re-fired on rotation.
     */
    public final MutableLiveData<Boolean> errorEvent = new MutableLiveData<>();

    public CategoryViewModel(@NonNull Application application) {
        super(application);
        repo  = ((PocketKnowledgeApplication) application).getContainer().categories;
        names = repo.observeNames();
    }

    /**
     * Creates a new category.
     * If the name already exists the error event fires.
     */
    public void add(String name) {
        if (name == null || name.trim().isEmpty()) {
            errorEvent.setValue(true);
            return;
        }
        repo.add(name.trim(), ok -> {
            if (!ok) errorEvent.setValue(true);
        });
    }

    /**
     * Renames an existing category.
     * Fires the error event if the new name is already taken.
     */
    public void rename(String oldName, String newName) {
        if (newName == null || newName.trim().isEmpty()) {
            errorEvent.setValue(true);
            return;
        }
        repo.rename(oldName, newName.trim(), ok -> {
            if (!ok) errorEvent.setValue(true);
        });
    }

    /**
     * Deletes a category after moving all its entries to Uncategorized.
     * "Uncategorized" itself cannot be deleted (CategoryActivity checks first).
     */
    public void delete(String name) {
        repo.delete(name);
    }
}
