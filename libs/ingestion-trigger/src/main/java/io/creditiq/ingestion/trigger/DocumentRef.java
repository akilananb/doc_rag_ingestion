package io.creditiq.ingestion.trigger;

import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;

/**
 * Lightweight reference to a document that travels inside a {@link TriggerEvent} through the
 * full ingestion pipeline.
 *
 * <p>After {@code FetchDocumentActivity} runs, {@code stagingKey} is populated with an opaque
 * key into {@link io.creditiq.staging.StagingStore}. {@code ParseDocumentActivity} reads raw
 * bytes from the staging store directly — it never calls back into IGW.
 *
 * <p>Credentials are never included. {@code connectorConfigId} is a reference that IGW resolves
 * internally — ParsingWorker never touches source-system credentials.
 *
 * <p>Use {@link #toBuilder()} to safely produce modified copies — adding a new field to this
 * record only requires updating the {@link Builder}, not every copy site.
 *
 * @param sourceType        logical name of the source system ("filenet", "s3", "sharepoint",
 *                          "composite", "upload-store")
 * @param sourceRef         stable document identifier within the source system
 * @param connectorConfigId connector config ID from {@code creditiq.connectors[].id}
 * @param stagingKey        opaque key into {@link io.creditiq.staging.StagingStore} set by
 *                          {@code FetchDocumentActivity}; {@code null} until fetch completes
 * @param mimeType          declared MIME type at trigger time (may be blank)
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record DocumentRef(
        String sourceType,
        String sourceRef,
        String connectorConfigId,
        String stagingKey,
        String mimeType
) {

    /** Return a {@link Builder} pre-populated with all fields from this instance. */
    public Builder toBuilder() {
        return new Builder()
                .sourceType(this.sourceType)
                .sourceRef(this.sourceRef)
                .connectorConfigId(this.connectorConfigId)
                .stagingKey(this.stagingKey)
                .mimeType(this.mimeType);
    }

    /** Fluent builder for {@link DocumentRef}. */
    public static final class Builder {
        private String sourceType;
        private String sourceRef;
        private String connectorConfigId;
        private String stagingKey;
        private String mimeType;

        public Builder sourceType(String sourceType)               { this.sourceType = sourceType; return this; }
        public Builder sourceRef(String sourceRef)                 { this.sourceRef = sourceRef; return this; }
        public Builder connectorConfigId(String connectorConfigId) { this.connectorConfigId = connectorConfigId; return this; }
        public Builder stagingKey(String stagingKey)               { this.stagingKey = stagingKey; return this; }
        public Builder mimeType(String mimeType)                   { this.mimeType = mimeType; return this; }

        public DocumentRef build() {
            return new DocumentRef(sourceType, sourceRef, connectorConfigId, stagingKey, mimeType);
        }
    }
}

