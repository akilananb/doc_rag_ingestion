package io.creditiq.ingestion.workflow;

import io.creditiq.ingestion.trigger.TriggerEvent;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

/**
 * Temporal workflow interface for the ingestion pipeline.
 */
@WorkflowInterface
public interface IngestionWorkflow {

    @WorkflowMethod
    void execute(TriggerEvent event);
}
