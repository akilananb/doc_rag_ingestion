package io.creditiq.ingestion.routing;

/**
 * Strategy interface for resolving the Temporal parse-worker task queue based on MIME type.
 *
 * <p>Replaces the hardcoded switch in {@code IngestionWorkflowImpl.resolveParseTaskQueue()} with
 * a config-driven strategy, making MIME routing an operator-configurable concern rather than a
 * compile-time one. New parse workers (e.g. {@code xlsx-parse-worker}) can be added via config
 * without recompiling the workflow.
 *
 * <p>The active implementation is {@link ConfigDrivenMimeRouter}, registered as a Spring bean in
 * {@link MimeRouterConfig}.
 */
public interface MimeRouter {

    /**
     * Resolve the Temporal task queue name for a given MIME type.
     *
     * @param mimeType detected MIME type from {@code FetchDocumentActivity} (may be null or blank)
     * @return task queue name — never null; falls back to the configured default queue
     */
    String resolve(String mimeType);
}
