package io.creditiq.ingestion;

import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.time.Instant;

/**
 * Result returned by {@code PublishDocumentActivity} after a successful AIF publish.
 *
 * @param sourceRef   stable reference to the document in its source system
 * @param version     document version string
 * @param aifDocId    AIF-assigned document identifier returned by the AIF API
 * @param publishedAt wall-clock time the document was accepted by AIF
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record PublishDocumentResult(
        String sourceRef,
        String version,
        String aifDocId,
        Instant publishedAt
) {}
