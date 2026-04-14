package io.creditiq.ingestion.routing;

import io.creditiq.ingestion.activity.ParseDocumentActivity;
import io.creditiq.ingestion.config.IngestionGatewayProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Singleton bridge that makes Spring-managed configuration available inside Temporal
 * workflow implementations.
 *
 * <p>Temporal workflow classes ({@code IngestionWorkflowImpl}) are not Spring beans — Temporal
 * instantiates them directly. This holder is a Spring {@code @Component} that captures the
 * {@link MimeRouter} and activity retry settings as <em>immutable instance fields</em> at
 * startup, then publishes a single static reference so workflow code can read them.
 *
 * <p>All configuration data is frozen in the constructor and never mutated afterwards. The
 * single static reference ({@code instance}) is written exactly once — during Spring context
 * initialisation — providing safe, visible-to-all-threads access without any mutable static
 * state beyond the reference itself.
 */
@Component
public class WorkflowContextHolder {

    /** Published once at Spring startup; never reassigned after the constructor completes. */
    private static final AtomicReference<WorkflowContextHolder> INSTANCE = new AtomicReference<>();

    private final MimeRouter mimeRouter;
    private final int activityMaxAttempts;
    private final Duration activityInitialInterval;
    private final double activityBackoffCoefficient;

    public WorkflowContextHolder(MimeRouter mimeRouter, IngestionGatewayProperties properties) {
        this.mimeRouter = mimeRouter;

        int maxAttempts        = 3;
        Duration initialInterval  = Duration.ofSeconds(10);
        double backoffCoefficient = 2.0;

        IngestionGatewayProperties.WorkflowPolicy policy = properties.getWorkflowPolicy();
        if (policy != null && policy.getActivityRetry() != null) {
            IngestionGatewayProperties.ActivityRetry retry = policy.getActivityRetry();
            if (retry.getMaxAttempts() != null) {
                maxAttempts = retry.getMaxAttempts();
            }
            if (retry.getInitialInterval() != null) {
                initialInterval = parseInterval(retry.getInitialInterval());
            }
            if (retry.getBackoffCoefficient() != null) {
                backoffCoefficient = retry.getBackoffCoefficient();
            }
        }

        this.activityMaxAttempts      = maxAttempts;
        this.activityInitialInterval  = initialInterval;
        this.activityBackoffCoefficient = backoffCoefficient;

        // Publish after all fields are initialised — safe because Spring creates this
        // singleton once before any Temporal worker thread can call the static accessors.
        INSTANCE.set(this);
    }

    /** Resolve the parse-worker task queue for the given MIME type (config-driven). */
    public static String resolveParseTaskQueue(String mimeType) {
        MimeRouter router = INSTANCE.get().mimeRouter;
        return router != null ? router.resolve(mimeType) : ParseDocumentActivity.TASK_QUEUE_TEXT;
    }

    /** Maximum retry attempts for workflow activities (from {@code creditiq.workflow_policy.activity_retry}). */
    public static int activityMaxAttempts() {
        return INSTANCE.get().activityMaxAttempts;
    }

    /** Initial retry backoff interval for workflow activities. */
    public static Duration activityInitialInterval() {
        return INSTANCE.get().activityInitialInterval;
    }

    /** Retry backoff coefficient for workflow activities. */
    public static double activityBackoffCoefficient() {
        return INSTANCE.get().activityBackoffCoefficient;
    }

    /**
     * Parse a duration string in ISO-8601 format (e.g. {@code PT10S}, {@code PT1M}) or
     * a simple seconds shorthand (e.g. {@code 10s}). Falls back to 10 seconds on parse failure.
     */
    private static Duration parseInterval(String value) {
        if (value == null || value.isBlank()) {
            return Duration.ofSeconds(10);
        }
        // Support simple shorthand like "10s", "30s"
        if (value.matches("\\d+s")) {
            return Duration.ofSeconds(Long.parseLong(value.replace("s", "")));
        }
        try {
            return Duration.parse(value);
        } catch (Exception e) {
            return Duration.ofSeconds(10);
        }
    }
}
