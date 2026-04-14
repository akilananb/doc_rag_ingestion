package io.creditiq.ingestion.gc;

import io.creditiq.staging.StagingException;
import io.creditiq.staging.StagingStore;
import io.temporal.failure.ApplicationFailure;
import io.temporal.spring.boot.ActivityImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import static io.creditiq.ingestion.workflow.IngestionWorkflowStarter.TASK_QUEUE;

/**
 * Temporal activity implementation that sweeps expired staging entries from the
 * {@link StagingStore}.
 *
 * <p>Registered on {@link io.creditiq.ingestion.workflow.IngestionWorkflowStarter#TASK_QUEUE}
 * — the same worker that handles ingestion activities — so no extra worker configuration
 * is required.
 */
@Component
@ActivityImpl(taskQueues = TASK_QUEUE)
public class StagingGcActivityImpl implements StagingGcActivity {

    private static final Logger log = LoggerFactory.getLogger(StagingGcActivityImpl.class);

    private final StagingStore stagingStore;

    public StagingGcActivityImpl(StagingStore stagingStore) {
        this.stagingStore = stagingStore;
    }

    @Override
    public int sweepExpired() {
        try {
            int deleted = stagingStore.deleteExpired();
            log.info("Staging GC sweep complete: deleted {} expired entries", deleted);
            return deleted;
        } catch (StagingException e) {
            throw ApplicationFailure.newFailure(
                    "Staging GC sweep failed: " + e.getMessage(), "StagingGcFailure", e);
        }
    }
}
