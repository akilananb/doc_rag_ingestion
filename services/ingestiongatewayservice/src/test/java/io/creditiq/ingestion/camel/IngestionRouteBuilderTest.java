package io.creditiq.ingestion.camel;

import io.creditiq.ingestion.config.IngestionGatewayProperties;
import io.creditiq.ingestion.config.TriggerEventFactoryConfig;
import io.creditiq.ingestion.trigger.TriggerEvent;
import io.creditiq.ingestion.trigger.TriggerType;
import io.creditiq.ingestion.workflow.IngestionWorkflowStarter;
import io.creditiq.connector.SourceConnector;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spring.boot.CamelAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

/**
 * Camel route integration test for {@link IngestionRouteBuilder}.
 *
 * <p>Uses {@code direct:test-ingest} in place of the real broker endpoint so no
 * broker infrastructure is required.  Sends a test message with required JSON body
 * and asserts that {@link IngestionWorkflowStarter#start} is called with the
 * expected {@link TriggerEvent}.
 */
@SpringBootTest(classes = IngestionRouteBuilderTest.TestConfig.class)
class IngestionRouteBuilderTest {

    @Autowired
    CamelContext camelContext;

    @Autowired
    IngestionWorkflowStarter workflowStarter;

    @Test
    void route_deliversNormalisedTriggerEventToWorkflowStarter() throws Exception {
        try (ProducerTemplate producer = camelContext.createProducerTemplate()) {
            producer.sendBody("direct:test-ingest", """
                {"connector_config_id":"sharepoint-hr",
                 "source_system":"sharepoint",
                 "source_ref":"doc-999",
                 "version":"v1"}
                """.strip());
        }

        ArgumentCaptor<TriggerEvent> captor = ArgumentCaptor.forClass(TriggerEvent.class);
        verify(workflowStarter).start(captor.capture());
        TriggerEvent event = captor.getValue();

        assertEquals("sharepoint-hr", event.connectorConfigId());
        assertEquals("sharepoint", event.sourceSystem());
        assertEquals("doc-999", event.sourceRef());
        assertEquals("v1", event.version());
    }

    // ── Test-only Spring configuration ───────────────────────────────────────

    @Configuration
    @Import({IngestionEventProcessor.class, TriggerEventFactoryConfig.class, CamelAutoConfiguration.class})
    static class TestConfig {

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        IngestionWorkflowStarter workflowStarter() {
            return Mockito.mock(IngestionWorkflowStarter.class);
        }

        @Bean
        List<SourceConnector> sourceConnectors() {
            return List.of();
        }

        /**
         * Provides minimal config with one event-trigger connector pointing at
         * {@code direct:test-ingest} so no real broker is needed.
         */
        @Bean
        IngestionGatewayProperties ingestionGatewayProperties() {
            IngestionGatewayProperties props = new IngestionGatewayProperties();
            props.setVersion("1");

            IngestionGatewayProperties.Deployment deployment = new IngestionGatewayProperties.Deployment();
            deployment.setAifNamespace("test-namespace");
            props.setDeployment(deployment);

            IngestionGatewayProperties.EventConfig event = new IngestionGatewayProperties.EventConfig();
            event.setCamelEndpointUri("direct:test-ingest");

            IngestionGatewayProperties.TriggerConfig trigger = new IngestionGatewayProperties.TriggerConfig();
            trigger.setType(TriggerType.EVENT);
            trigger.setEvent(event);

            IngestionGatewayProperties.ConnectorConfig connector = new IngestionGatewayProperties.ConnectorConfig();
            connector.setId("sharepoint-hr");
            connector.setConnectorType("sharepoint");
            connector.setTrigger(trigger);

            props.setConnectors(List.of(connector));
            return props;
        }

        @Bean
        RouteBuilder ingestionRouteBuilder(
                IngestionGatewayProperties properties,
                IngestionEventProcessor processor,
                IngestionWorkflowStarter starter) {
            return new IngestionRouteBuilder(properties, processor, starter);
        }
    }
}
