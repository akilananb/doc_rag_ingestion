package io.creditiq.ingestion;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import io.creditiq.ingestion.trigger.DocumentRef;

/**
 * Input to {@code ParseDocumentActivity} — references the staged document that a parse worker
 * should process.
 *
 * <p>Matches the Python {@code ParseDocumentRequest} dataclass in {@code parsingworker/main.py}.
 *
 * @param documentRef  fully-populated document reference (with {@code stagingKey} set by
 *                     {@code FetchDocumentActivity})
 * @param sourceSystem logical name of the source system
 * @param version      document version string
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ParseDocumentRequest(
        DocumentRef documentRef,
        String sourceSystem,
        String version
) {}
