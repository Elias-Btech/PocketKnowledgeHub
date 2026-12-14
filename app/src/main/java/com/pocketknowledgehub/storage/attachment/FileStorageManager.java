package com.pocketknowledgehub.storage.attachment;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Manages private attachment files stored under getFilesDir()/attachments/.
 *
 * Design decisions
 * ----------------
 * Storage location: getFilesDir() (app-private internal storage).  No
 * READ_EXTERNAL_STORAGE permission needed.  Files are served to other apps
 * via FileProvider, which grants one-time read-only access per URI.
 *
 * File names: random UUID + extension, so original file names are never
 * exposed to other processes and collisions are practically impossible.
 *
 * Size limit: counted byte-by-byte while copying (not trusting the ContentResolver
 * size hint) so a provider that lies about its size cannot fill the disk.
 *
 * Path-traversal defence: resolve() canonicalises the path and checks that the
 * result is still inside the attachments directory before returning the File.
 *
 * MIME allow-list: only PDF, JPEG, PNG, WebP and plain text are accepted.
 * The check uses the ContentResolver MIME type, not the file extension.
 *
 * Cleanup: cleanUpOrphans() is called once per app start from AppContainer.
 * It deletes files that are neither referenced by any live entry nor within the
 * 24-hour undo window (so the file is still available if the user undoes a delete).
 *
 * All public methods MUST be called on a background thread (AppExecutors.diskIO).
 */
public class FileStorageManager {

    // ---- Constants ----------------------------------------------------------

    /** Maximum attachment size in bytes (10 MB). */
    public static final long MAX_BYTES = 10L * 1024 * 1024;

    /**
     * Files deleted within this window are kept on disk so the user can still
     * view them if they undo the deletion.  24 hours matches Snackbar Undo and
     * the nightly sync cycle.
     */
    public static final long UNDO_GRACE_MS = 24L * 60 * 60 * 1000;

    /** Sub-directory inside getFilesDir() where attachments are stored. */
    static final String ATTACH_DIR = "attachments";

    /** MIME types accepted by the attachment picker. */
    private static final Set<String> ALLOWED_MIME_TYPES = new HashSet<>(Arrays.asList(
            "application/pdf",
            "image/jpeg",
            "image/png",
            "image/webp",
            "text/plain"
    ));

    // ---- Fields -------------------------------------------------------------

    private final Context appContext;

    public FileStorageManager(Context context) {
        // Always store the application context — never an Activity.
        this.appContext = context.getApplicationContext();
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Returns the MIME types array suitable for passing to
     * ActivityResultContracts.OpenDocument so the system picker shows only
     * allowed file types.
     */
    public static String[] allowedMimeTypes() {
        return ALLOWED_MIME_TYPES.toArray(new String[0]);
    }

    /**
     * Result of a successful importFile() call.
     * All three fields are needed to populate the entry's attachment columns.
     */
    public static class AttachmentInfo {
        /** Relative path from getFilesDir(): "attachments/<uuid>.<ext>" */
        public final String relativePath;
        /** Display name shown in the UI (original file name from the picker). */
        public final String displayName;
        /** MIME type as reported by the ContentResolver. */
        public final String mimeType;

        AttachmentInfo(String relativePath, String displayName, String mimeType) {
            this.relativePath = relativePath;
            this.displayName  = displayName;
            this.mimeType     = mimeType;
        }
    }

    /** Reasons an import can fail. */
    public enum ImportError { TYPE_NOT_ALLOWED, TOO_LARGE, IO_ERROR }

    /**
     * Copies the file at {@code uri} into the private attachments directory.
     *
     * Uses try-with-resources for both streams so they are closed even if an
     * exception is thrown mid-copy.  The partial file is deleted on failure so
     * it cannot accumulate as disk garbage.
     *
     * @param uri  URI returned by the system document picker (SAF)
     * @return     AttachmentInfo on success
     * @throws     AttachmentImportException with the reason on any failure
     */
    public AttachmentInfo importFile(Uri uri) throws AttachmentImportException {
        ContentResolver cr = appContext.getContentResolver();

        // ---- MIME type check ------------------------------------------------
        String mimeType = cr.getType(uri);
        if (mimeType == null || !ALLOWED_MIME_TYPES.contains(mimeType)) {
            throw new AttachmentImportException(ImportError.TYPE_NOT_ALLOWED,
                    "MIME type not allowed: " + mimeType);
        }

        // ---- Determine file extension from MIME type -----------------------
        String ext = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(mimeType);
        if (ext == null) ext = "bin";

        // ---- Ensure the attachments directory exists -----------------------
        File dir = attachDir();
        if (!dir.exists() && !dir.mkdirs()) {
            throw new AttachmentImportException(ImportError.IO_ERROR,
                    "Could not create attachments directory");
        }

        // ---- Copy with size limit ------------------------------------------
        String fileName     = UUID.randomUUID().toString() + "." + ext;
        File   destFile     = new File(dir, fileName);
        boolean copySucceeded = false;

        try {
            try (InputStream  in  = cr.openInputStream(uri);
                 OutputStream out = new FileOutputStream(destFile)) {

                if (in == null) {
                    throw new AttachmentImportException(ImportError.IO_ERROR,
                            "ContentResolver returned null InputStream");
                }
                copyWithLimit(in, out, MAX_BYTES);
            }
            copySucceeded = true;
        } catch (AttachmentImportException e) {
            throw e;
        } catch (IOException e) {
            throw new AttachmentImportException(ImportError.IO_ERROR, e.getMessage());
        } finally {
            // Always delete a partial file if the copy did not complete.
            if (!copySucceeded && destFile.exists()) {
                destFile.delete();
            }
        }

        // ---- Query the original display name --------------------------------
        String displayName = queryDisplayName(cr, uri, fileName);

        return new AttachmentInfo(
                ATTACH_DIR + "/" + fileName,
                displayName,
                mimeType);
    }

    /**
     * Resolves a relative attachment path to an absolute File and verifies
     * it is inside the attachments directory (path-traversal defence).
     *
     * @param relativePath  value stored in KnowledgeEntry.attachmentPath
     * @return  the File if it exists and is inside the directory, else null
     */
    public File resolve(String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) return null;
        try {
            File dir  = attachDir().getCanonicalFile();
            File file = new File(appContext.getFilesDir(), relativePath)
                            .getCanonicalFile();
            // The canonical path of the file must start with the canonical
            // path of the directory (plus the system separator) to be safe.
            if (!file.getPath().startsWith(dir.getPath() + File.separator)) {
                return null; // path-traversal attempt — reject silently
            }
            return file.exists() ? file : null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Deletes attachment files that are no longer referenced by any entry AND
     * are older than the undo grace window.
     *
     * Called once per app start from AppContainer so the user is never
     * surprised by missing files during the undo window.
     *
     * @param referencedPaths  relative paths still referenced by live entries
     *                         (from KnowledgeEntryDao.referencedAttachmentPaths)
     */
    public void cleanUpOrphans(List<String> referencedPaths) {
        File dir = attachDir();
        File[] files = dir.listFiles();
        if (files == null) return;

        Set<String> kept = new HashSet<>(referencedPaths);
        long cutoff = System.currentTimeMillis() - UNDO_GRACE_MS;

        for (File f : files) {
            String rel = ATTACH_DIR + "/" + f.getName();
            if (!kept.contains(rel) && f.lastModified() < cutoff) {
                f.delete();
            }
        }
    }

    // =========================================================================
    // Package-private helpers (accessible from tests)
    // =========================================================================

    /**
     * Copies bytes from {@code in} to {@code out}, throwing
     * {@link AttachmentImportException}(TOO_LARGE) the moment the total
     * exceeds {@code maxBytes}.
     *
     * Counting bytes as they arrive means the limit is enforced even if the
     * ContentResolver reports a wrong size in advance.
     */
    static void copyWithLimit(InputStream in, OutputStream out, long maxBytes)
            throws IOException, AttachmentImportException {
        byte[] buf   = new byte[8192];
        long   total = 0;
        int    n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new AttachmentImportException(ImportError.TOO_LARGE,
                        "File exceeds " + maxBytes + " bytes");
            }
            out.write(buf, 0, n);
        }
    }

    // =========================================================================
    // Private helpers
    // =========================================================================

    private File attachDir() {
        return new File(appContext.getFilesDir(), ATTACH_DIR);
    }

    private static String queryDisplayName(ContentResolver cr, Uri uri,
                                            String fallback) {
        try (Cursor c = cr.query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.isEmpty()) return name;
            }
        } catch (Exception ignored) { }
        return fallback;
    }

    // =========================================================================
    // Exception type
    // =========================================================================

    /**
     * Thrown by {@link #importFile} when the attachment cannot be imported.
     * Carries a typed reason so the UI can show a specific error message.
     */
    public static class AttachmentImportException extends Exception {
        public final ImportError reason;
        AttachmentImportException(ImportError reason, String message) {
            super(message);
            this.reason = reason;
        }
    }
}
