package com.pocketknowledgehub.utils.executors;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App-wide thread management.
 *
 * Why a single-thread executor for disk I/O?
 * ------------------------------------------
 * Room blocks if you query on the main thread, and concurrent writes to SQLite
 * cause contention. A single background thread keeps all database and file
 * operations sequential, which is correct for a local-first app of this size.
 *
 * Lifecycle
 * ---------
 * AppExecutors lives inside AppContainer, which lives inside the Application.
 * The executor therefore runs for the entire process lifetime — it is never
 * shut down in production. The shutdown() method exists only so instrumented
 * tests can drain the queue and clean up between test cases.
 *
 * Usage pattern in repositories:
 *
 *   executors.diskIO().execute(() -> {
 *       // do Room / file work here
 *       SomeResult r = db.entryDao().findById(id);
 *       executors.mainThread(() -> callback.accept(r));
 *   });
 */
public class AppExecutors {

    /** Single background thread for all database and file I/O. */
    private final ExecutorService diskIO = Executors.newSingleThreadExecutor();

    /** Handler bound to the main (UI) thread Looper. */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /**
     * Returns the single-thread executor used for all disk / database work.
     * Never run network calls here — use a separate thread or OkHttp's own
     * dispatcher (which manages its own thread pool).
     */
    public ExecutorService diskIO() {
        return diskIO;
    }

    /**
     * Posts a Runnable to the Android main thread.
     * Use this to deliver repository results back to LiveData or callbacks
     * that are observed by the UI.
     */
    public void mainThread(Runnable task) {
        mainHandler.post(task);
    }

    /**
     * Shuts down the background executor.
     * Call only in tests (after the last instrumented test case finishes)
     * to avoid thread leaks between test runs.
     */
    public void shutdown() {
        diskIO.shutdown();
    }
}
