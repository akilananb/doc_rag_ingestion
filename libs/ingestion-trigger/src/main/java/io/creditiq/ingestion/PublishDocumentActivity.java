package io.creditiq.ingestion;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

/**
 * Temporal activity interface for publishing a parsed document to AIF.
 *
 * <p>Implemented by {@code PublishDocumentActivityImpl} in {@code publishworker}.
 * Defined here (in the shared {@code ingestion-trigger} library) so that
 * {@code IngestionWorkflowImpl} (in IGW) can create a workflow stub without depending on the
 * publishworker module.
 *
 * <p>{@link #TASK_QUEUE} is the canonical task queue name shared by both the workflow stub
 * and the worker registration.
 */
@ActivityInterface
public interface PublishDocumentActivity {

    String TASK_QUEUE = "publish-worker-task-queue";

    @ActivityMethod
    PublishDocumentResult publish(PublishDocumentRequest request);
}
