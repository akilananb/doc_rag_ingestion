package io.creditiq.ingestion.workflow;

import io.creditiq.ingestion.ParseDocumentRequest;
import io.creditiq.ingestion.ParsedDocument;
import io.creditiq.ingestion.PublishDocumentActivity;
import io.creditiq.ingestion.PublishDocumentRequest;
import io.creditiq.ingestion.activity.CleanupStagingActivity;
import io.creditiq.ingestion.activity.FetchDocumentActivity;
import io.creditiq.ingestion.activity.ParseDocumentActivity;
import io.creditiq.ingestion.routing.WorkflowContextHolder;
import io.creditiq.ingestion.trigger.DocumentRef;
import io.creditiq.ingestion.trigger.TriggerEvent;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.spring.boot.WorkflowImpl;
import io.temporal.workflow.Workflow;
import org.slf4j.Logger;

import java.time.Duration;

/**
 * Temporal workflow implementation for the ingestion pipeline.
 *
 * <ol>
 *   <li>{@link FetchDocumentActivity} — fetches bytes from the source connector, writes them to
 *       StagingStore, returns a populated {@link DocumentRef} with {@code stagingKey} set.</li>
 *   <li>{@link ParseDocumentActivity} — routes to the correct parse worker task queue based on
 *       MIME type; returns extracted plain text as a {@link ParsedDocument}.</li>
 *   <li>{@link PublishDocumentActivity} — sends the parsed document to AIF.</li>
 *   <li>{@link CleanupStagingActivity} — deletes the staged bytes after a successful publish,
 *       preventing unbounded staging store growth (fixes Architecture Flaw #4).</li>
 * </ol>
 */
@WorkflowImpl(taskQueues = IngestionWorkflowStarter.TASK_QUEUE)
public class IngestionWorkflowImpl implements IngestionWorkflow {

    private static final Logger log = Workflow.getLogger(IngestionWorkflowImpl.class);

    @Override
    public void execute(TriggerEvent event) {
        log.info("IngestionWorkflow started: sourceSystem={} sourceRef={} version={}",
                event.sourceSystem(), event.sourceRef(), event.version());

        // Cleanup stub declared before the try block so it is available in the finally.
        // CleanupStagingActivity runs on both the happy path (after publish) and all failure
        // paths where fetch succeeded — preventing orphaned blobs in staging store (Flaw #11).
        ActivityOptions cleanupOptions = ActivityOptions.newBuilder()
                .setStartToCloseTimeout(Duration.ofMinutes(2))
                .setRetryOptions(RetryOptions.newBuilder()
                        .setMaximumAttempts(5)
                        .setInitialInterval(WorkflowContextHolder.activityInitialInterval())
                        .build())
                .build();
        CleanupStagingActivity cleanupActivity = Workflow.newActivityStub(
                CleanupStagingActivity.class, cleanupOptions);

        // ref is null until FetchDocumentActivity succeeds. If fetch itself fails nothing
        // was staged yet, so the finally guard (ref != null) prevents a spurious delete.
        DocumentRef ref = null;
        ParsedDocument parsed = null;
        try {
            // Step 1: Fetch bytes from source connector → StagingStore
            ActivityOptions fetchOptions = ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofMinutes(10))
                    .setRetryOptions(buildDefaultRetryOptions())
                    .build();

            FetchDocumentActivity fetchActivity = Workflow.newActivityStub(
                    FetchDocumentActivity.class, fetchOptions);

            ref = fetchActivity.fetchDocument(event);

            // Step 2: Parse — MIME type is now known from the fetch stage; route accordingly.
            // Fixes Architecture Flaw #5: routing happens AFTER MIME is populated by FetchDocumentActivity.
            // Strategy pattern: config-driven routing via WorkflowContextHolder → MimeRouter.
            String parseTaskQueue = WorkflowContextHolder.resolveParseTaskQueue(ref.mimeType());
            log.info("Parse routing resolved: sourceRef={} mimeType='{}' parseTaskQueue={}",
                    ref.sourceRef(), ref.mimeType(), parseTaskQueue);
            ActivityOptions parseOptions = ActivityOptions.newBuilder()
                    .setTaskQueue(parseTaskQueue)
                    .setStartToCloseTimeout(Duration.ofMinutes(30))
                    .setHeartbeatTimeout(Duration.ofSeconds(60))
                    .setRetryOptions(buildDefaultRetryOptions())
                    .build();

            ParseDocumentActivity parseActivity = Workflow.newActivityStub(
                    ParseDocumentActivity.class, parseOptions);

            parsed = parseActivity.parse(
                    new ParseDocumentRequest(ref, event.sourceSystem(), event.version()));

            // Step 3: Publish parsed document to AIF
            ActivityOptions publishOptions = ActivityOptions.newBuilder()
                    .setTaskQueue(PublishDocumentActivity.TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofMinutes(20))
                    .setRetryOptions(buildDefaultRetryOptions())
                    .build();

            PublishDocumentActivity publishActivity = Workflow.newActivityStub(
                    PublishDocumentActivity.class, publishOptions);

            publishActivity.publish(new PublishDocumentRequest(parsed, event.aifNamespace()));

            log.info("IngestionWorkflow completed: sourceSystem={} sourceRef={} version={}",
                    event.sourceSystem(), event.sourceRef(), event.version());
        } finally {
            // Step 4: Delete staged bytes — runs on success AND on any failure after fetch.
            // If fetch failed (ref == null) there is nothing staged to clean up.
            if (ref != null && ref.stagingKey() != null && !ref.stagingKey().isBlank()) {
                cleanupActivity.delete(ref.stagingKey());
            }
            // Also clean up the text staging key written by ParseDocumentActivity.
            if (parsed != null && parsed.textStagingKey() != null && !parsed.textStagingKey().isBlank()) {
                cleanupActivity.delete(parsed.textStagingKey());
            }
        }
    }

    /**
     * Builds the shared {@link RetryOptions} used by the three main pipeline activities
     * (fetch, parse, publish). Retry policy is driven by
     * {@link WorkflowContextHolder#activityMaxAttempts()}, {@link WorkflowContextHolder#activityInitialInterval()},
     * and {@link WorkflowContextHolder#activityBackoffCoefficient()}.
     */
    private static RetryOptions buildDefaultRetryOptions() {
        return RetryOptions.newBuilder()
                .setMaximumAttempts(WorkflowContextHolder.activityMaxAttempts())
                .setInitialInterval(WorkflowContextHolder.activityInitialInterval())
                .setBackoffCoefficient(WorkflowContextHolder.activityBackoffCoefficient())
                .build();
    }

}

