package io.creditiq.publish.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.creditiq.ingestion.ParsedDocument;
import io.creditiq.ingestion.PublishDocumentActivity;
import io.creditiq.ingestion.PublishDocumentRequest;
import io.creditiq.ingestion.PublishDocumentResult;
import io.creditiq.publish.camel.AifPublisherRouteBuilder;
import io.creditiq.staging.StagingStore;
import org.apache.camel.ProducerTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/**
 * Temporal activity implementation that embeds a parsed document and indexes it into
 * Elasticsearch as a dense vector.
 *
 * <ol>
 *   <li>Resolve plain text from StagingStore (via {@code textStagingKey}) or fallback
 *       to inline {@code plainText}.</li>
 *   <li>Chunk the text and call the HuggingFace TEI sidecar
 *       ({@code POST /embed}) to get a single mean-pooled embedding for the full document.</li>
 *   <li>Build the Elasticsearch document with fields + dense_vector embedding.</li>
 *   <li>Send to the Camel {@code direct:publishToAif} route which issues
 *       {@code PUT {index}/_doc/{id}} (upsert, idempotent).</li>
 * </ol>
 *
 * <p>The doc ID is a deterministic SHA-1 of {@code source_ref + version} so re-ingesting
 * the same version overwrites the existing record.
 */
@Component
public class PublishDocumentActivityImpl implements PublishDocumentActivity {

    private static final Logger log = LoggerFactory.getLogger(PublishDocumentActivityImpl.class);
    private static final String ERROR_FIELD = "error";

    /** text-embedding-3-small supports ~8191 tokens. We cap at 24 000 chars (~6000 tokens). */
    private static final int EMBED_MAX_CHARS = 24_000;

    private final ProducerTemplate producerTemplate;
    private final ObjectMapper objectMapper;
    private final StagingStore stagingStore;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    @Value("${embedding.base-url}")
    private String embeddingBaseUrl;

    @Value("${embedding.api-key:}")
    private String embeddingApiKey;

    @Value("${embedding.model}")
    private String embeddingModel;

    @Value("${embedding.fallback-model:}")
    private String embeddingFallbackModel;

    public PublishDocumentActivityImpl(
            ProducerTemplate producerTemplate,
            ObjectMapper objectMapper,
            StagingStore stagingStore) {
        this.producerTemplate = producerTemplate;
        this.objectMapper = objectMapper;
        this.stagingStore = stagingStore;
    }

    @jakarta.annotation.PostConstruct
    void logEmbeddingConfig() {
        String keyHint = embeddingApiKey != null && embeddingApiKey.length() > 12
                ? embeddingApiKey.substring(0, 12) + "..." : "(empty)";
        log.info("Embedding config: url={} model={} fallbackModel={} apiKey={}",
            embeddingBaseUrl, embeddingModel,
            (embeddingFallbackModel == null || embeddingFallbackModel.isBlank()) ? "(none)" : embeddingFallbackModel,
            keyHint);
    }

    @Override
    public PublishDocumentResult publish(PublishDocumentRequest request) {
        ParsedDocument parsed = request.parsedDocument();
        String namespace = request.aifNamespace();
        String text = resolveText(parsed);

        // Step 1: embed the document text
        float[] embedding = embed(text, parsed.sourceRef());

        // Step 2: deterministic doc ID → re-ingesting the same version is an upsert
        String docId = deterministicId(parsed.sourceRef(), parsed.version());

        // Step 3: build the ES document
        ObjectNode doc = buildEsDoc(parsed, namespace, text, embedding);

        // Step 4: route to Camel for idempotent upsert by deterministic doc ID.
        log.debug("Indexing to Elasticsearch: source_ref={} doc_id={}", parsed.sourceRef(), docId);
        producerTemplate.sendBodyAndHeader(
                AifPublisherRouteBuilder.ROUTE_PUBLISH,
                objectMapper.createObjectNode().setAll(doc).toString(),
                AifPublisherRouteBuilder.HEADER_DOC_ID, docId);

        log.info("Document indexed: source_ref={} doc_id={} char_count={}",
                parsed.sourceRef(), docId, parsed.charCount());

        return new PublishDocumentResult(parsed.sourceRef(), parsed.version(), docId, Instant.now());
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private String resolveText(ParsedDocument parsed) {
        if (parsed.textStagingKey() != null && !parsed.textStagingKey().isBlank()) {
            log.info("Reading parsed text from staging: key={}", parsed.textStagingKey());
            try {
                byte[] bytes = stagingStore.read(parsed.textStagingKey());
                String text = new String(bytes, StandardCharsets.UTF_8);
                log.info("Resolved text from staging: chars={} preview={}",
                        text.length(), text.length() > 100 ? text.substring(0, 100).replace("\n", "\\n") : text.replace("\n", "\\n"));
                return text;
            } catch (io.creditiq.staging.StagingException e) {
                throw new IllegalStateException(
                        "Failed to read parsed text from staging: " + parsed.textStagingKey(), e);
            }
        }
        String fallback = parsed.plainText() != null ? parsed.plainText() : "";
        log.info("No textStagingKey — using inline plainText: chars={} preview={}",
                fallback.length(), fallback.length() > 100 ? fallback.substring(0, 100).replace("\n", "\\n") : fallback.replace("\n", "\\n"));
        return fallback;
    }

    /**
     * Embed {@code text} using the OpenAI-compatible embeddings endpoint (OpenRouter).
     *
     * <p>text-embedding-3-small supports up to ~8191 tokens. We cap at {@link #EMBED_MAX_CHARS}
     * chars and send a single request — no chunking needed.
     */
    private float[] embed(String text, String sourceRef) {
        String embedText = text.length() > EMBED_MAX_CHARS
                ? text.substring(0, EMBED_MAX_CHARS) : text;
        log.debug("Embedding {} chars (of {} total) for source_ref={}",
                embedText.length(), text.length(), sourceRef);

        try {
            return embedWithModel(embedText, sourceRef, embeddingModel);
        } catch (ModelUnavailableException e) {
            String fallbackModel = deriveFallbackModel();
            if (fallbackModel != null && !fallbackModel.equals(embeddingModel)) {
                log.warn("Primary embedding model '{}' unavailable (provider 404). Retrying once with fallback model='{}' for source_ref={}",
                        embeddingModel, fallbackModel, sourceRef);
                return embedWithModel(embedText, sourceRef, fallbackModel);
            }
            throw e;
        }
    }

    private float[] embedWithModel(String embedText, String sourceRef, String model) {
        try {
            ObjectNode requestBody = objectMapper.createObjectNode();
            requestBody.put("model", model);
            requestBody.put("input", embedText);
            requestBody.put("encoding_format", "float");

            String embeddingUrl = embeddingBaseUrl + "/embeddings";
            log.info("Calling embedding API: url={} model={} input_chars={} input_preview={}",
                    embeddingUrl, model, embedText.length(),
                    embedText.length() > 100 ? embedText.substring(0, 100).replace("\n", "\\n") : embedText.replace("\n", "\\n"));
            HttpRequest httpReq = HttpRequest.newBuilder()
                    .uri(URI.create(embeddingUrl))
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + embeddingApiKey)
                    .build();

            HttpResponse<String> resp = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString());
            log.info("Embedding API response: status={} body_preview={}", resp.statusCode(),
                    resp.body().length() > 200 ? resp.body().substring(0, 200) : resp.body());
            if (resp.statusCode() != 200) {
                throw new IllegalStateException(
                        "Embedding API returned HTTP " + resp.statusCode() + " for model='" + model + "': " + resp.body());
            }

            // OpenAI-compatible response contains an embedding vector in data[0].embedding.
            JsonNode root = objectMapper.readTree(resp.body());
            // OpenRouter may return HTTP 200 with {"error":{...}} when no provider succeeds.
            if (root.has(ERROR_FIELD)) {
                String errorMessage = root.path(ERROR_FIELD).path("message").asText();
                int errorCode = root.path(ERROR_FIELD).path("code").asInt(Integer.MIN_VALUE);
                if (errorCode == 404 && errorMessage.toLowerCase().contains("no successful provider responses")) {
                    throw new ModelUnavailableException(
                            "Embedding model unavailable (provider 404) for model='" + model + "': " + resp.body());
                }
                throw new IllegalStateException(
                        "Embedding API error (HTTP 200) for model='" + model + "': " + errorMessage
                                + " — full response: " + resp.body());
            }

            JsonNode dataArray = root.path("data");
            if (!dataArray.isArray() || dataArray.isEmpty()) {
                throw new IllegalStateException(
                        "Embedding API returned empty data array for model='" + model + "'. Full response: " + resp.body());
            }

            JsonNode data = dataArray.get(0).path("embedding");
            float[] vector = new float[data.size()];
            for (int i = 0; i < data.size(); i++) {
                vector[i] = data.get(i).floatValue();
            }
            return vector;
        } catch (IllegalStateException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Embedding call interrupted: sourceRef=" + sourceRef + " model='" + model + "'", e);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Failed to embed document: sourceRef=" + sourceRef + " model='" + model + "'", e);
        }
    }

    private String deriveFallbackModel() {
        if (embeddingFallbackModel != null && !embeddingFallbackModel.isBlank()) {
            return embeddingFallbackModel;
        }
        if (embeddingModel != null && embeddingModel.startsWith("openai/")) {
            return embeddingModel.substring("openai/".length());
        }
        return null;
    }

    private static final class ModelUnavailableException extends IllegalStateException {
        private ModelUnavailableException(String message) {
            super(message);
        }
    }

    private ObjectNode buildEsDoc(ParsedDocument parsed, String namespace, String text, float[] embedding) {
        ArrayNode embeddingArray = objectMapper.createArrayNode();
        for (float v : embedding) {
            embeddingArray.add(v);
        }

        ObjectNode metaNode = objectMapper.createObjectNode();
        if (parsed.metadata() != null) {
            parsed.metadata().forEach(metaNode::put);
        }

        ObjectNode doc = objectMapper.createObjectNode();
        doc.put("source_ref",    parsed.sourceRef());
        doc.put("source_system", parsed.sourceSystem());
        doc.put("version",       parsed.version());
        doc.put("namespace",     namespace);
        doc.put("text",          text);
        doc.set("embedding",     embeddingArray);
        doc.put("char_count",    parsed.charCount());
        doc.put("indexed_at",    Instant.now().toString());
        doc.set("metadata",      metaNode);
        return doc;
    }

    /** Deterministic doc ID: hex of first 16 bytes of SHA-1(source_ref + ":" + version). */
    private static String deterministicId(String sourceRef, String version) {
        try {
            java.security.MessageDigest sha1 = java.security.MessageDigest.getInstance("SHA-1");
            byte[] hash = sha1.digest((sourceRef + ":" + version).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (int i = 0; i < 16; i++) {
                sb.append(String.format("%02x", hash[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return UUID.randomUUID().toString().replace("-", "");
        }
    }
}
