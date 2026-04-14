package io.creditiq.publish.camel;

import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.http.base.HttpOperationFailedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Apache Camel route that indexes a pre-embedded document into Elasticsearch.
 *
 * <p>The caller ({@link io.creditiq.publish.activity.PublishDocumentActivityImpl})
 * fetches the embedding from the embedding sidecar and sets the
 * {@code CreditIQ-Doc-Id} header before sending to this route.
 * The body is a JSON object representing the full Elasticsearch document.
 *
 * <h3>Error handling</h3>
 * <ul>
 *   <li>HTTP 4xx: non-retryable client error.</li>
 *   <li>HTTP 5xx / network: retried up to {@code elasticsearch.publish.max-attempts} times.</li>
 * </ul>
 */
@Component
public class AifPublisherRouteBuilder extends RouteBuilder {

    public static final String ROUTE_PUBLISH = "direct:publishToAif";
    public static final String HEADER_DOC_ID = "CreditIQ-Doc-Id";

    @Value("${elasticsearch.base-url:http://localhost:9200}")
    private String esBaseUrl;

    @Value("${elasticsearch.index:creditiq-documents}")
    private String esIndex;

    @Value("${elasticsearch.publish.max-attempts:3}")
    private int maxAttempts;

    @Override
    public void configure() {
        // Non-retryable: HTTP 4xx
        onException(HttpOperationFailedException.class)
                .onWhen(exchange -> {
                    HttpOperationFailedException ex = exchange.getProperty(
                            Exchange.EXCEPTION_CAUGHT, HttpOperationFailedException.class);
                    return ex != null && ex.getStatusCode() >= 400 && ex.getStatusCode() < 500;
                })
                .handled(true)
                .log(LoggingLevel.ERROR,
                        "Elasticsearch rejected document (HTTP ${exception.statusCode}): "
                        + "${exception.message}")
                .process(exchange -> {
                    HttpOperationFailedException ex = exchange.getProperty(
                            Exchange.EXCEPTION_CAUGHT, HttpOperationFailedException.class);
                    throw new EsClientException("Elasticsearch returned non-retryable HTTP "
                            + (ex != null ? ex.getStatusCode() : "4xx")
                            + ": " + (ex != null ? ex.getResponseBody() : ""), ex);
                });

        // Retryable: HTTP 5xx
        onException(HttpOperationFailedException.class)
                .onWhen(exchange -> {
                    HttpOperationFailedException ex = exchange.getProperty(
                            Exchange.EXCEPTION_CAUGHT, HttpOperationFailedException.class);
                    return ex != null && ex.getStatusCode() >= 500;
                })
                .maximumRedeliveries(Math.max(0, maxAttempts - 1))
                .redeliveryDelay(5_000)
                .logRetryAttempted(true)
                .retryAttemptedLogLevel(LoggingLevel.WARN)
                .handled(true)
                .log(LoggingLevel.ERROR,
                        "Elasticsearch index failed after all retries: ${exception.message}")
                .process(exchange -> {
                    Exception cause = exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
                    throw new EsPublishException("Elasticsearch index exhausted all retries", cause);
                });

        // Main index route: PUT /{index}/_doc/{id} -- upsert, idempotent on retry.
        from(ROUTE_PUBLISH)
                .routeId("es-indexer")
                .setHeader(Exchange.HTTP_METHOD, constant("PUT"))
                .setHeader(Exchange.CONTENT_TYPE, constant("application/json"))
                .toD(esBaseUrl + "/" + esIndex + "/_doc/${header." + HEADER_DOC_ID
                        + "}?bridgeEndpoint=true")
                .convertBodyTo(String.class);
    }

    /** Thrown when Elasticsearch returns a 4xx response -- should not be retried. */
    public static class EsClientException extends RuntimeException {
        public EsClientException(String message, Throwable cause) { super(message, cause); }
    }

    /** Thrown when all retry attempts to Elasticsearch are exhausted. */
    public static class EsPublishException extends RuntimeException {
        public EsPublishException(String message, Throwable cause) { super(message, cause); }
    }
}
