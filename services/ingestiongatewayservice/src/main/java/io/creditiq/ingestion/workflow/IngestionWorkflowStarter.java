package io.creditiq.ingestion.workflow;

import io.creditiq.ingestion.event.DocumentReceivedEvent;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.creditiq.ingestion.trigger.TriggerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Starts {@code IngestionWorkflow} for a given {@link TriggerEvent} with deduplication.
 *
 * <p>Uses {@link WorkflowIdBuilder} to derive a deterministic workflow ID, then starts the
 * workflow with {@code WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE}.  If the workflow is already
 * running or has already completed for the same document version, the duplicate start is silently
 * discarded — the trigger is effectively a no-op.
 *
 * <p>Publishes a {@link DocumentReceivedEvent} (Observer pattern) for each accepted document,
 * allowing audit/alerting/metrics listeners to hook in without modifying this class.
 */
@Component
public class IngestionWorkflowStarter {

    private static final Logger log = LoggerFactory.getLogger(IngestionWorkflowStarter.class);

    public static final String TASK_QUEUE = "ingestion-gateway-task-queue";

    private final WorkflowClient temporalClient;
    private final WorkflowIdBuilder workflowIdBuilder;
    private final ApplicationEventPublisher eventPublisher;

    public IngestionWorkflowStarter(
            WorkflowClient temporalClient,
            WorkflowIdBuilder workflowIdBuilder,
            ApplicationEventPublisher eventPublisher) {
        this.temporalClient = temporalClient;
        this.workflowIdBuilder = workflowIdBuilder;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Submit an ingestion workflow for {@code event}.  Duplicates are logged and discarded.
     *
     * @param event normalised trigger event (from any of the three trigger paths)
     */
    public void start(TriggerEvent event) {
        String workflowId = workflowIdBuilder.build(
                event.sourceSystem(),
                event.sourceRef(),
                event.version());

        WorkflowOptions options = WorkflowOptions.newBuilder()
                .setTaskQueue(TASK_QUEUE)
                .setWorkflowId(workflowId)
                // Reject if a workflow with this ID is already running or recently completed.
                .setWorkflowIdReusePolicy(
                        io.temporal.api.enums.v1.WorkflowIdReusePolicy.WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE)
                .build();

        try {
            IngestionWorkflow workflow = temporalClient.newWorkflowStub(IngestionWorkflow.class, options);
            WorkflowClient.start(workflow::execute, event);
            log.info("Started IngestionWorkflow id={} source={} ref={} version={}",
                    workflowId, event.sourceSystem(), event.sourceRef(), event.version());
            // Observer: notify subscribers (audit log, alerting, metrics) without coupling them here.
            eventPublisher.publishEvent(new DocumentReceivedEvent(this, event));
        } catch (WorkflowExecutionAlreadyStarted ex) {
            // Duplicate trigger: this document version is already being processed (or was processed).
            // This is expected under the REJECT_DUPLICATE policy — treat as a no-op.
            log.debug("Duplicate workflow ignored: id={} source={} ref={} version={}",
                    workflowId, event.sourceSystem(), event.sourceRef(), event.version());
        }
    }
}

