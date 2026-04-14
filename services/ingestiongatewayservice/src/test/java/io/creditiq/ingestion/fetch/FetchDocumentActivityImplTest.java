package io.creditiq.ingestion.fetch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.creditiq.connector.ConnectorException;
import io.creditiq.connector.FetchedDocument;
import io.creditiq.connector.SourceConnector;
import io.creditiq.ingestion.activity.FetchDocumentActivityImpl;
import io.creditiq.ingestion.config.IngestionGatewayProperties;
import io.creditiq.ingestion.trigger.DocumentRef;
import io.creditiq.ingestion.trigger.TriggerEvent;
import io.creditiq.ingestion.trigger.TriggerType;
import io.creditiq.staging.StagingException;
import io.creditiq.staging.StagingStore;

/**
 * Unit tests for {@link FetchDocumentActivityImpl}.
 *
 * <p>Verifies that the blocking connector.fetch() now lives inside a Temporal activity
 * (not in the Camel processor thread) — fixing Architecture Flaw #2.
 */
class FetchDocumentActivityImplTest {

    private SourceConnector connector;
    private StagingStore stagingStore;
    private FetchDocumentActivityImpl activity;

    @BeforeEach
    void setUp() {
        connector = mock(SourceConnector.class);
        when(connector.connectorType()).thenReturn("sharepoint");
        stagingStore = mock(StagingStore.class);
        activity = new FetchDocumentActivityImpl(
                buildProperties("cfg-sharepoint", "sharepoint"),
                Map.of("sharepoint", connector),
                stagingStore);
    }

    @Test
    void fetchDocument_happyPath_fetchesAndStagesBytes() throws Exception {
        TriggerEvent event = buildEvent("cfg-sharepoint", "sharepoint", "sites/HR/policy.pdf");
        FetchedDocument fetched = new FetchedDocument(
                "sites/HR/policy.pdf", "sharepoint", "v1",
                "content".getBytes(), "application/pdf", Map.of());
        when(connector.fetch(eq("sites/HR/policy.pdf"), any(io.creditiq.connector.ConnectorConfig.class)))
                .thenReturn(fetched);
        when(stagingStore.write("sites/HR/policy.pdf", "content".getBytes(), "application/pdf"))
                .thenReturn("stage-key-abc");

        DocumentRef result = activity.fetchDocument(event);

        assertEquals("stage-key-abc", result.stagingKey());
        assertEquals("application/pdf", result.mimeType());
        assertEquals("sites/HR/policy.pdf", result.sourceRef());
        assertEquals("sharepoint", result.sourceType());
        assertEquals("cfg-sharepoint", result.connectorConfigId());
    }

    @Test
    void fetchDocument_uploadStoreAlreadyStaged_returnsRefUnchanged() throws Exception {
        DocumentRef ref = new DocumentRef(
                "upload-store", "upload-uuid-1", "cfg-sharepoint", "existing-stage-key", "application/pdf");
        TriggerEvent event = buildEventWithRef("cfg-sharepoint", ref);

        DocumentRef result = activity.fetchDocument(event);

        assertSame(ref, result);
        verify(connector, never()).fetch(anyString(), any());
        verifyNoInteractions(stagingStore);
    }

    @Test
    void fetchDocument_uploadStoreAlreadyStaged_backfillsMimeTypeFromMetadata() throws Exception {
        DocumentRef ref = new DocumentRef(
                "upload-store", "upload-uuid-3", "cfg-sharepoint", "existing-stage-key", "");
        TriggerEvent event = new TriggerEvent(
                "cfg-sharepoint", TriggerType.MANUAL, ref.sourceType(),
                ref.sourceRef(), "", "", Instant.now(),
                Map.of("mime_type", "application/pdf"), ref, "");

        DocumentRef result = activity.fetchDocument(event);

        assertEquals("application/pdf", result.mimeType());
        assertEquals("existing-stage-key", result.stagingKey());
        verify(connector, never()).fetch(anyString(), any());
        verifyNoInteractions(stagingStore);
    }

    @Test
    void fetchDocument_uploadStoreNoStagingKey_throwsIllegalStateException() throws Exception {
        DocumentRef ref = new DocumentRef("upload-store", "upload-uuid-2", "cfg-sharepoint", null, "");
        TriggerEvent event = buildEventWithRef("cfg-sharepoint", ref);

        assertThrows(IllegalStateException.class, () -> activity.fetchDocument(event));
        verify(connector, never()).fetch(anyString(), any());
        verifyNoInteractions(stagingStore);
    }

    @Test
    void fetchDocument_unknownConnectorConfigId_throwsIllegalArgumentException() throws Exception {
        TriggerEvent event = buildEvent("no-such-cfg", "sharepoint", "file.pdf");

        assertThrows(IllegalArgumentException.class, () -> activity.fetchDocument(event));
        verify(connector, never()).fetch(anyString(), any());
        verifyNoInteractions(stagingStore);
    }

    @Test
    void fetchDocument_unknownConnectorType_throwsIllegalArgumentException() {
        FetchDocumentActivityImpl actWithWrongType = new FetchDocumentActivityImpl(
                buildProperties("cfg-orphan", "no-such-type"),
                Map.of("sharepoint", connector),   // connector is registered as "sharepoint", not "no-such-type"
                stagingStore);
        TriggerEvent event = buildEvent("cfg-orphan", "no-such-type", "doc.docx");

        assertThrows(IllegalArgumentException.class, () -> actWithWrongType.fetchDocument(event));
        verifyNoInteractions(stagingStore);
    }

    @Test
    void fetchDocument_connectorThrowsConnectorException_wrapsInRuntimeException() throws Exception {
        TriggerEvent event = buildEvent("cfg-sharepoint", "sharepoint", "slow.pdf");
        when(connector.fetch(anyString(), any())).thenThrow(new ConnectorException("connection timeout"));

        RuntimeException ex = assertThrows(RuntimeException.class, () -> activity.fetchDocument(event));
        assertTrue(ex.getMessage().contains("slow.pdf"));
        verifyNoInteractions(stagingStore);
    }

    @Test
    void fetchDocument_stagingStoreThrows_wrapsInRuntimeException() throws Exception {
        TriggerEvent event = buildEvent("cfg-sharepoint", "sharepoint", "large.pdf");
        FetchedDocument fetched = new FetchedDocument(
                "large.pdf", "sharepoint", "v2", new byte[]{1, 2, 3}, "application/pdf", Map.of());
        when(connector.fetch(anyString(), any())).thenReturn(fetched);
        when(stagingStore.write(anyString(), any(), anyString())).thenThrow(new StagingException("disk full"));

        RuntimeException ex = assertThrows(RuntimeException.class, () -> activity.fetchDocument(event));
        assertTrue(ex.getMessage().contains("large.pdf"));
    }

    @Test
    void fetchDocument_connectorSettingsAndCredentialsMerged_passedToConnector() throws Exception {
        IngestionGatewayProperties.ConnectorConfig cfg = new IngestionGatewayProperties.ConnectorConfig();
        cfg.setId("cfg-s3");
        cfg.setConnectorType("s3");
        cfg.setCredentials(Map.of("aws_access_key", "AKIA123"));
        cfg.setSettings(Map.of("bucket", "documents", "region", "us-east-1"));
        IngestionGatewayProperties.TriggerConfig trigger = new IngestionGatewayProperties.TriggerConfig();
        trigger.setType(TriggerType.MANUAL);
        cfg.setTrigger(trigger);

        SourceConnector s3Connector = mock(SourceConnector.class);
        when(s3Connector.connectorType()).thenReturn("s3");

        IngestionGatewayProperties props = new IngestionGatewayProperties();
        props.setVersion("1");
        props.setConnectors(List.of(cfg));

        FetchDocumentActivityImpl act = new FetchDocumentActivityImpl(props, Map.of("s3", s3Connector), stagingStore);
        TriggerEvent event = buildEvent("cfg-s3", "s3", "s3://bucket/doc.pdf");

        FetchedDocument fetched = new FetchedDocument(
                "s3://bucket/doc.pdf", "s3", "v1", new byte[]{42}, "application/pdf", Map.of());
        when(s3Connector.fetch(eq("s3://bucket/doc.pdf"), any(io.creditiq.connector.ConnectorConfig.class))).thenReturn(fetched);
        when(stagingStore.write(anyString(), any(), anyString())).thenReturn("key-xyz");

        act.fetchDocument(event);

        verify(s3Connector).fetch(eq("s3://bucket/doc.pdf"), argThat(sdkCfg -> {
            Map<String, String> p = sdkCfg.properties();
            return "AKIA123".equals(p.get("aws_access_key"))
                    && "documents".equals(p.get("bucket"))
                    && "us-east-1".equals(p.get("region"));
        }));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static IngestionGatewayProperties buildProperties(String configId, String connectorType) {
        IngestionGatewayProperties.ConnectorConfig cfg = new IngestionGatewayProperties.ConnectorConfig();
        cfg.setId(configId);
        cfg.setConnectorType(connectorType);
        IngestionGatewayProperties.TriggerConfig trigger = new IngestionGatewayProperties.TriggerConfig();
        trigger.setType(TriggerType.MANUAL);
        cfg.setTrigger(trigger);

        IngestionGatewayProperties props = new IngestionGatewayProperties();
        props.setVersion("1");
        props.setConnectors(List.of(cfg));
        return props;
    }

    private static TriggerEvent buildEvent(String connectorConfigId, String sourceSystem, String sourceRef) {
        DocumentRef ref = new DocumentRef(sourceSystem, sourceRef, connectorConfigId, null, "");
        return new TriggerEvent(
                connectorConfigId, TriggerType.EVENT, sourceSystem, sourceRef,
                "v1", "", Instant.now(), Map.of(), ref, "");
    }

    private static TriggerEvent buildEventWithRef(String connectorConfigId, DocumentRef ref) {
        return new TriggerEvent(
                connectorConfigId, TriggerType.MANUAL, ref.sourceType(),
                ref.sourceRef(), "", "", Instant.now(), Map.of(), ref, "");
    }
}
