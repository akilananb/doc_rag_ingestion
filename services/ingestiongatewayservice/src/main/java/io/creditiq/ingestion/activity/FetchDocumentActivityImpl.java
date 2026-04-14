package io.creditiq.ingestion.activity;

import io.creditiq.connector.ConnectorConfig;
import io.creditiq.connector.ConnectorException;
import io.creditiq.connector.FetchedDocument;
import io.creditiq.connector.SourceConnector;
import io.creditiq.ingestion.config.IngestionGatewayProperties;
import io.creditiq.ingestion.trigger.DocumentRef;
import io.creditiq.ingestion.trigger.TriggerEvent;
import io.creditiq.ingestion.workflow.IngestionWorkflowStarter;
import io.creditiq.staging.StagingException;
import io.creditiq.staging.StagingStore;
import io.temporal.failure.ApplicationFailure;
import io.temporal.spring.boot.ActivityImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Fetches raw document bytes from the source connector and writes them to
 * {@link StagingStore}, returning a populated {@link DocumentRef} for downstream activities.
 *
 * <p>Registered on the same Temporal task queue as {@code IngestionWorkflow} so the workflow can
 * schedule it as the first step after receiving a {@link TriggerEvent}.
 */
@Component
@ActivityImpl(taskQueues = IngestionWorkflowStarter.TASK_QUEUE)
public class FetchDocumentActivityImpl implements FetchDocumentActivity {

    private static final Logger log = LoggerFactory.getLogger(FetchDocumentActivityImpl.class);
    private static final String MIME_TYPE_KEY = "mime_type";
    private static final String MIME_TYPE_CAMEL_KEY = "mimeType";

    private final IngestionGatewayProperties properties;
    private final Map<String, SourceConnector> connectorRegistry;
    private final StagingStore stagingStore;

    public FetchDocumentActivityImpl(
            IngestionGatewayProperties properties,
            Map<String, SourceConnector> connectorRegistry,
            StagingStore stagingStore) {
        this.properties = properties;
        this.connectorRegistry = connectorRegistry;
        this.stagingStore = stagingStore;
    }

    @Override
    public DocumentRef fetchDocument(TriggerEvent event) {
        DocumentRef ref = event.documentRef();

        if ("upload-store".equals(ref.sourceType())) {
            // AdminUploadController now writes directly to StagingStore; stagingKey is already set.
            // A non-null stagingKey here means the bytes are already staged — nothing to do.
            if (ref.stagingKey() != null) {
                String resolvedMimeType = resolveManualMimeType(ref, event);
                if (!resolvedMimeType.equals(ref.mimeType())) {
                    log.info("Manual upload MIME backfilled from metadata: sourceRef={} mimeType='{}'",
                            ref.sourceRef(), resolvedMimeType);
                    return ref.toBuilder().mimeType(resolvedMimeType).build();
                }
                log.debug("Manual upload already staged: stagingKey={}", ref.stagingKey());
                return ref;
            }
            throw new IllegalStateException(
                    "upload-store DocumentRef has no stagingKey — AdminUploadController must write "
                    + "to StagingStore before starting the workflow. sourceRef=" + ref.sourceRef());
        }

        IngestionGatewayProperties.ConnectorConfig connectorConfig = properties.getConnectors().stream()
                .filter(c -> event.connectorConfigId().equals(c.getId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "No connector config found for id=" + event.connectorConfigId()));

        SourceConnector connector = connectorRegistry.get(connectorConfig.getConnectorType());
        if (connector == null) {
            throw new IllegalArgumentException(
                    "No connector registered for type=" + connectorConfig.getConnectorType());
        }

        ConnectorConfig sdkConfig = new ConnectorConfig(
                connectorConfig.getConnectorType(),
                mergeProperties(connectorConfig));

        FetchedDocument fetched;
        try {
            fetched = connector.fetch(ref.sourceRef(), sdkConfig);
        } catch (ConnectorException e) {
            throw ApplicationFailure.newFailure(
                    "Connector fetch failed: sourceRef=" + ref.sourceRef()
                    + " connectorType=" + connectorConfig.getConnectorType(),
                    "ConnectorFailure", e);
        }

        String stagingKey;
        try {
            stagingKey = stagingStore.write(ref.sourceRef(), fetched.rawBytes(), fetched.detectedMimeType());
        } catch (StagingException e) {
            throw ApplicationFailure.newFailure(
                    "Failed to write to StagingStore: sourceRef=" + ref.sourceRef(),
                    "StagingFailure", e);
        }

        log.info("Staged document: connectorConfigId={} sourceRef={} stagingKey={} bytes={}",
                event.connectorConfigId(), ref.sourceRef(), stagingKey, fetched.rawBytes().length);

        // Builder (toBuilder) pattern: safe reconstruction that won't silently omit new fields.
        return ref.toBuilder()
                .stagingKey(stagingKey)
                .mimeType(fetched.detectedMimeType())
                .build();
    }

    private Map<String, String> mergeProperties(IngestionGatewayProperties.ConnectorConfig config) {
        Map<String, String> props = new HashMap<>();
        if (config.getCredentials() != null) {
            props.putAll(config.getCredentials());
        }
        if (config.getSettings() != null) {
            config.getSettings().forEach((k, v) -> props.put(k, v == null ? null : v.toString()));
        }
        return Map.copyOf(props);
    }

    private String resolveManualMimeType(DocumentRef ref, TriggerEvent event) {
        String fromRef = safe(ref.mimeType());
        if (!fromRef.isBlank()) {
            return fromRef;
        }
        if (event.metadata() == null || event.metadata().isEmpty()) {
            return "";
        }
        String snake = safe(event.metadata().get(MIME_TYPE_KEY));
        if (!snake.isBlank()) {
            return snake;
        }
        return safe(event.metadata().get(MIME_TYPE_CAMEL_KEY));
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
