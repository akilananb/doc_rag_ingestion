package io.creditiq.ingestion.trigger;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * Canonical JSON payload for event-triggered ingestion messages.
 *
 * <p>Expected JSON body fields (snake_case or camelCase):
 * <ul>
 *   <li>connector_config_id</li>
 *   <li>source_system</li>
 *   <li>source_ref</li>
 *   <li>version (optional)</li>
 *   <li>metadata (optional object)</li>
 * </ul>
 */
public record EventTriggerPayload(
        @JsonProperty("connector_config_id") String connectorConfigId,
        @JsonProperty("source_system") String sourceSystem,
        @JsonProperty("source_ref") String sourceRef,
        String version,
        Map<String, Object> metadata) {
}
