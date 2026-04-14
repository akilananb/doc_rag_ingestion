package io.creditiq.ingestion.trigger;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TriggerEventFactoryTest {

    private static final Instant NOW = Instant.parse("2024-06-01T10:00:00Z");

    @Test
    void buildEvent_setsCorrectTriggerTypeAndFields() {
        TriggerEventFactory factory = new TriggerEventFactory("test-namespace");
        TriggerEvent event = factory.buildEvent(
                "mq-source-1", "docs-system-a", "doc-001", "v2", NOW,
                Map.of("broker_topic", "creditiq/ingest/docs"), null);

        assertEquals(TriggerType.EVENT, event.triggerType());
        assertEquals("mq-source-1", event.connectorConfigId());
        assertEquals("docs-system-a", event.sourceSystem());
        assertEquals("doc-001", event.sourceRef());
        assertEquals("v2", event.version());
        assertEquals(NOW, event.triggeredAt());
        assertEquals("creditiq/ingest/docs", event.metadata().get("broker_topic"));
        assertNotNull(event.documentRef());
        assertNull(event.documentRef().stagingKey());
        assertEquals("docs-system-a", event.documentRef().sourceType());
    }

    @Test
    void buildPoll_setsCorrectTriggerTypeAndFields() {
        TriggerEventFactory factory = new TriggerEventFactory("test-namespace");
        TriggerEvent event = factory.buildPoll(
                "filenet-main", "filenet-main", "FN-DOC-001", "2024-05-31T09:00:00Z", NOW);

        assertEquals(TriggerType.POLL, event.triggerType());
        assertEquals("filenet-main", event.connectorConfigId());
        assertEquals("filenet-main", event.sourceSystem());
        assertEquals("FN-DOC-001", event.sourceRef());
        assertEquals("2024-05-31T09:00:00Z", event.version());
        assertEquals(NOW, event.triggeredAt());
        assertNotNull(event.documentRef());
        assertNull(event.documentRef().stagingKey());
    }

    @Test
    void buildManual_includesStagingKeyMetadata() {
        TriggerEventFactory factory = new TriggerEventFactory("test-namespace");
        TriggerEvent event = factory.buildManual(
                "manual-uploads",
                "manual-uploads",
                "sk-db-uuid-xyz",
                NOW,
                Map.of("filename", "invoice.pdf", "mime_type", "application/pdf"));

        assertEquals(TriggerType.MANUAL, event.triggerType());
        assertEquals("sk-db-uuid-xyz", event.metadata().get("staging_key"));
        assertEquals("invoice.pdf", event.metadata().get("filename"));
        assertEquals("application/pdf", event.mimeType());
        assertNotNull(event.documentRef());
        assertEquals("sk-db-uuid-xyz", event.documentRef().stagingKey());
        assertEquals("upload-store", event.documentRef().sourceType());
        assertEquals("application/pdf", event.documentRef().mimeType());
    }
}

