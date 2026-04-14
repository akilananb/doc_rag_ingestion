package io.creditiq.ingestion.config;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.opentracingshim.OpenTracingShim;
import io.creditiq.temporal.logging.TemporalMdcWorkerInterceptor;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.opentracing.OpenTracingClientInterceptor;
import io.temporal.opentracing.OpenTracingOptions;
import io.temporal.opentracing.OpenTracingWorkerInterceptor;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.spring.boot.TemporalOptionsCustomizer;
import io.temporal.worker.WorkerFactoryOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Wires Temporal's OpenTracing interceptors (bridged to OpenTelemetry) into the
 * auto-configured {@link WorkflowClientOptions} and {@link WorkerFactoryOptions}
 * via {@link TemporalOptionsCustomizer} hooks.
 */
@Configuration
public class TemporalOtelConfig {

    @Bean
    public TemporalOptionsCustomizer<WorkflowClientOptions.Builder> temporalWorkflowClientOptionsCustomizer(
            OpenTelemetry openTelemetry) {
        OpenTracingOptions otOptions = OpenTracingOptions.newBuilder()
                .setTracer(OpenTracingShim.createTracerShim(java.util.Objects.requireNonNull(openTelemetry)))
                .build();
        return builder -> builder.setInterceptors(new OpenTracingClientInterceptor(otOptions));
    }

    @Bean
    public TemporalOptionsCustomizer<WorkerFactoryOptions.Builder> temporalWorkerFactoryOptionsCustomizer(
            OpenTelemetry openTelemetry) {
        OpenTracingOptions otOptions = OpenTracingOptions.newBuilder()
                .setTracer(OpenTracingShim.createTracerShim(java.util.Objects.requireNonNull(openTelemetry)))
                .build();
        return builder -> builder.setWorkerInterceptors(
                new OpenTracingWorkerInterceptor(otOptions),
                new TemporalMdcWorkerInterceptor());
    }

    /**
     * Increases the gRPC RPC timeout so that the Temporal SDK's {@code WorkerFactoryStarter}
     * survives slow Temporal server startup (e.g. container restart in dev). The default 10 s
     * is too short when the server port opens before gRPC is fully initialised.
     */
    @Bean
    public TemporalOptionsCustomizer<WorkflowServiceStubsOptions.Builder> temporalServiceStubsOptionsCustomizer() {
        return builder -> builder.setRpcTimeout(Duration.ofSeconds(30));
    }
}
