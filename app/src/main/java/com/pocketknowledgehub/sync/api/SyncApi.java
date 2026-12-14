package com.pocketknowledgehub.sync.api;

import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import java.util.Collections;
import java.util.List;

/**
 * Abstraction over the remote sync endpoint.
 *
 * Keeping this as an interface lets tests supply a fake implementation
 * without touching the network. The only production implementation is
 * {@link HttpBinSyncApi}.
 */
public interface SyncApi {

    /**
     * Pushes a batch of entries to the server.
     *
     * @param entries  up to 20 entries; text fields only, never attachment paths
     * @return         result describing which ids were acknowledged
     */
    BatchResult push(List<KnowledgeEntry> entries);

    // -------------------------------------------------------------------------

    /**
     * Outcome of one batch push.
     *
     * Failure is split into two categories so the worker can decide whether
     * to retry:
     *   Transient  — network error, 408, 429, 5xx → worker returns retry()
     *   Permanent  — other 4xx, bad echo response → worker records syncError
     */
    final class BatchResult {

        /** Entry ids the server confirmed it received. */
        public final List<String> acknowledgedIds;

        /** True when the whole batch failed for a transient reason. */
        public final boolean transientFailure;

        /** Short description of a permanent server error; null on success. */
        public final String permanentError;

        /** Success constructor. */
        public BatchResult(List<String> acknowledgedIds) {
            this.acknowledgedIds  = acknowledgedIds;
            this.transientFailure = false;
            this.permanentError   = null;
        }

        public static BatchResult transient_() {
            return new BatchResult(Collections.emptyList(), true, null);
        }

        public static BatchResult permanent(String error) {
            return new BatchResult(Collections.emptyList(), false, error);
        }

        private BatchResult(List<String> ids, boolean transient_, String error) {
            this.acknowledgedIds  = ids;
            this.transientFailure = transient_;
            this.permanentError   = error;
        }
    }
}
