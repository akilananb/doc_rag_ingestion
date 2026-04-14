package io.creditiq.ingestion.upload;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.creditiq.ingestion.upload.AdminUploadService.KEY_ERROR;

/**
 * REST endpoints for the two-phase Admin Upload flow.
 *
 * <h3>Phase 1 — Upload file</h3>
 * <pre>POST /api/admin/uploads/files   (multipart/form-data, field "file")</pre>
 * Uploads a single file; returns a {@code fileId} to use in Phase 2.
 *
 * <h3>Phase 2 — Submit</h3>
 * <pre>POST /api/admin/uploads/submit  (application/json)</pre>
 * Submits up to {@value AdminUploadService#MAX_FILES_PER_BATCH} previously staged files
 * for ingestion, each carrying its {@code fileId} and optional per-file metadata.
 *
 * <p>This controller is a thin HTTP adapter.  All business logic lives in
 * {@link AdminUploadService}.
 */
@RestController
@RequestMapping("/api/admin/uploads")
public class AdminUploadController {

    private final AdminUploadService uploadService;

    public AdminUploadController(AdminUploadService uploadService) {
        this.uploadService = uploadService;
    }

    // -------------------------------------------------------------------------
    // Phase 1 — Stage
    // -------------------------------------------------------------------------

    /**
     * Stage a single file and return its {@code fileId}.
     *
     * <p>Returns {@code 200 OK} with {@code { file_id, filename, mime_type, size }}.
     * Returns {@code 400 Bad Request} for empty files, files exceeding the size limit,
     * or read / storage failures.
     */
    @PostMapping(
            value    = "/files",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> stageFile(
            @RequestParam("file") MultipartFile file) {

        try {
            AdminUploadService.StagedFileResult result = uploadService.stageFile(file);

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("file_id",   result.fileId());
            body.put("filename",  result.filename());
            body.put("mime_type", result.mimeType());
            body.put("size",      result.size());
            return ResponseEntity.ok(body);

        } catch (AdminUploadService.InvalidUploadException e) {
            return badRequest(e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Phase 2 — Submit
    // -------------------------------------------------------------------------

    /**
     * Submit previously staged files for ingestion.
     *
     * <p>Request body: a JSON array of objects, each with:
     * <ul>
     *   <li>{@code fileId}   — value returned by {@code /stage}</li>
     *   <li>{@code filename} — original filename</li>
     *   <li>{@code mimeType} — MIME type returned by {@code /stage}</li>
     *   <li>{@code metadata} — optional {@code Map<String,String>} of extra attributes</li>
     * </ul>
     *
     * <p>Returns {@code 202 Accepted} when every file started successfully,
     * {@code 207 Multi-Status} when at least one failed,
     * or {@code 400 Bad Request} for invalid input.
     */
    @PostMapping(
            value    = "/submit",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> submitBatch(
            @RequestBody List<AdminUploadService.SubmitFileRequest> requests) {

        try {
            AdminUploadService.BatchUploadResult result = uploadService.submitBatch(requests);

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("total",     result.total());
            body.put("succeeded", result.succeeded());
            body.put("failed",    result.failed());
            body.put("results",   result.results());

            HttpStatus status = result.failed() == 0 ? HttpStatus.ACCEPTED : HttpStatus.MULTI_STATUS;
            return ResponseEntity.status(status).body(body);

        } catch (AdminUploadService.InvalidUploadException e) {
            return badRequest(e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Single-stage upload — stage + submit in one request
    // -------------------------------------------------------------------------

    /**
     * Upload a single file with optional metadata and immediately start ingestion.
     *
     * <p>Multipart request with two parts:
     * <ul>
     *   <li>{@code file}     — the file to ingest (required)</li>
     *   <li>{@code metadata} — JSON object of extra attributes, e.g. {@code {"key":"value"}} (optional)</li>
     * </ul>
     *
     * <p>Returns {@code 202 Accepted} with {@code { filename, mime_type, status }}
     * when ingestion starts successfully.
     * Returns {@code 400 Bad Request} for invalid/empty files or workflow start failures.
     */
    @PostMapping(
            value    = "/upload",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> uploadSingle(
            @RequestParam("file") MultipartFile file,
            @RequestPart(name = "metadata", required = false) Map<String, String> metadata) {

        try {
            Map<String, Object> result = uploadService.uploadSingle(file, metadata);

            if (AdminUploadService.STATUS_FAILED.equals(result.get(AdminUploadService.KEY_STATUS))) {
                return ResponseEntity.badRequest().body(result);
            }
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(result);

        } catch (AdminUploadService.InvalidUploadException e) {
            return badRequest(e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // HTTP helpers
    // -------------------------------------------------------------------------

    private ResponseEntity<Map<String, Object>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(KEY_ERROR, message));
    }
}
