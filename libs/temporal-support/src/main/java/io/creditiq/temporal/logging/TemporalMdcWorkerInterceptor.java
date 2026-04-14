package io.creditiq.temporal.logging;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.temporal.activity.ActivityExecutionContext;
import io.temporal.common.interceptors.ActivityInboundCallsInterceptor;
import io.temporal.common.interceptors.ActivityInboundCallsInterceptorBase;
import io.temporal.common.interceptors.NexusOperationInboundCallsInterceptor;
import io.temporal.common.interceptors.WorkerInterceptor;
import io.temporal.common.interceptors.WorkflowInboundCallsInterceptor;
import io.nexusrpc.handler.OperationContext;
import org.slf4j.MDC;

/**
 * Temporal {@link WorkerInterceptor} that writes workflow/activity context into MDC
 * before each activity execution so every log line emitted by an activity automatically
 * carries the full correlation payload.
 *
 * <p>MDC fields injected per activity invocation:
 * <ul>
 *   <li>{@code workflowId}   — deterministic workflow ID (document-level deduplication key)</li>
 *   <li>{@code runId}        — Temporal run ID for this specific execution attempt</li>
 *   <li>{@code activityType} — e.g. {@code FetchDocumentActivity}, {@code ParseDocumentActivity}</li>
 *   <li>{@code attempt}      — 1-based retry attempt counter</li>
 *   <li>{@code traceId} / {@code spanId} — OTel span bridged via {@code temporal-opentracing}.
 *       Only injected when a valid OTel span is active (i.e. after
 *       {@link io.temporal.opentracing.OpenTracingWorkerInterceptor} has activated its scope,
 *       which is guaranteed because that interceptor is registered before this one).</li>
 * </ul>
 *
 * <p>All injected keys are cleaned up in a {@code finally} block — no MDC leaks between
 * activities on pooled Temporal threads.
 *
 * <p>Shared by {@code ingestiongatewayservice} and {@code publishworker}; lives in
 * {@code libs/temporal-support} to avoid the class being duplicated across services.
 */
public class TemporalMdcWorkerInterceptor implements WorkerInterceptor {

    @Override
    public WorkflowInboundCallsInterceptor interceptWorkflow(WorkflowInboundCallsInterceptor next) {
        // Temporal workflow code runs deterministically and uses Workflow.getLogger()
        // which does NOT support standard thread-local MDC — skip.
        return next;
    }

    @Override
    public ActivityInboundCallsInterceptor interceptActivity(ActivityInboundCallsInterceptor next) {
        return new MdcActivityInterceptor(next);
    }

    @Override
    public NexusOperationInboundCallsInterceptor interceptNexusOperation(
            OperationContext context, NexusOperationInboundCallsInterceptor next) {
        return next;
    }

    // ── Inner class ──────────────────────────────────────────────────────────

    private static final class MdcActivityInterceptor extends ActivityInboundCallsInterceptorBase {

        private static final String MDC_WORKFLOW_ID    = "workflowId";
        private static final String MDC_RUN_ID         = "runId";
        private static final String MDC_ACTIVITY_TYPE  = "activityType";
        private static final String MDC_ATTEMPT        = "attempt";
        private static final String MDC_TRACE_ID       = "traceId";
        private static final String MDC_SPAN_ID        = "spanId";

        private ActivityExecutionContext activityContext;

        MdcActivityInterceptor(ActivityInboundCallsInterceptor next) {
            super(next);
        }

        @Override
        public void init(ActivityExecutionContext context) {
            this.activityContext = context;
            super.init(context);
        }

        @Override
        public ActivityOutput execute(ActivityInput input) {
            var info = activityContext.getInfo();

            MDC.put(MDC_WORKFLOW_ID,   info.getWorkflowId());
            MDC.put(MDC_RUN_ID,        info.getRunId());
            MDC.put(MDC_ACTIVITY_TYPE, info.getActivityType());
            MDC.put(MDC_ATTEMPT,       String.valueOf(info.getAttempt()));

            // traceId / spanId: injected via the OpenTracing→OTel shim that
            // OpenTracingWorkerInterceptor activates before this interceptor is called.
            SpanContext spanCtx = Span.current().getSpanContext();
            if (spanCtx.isValid()) {
                if (MDC.get(MDC_TRACE_ID) == null) MDC.put(MDC_TRACE_ID, spanCtx.getTraceId());
                if (MDC.get(MDC_SPAN_ID)  == null) MDC.put(MDC_SPAN_ID,  spanCtx.getSpanId());
            }

            try {
                return super.execute(input);
            } finally {
                MDC.remove(MDC_WORKFLOW_ID);
                MDC.remove(MDC_RUN_ID);
                MDC.remove(MDC_ACTIVITY_TYPE);
                MDC.remove(MDC_ATTEMPT);
                MDC.remove(MDC_TRACE_ID);
                MDC.remove(MDC_SPAN_ID);
            }
        }
    }
}
