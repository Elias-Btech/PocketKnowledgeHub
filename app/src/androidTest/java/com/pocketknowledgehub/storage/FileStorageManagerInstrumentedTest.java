package com.pocketknowledgehub.storage;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.pocketknowledgehub.storage.attachment.FileStorageManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.Collections;

import static org.junit.Assert.*;

/**
 * Instrumented tests for FileStorageManager that require a real Context.
 *
 * Run with: ./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4.class)
public class FileStorageManagerInstrumentedTest {

    private FileStorageManager manager;
    private Context            ctx;

    @Before
    public void setUp() {
        ctx     = ApplicationProvider.getApplicationContext();
        manager = new FileStorageManager(ctx);
    }

    // =========================================================================
    // Path-traversal defence
    // =========================================================================

    @Test
    public void resolve_pathTraversal_returnsNull() {
        // A relative path that escapes the attachments directory must be rejected.
        File result = manager.resolve("attachments/../../../etc/passwd");
        assertNull("Path traversal must return null", result);
    }

    @Test
    public void resolve_nullPath_returnsNull() {
        assertNull(manager.resolve(null));
    }

    @Test
    public void resolve_emptyPath_returnsNull() {
        assertNull(manager.resolve(""));
    }

    @Test
    public void resolve_nonExistentFile_returnsNull() {
        // A well-formed path that is inside the directory but does not exist.
        File result = manager.resolve("attachments/does-not-exist.pdf");
        assertNull("Non-existent file should return null", result);
    }

    // =========================================================================
    // Orphan cleanup
    // =========================================================================

    @Test
    public void cleanUpOrphans_deletesUnreferencedOldFile() throws Exception {
        // Create a file in the attachments directory manually.
        File dir = new File(ctx.getFilesDir(), "attachments");
        dir.mkdirs();
        File orphan = new File(dir, "orphan.pdf");
        orphan.createNewFile();

        // Set its last-modified time to well before the grace window.
        long twoHoursAgo = System.currentTimeMillis()
                - FileStorageManager.UNDO_GRACE_MS - 60_000L;
        orphan.setLastModified(twoHoursAgo);

        // No entry references this file.
        manager.cleanUpOrphans(Collections.emptyList());

        assertFalse("Orphaned file should be deleted", orphan.exists());
    }

    @Test
    public void cleanUpOrphans_keepReferencedFile() throws Exception {
        File dir = new File(ctx.getFilesDir(), "attachments");
        dir.mkdirs();
        File referenced = new File(dir, "referenced.pdf");
        referenced.createNewFile();

        long twoHoursAgo = System.currentTimeMillis()
                - FileStorageManager.UNDO_GRACE_MS - 60_000L;
        referenced.setLastModified(twoHoursAgo);

        // This file is referenced by an entry.
        manager.cleanUpOrphans(
                java.util.List.of("attachments/referenced.pdf"));

        assertTrue("Referenced file should be kept", referenced.exists());
        referenced.delete(); // cleanup after test
    }

    @Test
    public void cleanUpOrphans_keepRecentUnreferencedFile() throws Exception {
        // A new file (within the grace window) must NOT be deleted even if
        // no entry references it — the user might still Undo a deletion.
        File dir = new File(ctx.getFilesDir(), "attachments");
        dir.mkdirs();
        File recent = new File(dir, "recent.pdf");
        recent.createNewFile();
        // last-modified defaults to now — well within the grace window.

        manager.cleanUpOrphans(Collections.emptyList());

        assertTrue("Recent file should be kept during grace window", recent.exists());
        recent.delete(); // cleanup after test
    }
}
