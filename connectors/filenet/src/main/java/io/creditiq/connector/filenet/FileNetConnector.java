package io.creditiq.connector.filenet;

import io.creditiq.connector.ConnectorConfig;
import io.creditiq.connector.ConnectorException;
import io.creditiq.connector.FetchedDocument;
import io.creditiq.connector.SourceConnector;

import java.util.Map;

/**
 * FileNet EDMS connector stub.
 *
 * Implement real FileNet fetch using FileNet Java API or REST.
 * Currently returns a hardcoded FetchedDocument for pipeline plumbing only.
 */
public class FileNetConnector implements SourceConnector {

    private static final String CONNECTOR_TYPE = "filenet";

    @Override
    public FetchedDocument fetch(String sourceRef, ConnectorConfig config) throws ConnectorException {
        // stub — replace with real FileNet API call
        byte[] stubBytes = ("[FileNet stub content for: " + sourceRef + "]").getBytes();
        return new FetchedDocument(
                sourceRef,
                CONNECTOR_TYPE,
                "stub-v1",
                stubBytes,
                "text/plain",
                Map.of("connector", CONNECTOR_TYPE, "stub", "true")
        );
    }

    @Override
    public String connectorType() {
        return CONNECTOR_TYPE;
    }
}
