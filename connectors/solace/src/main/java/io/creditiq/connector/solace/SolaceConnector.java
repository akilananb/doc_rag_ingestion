package io.creditiq.connector.solace;

import com.solacesystems.jcsmp.BytesXMLMessage;
import com.solacesystems.jcsmp.BytesMessage;
import com.solacesystems.jcsmp.ConsumerFlowProperties;
import com.solacesystems.jcsmp.FlowReceiver;
import com.solacesystems.jcsmp.JCSMPException;
import com.solacesystems.jcsmp.JCSMPFactory;
import com.solacesystems.jcsmp.JCSMPProperties;
import com.solacesystems.jcsmp.JCSMPSession;
import com.solacesystems.jcsmp.Queue;
import io.creditiq.connector.ConnectorConfig;
import io.creditiq.connector.ConnectorException;
import io.creditiq.connector.FetchedDocument;
import io.creditiq.connector.SourceConnector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.net.URI;
import java.util.function.Function;

/**
 * Solace PubSub+ connector.
 *
 * <p>Fetches a single message from a Solace queue identified by {@code sourceRef}
 * (queue name). Supports both plain TCP and TLS connections, including mutual TLS
 * with client certificates.
 *
 * <p>Required config properties:
 * <ul>
 *   <li>{@code host} — broker URL, e.g. {@code tcp://broker:55555} or {@code tcps://broker:55443}</li>
 *   <li>{@code vpn} — message VPN name (default: {@code default})</li>
 *   <li>{@code username} — client username</li>
 *   <li>{@code password} — client password</li>
 * </ul>
 *
 * <p>Optional TLS properties (auto-enabled when host starts with {@code tcps://}):
 * <ul>
 *   <li>{@code tls.enabled} — explicit TLS toggle (overrides scheme detection)</li>
 *   <li>{@code tls.validateCertificate} — validate server certificate (default: {@code true})</li>
 *   <li>{@code tls.trustStorePath} — path to JKS/PKCS12 trust store</li>
 *   <li>{@code tls.trustStorePassword} — trust store password</li>
 *   <li>{@code tls.clientCertPath} — client key store path (enables mutual TLS)</li>
 *   <li>{@code tls.clientKeyPassword} — client key store password</li>
 * </ul>
 */
public class SolaceConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(SolaceConnector.class);
    private static final int RECEIVE_TIMEOUT_MS = 5_000;
    private static final String CONNECTOR_TYPE = "solace";

    private final Function<JCSMPProperties, JCSMPSession> sessionFactory;

    /** Production constructor — creates real JCSMP sessions via {@link JCSMPFactory}. */
    public SolaceConnector() {
        this.sessionFactory = props -> {
            try {
                return JCSMPFactory.onlyInstance().createSession(props);
            } catch (Exception e) {
                throw new RuntimeException("Failed to create JCSMP session", e);
            }
        };
    }

    /** Package-private constructor for testing — allows session injection. */
    SolaceConnector(Function<JCSMPProperties, JCSMPSession> sessionFactory) {
        this.sessionFactory = sessionFactory;
    }

    @Override
    public String connectorType() {
        return CONNECTOR_TYPE;
    }

    @Override
    public FetchedDocument fetch(String sourceRef, ConnectorConfig config) throws ConnectorException {
        JCSMPProperties props = buildProperties(config);

        JCSMPSession session;
        try {
            session = sessionFactory.apply(props);
        } catch (RuntimeException e) {
            throw new ConnectorException("Failed to create Solace session: " + e.getMessage(), e);
        }

        FlowReceiver receiver = null;
        try {
            session.connect();

            Queue queue = JCSMPFactory.onlyInstance().createQueue(sourceRef);
            ConsumerFlowProperties flowProps = new ConsumerFlowProperties();
            flowProps.setEndpoint(queue);
            flowProps.setAckMode(JCSMPProperties.SUPPORTED_MESSAGE_ACK_CLIENT);

            receiver = session.createFlow(null, flowProps, null);
            receiver.start();

            BytesXMLMessage msg = receiver.receive(RECEIVE_TIMEOUT_MS);
            if (msg == null) {
                throw new ConnectorException("Timed out waiting for message on queue: " + sourceRef);
            }

            byte[] payload = extractPayload(msg);
            String messageId = msg.getMessageId() != null ? msg.getMessageId() : "unknown";
            msg.ackMessage();

            log.debug("Fetched message {} from Solace queue {}", messageId, sourceRef);
            return new FetchedDocument(
                    sourceRef,
                    CONNECTOR_TYPE,
                    messageId,
                    payload,
                    "application/octet-stream",
                    Map.of("connector", CONNECTOR_TYPE, "queue", sourceRef, "messageId", messageId)
            );

        } catch (JCSMPException e) {
            throw new ConnectorException("Solace fetch failed for queue '" + sourceRef + "': " + e.getMessage(), e);
        } finally {
            if (receiver != null) {
                receiver.close();
            }
            session.closeSession();
        }
    }

    private byte[] extractPayload(BytesXMLMessage msg) {
        if (msg instanceof BytesMessage bytesMessage && bytesMessage.getData() != null) {
            return bytesMessage.getData();
        }
        byte[] bytes = msg.getBytes();
        return bytes != null ? bytes : new byte[0];
    }

    /**
     * Translates {@link ConnectorConfig} properties into a {@link JCSMPProperties} object,
     * including optional TLS settings.
     */
    private JCSMPProperties buildProperties(ConnectorConfig config) throws ConnectorException {
        String host = config.get("host");
        if (host == null || host.isBlank()) {
            throw new ConnectorException("Solace config missing required property: host");
        }

        JCSMPProperties props = new JCSMPProperties();
        props.setProperty(JCSMPProperties.HOST, normalizeHost(host));
        props.setProperty(JCSMPProperties.VPN_NAME, config.get("vpn", "default"));
        props.setProperty(JCSMPProperties.USERNAME, config.get("username", ""));
        props.setProperty(JCSMPProperties.PASSWORD, config.get("password", ""));

        if (isTlsEnabled(host, config)) {
            configureTls(props, config);
        }

        return props;
    }

    /**
     * TLS is enabled if {@code tls.enabled=true} is set, or if the host URL uses
     * the {@code tcps://} scheme.
     */
    private boolean isTlsEnabled(String host, ConnectorConfig config) {
        String flag = config.get("tls.enabled");
        if (flag != null) {
            return Boolean.parseBoolean(flag);
        }
        return host.toLowerCase().startsWith("tcps://");
    }

    private String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        if (!host.contains("://")) {
            return host;
        }

        URI uri = URI.create(host);
        if (uri.getHost() == null) {
            return host;
        }
        if (uri.getPort() > 0) {
            return uri.getHost() + ":" + uri.getPort();
        }
        return uri.getHost();
    }

    /**
     * Applies TLS properties to {@code props}.
     *
     * <p>Configures:
     * <ol>
     *   <li>Certificate validation (default on)</li>
     *   <li>Server trust store (one-way TLS)</li>
     *   <li>Client key store + client-certificate auth scheme (mutual TLS)</li>
     * </ol>
     */
    private void configureTls(JCSMPProperties props, ConnectorConfig config) {
        boolean validateCert = Boolean.parseBoolean(config.get("tls.validateCertificate", "true"));
        props.setProperty(JCSMPProperties.SSL_VALIDATE_CERTIFICATE, validateCert);

        // One-way TLS: trust store
        String trustStorePath = config.get("tls.trustStorePath");
        if (trustStorePath != null) {
            props.setProperty(JCSMPProperties.SSL_TRUST_STORE, trustStorePath);
            String trustStorePassword = config.get("tls.trustStorePassword");
            if (trustStorePassword != null) {
                props.setProperty(JCSMPProperties.SSL_TRUST_STORE_PASSWORD, trustStorePassword);
            }
        }

        // Mutual TLS: client certificate
        String clientCertPath = config.get("tls.clientCertPath");
        if (clientCertPath != null) {
            props.setProperty(JCSMPProperties.SSL_KEY_STORE, clientCertPath);
            String clientKeyPassword = config.get("tls.clientKeyPassword");
            if (clientKeyPassword != null) {
                props.setProperty(JCSMPProperties.SSL_KEY_STORE_PASSWORD, clientKeyPassword);
            }
            props.setProperty(JCSMPProperties.AUTHENTICATION_SCHEME,
                    JCSMPProperties.AUTHENTICATION_SCHEME_CLIENT_CERTIFICATE);
        }

        log.debug("TLS configured: validateCert={}, trustStore={}, mutualTls={}",
                validateCert, trustStorePath != null, clientCertPath != null);
    }
}
