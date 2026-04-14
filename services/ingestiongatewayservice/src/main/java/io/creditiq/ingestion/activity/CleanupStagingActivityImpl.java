package io.creditiq.ingestion.activity;

import io.creditiq.ingestion.workflow.IngestionWorkflowStarter;
import io.creditiq.staging.StagingException;
import io.creditiq.staging.StagingStore;
import io.temporal.failure.ApplicationFailure;
import io.temporal.spring.boot.ActivityImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Deletes a staged document from {@link StagingStore} after the ingestion pipeline completes.
 * This prevents unbounded growth of the staging backend (fixes Architecture Flaw #4).
 */
@Component
@ActivityImpl(taskQueues = IngestionWorkflowStarter.TASK_QUEUE)
public class CleanupStagingActivityImpl implements CleanupStagingActivity {

    private static final Logger log = LoggerFactory.getLogger(CleanupStagingActivityImpl.class);

    private final StagingStore stagingStore;

    public CleanupStagingActivityImpl(StagingStore stagingStore) {
        this.stagingStore = stagingStore;
    }

    @Override
    public void delete(String stagingKey) {
        if (stagingKey == null || stagingKey.isBlank()) {
            log.debug("No stagingKey to clean up — skipping");
            return;
        }
        try {
            stagingStore.delete(stagingKey);
            log.info("Cleaned up staging entry: stagingKey={}", stagingKey);
        } catch (StagingException e) {
            throw ApplicationFailure.newFailure(
                    "Failed to delete staging entry: " + stagingKey,
                    "StagingCleanupFailure", e);
        }
    }
}
