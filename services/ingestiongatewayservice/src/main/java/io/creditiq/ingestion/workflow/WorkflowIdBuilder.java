package io.creditiq.ingestion.workflow;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Builds deterministic Temporal workflow IDs for ingestion jobs.
 *
 * <p>The ID is {@code SHA-256(sourceSystem + ":" + sourceRef + ":" + version)} encoded
 * as a lowercase hex string.  Using this as the Temporal workflow ID in combination with
 * {@code WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE} ensures that the same document version
 * is never processed more than once, even if the ingestion trigger fires multiple times.
 *
 * <h2>Uniqueness properties</h2>
 * <ul>
 *   <li>Same sourceSystem + sourceRef + version always produces the same ID (idempotent).</li>
 *   <li>Different versions of the same document produce different IDs — correct re-ingestion.</li>
 *   <li>Collision resistance inherited from SHA-256.</li>
 * </ul>
 */
@Component
public class WorkflowIdBuilder {

    private static final String ALGORITHM = "SHA-256";

    /**
     * Compute a stable workflow ID for the given document coordinates.
     *
     * @param sourceSystem  stable connector config id (e.g. "filenet-main")
     * @param sourceRef     connector-specific document reference (e.g. FileNet GUID)
     * @param version       document version string (empty string is allowed but not recommended)
     * @return 64-character lowercase hex SHA-256 digest
     */
    public String build(String sourceSystem, String sourceRef, String version) {
        String input = sourceSystem + ":" + sourceRef + ":" + version;
        try {
            MessageDigest digest = MessageDigest.getInstance(ALGORITHM);
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is guaranteed by the Java specification — this cannot happen.
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
