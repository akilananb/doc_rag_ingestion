package io.creditiq.connector.composite;

import io.creditiq.connector.ConnectorConfig;
import io.creditiq.connector.ConnectorException;
import io.creditiq.connector.FetchedDocument;
import io.creditiq.connector.SourceConnector;

import java.util.List;
import java.util.Map;

/**
 * Composite connector — implements the Composite structural pattern over a list of
 * {@link SourceConnector} delegates.
 *
 * <p>Iterates through the delegates in order (primary → fallback), returning the result of the
 * first successful {@code fetch()}. If all delegates throw {@link ConnectorException}, the last
 * exception is re-thrown. This makes {@code CompositeConnector} look identical to any other
 * connector from the outside while being composed of multiple backends internally.
 *
 * <p>Canonical example:
 * <ol>
 *   <li><b>Event trigger</b> — A message queue (Solace/Kafka) or webhook delivers a
 *       document-ready notification. The {@code TriggerEventFactory} builds a
 *       {@code TriggerEvent} whose {@code sourceRef} is the document identifier.</li>
 *   <li><b>Metadata</b> — Document metadata (title, author, classification, etc.) is
 *       resolved from an S3-compatible object store (e.g. MinIO). The connector
 *       reads the metadata object before fetching the file.</li>
 *   <li><b>File bytes</b> — The actual document is fetched from a document management
 *       system (e.g. FileNet EDMS) using the ID resolved from the metadata step.</li>
 * </ol>
 *
 * <h3>Required ConnectorConfig settings</h3>
 * <pre>
 * connector_type: composite
 * credentials:
 *   file_store_username:  ${FILE_STORE_USERNAME}
 *   file_store_password:  ${FILE_STORE_PASSWORD}
 *   metadata_access_key: ${METADATA_ACCESS_KEY}
 *   metadata_secret_key: ${METADATA_SECRET_KEY}
 * settings:
 *   file_store_base_url: http://filenet:9080/fncmis
 *   metadata_endpoint:   http://minio:9000
 *   metadata_bucket:     composite-metadata
 * </pre>
 *
 * <p>Replace stub bytes with real composite fetch:
 * <ol>
 *   <li>Look up metadata object: {@code <metadata_bucket>/<sourceRef>.json}</li>
 *   <li>Extract {@code file_store_doc_id} from the metadata JSON</li>
 *   <li>Fetch file bytes from the document store using {@code file_store_doc_id}</li>
 *   <li>Return {@link FetchedDocument} with bytes + detected MIME type</li>
 * </ol>
 */
public class CompositeConnector implements SourceConnector {

    private static final String CONNECTOR_TYPE = "composite";

    /** Ordered list of delegate connectors: first success wins, last failure propagates. */
    private final List<SourceConnector> delegates;

    /**
     * Construct a composite connector with the given ordered delegates.
     *
     * @param delegates ordered list of child connectors (primary first, fallback last)
     */
    public CompositeConnector(List<SourceConnector> delegates) {
        this.delegates = delegates != null ? List.copyOf(delegates) : List.of();
    }

    @Override
    public FetchedDocument fetch(String sourceRef, ConnectorConfig config) throws ConnectorException {
        if (delegates.isEmpty()) {
            // No sub-connectors configured — return stub content until real connectors are wired.
            byte[] stubBytes = ("[composite stub content for: " + sourceRef + "]").getBytes();
            return new FetchedDocument(
                    sourceRef,
                    CONNECTOR_TYPE,
                    "stub-v1",
                    stubBytes,
                    "application/octet-stream",
                    Map.of(
                            "connector",       CONNECTOR_TYPE,
                            "stub",            "true",
                            "metadata_source", "object-store",
                            "file_source",     "document-store"
                    )
            );
        }

        ConnectorException lastException = null;
        for (SourceConnector delegate : delegates) {
            try {
                return delegate.fetch(sourceRef, config);
            } catch (ConnectorException e) {
                lastException = e;
                // Continue to next delegate (primary → fallback cascade).
            }
        }
        throw lastException != null
                ? lastException
                : new ConnectorException("CompositeConnector has no delegates");
    }

    @Override
    public String connectorType() {
        return CONNECTOR_TYPE;
    }
}

