package io.creditiq.ingestion.camel;

import io.creditiq.ingestion.config.IngestionGatewayProperties;
import io.creditiq.ingestion.trigger.TriggerType;
import io.creditiq.ingestion.workflow.IngestionWorkflowStarter;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Apache Camel {@link RouteBuilder} that wires broker event sources to the ingestion pipeline.
 *
 * <p>For each connector in application config with {@code trigger.type=event}, one
 * Camel route is registered:
 * <pre>
 *   from(&lt;camel_endpoint_uri&gt;)
 *     .process(ingestionEventProcessor)   // normalises exchange → TriggerEvent
 *     .bean(ingestionWorkflowStarter, "start")  // submits to Temporal
 * </pre>
 *
 * <p>If no event-trigger connectors are configured, no routes are registered and the
 * {@code CamelContext} contains no consumers — this is the expected state for poll-only or
 * manual-only deployments.
 *
 * <p>Dead Letter Channel: on any exception from {@link IngestionWorkflowStarter#start} the
 * exchange is routed to the {@code direct:ingestion-dlc} endpoint (logged at ERROR level).
 * The redelivery count is driven by {@code workflow_policy.activity_retry.max_attempts} if
 * present in the config, otherwise defaults to 3.
 */
@Component
@ConditionalOnBean(IngestionEventProcessor.class)
public class IngestionRouteBuilder extends RouteBuilder {

    private static final Logger log = LoggerFactory.getLogger(IngestionRouteBuilder.class);

    static final String DLC_ENDPOINT = "direct:ingestion-dlc";

    private final IngestionGatewayProperties properties;
    private final IngestionEventProcessor ingestionEventProcessor;
    private final IngestionWorkflowStarter ingestionWorkflowStarter;

    @Autowired
    public IngestionRouteBuilder(
            IngestionGatewayProperties properties,
            IngestionEventProcessor ingestionEventProcessor,
            IngestionWorkflowStarter ingestionWorkflowStarter) {
        this.properties = properties;
        this.ingestionEventProcessor = ingestionEventProcessor;
        this.ingestionWorkflowStarter = ingestionWorkflowStarter;
    }

    @Override
    public void configure() {
        List<EventConnectorConfig> eventConnectors = findEventConnectors();

        if (eventConnectors.isEmpty()) {
            log.info("No event-trigger connectors found in config — "
                + "IngestionRouteBuilder registered no Camel routes.");
            return;
        }

        // Dead Letter Channel — shared across all event routes in this builder
        int maxAttempts = resolveMaxAttempts();
        errorHandler(deadLetterChannel(DLC_ENDPOINT)
                .maximumRedeliveries(maxAttempts)
                .redeliveryDelay(5_000)
                .logRetryAttempted(true)
                .retryAttemptedLogLevel(LoggingLevel.WARN));

        // One route per event-trigger connector
        for (EventConnectorConfig cfg : eventConnectors) {
            log.info("Registering Camel ingestion route: connector='{}' endpoint='{}'",
                    cfg.connectorId(), cfg.camelEndpointUri());

            from(cfg.camelEndpointUri())
                    .routeId("ingestion-event-" + cfg.connectorId())
                    .process(ingestionEventProcessor)
                    .bean(ingestionWorkflowStarter, "start");
        }

        // Dead Letter Channel sink — logs the failed exchange
        from(DLC_ENDPOINT)
                .routeId("ingestion-dlc")
                .log(LoggingLevel.ERROR,
                        "Ingestion event could not be processed after retries: ${exception.message}\n"
                        + "  exchange: ${exchangeId}\n  body: ${body}");
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    private List<EventConnectorConfig> findEventConnectors() {
        List<EventConnectorConfig> result = new ArrayList<>();
        if (properties.getConnectors() == null) return result;

        for (IngestionGatewayProperties.ConnectorConfig connector : properties.getConnectors()) {
            IngestionGatewayProperties.TriggerConfig trigger = connector.getTrigger();
            if (trigger == null || trigger.getType() != TriggerType.EVENT) {
                continue;
            }

            String connectorId = connector.getId();
            String uri = trigger.getEvent() != null ? trigger.getEvent().getCamelEndpointUri() : "";
            if (uri == null || uri.isBlank()) {
                throw new IllegalStateException(
                        "connector '" + connectorId + "' has trigger.type=event but "
                        + "trigger.event.camel_endpoint_uri is blank.");
            }
            result.add(new EventConnectorConfig(connectorId, uri));
        }
        return result;
    }

    private int resolveMaxAttempts() {
        int attempts = properties.resolveActivityMaxAttempts();
        return Math.max(0, attempts - 1); // Camel redeliveries = attempts - 1
    }

    record EventConnectorConfig(String connectorId, String camelEndpointUri) {}
}
