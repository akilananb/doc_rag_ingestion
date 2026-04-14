package io.creditiq.ingestion.camel;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.creditiq.ingestion.trigger.EventTriggerPayload;
import io.creditiq.ingestion.trigger.TriggerEventFactory;
import io.creditiq.ingestion.trigger.TriggerEvent;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Camel {@link Processor} that maps an inbound broker exchange to a {@link TriggerEvent}.
 *
 * <p>Extracts event fields from the Camel {@link Exchange} JSON body and delegates to
 * {@link TriggerEventFactory#buildEvent} for normalization. No bytes are fetched here —
 * {@code FetchDocumentActivity} inside the Temporal workflow is responsible for retrieving
 * document bytes from the source connector and writing them to StagingStore.
 *
 * <p>Expected JSON body fields (snake_case or camelCase):
 * <ul>
 *   <li>{@code connector_config_id}</li>
 *   <li>{@code source_system}</li>
 *   <li>{@code source_ref}</li>
 *   <li>{@code version} (optional)</li>
 *   <li>{@code metadata} (optional object)</li>
 * </ul>
 */
@Component
public class IngestionEventProcessor implements Processor {

    private final TriggerEventFactory triggerEventFactory;
    private final ObjectMapper objectMapper;

    public IngestionEventProcessor(TriggerEventFactory triggerEventFactory, ObjectMapper objectMapper) {
        this.triggerEventFactory = triggerEventFactory;
        this.objectMapper = objectMapper;
    }

    @Override
    public void process(Exchange exchange) {
        EventTriggerPayload payload = parsePayload(exchange.getIn().getBody());

        String connectorConfigId = requireField(payload.connectorConfigId(), "connector_config_id");
        String sourceSystem = requireField(payload.sourceSystem(), "source_system");
        String sourceRef = requireField(payload.sourceRef(), "source_ref");
        String version = payload.version() != null ? payload.version() : "";

        Map<String, String> metadata = normalizeMetadata(payload.metadata());

        TriggerEvent event = triggerEventFactory.buildEvent(
                connectorConfigId,
                sourceSystem,
                sourceRef,
                version,
                Instant.now(),
                metadata,
                null); // stagingKey is always null here; FetchDocumentActivity populates it

        exchange.getIn().setBody(event);
    }

    private EventTriggerPayload parsePayload(Object body) {
        if (body == null) {
            throw new IllegalArgumentException("Missing event payload body (expected JSON)");
        }
        try {
            if (body instanceof EventTriggerPayload payload) {
                return payload;
            }
            if (body instanceof String text) {
                return objectMapper.readValue(text, EventTriggerPayload.class);
            }
            return objectMapper.convertValue(body, EventTriggerPayload.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid event payload JSON: " + e.getMessage(), e);
        }
    }

    private String requireField(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required event payload field: " + name);
        }
        return value;
    }

    private Map<String, String> normalizeMetadata(Map<String, Object> metadata) {
        Map<String, String> result = new HashMap<>();
        if (metadata == null) return result;
        metadata.forEach((k, v) -> {
            if (k == null || v == null) return;
            result.put(k, v.toString());
        });
        return result;
    }
}
