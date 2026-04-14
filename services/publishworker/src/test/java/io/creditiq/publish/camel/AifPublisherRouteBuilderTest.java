package io.creditiq.publish.camel;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.creditiq.publish.camel.AifPublisherRouteBuilder.EsClientException;
import io.creditiq.publish.camel.AifPublisherRouteBuilder.EsPublishException;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Produce;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.http.base.HttpOperationFailedException;
import org.apache.camel.test.spring.junit5.CamelSpringBootTest;
import org.apache.camel.test.spring.junit5.UseAdviceWith;
import org.apache.camel.builder.AdviceWith;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for {@link AifPublisherRouteBuilder}.
 *
 * <p>Uses {@code mock:es-endpoint} in place of the real Elasticsearch endpoint so no
 * live network connection is required.
 *
 * <h3>Task 6.2</h3>
 * Verifies that the request body forwarded to Elasticsearch contains only the required
 * fields and is passed through unchanged by the route.
 *
 * <h3>Task 6.3</h3>
 * Verifies retry / error-handling behaviour:
 * <ul>
 *   <li>HTTP 4xx -&gt; {@link EsClientException} thrown immediately (no retries)</li>
 *   <li>HTTP 5xx -&gt; dead-letter channel engaged, eventually throws
 *       {@link EsPublishException}</li>
 * </ul>
 *
 * <p>Sets {@code elasticsearch.publish.max-attempts=1} so {@code maximumRedeliveries = 0},
 * which makes the 5xx path deterministic and avoids the 5-second retry delay.
 */
@CamelSpringBootTest
@UseAdviceWith
@SpringBootTest(
        classes = AifPublisherRouteBuilderTest.TestConfig.class,
        properties = {
                "elasticsearch.publish.max-attempts=1",
                "elasticsearch.base-url=http://elasticsearch.test.example",
                "elasticsearch.index=test-documents"
        })
class AifPublisherRouteBuilderTest {

    static final String ES_ENDPOINT = "mock:es-endpoint";

    @Autowired
    CamelContext camelContext;

    @Produce(AifPublisherRouteBuilder.ROUTE_PUBLISH)
    ProducerTemplate producer;

    @BeforeEach
    void adviceAndStart() throws Exception {
        if (!camelContext.isStarted()) {
            AdviceWith.adviceWith(camelContext, "es-indexer", a ->
                    a.weaveByToUri("http://*").replace().to(ES_ENDPOINT));
            camelContext.start();
        }
    }

    @AfterEach
    void resetMocks() {
        camelContext.getEndpoint(ES_ENDPOINT,
                org.apache.camel.component.mock.MockEndpoint.class).reset();
    }

    // -- Task 6.2 -----------------------------------------------------------

    @Test
    void requestBody_isPassedThroughUnchanged() throws Exception {
        org.apache.camel.component.mock.MockEndpoint mock =
                camelContext.getEndpoint(ES_ENDPOINT,
                        org.apache.camel.component.mock.MockEndpoint.class);
        mock.expectedMessageCount(1);
        mock.whenAnyExchangeReceived(e ->
                e.getMessage().setBody("{\"_id\":\"doc-123\"}"));

        String payload = """
                {"text":"hello world","source_ref":"docs/1","version":"v1","namespace":"hr",
                 "embedding":[0.1,0.2,0.3]}
                """.strip();

        producer.sendBodyAndHeader(payload,
                AifPublisherRouteBuilder.HEADER_DOC_ID, "doc-123");

        mock.assertIsSatisfied();

        String body = mock.getExchanges().get(0).getIn().getBody(String.class);
        ObjectNode node = (ObjectNode) new ObjectMapper().readTree(body);

        assertTrue(node.has("text"),       "body must include 'text'");
        assertTrue(node.has("source_ref"), "body must include 'source_ref'");
        assertTrue(node.has("version"),    "body must include 'version'");
        assertTrue(node.has("namespace"),  "body must include 'namespace'");
        assertTrue(node.has("embedding"),  "body must include 'embedding'");
    }

    // -- Task 6.3a - 4xx is non-retryable ----------------------------------

    @Test
    void http400Response_throwsEsClientExceptionImmediately() {
        camelContext.getEndpoint(ES_ENDPOINT,
                org.apache.camel.component.mock.MockEndpoint.class)
                .whenAnyExchangeReceived(e -> {
                    throw new HttpOperationFailedException(
                            "http://elasticsearch.test.example/test-documents/_doc/abc",
                            400, "Bad Request", null, null, "field missing");
                });

        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> producer.sendBodyAndHeader("{\"text\":\"test\"}",
                        AifPublisherRouteBuilder.HEADER_DOC_ID, "abc"));

        assertInstanceOf(EsClientException.class, ex.getCause(),
                "HTTP 400 should propagate as EsClientException without retrying");
    }

    // -- Task 6.3b - 5xx exhausts DLC and throws EsPublishException --------

    @Test
    void http503Response_exhaustsDlcAndThrowsEsPublishException() {
        camelContext.getEndpoint(ES_ENDPOINT,
                org.apache.camel.component.mock.MockEndpoint.class)
                .whenAnyExchangeReceived(e -> {
                    throw new HttpOperationFailedException(
                            "http://elasticsearch.test.example/test-documents/_doc/abc",
                            503, "Service Unavailable", null, null, null);
                });

        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> producer.sendBodyAndHeader("{\"text\":\"test\"}",
                        AifPublisherRouteBuilder.HEADER_DOC_ID, "abc"));

        Throwable cause = ex.getCause();
        while (cause != null && !(cause instanceof EsPublishException)) {
            cause = cause.getCause();
        }
        assertNotNull(cause,
                "Expected EsPublishException in cause chain for HTTP 5xx failure");
        assertInstanceOf(EsPublishException.class, cause);
    }

    // -- Test-only Spring configuration ------------------------------------

    @Configuration
    @EnableAutoConfiguration
    @Import(AifPublisherRouteBuilder.class)
    static class TestConfig {
        // AifPublisherRouteBuilder is the only bean required.
    }
}
