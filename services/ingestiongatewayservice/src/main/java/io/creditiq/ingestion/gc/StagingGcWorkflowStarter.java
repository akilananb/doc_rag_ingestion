package io.creditiq.ingestion.gc;

import io.creditiq.ingestion.config.IngestionGatewayProperties;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

import static io.creditiq.ingestion.workflow.IngestionWorkflowStarter.TASK_QUEUE;

/**
 * Starts the {@link StagingGcWorkflow} cron workflow once at application startup.
 *
 * <p>The cron schedule is read from {@code creditiq.staging_store.gc_cron} in
 * {@code application.yml} (default: {@code "0 * * * *"} — hourly).
 *
 * <p>Using a fixed workflow ID ({@link #WORKFLOW_ID}) ensures only one cron schedule
 * is registered even if the service restarts. If the workflow is already running when
 * the application starts, the duplicate start is silently ignored.
 */
@Component
public class StagingGcWorkflowStarter implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger(StagingGcWorkflowStarter.class);

    /** Stable singleton workflow ID — prevents duplicate cron registrations on restart. */
    static final String WORKFLOW_ID = "staging-gc";

    private static final String DEFAULT_CRON = "0 * * * *";

    private final WorkflowClient temporalClient;
    private final IngestionGatewayProperties properties;

    public StagingGcWorkflowStarter(WorkflowClient temporalClient, IngestionGatewayProperties properties) {
        this.temporalClient = temporalClient;
        this.properties = properties;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        String cron = DEFAULT_CRON;
        if (properties.getStagingStore() != null
                && properties.getStagingStore().getGcCron() != null
                && !properties.getStagingStore().getGcCron().isBlank()) {
            cron = properties.getStagingStore().getGcCron();
        }

        WorkflowOptions options = WorkflowOptions.newBuilder()
                .setTaskQueue(TASK_QUEUE)
                .setWorkflowId(WORKFLOW_ID)
                .setCronSchedule(cron)
                .build();
        try {
            StagingGcWorkflow workflow = temporalClient.newWorkflowStub(StagingGcWorkflow.class, options);
            WorkflowClient.start(workflow::run);
            log.info("Staging GC cron workflow registered (id={} schedule='{}')", WORKFLOW_ID, cron);
        } catch (WorkflowExecutionAlreadyStarted e) {
            log.debug("Staging GC cron workflow already registered — no action needed");
        } catch (Exception e) {
            log.warn("Could not register Staging GC cron workflow on startup — will be attempted on next restart. Cause: {}", e.getMessage());
        }
    }
}
