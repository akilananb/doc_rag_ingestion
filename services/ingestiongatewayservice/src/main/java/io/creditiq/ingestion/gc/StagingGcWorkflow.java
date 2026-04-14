package io.creditiq.ingestion.gc;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

/**
 * Temporal cron workflow that periodically sweeps expired staging-store entries.
 * Started once at application startup by {@link StagingGcWorkflowStarter}; Temporal
 * re-executes it on the configured cron schedule automatically.
 */
@WorkflowInterface
public interface StagingGcWorkflow {

    @WorkflowMethod
    void run();
}
