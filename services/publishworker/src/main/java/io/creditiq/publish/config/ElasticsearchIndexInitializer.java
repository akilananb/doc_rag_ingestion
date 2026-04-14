package io.creditiq.publish.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Ensures the Elasticsearch index exists with the correct dense_vector mapping
 * before the first document is indexed.
 *
 * <p>Uses the Elasticsearch Index Exists + Create APIs. Idempotent — safe to call
 * on every startup. If the index already exists the PUT is skipped.
 *
 * <p>Index schema:
 * <ul>
 *   <li>{@code source_ref} — keyword (exact match, aggregations)</li>
 *   <li>{@code source_system} — keyword</li>
 *   <li>{@code version} — keyword</li>
 *   <li>{@code namespace} — keyword (for tenant / deployment scoping)</li>
 *   <li>{@code text} — text (full-text search)</li>
   * <li>{@code embedding} — dense_vector (1536 dims, dot_product similarity)</li>
 *   <li>{@code char_count} — integer</li>
 *   <li>{@code metadata} — object (dynamic keyword sub-fields)</li>
 *   <li>{@code indexed_at} — date</li>
 * </ul>
 */
@Component
public class ElasticsearchIndexInitializer {

    private static final Logger log = LoggerFactory.getLogger(ElasticsearchIndexInitializer.class);

    @Value("${elasticsearch.base-url:http://localhost:9200}")
    private String esBaseUrl;

    @Value("${elasticsearch.index:creditiq-documents}")
    private String esIndex;

    @Value("${elasticsearch.embedding.dims}")
    private int embeddingDims;

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    public ElasticsearchIndexInitializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void ensureIndexExists() {
        String indexUrl = esBaseUrl + "/" + esIndex;
        try {
            // HEAD request — does the index exist?
            HttpRequest head = HttpRequest.newBuilder()
                    .uri(URI.create(indexUrl))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<Void> check = httpClient.send(head, HttpResponse.BodyHandlers.discarding());

            if (check.statusCode() == 200) {
                log.info("Elasticsearch index '{}' already exists — skipping creation.", esIndex);
                return;
            }

            // Create the index with dense_vector mapping
            ObjectNode mappings = buildMappings();
            String body = objectMapper.writeValueAsString(mappings);

            HttpRequest create = HttpRequest.newBuilder()
                    .uri(URI.create(indexUrl))
                    .PUT(HttpRequest.BodyPublishers.ofString(body))
                    .header("Content-Type", "application/json")
                    .build();
            HttpResponse<String> response = httpClient.send(create, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200 || response.statusCode() == 201) {
                log.info("Created Elasticsearch index '{}' with dense_vector mapping ({}d).",
                        esIndex, embeddingDims);
            } else {
                log.error("Failed to create Elasticsearch index '{}': HTTP {} — {}",
                        esIndex, response.statusCode(), response.body());
            }
        } catch (Exception e) {
            log.error("Could not initialise Elasticsearch index '{}' — indexing will fail: {}",
                    esIndex, e.getMessage(), e);
        }
    }

    private ObjectNode buildMappings() {
        ObjectNode settings = objectMapper.createObjectNode();
        settings.put("number_of_shards", 1);
        settings.put("number_of_replicas", 0);

        ObjectNode embeddingField = objectMapper.createObjectNode();
        embeddingField.put("type", "dense_vector");
        embeddingField.put("dims", embeddingDims);
        embeddingField.put("index", true);
        embeddingField.put("similarity", "dot_product");

        ObjectNode props = objectMapper.createObjectNode();
        props.set("source_ref",    keyword());
        props.set("source_system", keyword());
        props.set("version",       keyword());
        props.set("namespace",     keyword());
        props.set("text",          textField());
        props.set("embedding",     embeddingField);
        props.set("char_count",    intField());
        props.set("indexed_at",    dateField());
        props.set("metadata",      objectField());

        ObjectNode mappings = objectMapper.createObjectNode();
        mappings.set("properties", props);

        ObjectNode root = objectMapper.createObjectNode();
        root.set("settings", settings);
        root.set("mappings", mappings);
        return root;
    }

    private ObjectNode keyword() {
        ObjectNode n = objectMapper.createObjectNode();
        n.put("type", "keyword");
        return n;
    }

    private ObjectNode textField() {
        ObjectNode n = objectMapper.createObjectNode();
        n.put("type", "text");
        return n;
    }

    private ObjectNode intField() {
        ObjectNode n = objectMapper.createObjectNode();
        n.put("type", "integer");
        return n;
    }

    private ObjectNode dateField() {
        ObjectNode n = objectMapper.createObjectNode();
        n.put("type", "date");
        return n;
    }

    private ObjectNode objectField() {
        ObjectNode n = objectMapper.createObjectNode();
        n.put("type", "object");
        n.put("dynamic", true);
        return n;
    }
}
