package io.creditiq.ingestion.upload;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.creditiq.ingestion.upload.AdminUploadService.KEY_STATUS;
import static io.creditiq.ingestion.upload.AdminUploadService.STATUS_INGESTION_STARTED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link AdminUploadController}.
 *
 * <p>Tests focus on HTTP response translation only; business logic is covered in
 * {@code AdminUploadServiceTest}.
 */
class AdminUploadControllerTest {

    private AdminUploadService uploadService;
    private AdminUploadController controller;

    @BeforeEach
    void setUp() {
        uploadService = mock(AdminUploadService.class);
        controller = new AdminUploadController(uploadService);
    }

    // =========================================================================
    // Phase 1 — /stage
    // =========================================================================

    @Test
    void stageFile_success_returns200WithFileId() {
        when(uploadService.stageFile(any()))
                .thenReturn(new AdminUploadService.StagedFileResult(
                        "db/doc.pdf/abc-123", "doc.pdf", "application/pdf", 1024L));

        ResponseEntity<Map<String, Object>> response = controller.stageFile(pdf("doc.pdf"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertEquals("db/doc.pdf/abc-123", body.get("file_id"));
        assertEquals("doc.pdf",            body.get("filename"));
        assertEquals("application/pdf",    body.get("mime_type"));
        assertEquals(1024L,                body.get("size"));
    }

    @Test
    void stageFile_emptyFile_returns400() {
        when(uploadService.stageFile(any()))
                .thenThrow(new AdminUploadService.InvalidUploadException("file must not be empty"));

        ResponseEntity<Map<String, Object>> response =
                controller.stageFile(emptyFile("empty.pdf"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("file must not be empty", response.getBody().get("error"));
    }

    @Test
    void stageFile_tooLarge_returns400() {
        when(uploadService.stageFile(any()))
                .thenThrow(new AdminUploadService.InvalidUploadException(
                        "file exceeds maximum allowed size of 100 MB"));

        ResponseEntity<Map<String, Object>> response = controller.stageFile(pdf("big.pdf"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void stageFile_stagingFailure_returns400() {
        when(uploadService.stageFile(any()))
                .thenThrow(new AdminUploadService.InvalidUploadException(
                        "Failed to store uploaded file"));

        ResponseEntity<Map<String, Object>> response = controller.stageFile(pdf("doc.pdf"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Failed to store uploaded file", response.getBody().get("error"));
    }

    @Test
    void stageFile_propagatesFileToService() {
        MockMultipartFile file = pdf("report.pdf");
        when(uploadService.stageFile(file))
                .thenReturn(new AdminUploadService.StagedFileResult(
                        "key-1", "report.pdf", "application/pdf", 512L));

        controller.stageFile(file);

        verify(uploadService).stageFile(file);
    }

    // =========================================================================
    // Phase 2 — /submit
    // =========================================================================

    @Test
    void submitBatch_allSucceed_returns202() {
        List<AdminUploadService.SubmitFileRequest> requests = List.of(
                submitReq("key-1", "doc1.pdf"),
                submitReq("key-2", "doc2.pdf"));

        when(uploadService.submitBatch(requests))
                .thenReturn(new AdminUploadService.BatchUploadResult(
                        2, 2, 0,
                        List.of(resultEntry("doc1.pdf", STATUS_INGESTION_STARTED),
                                resultEntry("doc2.pdf", STATUS_INGESTION_STARTED))));

        ResponseEntity<Map<String, Object>> response = controller.submitBatch(requests);

        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertEquals(2, body.get("total"));
        assertEquals(2, body.get("succeeded"));
        assertEquals(0, body.get("failed"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> results = (List<Map<String, Object>>) body.get("results");
        assertEquals(2, results.size());
        assertEquals(STATUS_INGESTION_STARTED, results.get(0).get(KEY_STATUS));
        assertEquals(STATUS_INGESTION_STARTED, results.get(1).get(KEY_STATUS));
    }

    @Test
    void submitBatch_partialFailure_returns207() {
        List<AdminUploadService.SubmitFileRequest> requests = List.of(
                submitReq("key-1", "ok.pdf"),
                submitReq("key-2", "bad.pdf"));

        when(uploadService.submitBatch(requests))
                .thenReturn(new AdminUploadService.BatchUploadResult(
                        2, 1, 1,
                        List.of(resultEntry("ok.pdf",  STATUS_INGESTION_STARTED),
                                resultEntry("bad.pdf",  AdminUploadService.STATUS_FAILED))));

        ResponseEntity<Map<String, Object>> response = controller.submitBatch(requests);

        assertEquals(HttpStatus.MULTI_STATUS, response.getStatusCode());
        assertEquals(1, response.getBody().get("succeeded"));
        assertEquals(1, response.getBody().get("failed"));
    }

    @Test
    void submitBatch_allFail_returns207() {
        List<AdminUploadService.SubmitFileRequest> requests = List.of(
                submitReq("key-1", "a.pdf"),
                submitReq("key-2", "b.pdf"));

        when(uploadService.submitBatch(requests))
                .thenReturn(new AdminUploadService.BatchUploadResult(
                        2, 0, 2,
                        List.of(resultEntry("a.pdf", AdminUploadService.STATUS_FAILED),
                                resultEntry("b.pdf", AdminUploadService.STATUS_FAILED))));

        ResponseEntity<Map<String, Object>> response = controller.submitBatch(requests);

        assertEquals(HttpStatus.MULTI_STATUS, response.getStatusCode());
        assertEquals(0, response.getBody().get("succeeded"));
        assertEquals(2, response.getBody().get("failed"));
    }

    @Test
    void submitBatch_emptyList_returns400() {
        when(uploadService.submitBatch(List.of()))
                .thenThrow(new AdminUploadService.InvalidUploadException("files must not be empty"));

        ResponseEntity<Map<String, Object>> response = controller.submitBatch(List.of());

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("files must not be empty", response.getBody().get("error"));
    }

    @Test
    void submitBatch_exceedsMaxFiles_returns400() {
        when(uploadService.submitBatch(any()))
                .thenThrow(new AdminUploadService.InvalidUploadException(
                        "batch exceeds maximum of 100 files"));

        ResponseEntity<Map<String, Object>> response = controller.submitBatch(List.of(submitReq("k", "f.pdf")));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void submitBatch_duplicateFileIds_returns400() {
        List<AdminUploadService.SubmitFileRequest> dupes = List.of(
                submitReq("same-key", "a.pdf"),
                submitReq("same-key", "b.pdf"));

        when(uploadService.submitBatch(dupes))
                .thenThrow(new AdminUploadService.InvalidUploadException(
                        "duplicate fileIds in batch: same-key"));

        ResponseEntity<Map<String, Object>> response = controller.submitBatch(dupes);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("duplicate fileIds in batch: same-key", response.getBody().get("error"));
    }

    @Test
    void submitBatch_resultsIncludedInBody() {
        List<AdminUploadService.SubmitFileRequest> requests = List.of(submitReq("k", "doc.pdf"));

        when(uploadService.submitBatch(requests))
                .thenReturn(new AdminUploadService.BatchUploadResult(
                        1, 0, 1,
                        List.of(resultEntry("doc.pdf", AdminUploadService.STATUS_FAILED))));

        ResponseEntity<Map<String, Object>> response = controller.submitBatch(requests);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> results = (List<Map<String, Object>>) response.getBody().get("results");
        assertEquals(AdminUploadService.STATUS_FAILED, results.get(0).get(KEY_STATUS));
    }

    // =========================================================================
    // Single-stage upload — /upload
    // =========================================================================

    @Test
    void uploadSingle_success_returns202() {
        Map<String, Object> serviceResult = new LinkedHashMap<>();
        serviceResult.put("filename",  "doc.pdf");
        serviceResult.put("mime_type", "application/pdf");
        serviceResult.put(KEY_STATUS,  STATUS_INGESTION_STARTED);

        when(uploadService.uploadSingle(any(), any())).thenReturn(serviceResult);

        ResponseEntity<Map<String, Object>> response =
                controller.uploadSingle(pdf("doc.pdf"), null);

        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertEquals("doc.pdf",           body.get("filename"));
        assertEquals("application/pdf",   body.get("mime_type"));
        assertEquals(STATUS_INGESTION_STARTED, body.get(KEY_STATUS));
        assertFalse(body.containsKey("file_id"), "file_id must not be exposed");
    }

    @Test
    void uploadSingle_withoutMetadata_returns202() {
        Map<String, Object> serviceResult = new LinkedHashMap<>();
        serviceResult.put("filename",  "report.pdf");
        serviceResult.put("mime_type", "application/pdf");
        serviceResult.put(KEY_STATUS,  STATUS_INGESTION_STARTED);

        when(uploadService.uploadSingle(any(), isNull())).thenReturn(serviceResult);

        ResponseEntity<Map<String, Object>> response =
                controller.uploadSingle(pdf("report.pdf"), null);

        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        verify(uploadService).uploadSingle(any(), isNull());
    }

    @Test
    void uploadSingle_stagingFailure_returns400() {
        when(uploadService.uploadSingle(any(), any()))
                .thenThrow(new AdminUploadService.InvalidUploadException("file must not be empty"));

        ResponseEntity<Map<String, Object>> response =
                controller.uploadSingle(emptyFile("empty.pdf"), null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("file must not be empty", response.getBody().get("error"));
    }

    @Test
    void uploadSingle_workflowFailure_returns400() {
        Map<String, Object> failedResult = new LinkedHashMap<>();
        failedResult.put("filename",  "bad.pdf");
        failedResult.put("mime_type", "application/pdf");
        failedResult.put(KEY_STATUS,  AdminUploadService.STATUS_FAILED);
        failedResult.put("error",     "Failed to start ingestion workflow");

        when(uploadService.uploadSingle(any(), any())).thenReturn(failedResult);

        ResponseEntity<Map<String, Object>> response =
                controller.uploadSingle(pdf("bad.pdf"), null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(AdminUploadService.STATUS_FAILED, response.getBody().get(KEY_STATUS));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static MockMultipartFile pdf(String filename) {
        return new MockMultipartFile("file", filename, "application/pdf",
                new byte[]{0x25, 0x50, 0x44, 0x46}); // %PDF magic bytes
    }

    private static MockMultipartFile emptyFile(String filename) {
        return new MockMultipartFile("file", filename, "application/pdf", new byte[0]);
    }

    private static AdminUploadService.SubmitFileRequest submitReq(String fileId, String filename) {
        return new AdminUploadService.SubmitFileRequest(fileId, filename, "application/pdf", Map.of());
    }

    private static Map<String, Object> resultEntry(String filename, String status) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put(KEY_STATUS, status);
        entry.put("filename", filename);
        return entry;
    }
}
