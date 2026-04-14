package io.creditiq.ingestion.trigger;

import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.time.Instant;
import java.util.Map;

/**
 * Normalised ingestion entry point. All trigger types (EVENT, POLL, MANUAL) produce a
 * {@code TriggerEvent} before starting an {@code IngestionWorkflow}.
 *
 * <p>Plain Java record — no protobuf dependency.
 *
 * <p>Use {@link #toBuilder()} to safely produce modified copies — adding a field only requires
 * updating the {@link Builder}, not every construction site.
 *
 * @param connectorConfigId  ID of the connector configuration to use for fetching
 * @param triggerType        how ingestion was initiated
 * @param sourceSystem       logical name of the source system
 * @param sourceRef          stable reference to the document within the source system
 * @param version            version string (event version, poll timestamp, upload ID, etc.)
 * @param mimeType           declared MIME type, if known at trigger time (may be empty)
 * @param triggeredAt        wall-clock time the trigger event was created
 * @param metadata           optional key/value context (broker topic, filename, …)
 * @param documentRef        lightweight document reference passed directly to ParseDocumentActivity;
 *                           carries enough information for ParsingWorker to download the bytes
 *                           via the IGW internal proxy endpoint
 * @param aifNamespace       AIF namespace to publish the document into (from deployment config)
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record TriggerEvent(
        String connectorConfigId,
        TriggerType triggerType,
        String sourceSystem,
        String sourceRef,
        String version,
        String mimeType,
        Instant triggeredAt,
        Map<String, String> metadata,
        DocumentRef documentRef,
        String aifNamespace
) {

    /** Return a {@link Builder} pre-populated with all fields from this instance. */
    public Builder toBuilder() {
        return new Builder()
                .connectorConfigId(this.connectorConfigId)
                .triggerType(this.triggerType)
                .sourceSystem(this.sourceSystem)
                .sourceRef(this.sourceRef)
                .version(this.version)
                .mimeType(this.mimeType)
                .triggeredAt(this.triggeredAt)
                .metadata(this.metadata)
                .documentRef(this.documentRef)
                .aifNamespace(this.aifNamespace);
    }

    /** Fluent builder for {@link TriggerEvent}. */
    public static final class Builder {
        private String connectorConfigId;
        private TriggerType triggerType;
        private String sourceSystem;
        private String sourceRef;
        private String version;
        private String mimeType;
        private Instant triggeredAt;
        private Map<String, String> metadata;
        private DocumentRef documentRef;
        private String aifNamespace;

        public Builder connectorConfigId(String connectorConfigId)  { this.connectorConfigId = connectorConfigId; return this; }
        public Builder triggerType(TriggerType triggerType)         { this.triggerType = triggerType; return this; }
        public Builder sourceSystem(String sourceSystem)            { this.sourceSystem = sourceSystem; return this; }
        public Builder sourceRef(String sourceRef)                  { this.sourceRef = sourceRef; return this; }
        public Builder version(String version)                      { this.version = version; return this; }
        public Builder mimeType(String mimeType)                    { this.mimeType = mimeType; return this; }
        public Builder triggeredAt(Instant triggeredAt)             { this.triggeredAt = triggeredAt; return this; }
        public Builder metadata(Map<String, String> metadata)       { this.metadata = metadata; return this; }
        public Builder documentRef(DocumentRef documentRef)         { this.documentRef = documentRef; return this; }
        public Builder aifNamespace(String aifNamespace)            { this.aifNamespace = aifNamespace; return this; }

        public TriggerEvent build() {
            return new TriggerEvent(connectorConfigId, triggerType, sourceSystem, sourceRef,
                    version, mimeType, triggeredAt, metadata, documentRef, aifNamespace);
        }
    }
}

