package io.creditiq.ingestion.upload;

import static io.creditiq.ingestion.upload.AdminUploadService.KEY_STATUS;
import static io.creditiq.ingestion.upload.AdminUploadService.STATUS_INGESTION_STARTED;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * HTTP-layer integration test for {@code POST /api/admin/uploads/upload}.
 *
 * <p>Uses {@link WebMvcTest} with a mock {@link AdminUploadService} to send a real
 * multipart HTTP request through the full Spring MVC stack and assert the response
 * JSON, status code, and absence of {@code file_id} in the response body.
 */
@WebMvcTest(AdminUploadController.class)
class AdminUploadControllerHttpTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AdminUploadService uploadService;

    // -------------------------------------------------------------------------
    // POST /api/admin/uploads/upload
    // -------------------------------------------------------------------------

    @Test
    void upload_withoutMetadata_returns202AndNoFileId() throws Exception {
        Map<String, Object> serviceResult = new LinkedHashMap<>();
        serviceResult.put("filename",  "CRM-Q4-FY26-Earnings-Press-Release.pdf");
        serviceResult.put("mime_type", "application/pdf");
        serviceResult.put(KEY_STATUS,  STATUS_INGESTION_STARTED);

        when(uploadService.uploadSingle(any(), isNull())).thenReturn(serviceResult);

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "CRM-Q4-FY26-Earnings-Press-Release.pdf",
                "application/pdf",
                new byte[]{0x25, 0x50, 0x44, 0x46}); // %PDF magic bytes

        mvc.perform(multipart("/api/admin/uploads/upload").file(file))
                .andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.filename").value("CRM-Q4-FY26-Earnings-Press-Release.pdf"))
                .andExpect(jsonPath("$.mime_type").value("application/pdf"))
                .andExpect(jsonPath("$.status").value(STATUS_INGESTION_STARTED))
                .andExpect(jsonPath("$.file_id").doesNotExist());
    }

    @Test
    void upload_withMetadata_returns202AndNoFileId() throws Exception {
        Map<String, Object> serviceResult = new LinkedHashMap<>();
        serviceResult.put("filename",  "CRM-Q4-FY26-Earnings-Press-Release.pdf");
        serviceResult.put("mime_type", "application/pdf");
        serviceResult.put(KEY_STATUS,  STATUS_INGESTION_STARTED);

        when(uploadService.uploadSingle(any(), any())).thenReturn(serviceResult);

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "CRM-Q4-FY26-Earnings-Press-Release.pdf",
                "application/pdf",
                new byte[]{0x25, 0x50, 0x44, 0x46});

        MockMultipartFile metadata = new MockMultipartFile(
                "metadata",
                "",
                MediaType.APPLICATION_JSON_VALUE,
                "{\"source\":\"earnings-release\",\"year\":\"FY26\"}".getBytes());

        mvc.perform(multipart("/api/admin/uploads/upload").file(file).file(metadata))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value(STATUS_INGESTION_STARTED))
                .andExpect(jsonPath("$.file_id").doesNotExist());
    }

    @Test
    void upload_emptyFile_returns400() throws Exception {
        when(uploadService.uploadSingle(any(), any()))
                .thenThrow(new AdminUploadService.InvalidUploadException("file must not be empty"));

        MockMultipartFile emptyFile = new MockMultipartFile(
                "file", "empty.pdf", "application/pdf", new byte[0]);

        mvc.perform(multipart("/api/admin/uploads/upload").file(emptyFile))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("file must not be empty"));
    }

    @Test
    void upload_workflowFailure_returns400() throws Exception {
        Map<String, Object> failedResult = new LinkedHashMap<>();
        failedResult.put("filename",  "CRM-Q4-FY26-Earnings-Press-Release.pdf");
        failedResult.put("mime_type", "application/pdf");
        failedResult.put(KEY_STATUS,  AdminUploadService.STATUS_FAILED);
        failedResult.put("error",     "Failed to start ingestion workflow");

        when(uploadService.uploadSingle(any(), any())).thenReturn(failedResult);

        MockMultipartFile file = new MockMultipartFile(
                "file", "CRM-Q4-FY26-Earnings-Press-Release.pdf", "application/pdf",
                new byte[]{0x25, 0x50, 0x44, 0x46});

        mvc.perform(multipart("/api/admin/uploads/upload").file(file))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(AdminUploadService.STATUS_FAILED))
                .andExpect(jsonPath("$.error").value("Failed to start ingestion workflow"))
                .andExpect(jsonPath("$.file_id").doesNotExist());
    }
}
