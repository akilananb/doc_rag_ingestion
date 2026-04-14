package io.creditiq.ingestion.trigger;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Builds normalised {@link TriggerEvent} records for all trigger paths.
 */
public class TriggerEventFactory {

    private final String aifNamespace;
        private static final String MIME_TYPE_KEY = "mime_type";
        private static final String MIME_TYPE_CAMEL_KEY = "mimeType";

    /**
     * @param aifNamespace AIF namespace to embed in every produced {@link TriggerEvent};
     *                     comes from {@code creditiq.deployment.aif_namespace} in application config.
     */
    public TriggerEventFactory(String aifNamespace) {
        this.aifNamespace = aifNamespace == null ? "" : aifNamespace;
    }

    /**
     * Build a TriggerEvent for the EVENT trigger path.
     *
     * <p>At trigger time {@code stagingKey} is always {@code null} — bytes are not pre-fetched
     * on the Camel thread. {@code FetchDocumentActivity} inside the Temporal workflow fetches
     * bytes from the source connector and writes them to {@link io.creditiq.staging.StagingStore},
     * returning a populated {@code DocumentRef} with {@code stagingKey} set.
     */
    public TriggerEvent buildEvent(
            String connectorConfigId,
            String sourceSystem,
            String sourceRef,
            String version,
            Instant receivedAt,
            Map<String, String> metadata,
            String stagingKey) {

        DocumentRef documentRef = new DocumentRef(
                sourceSystem,
                sourceRef,
                connectorConfigId,
                stagingKey,   // null at trigger time; set by FetchDocumentActivity in workflow
                "");

        return new TriggerEvent(
                connectorConfigId,
                TriggerType.EVENT,
                sourceSystem,
                sourceRef,
                safe(version),
                "",
                receivedAt != null ? receivedAt : Instant.EPOCH,
                metadata != null ? Map.copyOf(metadata) : Map.of(),
                documentRef,
                aifNamespace);
    }

    /** Build a TriggerEvent for the POLL trigger path. Bytes are always fetched on-demand. */
    public TriggerEvent buildPoll(
            String connectorConfigId,
            String sourceSystem,
            String sourceRef,
            String version,
            Instant pollScheduledAt) {

        DocumentRef documentRef = new DocumentRef(
                sourceSystem,
                sourceRef,
                connectorConfigId,
                null,   // stagingKey null at trigger time; set by FetchDocumentActivity in workflow
                "");

        return new TriggerEvent(
                connectorConfigId,
                TriggerType.POLL,
                sourceSystem,
                sourceRef,
                safe(version),
                "",
                pollScheduledAt != null ? pollScheduledAt : Instant.EPOCH,
                Map.of(),
                documentRef,
                aifNamespace);
    }

    /**
     * Build a TriggerEvent for the MANUAL trigger path.
     *
     * <p>The file bytes are already written to {@link io.creditiq.staging.StagingStore} by
     * {@code AdminUploadController}. {@code stagingKey} travels inside {@code DocumentRef}
     * so that {@code ParseDocumentActivity} (Python) can read bytes directly from the store
     * without calling back into IGW.
     */
    public TriggerEvent buildManual(
            String connectorConfigId,
            String sourceSystem,
            String stagingKey,
            Instant uploadedAt,
            Map<String, String> metadata) {

        Map<String, String> merged = new HashMap<>();
        if (metadata != null) {
            merged.putAll(metadata);
        }
        merged.put("staging_key", safe(stagingKey));
                String resolvedMimeType = coalesceMimeType(merged);

        DocumentRef documentRef = new DocumentRef(
                "upload-store",
                stagingKey,
                connectorConfigId,
                stagingKey,
                                resolvedMimeType);

        return new TriggerEvent(
                connectorConfigId,
                TriggerType.MANUAL,
                sourceSystem,
                stagingKey,
                "",
                                resolvedMimeType,
                uploadedAt != null ? uploadedAt : Instant.EPOCH,
                Map.copyOf(merged),
                documentRef,
                aifNamespace);
    }

        private String coalesceMimeType(Map<String, String> metadata) {
                if (metadata == null || metadata.isEmpty()) {
                        return "";
                }
                String snake = safe(metadata.get(MIME_TYPE_KEY));
                if (!snake.isBlank()) {
                        return snake;
                }
                return safe(metadata.get(MIME_TYPE_CAMEL_KEY));
        }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
