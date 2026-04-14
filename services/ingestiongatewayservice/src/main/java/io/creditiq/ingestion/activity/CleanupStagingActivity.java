package io.creditiq.ingestion.activity;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

/**
 * Temporal activity that deletes a staged document from {@link io.creditiq.staging.StagingStore}
 * after it has been successfully parsed and published.
 *
 * <p>Runs on the same task queue as {@code FetchDocumentActivity} (the IGW task queue) because
 * IGW owns the {@code StagingStore} bean.
 */
@ActivityInterface
public interface CleanupStagingActivity {

    /**
     * Delete the staged bytes identified by {@code stagingKey}.
     * A null or blank key is silently ignored.
     *
     * @param stagingKey opaque key returned by {@link io.creditiq.staging.StagingStore#write}
     */
    @ActivityMethod
    void delete(String stagingKey);
}
