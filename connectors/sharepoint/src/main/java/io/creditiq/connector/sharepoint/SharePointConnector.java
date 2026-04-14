package io.creditiq.connector.sharepoint;

import io.creditiq.connector.ConnectorConfig;
import io.creditiq.connector.ConnectorException;
import io.creditiq.connector.FetchedDocument;
import io.creditiq.connector.SourceConnector;

import java.util.Map;

/**
 * SharePoint connector stub.
 *
 * Implement real SharePoint fetch using Microsoft Graph API.
 * Currently returns a hardcoded FetchedDocument for pipeline plumbing only.
 */
public class SharePointConnector implements SourceConnector {

    private static final String CONNECTOR_TYPE = "sharepoint";

    @Override
    public FetchedDocument fetch(String sourceRef, ConnectorConfig config) throws ConnectorException {
        // stub — replace with real Microsoft Graph API call
        byte[] stubBytes = ("[SharePoint stub content for: " + sourceRef + "]").getBytes();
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
