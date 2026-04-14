package io.creditiq.publish.config;

import io.creditiq.publish.activity.PublishDocumentActivityImpl;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the publish worker so Temporal can dispatch {@code PublishDocumentActivity}
 * invocations to this JVM.
 *
 * <p>{@link io.temporal.client.WorkflowClient} and {@link WorkerFactory} are provided by
 * Temporal's Spring Boot autoconfiguration. {@link TemporalOtelConfig} supplies
 * {@link io.temporal.worker.WorkerFactoryOptions} so tracing interceptors are applied.
 */
@Configuration
public class TemporalWorkerConfig {

    static final String TASK_QUEUE = "publish-worker-task-queue";

    /**
     * Registers {@link PublishDocumentActivityImpl} on the publish task queue. The Temporal
     * auto-config will start the worker factory on {@code ApplicationReadyEvent}.
     */
    @Bean
    public SmartInitializingSingleton publishWorkerRegistrar(WorkerFactory workerFactory,
                                                             PublishDocumentActivityImpl publishActivity) {
        return () -> {
            Worker worker = workerFactory.newWorker(TASK_QUEUE);
            worker.registerActivitiesImplementations(publishActivity);
        };
    }
}
