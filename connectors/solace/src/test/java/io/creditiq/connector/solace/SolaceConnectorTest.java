package io.creditiq.connector.solace;

import com.solacesystems.jcsmp.BytesXMLMessage;
import com.solacesystems.jcsmp.ConsumerFlowProperties;
import com.solacesystems.jcsmp.EndpointProperties;
import com.solacesystems.jcsmp.FlowReceiver;
import com.solacesystems.jcsmp.JCSMPException;
import com.solacesystems.jcsmp.JCSMPProperties;
import com.solacesystems.jcsmp.JCSMPSession;
import com.solacesystems.jcsmp.XMLMessageListener;
import io.creditiq.connector.ConnectorConfig;
import io.creditiq.connector.ConnectorException;
import io.creditiq.connector.FetchedDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SolaceConnectorTest {

        private static final String SOLACE = "solace";
        private static final String TCP_HOST = "tcp://broker:55555";
        private static final String TCPS_HOST = "tcps://secure-broker:55443";
        private static final String QUEUE = "queue";
        private static final String TEST_QUEUE = "test-queue";
        private static final String INGEST_QUEUE = "creditiq/ingest";

    @Mock
    JCSMPSession session;

    @Mock
    FlowReceiver flowReceiver;

    @Mock
    BytesXMLMessage message;

    /**
     * Creates a connector whose JCSMP session is replaced with the {@link #session} mock.
     * Also stubs {@code session.createFlow()} to return {@link #flowReceiver}.
     * Optionally captures the {@link JCSMPProperties} that were built from the config.
     */
    private SolaceConnector connectorWithMockedSession(AtomicReference<JCSMPProperties> capture)
            throws JCSMPException {
        when(session.createFlow(
                        (XMLMessageListener) isNull(),
                        any(ConsumerFlowProperties.class),
                        (EndpointProperties) isNull()))
                .thenReturn(flowReceiver);
        return new SolaceConnector(props -> {
            if (capture != null) capture.set(props);
            return session;
        });
    }

    // -------------------------------------------------------------------------
    // connectorType
    // -------------------------------------------------------------------------

    @Test
    void connectorTypeIsSolace() {
                assertEquals(SOLACE, new SolaceConnector(p -> session).connectorType());
    }

    // -------------------------------------------------------------------------
    // Input validation
    // -------------------------------------------------------------------------

    @Test
    void fetchThrowsConnectorExceptionWhenHostMissing() {
        SolaceConnector connector = new SolaceConnector(p -> session);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of("vpn", "test-vpn"));
        ConnectorException ex = assertThrows(ConnectorException.class,
                () -> connector.fetch("my-queue", config));
        assertTrue(ex.getMessage().contains("host"), "Error message should mention 'host'");
    }

    // -------------------------------------------------------------------------
    // Successful fetch
    // -------------------------------------------------------------------------

    @Test
    void fetchReturnsDocumentWithCorrectFields() throws Exception {
        byte[] payload = "document content".getBytes();
        when(message.getBytes()).thenReturn(payload);
        when(message.getMessageId()).thenReturn("msg-42");
        when(flowReceiver.receive(anyInt())).thenReturn(message);

        SolaceConnector connector = connectorWithMockedSession(null);
                ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of(
                "host", TCP_HOST,
                "vpn", "prod",
                "username", "svc-user",
                "password", "secret"
        ));

        FetchedDocument doc = connector.fetch(INGEST_QUEUE, config);

        assertEquals(INGEST_QUEUE, doc.sourceRef());
        assertEquals(SOLACE, doc.sourceSystem());
        assertEquals("msg-42", doc.version());
        assertArrayEquals(payload, doc.rawBytes());
        assertEquals("application/octet-stream", doc.detectedMimeType());
    }

    @Test
    void fetchAcknowledgesMessageAndReleasesResources() throws Exception {
        when(message.getBytes()).thenReturn(new byte[0]);
        when(message.getMessageId()).thenReturn("msg-1");
        when(flowReceiver.receive(anyInt())).thenReturn(message);

        SolaceConnector connector = connectorWithMockedSession(null);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of("host", TCP_HOST));

        connector.fetch(QUEUE, config);

        verify(session).connect();
        verify(message).ackMessage();
        verify(flowReceiver).close();
        verify(session).closeSession();
    }

    // -------------------------------------------------------------------------
    // Error handling and resource cleanup
    // -------------------------------------------------------------------------

    @Test
    void fetchThrowsConnectorExceptionOnMessageTimeout() throws Exception {
        when(flowReceiver.receive(anyInt())).thenReturn(null); // broker timeout

        SolaceConnector connector = connectorWithMockedSession(null);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of("host", TCP_HOST));

        ConnectorException ex = assertThrows(ConnectorException.class,
                () -> connector.fetch(TEST_QUEUE, config));
        assertTrue(ex.getMessage().contains("Timed out"));
        verify(session).closeSession(); // session still closed on timeout
    }

    @Test
    void sessionAlwaysClosedEvenWhenCreateFlowThrows() throws Exception {
        when(session.createFlow(
                        (XMLMessageListener) isNull(),
                        any(ConsumerFlowProperties.class),
                        (EndpointProperties) isNull()))
                .thenThrow(new JCSMPException("broker error"));
        SolaceConnector connector = new SolaceConnector(props -> session);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of("host", TCP_HOST));

        assertThrows(ConnectorException.class, () -> connector.fetch("q", config));
        verify(session).closeSession();
    }

    // -------------------------------------------------------------------------
    // TLS detection
    // -------------------------------------------------------------------------

    @Test
    void tlsAppliedAutomaticallyForTcpsScheme() throws Exception {
        when(flowReceiver.receive(anyInt())).thenReturn(message);
        when(message.getBytes()).thenReturn(new byte[0]);
        when(message.getMessageId()).thenReturn("id-1");

        AtomicReference<JCSMPProperties> captured = new AtomicReference<>();
        SolaceConnector connector = connectorWithMockedSession(captured);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of(
                "host", TCPS_HOST
        ));

        connector.fetch(QUEUE, config);

        assertNotNull(captured.get().getProperty(JCSMPProperties.SSL_VALIDATE_CERTIFICATE),
                "SSL_VALIDATE_CERTIFICATE must be set when host uses tcps://");
        assertEquals(Boolean.TRUE,
                captured.get().getProperty(JCSMPProperties.SSL_VALIDATE_CERTIFICATE));
    }

    @Test
    void tlsAppliedWhenExplicitFlagSetOnPlainTcpHost() throws Exception {
        when(flowReceiver.receive(anyInt())).thenReturn(message);
        when(message.getBytes()).thenReturn(new byte[0]);
        when(message.getMessageId()).thenReturn("id-2");

        AtomicReference<JCSMPProperties> captured = new AtomicReference<>();
        SolaceConnector connector = connectorWithMockedSession(captured);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of(
                "host", TCP_HOST,
                "tls.enabled", "true",
                "tls.validateCertificate", "false"
        ));

        connector.fetch(QUEUE, config);

        assertEquals(Boolean.FALSE,
                captured.get().getProperty(JCSMPProperties.SSL_VALIDATE_CERTIFICATE));
    }

    @Test
    void tlsNotAppliedForPlainTcpWithoutFlag() throws Exception {
        when(flowReceiver.receive(anyInt())).thenReturn(message);
        when(message.getBytes()).thenReturn(new byte[0]);
        when(message.getMessageId()).thenReturn("id-3");

        AtomicReference<JCSMPProperties> captured = new AtomicReference<>();
        SolaceConnector connector = connectorWithMockedSession(captured);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of(
                "host", TCP_HOST
        ));

        connector.fetch(QUEUE, config);

        // SSL_TRUST_STORE has a JCSMP default of "" — check our code didn't overwrite it
        // with an actual path (which only happens inside configureTls()).
        String trustStore = (String) captured.get().getProperty(JCSMPProperties.SSL_TRUST_STORE);
        assertTrue(trustStore == null || trustStore.isEmpty(),
                "SSL_TRUST_STORE must be empty/unset for plain TCP without tls.enabled flag");
    }

    // -------------------------------------------------------------------------
    // TLS property mapping
    // -------------------------------------------------------------------------

    @Test
    void oneTlsTrustStorePropertiesApplied() throws Exception {
        when(flowReceiver.receive(anyInt())).thenReturn(message);
        when(message.getBytes()).thenReturn(new byte[0]);
        when(message.getMessageId()).thenReturn("id-4");

        AtomicReference<JCSMPProperties> captured = new AtomicReference<>();
        SolaceConnector connector = connectorWithMockedSession(captured);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of(
                "host", "tcps://broker:55443",
                "tls.trustStorePath", "/etc/ssl/truststore.jks",
                "tls.trustStorePassword", "changeit"
        ));

        connector.fetch(QUEUE, config);

        JCSMPProperties props = captured.get();
        assertEquals("/etc/ssl/truststore.jks", props.getProperty(JCSMPProperties.SSL_TRUST_STORE));
        assertEquals("changeit", props.getProperty(JCSMPProperties.SSL_TRUST_STORE_PASSWORD));
    }

    @Test
    void mutualTlsAppliesClientCertAndSetsAuthScheme() throws Exception {
        when(flowReceiver.receive(anyInt())).thenReturn(message);
        when(message.getBytes()).thenReturn(new byte[0]);
        when(message.getMessageId()).thenReturn("id-5");

        AtomicReference<JCSMPProperties> captured = new AtomicReference<>();
        SolaceConnector connector = connectorWithMockedSession(captured);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of(
                "host", "tcps://broker:55443",
                "tls.clientCertPath", "/etc/ssl/client-keystore.jks",
                "tls.clientKeyPassword", "keypass"
        ));

        connector.fetch(QUEUE, config);

        JCSMPProperties props = captured.get();
        assertEquals("/etc/ssl/client-keystore.jks",
                props.getProperty(JCSMPProperties.SSL_KEY_STORE));
        assertEquals("keypass",
                props.getProperty(JCSMPProperties.SSL_KEY_STORE_PASSWORD));
        assertEquals(JCSMPProperties.AUTHENTICATION_SCHEME_CLIENT_CERTIFICATE,
                props.getProperty(JCSMPProperties.AUTHENTICATION_SCHEME));
    }

    @Test
    void brokerCredentialsAppliedToProperties() throws Exception {
        when(flowReceiver.receive(anyInt())).thenReturn(message);
        when(message.getBytes()).thenReturn(new byte[0]);
        when(message.getMessageId()).thenReturn("id-6");

        AtomicReference<JCSMPProperties> captured = new AtomicReference<>();
        SolaceConnector connector = connectorWithMockedSession(captured);
        ConnectorConfig config = new ConnectorConfig(SOLACE, Map.of(
                "host", TCP_HOST,
                "vpn", "my-vpn",
                "username", "svc-account",
                "password", "s3cr3t"
        ));

        connector.fetch(QUEUE, config);

        JCSMPProperties props = captured.get();
        assertEquals("broker:55555", props.getProperty(JCSMPProperties.HOST));
        assertEquals("my-vpn", props.getProperty(JCSMPProperties.VPN_NAME));
        assertEquals("svc-account", props.getProperty(JCSMPProperties.USERNAME));
        assertEquals("s3cr3t", props.getProperty(JCSMPProperties.PASSWORD));
    }
}
