package io.creditiq.ingestion.activity;

import io.creditiq.ingestion.trigger.DocumentRef;
import io.creditiq.ingestion.trigger.TriggerEvent;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

/**
 * Temporal activity that fetches raw document bytes from the source connector and stages them in
 * {@link io.creditiq.staging.StagingStore}.
 *
 * <p>Returns a fully-populated {@link DocumentRef} with {@code stagingKey} set. All downstream
 * activities (parse, publish) receive this single object — no back-channel to IGW required.
 */
@ActivityInterface
public interface FetchDocumentActivity {

    /**
     * Fetch bytes for {@code event.documentRef()} from the source connector and write them to
     * {@link io.creditiq.staging.StagingStore}.
     *
     * @param event the trigger event carrying source coordinates and connector config reference
     * @return a copy of {@code event.documentRef()} with {@code stagingKey} populated
     */
    @ActivityMethod
    DocumentRef fetchDocument(TriggerEvent event);
}
