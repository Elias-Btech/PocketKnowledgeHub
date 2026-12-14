package com.pocketknowledgehub;

import android.app.Application;

/**
 * Custom Application subclass — the entry point for the whole process.
 *
 * We build AppContainer here so every component shares the same
 * repository/executor/database instances without passing them through Intents.
 */
public class PocketKnowledgeApplication extends Application {

    private AppContainer container;

    @Override
    public void onCreate() {
        super.onCreate();
        container = new AppContainer(this);
        // If sync was enabled before the process was killed, re-queue any
        // pending work. KEEP policy means we don't interrupt a run already
        // in flight.
        container.syncScheduler.scheduleOnStart();
    }

    public AppContainer getContainer() { return container; }
}
