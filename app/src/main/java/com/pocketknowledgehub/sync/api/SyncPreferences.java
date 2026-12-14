package com.pocketknowledgehub.sync.api;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Thin wrapper around SharedPreferences for all sync-related settings.
 *
 * Always uses the application context so there is no Activity/Context leak.
 * All keys are private; callers use the typed getters and setters.
 *
 * Keys
 * ----
 *   demo_sync_enabled  — boolean, default false
 *   last_attempt       — long epoch-ms, 0 = never run
 *   last_success       — long epoch-ms, 0 = never succeeded
 *   last_error         — String, "" = no error
 */
public class SyncPreferences {

    private static final String PREFS          = "pkh_sync";
    private static final String KEY_ENABLED    = "demo_sync_enabled";
    private static final String KEY_ATTEMPT    = "last_attempt";
    private static final String KEY_SUCCESS    = "last_success";
    private static final String KEY_ERROR      = "last_error";

    private final SharedPreferences prefs;

    public SyncPreferences(Context context) {
        prefs = context.getApplicationContext()
                       .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- demo sync toggle ---------------------------------------------------

    /** Whether the user has enabled the demo sync to httpbin.org. Default false. */
    public boolean isDemoSyncEnabled() {
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    public void setDemoSyncEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    // ---- timestamps ---------------------------------------------------------

    public long getLastAttempt() { return prefs.getLong(KEY_ATTEMPT, 0L); }
    public void setLastAttempt(long ms) {
        prefs.edit().putLong(KEY_ATTEMPT, ms).apply();
    }

    public long getLastSuccess() { return prefs.getLong(KEY_SUCCESS, 0L); }
    public void setLastSuccess(long ms) {
        prefs.edit().putLong(KEY_SUCCESS, ms).apply();
    }

    // ---- last error summary -------------------------------------------------

    /** Short human-readable description of the last sync problem. "" = none. */
    public String getLastError() {
        return prefs.getString(KEY_ERROR, "");
    }

    public void setLastError(String error) {
        prefs.edit().putString(KEY_ERROR, error == null ? "" : error).apply();
    }

    public void clearLastError() {
        prefs.edit().remove(KEY_ERROR).apply();
    }
}
