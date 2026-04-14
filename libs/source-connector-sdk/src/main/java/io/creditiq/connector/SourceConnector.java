package io.creditiq.connector;

/**
 * SourceConnector is the plugin interface for all document source systems.
 *
 * <p>Implementations live under {@code connectors/<type>/} and MUST NOT import
 * any service-internal code from {@code services/}. Connectors are pure source-system adapters.
 *
 * <p>The {@link #fetch} method is called inside the {@code FetchDocumentActivity}
 * Temporal activity. The activity is responsible for writing the returned bytes to
 * the configured {@code StagingStore} and returning a {@link FetchedDocument} with a
 * {@code staging_key} for downstream workflow activities.
 *
 * <p>Implementations should be stateless and thread-safe.
 */
public interface SourceConnector {

    /**
     * Fetch a document from the source system.
     *
     * @param sourceRef  the source-native document identifier (from TriggerEvent.source_ref)
     * @param config     connector configuration provided by workflow-config.yaml
     * @return           raw document bytes and detected metadata
     * @throws ConnectorException if the document cannot be fetched
     */
    FetchedDocument fetch(String sourceRef, ConnectorConfig config) throws ConnectorException;

    /**
     * The connector type identifier. Must match the {@code connector_type} value
     * in workflow-config.yaml (e.g. "filenet", "sharepoint", "s3").
     */
    String connectorType();
}
