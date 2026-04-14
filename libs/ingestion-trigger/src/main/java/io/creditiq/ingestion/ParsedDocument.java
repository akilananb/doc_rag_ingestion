package io.creditiq.ingestion;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.util.Map;

/**
 * Output of {@code ParseDocumentActivity} — the document with extracted plain text.
 *
 * <p>Plain text is stored out-of-band in the StagingStore to avoid exceeding Temporal's
 * ~2 MB payload limit. {@code textStagingKey} holds the staging key where the UTF-8
 * encoded plain text was written by the Python parsing worker.
 * {@code PublishDocumentActivity} reads the text from staging using this key.
 *
 * @param sourceRef          stable reference to the document in its source system
 * @param sourceSystem       logical name of the source system
 * @param version            document version string
 * @param textStagingKey     staging key for the UTF-8 plain text (preferred; set by parse worker)
 * @param plainText          plain text inline (legacy fallback; null when textStagingKey is set)
 * @param detectedMimeType   MIME type carried forward from the fetch stage
 * @param metadata           key/value metadata carried forward
 * @param charCount          character count of the extracted text
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParsedDocument(
        String sourceRef,
        String sourceSystem,
        String version,
        String textStagingKey,
        String plainText,
        String detectedMimeType,
        Map<String, String> metadata,
        int charCount
) {}
