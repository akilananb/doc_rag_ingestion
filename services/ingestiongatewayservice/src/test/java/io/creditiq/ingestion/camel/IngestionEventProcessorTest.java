package io.creditiq.ingestion.camel;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.creditiq.ingestion.trigger.TriggerEvent;
import io.creditiq.ingestion.trigger.TriggerEventFactory;
import io.creditiq.ingestion.trigger.TriggerType;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure unit test for {@link IngestionEventProcessor}.
 */
class IngestionEventProcessorTest {

    private IngestionEventProcessor processor;
    private DefaultCamelContext camelContext;

    @BeforeEach
    void setUp() {
        processor = new IngestionEventProcessor(new TriggerEventFactory("test-namespace"), new ObjectMapper());
        camelContext = new DefaultCamelContext();
    }

    @Test
    void process_validPayload_producesTriggerEvent() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody("""
                {"connector_config_id":"sharepoint-hr",
                 "source_system":"sharepoint",
                 "source_ref":"sites/HR/Shared%20Documents/policy.pdf",
                 "version":"v3"}
                """.strip());

        processor.process(exchange);

        TriggerEvent event = exchange.getIn().getBody(TriggerEvent.class);
        assertNotNull(event);
        assertEquals("sharepoint-hr", event.connectorConfigId());
        assertEquals("sharepoint", event.sourceSystem());
        assertEquals("sites/HR/Shared%20Documents/policy.pdf", event.sourceRef());
        assertEquals("v3", event.version());
        assertEquals(TriggerType.EVENT, event.triggerType());
        assertNotNull(event.documentRef());
        assertNull(event.documentRef().stagingKey());
        assertEquals("sharepoint", event.documentRef().sourceType());
    }

    @Test
    void process_missingVersion_defaultsToEmptyString() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody("""
                {"connector_config_id":"cfg-1",
                 "source_system":"docs",
                 "source_ref":"doc-42"}
                """.strip());

        processor.process(exchange);

        TriggerEvent event = exchange.getIn().getBody(TriggerEvent.class);
        assertEquals("", event.version());
    }

    @Test
    void process_metadataObjectConvertedToStrings() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody("""
                {"connector_config_id":"cfg-2",
                 "source_system":"kafka-source",
                 "source_ref":"topic-offset-100",
                 "version":"1",
                 "metadata":{"kafka.TOPIC":"docs-ingest","kafka.OFFSET":100}}
                """.strip());

        processor.process(exchange);

        TriggerEvent event = exchange.getIn().getBody(TriggerEvent.class);
        assertEquals("docs-ingest", event.metadata().get("kafka.TOPIC"));
        assertEquals("100", event.metadata().get("kafka.OFFSET"));
    }

    @Test
    void process_missingConnectorConfigId_throwsIllegalArgumentException() {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody("""
                {"source_system":"docs","source_ref":"ref"}
                """.strip());

        assertThrows(IllegalArgumentException.class, () -> processor.process(exchange));
    }

    @Test
    void process_missingSourceSystem_throwsIllegalArgumentException() {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody("""
                {"connector_config_id":"cfg-3","source_ref":"ref"}
                """.strip());

        assertThrows(IllegalArgumentException.class, () -> processor.process(exchange));
    }
}

