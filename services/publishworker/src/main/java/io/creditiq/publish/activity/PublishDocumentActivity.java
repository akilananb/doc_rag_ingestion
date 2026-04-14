package io.creditiq.publish.activity;

/**
 * @deprecated Moved to {@link io.creditiq.ingestion.PublishDocumentActivity} in the
 * {@code ingestion-trigger} shared library so that {@code IngestionWorkflowImpl} can stub the
 * activity without depending on the publishworker module. Use the shared interface directly.
 */
@Deprecated
public interface PublishDocumentActivity extends io.creditiq.ingestion.PublishDocumentActivity {}

