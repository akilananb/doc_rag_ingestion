package io.creditiq.ingestion.gc;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

/**
 * Temporal activity that sweeps expired staging-store entries.
 * Invoked once per cron run by {@link StagingGcWorkflowImpl}.
 */
@ActivityInterface
public interface StagingGcActivity {

    /**
     * Delete all staging entries whose TTL has passed.
     *
     * @return number of entries deleted
     */
    @ActivityMethod
    int sweepExpired();
}
