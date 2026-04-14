package io.creditiq.ingestion;

import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;

/**
 * Input to {@code PublishDocumentActivity} — a parsed document ready for AIF ingestion.
 *
 * @param parsedDocument  parsed document with extracted text and metadata
 * @param aifNamespace    AIF namespace to publish the document into
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record PublishDocumentRequest(
        ParsedDocument parsedDocument,
        String aifNamespace
) {}
