package io.creditiq.connector.solace.verifier;

import com.solacesystems.jcsmp.BytesMessage;
import com.solacesystems.jcsmp.DeliveryMode;
import com.solacesystems.jcsmp.EndpointProperties;
import com.solacesystems.jcsmp.JCSMPException;
import com.solacesystems.jcsmp.JCSMPFactory;
import com.solacesystems.jcsmp.JCSMPProperties;
import com.solacesystems.jcsmp.JCSMPSession;
import com.solacesystems.jcsmp.JCSMPStreamingPublishEventHandler;
import com.solacesystems.jcsmp.Queue;
import com.solacesystems.jcsmp.XMLMessageProducer;
import io.creditiq.connector.ConnectorConfig;
import io.creditiq.connector.FetchedDocument;
import io.creditiq.connector.solace.SolaceConnector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.ListIterator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Standalone integration verifier for {@link SolaceConnector}.
 *
 * <p>Performs a real end-to-end connectivity check against a live Solace PubSub+ broker —
 * including TLS handshake, trust store validation, queue provisioning, message publish,
 * and payload round-trip assertion via {@code SolaceConnector.fetch()}.
 *
 * <p>Steps:
 * <ol>
 *   <li>Parse CLI args / load {@code connection.properties}</li>
 *   <li>Provision the test queue on the broker (idempotent — safe to re-run)</li>
 *   <li>Publish a unique {@code BytesMessage} via raw JCSMP and wait for broker ACK</li>
 *   <li>Fetch the message via {@link SolaceConnector} (the component under test)</li>
 *   <li>Assert {@code sourceSystem}, {@code sourceRef}, and {@code rawBytes} are correct</li>
 * </ol>
 *
 * <p>Exit codes: {@code 0} = all checks passed, {@code 1} = failure / assertion error.
 *
 * <p>Quick-start after running {@code scripts/setup-solace-tls.sh}:
 * <pre>
 *   ./mvnw -pl connectors/solace-verifier -am compile exec:java \
 *     -Dexec.args="--props scripts/certs/connection.properties --queue test-queue"
 * </pre>
 *
 * <p>Plain TCP (no TLS, useful for smoke-test before cert setup):
 * <pre>
 *   ./mvnw -pl connectors/solace-verifier -am compile exec:java \
 *     -Dexec.args="--host tcp://localhost:55555 --plain --queue test-queue"
 * </pre>
 */
public class SolaceVerifier {

    private static final Logger log = LoggerFactory.getLogger(SolaceVerifier.class);
    private static final int PUBLISH_ACK_TIMEOUT_SECS = 10;
    private static final String PROP_HOST = "host";
    private static final String PROP_VPN = "vpn";
    private static final String PROP_USERNAME = "username";
    private static final String PROP_PASSWORD = "password";
    private static final String PROP_TLS_ENABLED = "tls.enabled";
    private static final String PROP_TLS_VALIDATE_CERTIFICATE = "tls.validateCertificate";
    private static final String PROP_TLS_TRUST_STORE_PATH = "tls.trustStorePath";
    private static final String PROP_TLS_TRUST_STORE_PASSWORD = "tls.trustStorePassword";
    private static final String PROP_TLS_CLIENT_CERT_PATH = "tls.clientCertPath";
    private static final String PROP_TLS_CLIENT_KEY_PASSWORD = "tls.clientKeyPassword";
    private static final String PROP_SOLACE = "solace";
    private static final String DEFAULT_VPN = "default";
    private static final String DEFAULT_QUEUE = "creditiq-test-queue";
    private static final String DEFAULT_USERNAME = "";
    private static final String TLS_ENABLED_EXPLICIT = "enabled (explicit flag)";
    private static final String TLS_DISABLED_EXPLICIT = "disabled (explicit flag)";
    private static final String TLS_ENABLED_SCHEME = "enabled (tcps:// scheme)";
    private static final String TLS_DISABLED_SCHEME = "disabled (tcp:// scheme)";
    private static final String UNKNOWN_ARGUMENT_PREFIX = "Unknown argument: ";

    // ── entry point ────────────────────────────────────────────────────────────

    public static void main(String[] args) {
        Args parsed = Args.parse(args);

        log.info("");
        log.info("=== Solace TLS Connectivity Verifier ===");
        log.info("");

        Map<String, String> props = loadProperties(parsed.propsFile());

        // --host / --vpn / --user / --pass overrides take precedence over the props file
        if (parsed.host()     != null) props.put(PROP_HOST,     parsed.host());
        if (parsed.vpn()      != null) props.put(PROP_VPN,      parsed.vpn());
        if (parsed.username() != null) props.put(PROP_USERNAME, parsed.username());
        if (parsed.password() != null) props.put(PROP_PASSWORD, parsed.password());
        if (parsed.plain()) {
            props.put(PROP_TLS_ENABLED, Boolean.FALSE.toString());
        }

        if (parsed.skipTlsValidate()) {
            props.put(PROP_TLS_VALIDATE_CERTIFICATE, Boolean.FALSE.toString());
            log.warn("Certificate validation disabled (--skip-tls-validate)");
            log.info("");
        }

        printConfig(props, parsed.queue());

        String uniquePayload = "CreditIQ-TLS-Verify-" + UUID.randomUUID();
        byte[] expectedBytes = uniquePayload.getBytes(StandardCharsets.UTF_8);
        String testQueue = parsed.queue() + "-" + UUID.randomUUID().toString().substring(0, 8);

        try {
            JCSMPProperties jcsmpProps = buildJcsmpProperties(props);

            // ── Step 1: provision queue + publish via raw JCSMP ───────────────
            step("Provisioning queue and publishing test message...");
            publish(jcsmpProps, testQueue, expectedBytes);
            pass("Published to queue '{}' - broker ACK received.", testQueue);

            // ── Step 2: fetch via SolaceConnector (the component under test) ──
            step("Fetching message via SolaceConnector...");
            ConnectorConfig config = new ConnectorConfig(PROP_SOLACE, Map.copyOf(props));
            SolaceConnector connector = new SolaceConnector();
            FetchedDocument doc = connector.fetch(testQueue, config);
            pass("Message fetched. messageId={}", doc.version());

            // ── Step 3: assertions ────────────────────────────────────────────
            step("Asserting payload integrity...");
            check("doc.sourceSystem() == \"solace\"",
                    PROP_SOLACE.equals(doc.sourceSystem()));
            check("doc.sourceRef() == queue name",
                    testQueue.equals(doc.sourceRef()));
            if (!Arrays.equals(expectedBytes, doc.rawBytes())) {
                throw new AssertionError(String.format(
                    "payload round-trips intact (byte-for-byte) expected=%s actual=%s",
                    new String(expectedBytes, StandardCharsets.UTF_8),
                    new String(doc.rawBytes(), StandardCharsets.UTF_8)));
            }
            check("detectedMimeType is set",
                    doc.detectedMimeType() != null && !doc.detectedMimeType().isBlank());

            log.info("");
            log.info("ALL CHECKS PASSED - Solace TLS connectivity verified.");
            log.info("");
            System.exit(0);

        } catch (AssertionError e) {
            log.error("");
            log.error("ASSERTION FAILED: {}", e.getMessage());
            log.error("");
            System.exit(1);
        } catch (VerifierException e) {
            log.error("ERROR: {}", e.getMessage(), e);
            System.exit(1);
        } catch (Exception e) {
            log.error("ERROR: {}", e.getMessage(), e);
            System.exit(1);
        }
    }

    // ── publish via raw JCSMP ─────────────────────────────────────────────────

    private static void publish(JCSMPProperties props, String queueName, byte[] payload) throws Exception {
        JCSMPSession session = JCSMPFactory.onlyInstance().createSession(props);
        try {
            session.connect();

            // Idempotent queue provision
            Queue queue = JCSMPFactory.onlyInstance().createQueue(queueName);
            EndpointProperties epProps = new EndpointProperties();
            epProps.setPermission(EndpointProperties.PERMISSION_CONSUME);
            epProps.setAccessType(EndpointProperties.ACCESSTYPE_EXCLUSIVE);
            session.provision(queue, epProps, JCSMPSession.FLAG_IGNORE_ALREADY_EXISTS);

            // Publish a persistent BytesMessage — SolaceConnector reads msg.getBytes()
            BytesMessage msg = JCSMPFactory.onlyInstance().createMessage(BytesMessage.class);
            msg.setData(payload);
            msg.setDeliveryMode(DeliveryMode.PERSISTENT);

            CountDownLatch ackLatch = new CountDownLatch(1);
            AtomicReference<JCSMPException> publishError = new AtomicReference<>();

            XMLMessageProducer producer = session.getMessageProducer(new JCSMPStreamingPublishEventHandler() {
                @Override
                public void responseReceived(String messageID) {
                    ackLatch.countDown();
                }
                @Override
                public void handleError(String messageID, JCSMPException cause, long timestamp) {
                    publishError.set(cause);
                    ackLatch.countDown();
                }
            });

            producer.send(msg, queue);

            if (!ackLatch.await(PUBLISH_ACK_TIMEOUT_SECS, TimeUnit.SECONDS)) {
                throw new VerifierException("Timed out waiting for broker publish ACK (" + PUBLISH_ACK_TIMEOUT_SECS + "s)");
            }
            if (publishError.get() != null) {
                throw new VerifierException("Broker rejected publish", publishError.get());
            }

        } finally {
            session.closeSession();
        }
    }

    // ── JCSMP properties builder — mirrors SolaceConnector.buildProperties ────

    private static JCSMPProperties buildJcsmpProperties(Map<String, String> p) {
        JCSMPProperties props = new JCSMPProperties();
        String rawHost = get(p, PROP_HOST);
        props.setProperty(JCSMPProperties.HOST,     normalizeHost(rawHost));
        props.setProperty(JCSMPProperties.VPN_NAME, get(p, PROP_VPN, DEFAULT_VPN));
        props.setProperty(JCSMPProperties.USERNAME,  get(p, PROP_USERNAME, DEFAULT_USERNAME));
        props.setProperty(JCSMPProperties.PASSWORD,  get(p, PROP_PASSWORD, DEFAULT_USERNAME));

        String host = get(p, PROP_HOST, "");
        boolean tlsEnabled = Boolean.parseBoolean(get(p, PROP_TLS_ENABLED, Boolean.FALSE.toString()))
                || host.toLowerCase().startsWith("tcps://");

        if (tlsEnabled) {
            boolean validate = Boolean.parseBoolean(get(p, PROP_TLS_VALIDATE_CERTIFICATE, Boolean.TRUE.toString()));
            props.setProperty(JCSMPProperties.SSL_VALIDATE_CERTIFICATE, validate);

            String trustStorePath = get(p, PROP_TLS_TRUST_STORE_PATH, null);
            if (trustStorePath != null) {
                props.setProperty(JCSMPProperties.SSL_TRUST_STORE, trustStorePath);
                String trustPass = get(p, PROP_TLS_TRUST_STORE_PASSWORD, null);
                if (trustPass != null) {
                    props.setProperty(JCSMPProperties.SSL_TRUST_STORE_PASSWORD, trustPass);
                }
            }

            String clientCertPath = get(p, PROP_TLS_CLIENT_CERT_PATH, null);
            if (clientCertPath != null) {
                props.setProperty(JCSMPProperties.SSL_KEY_STORE, clientCertPath);
                String clientKeyPass = get(p, PROP_TLS_CLIENT_KEY_PASSWORD, null);
                if (clientKeyPass != null) {
                    props.setProperty(JCSMPProperties.SSL_KEY_STORE_PASSWORD, clientKeyPass);
                }
                props.setProperty(JCSMPProperties.AUTHENTICATION_SCHEME,
                        JCSMPProperties.AUTHENTICATION_SCHEME_CLIENT_CERTIFICATE);
            }
        }

        return props;
    }

    private static String normalizeHost(String host) {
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

    // ── properties loader ─────────────────────────────────────────────────────

    private static Map<String, String> loadProperties(String propsFile) {
        Map<String, String> map = new HashMap<>();

        if (propsFile != null) {
            Properties p = new Properties();
            try (FileInputStream fis = new FileInputStream(Paths.get(propsFile).toFile())) {
                p.load(fis);
                for (String key : p.stringPropertyNames()) {
                    map.put(key, p.getProperty(key).trim());
                }
            } catch (IOException e) {
                log.error("Cannot read properties file '{}': {}", propsFile, e.getMessage());
                System.exit(1);
            }
        }

        // Environment variable overrides (SOLACE_* names)
        overrideFromEnv(map, "SOLACE_HOST",        PROP_HOST);
        overrideFromEnv(map, "SOLACE_VPN",         PROP_VPN);
        overrideFromEnv(map, "SOLACE_USER",        PROP_USERNAME);
        overrideFromEnv(map, "SOLACE_PASS",        PROP_PASSWORD);
        overrideFromEnv(map, "SOLACE_TRUST_STORE", PROP_TLS_TRUST_STORE_PATH);
        overrideFromEnv(map, "SOLACE_TRUST_PASS",  PROP_TLS_TRUST_STORE_PASSWORD);
        overrideFromEnv(map, "SOLACE_TLS",         PROP_TLS_ENABLED);

        return map;
    }

    private static void overrideFromEnv(Map<String, String> map, String envVar, String propKey) {
        String val = System.getenv(envVar);
        if (val != null && !val.isBlank()) map.put(propKey, val);
    }

    // ── output helpers ────────────────────────────────────────────────────────

    private static void step(String msg, Object... args) {
        log.info("");
        log.info("[STEP]  " + msg, args);
    }

    private static void pass(String msg, Object... args) {
        log.info("[ OK ]  " + msg, args);
    }

    private static void check(String label, boolean condition) {
        if (!condition) throw new AssertionError(label);
        log.info("[ OK ]  {}", label);
    }

    private static void printConfig(Map<String, String> props, String queue) {
        log.info("  Host       : {}", props.getOrDefault(PROP_HOST, "<not set>"));
        log.info("  VPN        : {}", props.getOrDefault(PROP_VPN, DEFAULT_VPN));
        log.info("  Username   : {}", props.getOrDefault(PROP_USERNAME, "(anonymous)"));
        log.info("  TLS        : {}", deriveTlsStatus(props));
        log.info("  TrustStore : {}", props.getOrDefault(PROP_TLS_TRUST_STORE_PATH, "(system default)"));
        log.info("  Mutual TLS : {}", props.containsKey(PROP_TLS_CLIENT_CERT_PATH) ? "enabled" : "disabled");
        log.info("  Queue      : {}", queue);
        log.info("");
    }

    private static String deriveTlsStatus(Map<String, String> props) {
        String flag = props.get(PROP_TLS_ENABLED);
        String host = props.getOrDefault(PROP_HOST, "");
        if (Boolean.TRUE.toString().equalsIgnoreCase(flag)) return TLS_ENABLED_EXPLICIT;
        if (Boolean.FALSE.toString().equalsIgnoreCase(flag)) return TLS_DISABLED_EXPLICIT;
        if (host.toLowerCase().startsWith("tcps://")) return TLS_ENABLED_SCHEME;
        return TLS_DISABLED_SCHEME;
    }

    private static String get(Map<String, String> map, String key) {
        return map.get(key);
    }

    private static String get(Map<String, String> map, String key, String defaultValue) {
        return map.getOrDefault(key, defaultValue);
    }

    // ── CLI arg parser ────────────────────────────────────────────────────────

    record Args(
            String propsFile,
            String queue,
            String host,
            String vpn,
            String username,
            String password,
            boolean plain,
            boolean skipTlsValidate
    ) {
        static Args parse(String[] raw) {
            String propsFile = null;
            String queue     = DEFAULT_QUEUE;
            String host      = null;
            String vpn       = null;
            String username  = null;
            String password  = null;
            boolean plain    = false;
            boolean skipTls  = false;

            ListIterator<String> it = Arrays.asList(raw).listIterator();
            while (it.hasNext()) {
                String option = it.next();
                switch (option) {
                    case "--props" -> propsFile = requireValue(it, "--props");
                    case "--queue" -> queue = requireValue(it, "--queue");
                    case "--host" -> host = requireValue(it, "--host");
                    case "--vpn" -> vpn = requireValue(it, "--vpn");
                    case "--user", "--username" -> username = requireValue(it, option);
                    case "--pass", "--password" -> password = requireValue(it, option);
                    case "--plain" -> plain = true;
                    case "--skip-tls-validate" -> skipTls = true;
                    default -> {
                        log.error("{}{}", UNKNOWN_ARGUMENT_PREFIX, option);
                        printUsage();
                        System.exit(1);
                        return new Args(null, null, null, null, null, null, false, false);
                    }
                }
            }
            return new Args(propsFile, queue, host, vpn, username, password, plain, skipTls);
        }

        private static String requireValue(ListIterator<String> it, String option) {
            if (!it.hasNext()) {
                log.error("Missing value for {}", option);
                printUsage();
                System.exit(1);
                return null;
            }
            return it.next();
        }

        static void printUsage() {
            log.error("""
                    Usage: SolaceVerifier [OPTIONS]

                    Options:
                      --props <file>          Properties file (see scripts/certs/connection.properties)
                      --queue <name>          Queue name to test (default: creditiq-test-queue)
                      --host  <url>           Override host, e.g. tcps://localhost:55443
                      --vpn   <name>          Override VPN name
                      --user  <name>          Override username
                      --pass  <password>      Override password
                      --plain                 Force plain TCP even if props file sets TLS
                      --skip-tls-validate     Disable TLS certificate validation (dev only)

                    Env var overrides: SOLACE_HOST, SOLACE_VPN, SOLACE_USER, SOLACE_PASS,
                                       SOLACE_TRUST_STORE, SOLACE_TRUST_PASS, SOLACE_TLS

                    Example (TLS):
                      ./mvnw -pl connectors/solace-verifier -am compile exec:java \\
                        -Dexec.args="--props scripts/certs/connection.properties --queue test-queue"

                    Example (plain TCP):
                      ./mvnw -pl connectors/solace-verifier -am compile exec:java \\
                        -Dexec.args="--host tcp://localhost:55555 --queue test-queue"
                    """);
        }
    }

    private static final class VerifierException extends RuntimeException {
        VerifierException(String message) {
            super(message);
        }

        VerifierException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
