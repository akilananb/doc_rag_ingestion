package io.creditiq.connector;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SourceConnectorTest {

    /** Minimal mock connector used to verify the SDK interface contract. */
    static class MockConnector implements SourceConnector {

        @Override
        public FetchedDocument fetch(String sourceRef, ConnectorConfig config) {
            return new FetchedDocument(
                    sourceRef,
                    "mock",
                    "v1",
                    "mock document content".getBytes(),
                    "text/plain",
                    Map.of());
        }

        @Override
        public String connectorType() {
            return "mock";
        }
    }

    @Test
    void fetchReturnsFetchedDocument() {
        var connector = new MockConnector();
        var config = new ConnectorConfig("mock", Map.of("endpoint", "http://mock"));

        var result = connector.fetch("doc-001", config);

        assertEquals("doc-001", result.sourceRef());
        assertEquals("mock", result.sourceSystem());
        assertEquals("text/plain", result.detectedMimeType());
        assertTrue(result.rawBytes().length > 0);
    }

    @Test
    void connectorTypeReturnsMock() {
        assertEquals("mock", new MockConnector().connectorType());
    }
}
