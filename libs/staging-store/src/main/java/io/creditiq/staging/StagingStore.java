package io.creditiq.staging;

/**
 * StagingStore is the pluggable interface for transferring raw document bytes between
 * the FetchDocumentActivity (IngestionGatewayService, JVM) and the ParseDocumentActivity
 * (ParsingWorker, Python) without flowing bytes through Temporal workflow payloads.
 *
 * <p>Temporal enforces a default payload size limit of ~2 MB. Enterprise documents
 * (PDFs, Office files) routinely exceed this limit. StagingStore solves this by:
 * <ol>
 *   <li>FetchDocumentActivity calls {@link #write} — bytes are persisted outside Temporal,
 *       a short opaque {@code stagingKey} is returned.</li>
 *   <li>The {@link io.creditiq.ingestion.trigger.DocumentRef} carries only the {@code stagingKey} through Temporal.</li>
 *   <li>ParseDocumentActivity calls {@link #read} with the key to retrieve bytes.</li>
 *   <li>After successful parsing, the activity calls {@link #delete} to release storage.</li>
 * </ol>
 *
 * <p>The active backend is selected via the {@code staging_store.backend} field in
 * {@code workflow-config.yaml}. Two implementations are provided:
 * <ul>
 *   <li>{@link DatabaseBlobStagingStore} — stores bytes in the application PostgreSQL database
 *       using a {@code bytea} column. Default. No extra infrastructure required.</li>
 *   <li>{@link ObjectStoreStagingStore} — stores bytes in an S3-compatible bucket (AWS S3,
 *       MinIO, etc.). Use when large document volumes require separate storage.</li>
 * </ul>
 */
public interface StagingStore {

    /**
     * Write raw document bytes to the staging store.
     *
     * @param documentId a human-readable identifier for the document (used to construct the key;
     *                   need not be unique, a UUID suffix is appended internally)
     * @param content    raw bytes of the document
     * @param mimeType   detected MIME type (stored as metadata alongside the bytes)
     * @return           opaque staging key (max 255 chars) to pass to {@link #read} and {@link #delete}
     * @throws StagingException if the write fails
     */
    String write(String documentId, byte[] content, String mimeType) throws StagingException;

    /**
     * Read raw document bytes previously written to the staging store.
     *
     * @param stagingKey the key returned by a prior {@link #write} call
     * @return           the raw bytes
     * @throws StagingException if the key is not found or the read fails
     */
    byte[] read(String stagingKey) throws StagingException;

    /**
     * Delete staged bytes after they are no longer needed.
     *
     * <p>Called by {@code CleanupStagingActivity} in {@code IngestionWorkflowImpl} after
     * successful publish. The workflow is the single authoritative owner of cleanup —
     * parse activities MUST NOT call this method. Implementations
     * SHOULD be idempotent — deleting an already-deleted key MUST NOT throw.
     *
     * @param stagingKey the key returned by a prior {@link #write} call
     * @throws StagingException if the delete fails for a reason other than key not found
     */
    void delete(String stagingKey) throws StagingException;

    /**
     * Delete staged entries whose TTL has expired.
     *
     * <p>Called periodically by {@code StagingGcActivity} to reclaim storage for entries
     * that were never explicitly deleted (e.g. abandoned uploads).
     *
     * <p>Implementations that track TTL server-side (e.g. {@link DatabaseBlobStagingStore})
     * should override this. Implementations that rely on external TTL mechanisms
     * (S3 lifecycle policies, filesystem) may return 0.
     *
     * @return number of entries deleted
     * @throws StagingException if the sweep fails
     */
    default int deleteExpired() throws StagingException {
        return 0;
    }

    /**
     * Strip characters that are not safe for use in a staging-key path segment.
     *
     * <p>Shared by all {@code StagingStore} implementations to ensure consistent key
     * formatting. Returns {@code "unknown"} for blank/null input.
     *
     * @param documentId raw document identifier (filename, source ref, etc.)
     * @return a safe path segment containing only {@code [a-zA-Z0-9._-]}
     */
    static String sanitizeKey(String documentId) {
        if (documentId == null || documentId.isBlank()) return "unknown";
        return documentId.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
