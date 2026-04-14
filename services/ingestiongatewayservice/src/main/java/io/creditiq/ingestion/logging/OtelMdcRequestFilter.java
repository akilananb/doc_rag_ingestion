package io.creditiq.ingestion.logging;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Servlet filter that enriches MDC with observability fields for every HTTP request.
 *
 * <p>Fields injected:
 * <ul>
 *   <li>{@code requestId} — from {@code X-Request-Id} header, or a generated UUID if absent.
 *       The generated value is also written back to the response header so callers
 *       can correlate logs with their request.</li>
 *   <li>{@code traceId} / {@code spanId} — bridged from the current OTel span when
 *       Micrometer Tracing has not already populated these MDC keys.</li>
 * </ul>
 *
 * <p>All injected fields are removed in the {@code finally} block so MDC does not leak
 * between requests on pooled threads.
 *
 * <p>Registered automatically by Spring Boot's filter chain via {@code @Component}.
 */
@Component
public class OtelMdcRequestFilter extends OncePerRequestFilter {

    static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final String MDC_REQUEST_ID = "requestId";
    private static final String MDC_TRACE_ID   = "traceId";
    private static final String MDC_SPAN_ID    = "spanId";

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {

        String requestId = request.getHeader(REQUEST_ID_HEADER);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        requestId = requestId.replaceAll("[\\r\\n]", "");
        if (requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        MDC.put(MDC_REQUEST_ID, requestId);
        // Echo back so the caller can correlate their logs with ours.
        response.setHeader(REQUEST_ID_HEADER, requestId);

        // If Micrometer Tracing has not yet populated traceId/spanId in MDC
        // (e.g. filter ordering places this before the tracing filter), bridge
        // from the current OTel span.  putIfAbsent avoids overwriting values
        // already set by micrometer-tracing-bridge-otel.
        SpanContext spanCtx = Span.current().getSpanContext();
        if (spanCtx.isValid()) {
            if (MDC.get(MDC_TRACE_ID) == null) MDC.put(MDC_TRACE_ID, spanCtx.getTraceId());
            if (MDC.get(MDC_SPAN_ID)  == null) MDC.put(MDC_SPAN_ID,  spanCtx.getSpanId());
        }

        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_REQUEST_ID);
            MDC.remove(MDC_TRACE_ID);
            MDC.remove(MDC_SPAN_ID);
        }
    }
}
