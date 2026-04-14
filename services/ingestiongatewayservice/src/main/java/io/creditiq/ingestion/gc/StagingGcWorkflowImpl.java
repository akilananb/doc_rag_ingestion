package io.creditiq.ingestion.gc;

import io.temporal.activity.ActivityOptions;
import io.temporal.spring.boot.WorkflowImpl;
import io.temporal.workflow.Workflow;

import java.time.Duration;

import static io.creditiq.ingestion.workflow.IngestionWorkflowStarter.TASK_QUEUE;

/**
 * Cron workflow implementation that delegates the actual sweep to {@link StagingGcActivity}.
 *
 * <p>Temporal re-runs this workflow on the schedule set by {@link StagingGcWorkflowStarter}
 * ({@code "0 * * * *"} — every hour). Each run is a fresh workflow execution; Temporal
 * keeps the last result available for observability in the UI.
 */
@WorkflowImpl(taskQueues = TASK_QUEUE)
public class StagingGcWorkflowImpl implements StagingGcWorkflow {

    private final StagingGcActivity gcActivity = Workflow.newActivityStub(
            StagingGcActivity.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofMinutes(5))
                    .build());

    @Override
    public void run() {
        gcActivity.sweepExpired();
    }
}
