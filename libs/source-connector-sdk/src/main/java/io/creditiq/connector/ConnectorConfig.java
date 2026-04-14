package io.creditiq.connector;

import java.util.Collections;
import java.util.Map;

/**
 * ConnectorConfig holds the per-deployment connector configuration loaded from
 * workflow-config.yaml. Connector implementations read credentials and endpoints
 * from this object rather than from environment variables directly.
 *
 * <p>Credentials in workflow-config.yaml are expressed as {@code ${ENV_VAR}} references
 * which are resolved before this object is constructed.
 */
public record ConnectorConfig(
        String connectorType,
        Map<String, String> properties
) {
    public ConnectorConfig {
        properties = Collections.unmodifiableMap(properties);
    }

    /** Convenience accessor — returns null if key absent. */
    public String get(String key) {
        return properties.get(key);
    }

    /** Convenience accessor with a default value. */
    public String get(String key, String defaultValue) {
        return properties.getOrDefault(key, defaultValue);
    }
}
