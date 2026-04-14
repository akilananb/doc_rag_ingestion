package io.creditiq.ingestion.upload;

import io.creditiq.ingestion.trigger.TriggerEventFactory;
import io.creditiq.ingestion.workflow.IngestionWorkflowStarter;
import io.creditiq.ingestion.trigger.TriggerEvent;
import io.creditiq.staging.StagingException;
import io.creditiq.staging.StagingStore;
import org.apache.tika.Tika;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Application-layer service for the two-phase Admin Upload flow.
 *
 * <h3>Phase 1 — Stage</h3>
 * {@link #stageFile} accepts a single {@link MultipartFile}, writes bytes to the staging store,
 * and returns a {@link StagedFileResult} containing the opaque {@code fileId} (staging key).
 *
 * <h3>Phase 2 — Submit</h3>
 * {@link #submitBatch} accepts a list of {@link SubmitFileRequest} entries, each carrying the
 * {@code fileId} returned by Phase 1 plus any per-file metadata.  It starts one independent
 * ingestion workflow per entry and returns an aggregated {@link BatchUploadResult}.
 *
 * <p>{@link AdminUploadController} is responsible only for HTTP translation; all business
 * logic — MIME detection, staging writes, {@link TriggerEvent} construction, workflow start,
 * and compensating deletes — lives here.
 */
@Service
public class AdminUploadService {

    private static final Logger log = LoggerFactory.getLogger(AdminUploadService.class);

    /** Maximum accepted file size per stage call: 100 MB. */
    static final long MAX_FILE_SIZE_BYTES = 100L * 1024 * 1024;

    /** Maximum number of files per submit batch. */
    static final int MAX_FILES_PER_BATCH = 100;

    private static final String MAX_SIZE_MB_MSG = String.format(
            "file exceeds maximum allowed size of %d MB", MAX_FILE_SIZE_BYTES / (1024 * 1024));

    static final String KEY_FILENAME             = "filename";
    static final String KEY_MIME_TYPE            = "mime_type";
    static final String KEY_STATUS               = "status";
    static final String KEY_ERROR                = "error";
    static final String STATUS_FAILED            = "failed";
    static final String STATUS_INGESTION_STARTED = "ingestion_started";
    private static final String CONNECTOR_CONFIG_ID = "manual-upload";

    private final StagingStore stagingStore;
    private final TriggerEventFactory triggerEventFactory;
    private final IngestionWorkflowStarter workflowStarter;
    private final Tika tika;

    public AdminUploadService(
            StagingStore stagingStore,
            TriggerEventFactory triggerEventFactory,
            IngestionWorkflowStarter workflowStarter,
            Tika tika) {
        this.stagingStore = stagingStore;
        this.triggerEventFactory = triggerEventFactory;
        this.workflowStarter = workflowStarter;
        this.tika = tika;
    }

    // -------------------------------------------------------------------------
    // Public result / request types
    // -------------------------------------------------------------------------

    /** Result of a single-file stage call (Phase 1). */
    public record StagedFileResult(String fileId, String filename, String mimeType, long size) {}

    /**
     * Per-file entry in a submit request (Phase 2).
     * {@code fileId} must be the value returned by a prior {@link #stageFile} call.
     */
    public record SubmitFileRequest(
            String fileId,
            String filename,
            String mimeType,
            Map<String, String> metadata) {}

    /** Aggregated result of a submit batch (Phase 2). */
    public record BatchUploadResult(
            int total,
            int succeeded,
            int failed,
            List<Map<String, Object>> results) {}

    // -------------------------------------------------------------------------
    // Public exceptions
    // -------------------------------------------------------------------------

    /** Thrown when the caller supplies invalid input (maps to HTTP 400). */
    public static class InvalidUploadException extends RuntimeException {
        InvalidUploadException(String message) { super(message); }
    }

    // -------------------------------------------------------------------------
    // Phase 1 — Stage
    // -------------------------------------------------------------------------

    /**
     * Stage a single file and return its {@code fileId} for use in a later
     * {@link #submitBatch} call.
     *
     * @throws InvalidUploadException if the file is empty, exceeds the size limit,
     *                                or cannot be read or stored
     */
    public StagedFileResult stageFile(MultipartFile file) {
        String filename = sanitizeFilename(file.getOriginalFilename());

        if (file.isEmpty()) {
            throw new InvalidUploadException("file must not be empty");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new InvalidUploadException(MAX_SIZE_MB_MSG);
        }

        // Read bytes once — reused for both Tika detection and staging write.
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            log.error("Failed to read uploaded file bytes for '{}'", filename, e);
            throw new InvalidUploadException("Failed to read file content");
        }

        String mimeType = resolveMimeType(content, file.getContentType());

        String fileId;
        try {
            fileId = stagingStore.write(filename, content, mimeType);
        } catch (StagingException e) {
            log.error("Failed to stage '{}'", filename, e);
            throw new InvalidUploadException("Failed to store uploaded file");
        }

        log.info("Staged: fileId={} filename={} mimeType={} size={}", fileId, filename, mimeType, content.length);
        return new StagedFileResult(fileId, filename, mimeType, content.length);
    }

    // -------------------------------------------------------------------------
    // Phase 2 — Submit
    // -------------------------------------------------------------------------

    /**
     * Start an ingestion workflow for each previously staged file.
     *
     * <p>Partial success is allowed; individual workflow failures are captured in the result
     * without aborting the batch.
     *
     * @throws InvalidUploadException if the list is null/empty, exceeds
     *                                {@link #MAX_FILES_PER_BATCH}, or contains duplicate fileIds
     */
    public BatchUploadResult submitBatch(List<SubmitFileRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new InvalidUploadException("files must not be empty");
        }
        if (requests.size() > MAX_FILES_PER_BATCH) {
            throw new InvalidUploadException(
                    "batch exceeds maximum of " + MAX_FILES_PER_BATCH + " files");
        }
        List<String> fileIds = requests.stream().map(SubmitFileRequest::fileId).toList();
        List<String> duplicateIds = fileIds.stream()
                .filter(id -> Collections.frequency(fileIds, id) > 1)
                .distinct()
                .toList();
        if (!duplicateIds.isEmpty()) {
            throw new InvalidUploadException(
                    "duplicate fileIds in batch: " + String.join(", ", duplicateIds));
        }

        String batchCorrelationId = UUID.randomUUID().toString();
        Instant now = Instant.now();

        List<Map<String, Object>> results = new ArrayList<>(requests.size());
        int failureCount = 0;

        for (SubmitFileRequest req : requests) {
            Map<String, Object> fileResult = processOneSubmit(req, batchCorrelationId, now);
            results.add(fileResult);
            if (STATUS_FAILED.equals(fileResult.get(KEY_STATUS))) {
                failureCount++;
            }
        }

        return new BatchUploadResult(
                requests.size(), requests.size() - failureCount, failureCount, results);
    }

    // -------------------------------------------------------------------------
    // Single-stage upload (combined Phase 1 + Phase 2)
    // -------------------------------------------------------------------------

    /**
     * Stage a file and immediately start its ingestion workflow in one call.
     *
     * <p>The internal staging key ({@code file_id}) is stripped from the returned map;
     * it is an implementation detail that callers of this endpoint must not depend on.
     *
     * @param file     the file to upload
     * @param metadata optional per-file metadata (may be {@code null})
     * @return result map containing {@code filename}, {@code mime_type}, and {@code status}
     *         (plus {@code error} when status is {@code failed})
     * @throws InvalidUploadException if the file is invalid or cannot be staged
     */
    public Map<String, Object> uploadSingle(MultipartFile file, Map<String, String> metadata) {
        StagedFileResult staged = stageFile(file);

        SubmitFileRequest req = new SubmitFileRequest(
                staged.fileId(), staged.filename(), staged.mimeType(), metadata);

        BatchUploadResult batch = submitBatch(List.of(req));

        Map<String, Object> result = new LinkedHashMap<>(batch.results().get(0));
        result.remove("file_id");
        return result;
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private Map<String, Object> processOneSubmit(
            SubmitFileRequest req,
            String batchCorrelationId,
            Instant submittedAt) {

        Map<String, String> metadata = new HashMap<>(
                req.metadata() != null ? req.metadata() : Collections.emptyMap());
        metadata.put(KEY_FILENAME,  req.filename());
        metadata.put(KEY_MIME_TYPE, req.mimeType());

        TriggerEvent event = triggerEventFactory.buildManual(
                CONNECTOR_CONFIG_ID, CONNECTOR_CONFIG_ID, req.fileId(), submittedAt, metadata);

        try {
            workflowStarter.start(event);
        } catch (Exception e) {
            log.error("Failed to start workflow for fileId={} (batch={}); compensating staged bytes",
                    req.fileId(), batchCorrelationId, e);
            tryCompensatingDelete(req.fileId());
            return failedResult(req.filename(), "Failed to start ingestion workflow");
        }

        log.info("Batch {} — workflow started: fileId={} filename={}",
                batchCorrelationId, req.fileId(), req.filename());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put(KEY_FILENAME,  req.filename());
        result.put("file_id",     req.fileId());
        result.put(KEY_MIME_TYPE, req.mimeType());
        result.put(KEY_STATUS,    STATUS_INGESTION_STARTED);
        return result;
    }

    private void tryCompensatingDelete(String stagingKey) {
        try {
            stagingStore.delete(stagingKey);
        } catch (StagingException se) {
            log.warn("Compensation delete failed for stagingKey={}; entry will expire via TTL", stagingKey, se);
        }
    }

    /**
     * Detect MIME type from actual bytes.  Falls back to the client-declared Content-Type,
     * then to {@code application/octet-stream}.
     *
     * @param content            bytes already read from the upload (not re-read here)
     * @param declaredContentType client-supplied Content-Type header value (may be null)
     */
    private String resolveMimeType(byte[] content, String declaredContentType) {
        try {
            String detected = tika.detect(content);
            if (detected != null && !detected.isBlank()
                    && !detected.equals(MediaType.APPLICATION_OCTET_STREAM_VALUE)) {
                return detected;
            }
        } catch (Exception e) {
            log.warn("Tika MIME detection failed; falling back to declared Content-Type", e);
        }
        if (declaredContentType != null && !declaredContentType.isBlank()) {
            return declaredContentType;
        }
        return MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }

    String sanitizeFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unnamed-" + UUID.randomUUID();
        }
        // Prevent path traversal: keep only the final path segment.
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        // Strip control characters.
        name = name.replaceAll("[\\x00-\\x1f]", "");
        return name.isBlank() ? "unnamed-" + UUID.randomUUID() : name;
    }

    private static Map<String, Object> failedResult(String filename, String error) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put(KEY_FILENAME, filename);
        result.put(KEY_STATUS,   STATUS_FAILED);
        result.put(KEY_ERROR,    error);
        return result;
    }
}
