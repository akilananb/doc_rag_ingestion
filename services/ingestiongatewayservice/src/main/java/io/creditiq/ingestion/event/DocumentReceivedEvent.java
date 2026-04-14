package io.creditiq.ingestion.event;

import io.creditiq.ingestion.trigger.TriggerEvent;
import org.springframework.context.ApplicationEvent;

/**
 * Spring application event published whenever a new document enters the ingestion pipeline.
 *
 * <p>Published by:
 * <ul>
 *   <li>{@link io.creditiq.ingestion.workflow.IngestionWorkflowStarter#start} — broker/poll/manual
 *       triggers</li>
 *   <li>{@link io.creditiq.ingestion.upload.AdminUploadController#upload} — direct file upload path
 *       </li>
 * </ul>
 *
 * <p>Subscribers add behaviour (audit log, alerting, MIME distribution metrics) without modifying
 * the publishing classes. Wire listeners with {@code @EventListener} or by implementing
 * {@link org.springframework.context.ApplicationListener ApplicationListener&lt;DocumentReceivedEvent&gt;}.
 */
public class DocumentReceivedEvent extends ApplicationEvent {

    private final TriggerEvent triggerEvent;

    public DocumentReceivedEvent(Object source, TriggerEvent triggerEvent) {
        super(source);
        this.triggerEvent = triggerEvent;
    }

    /** The normalised {@link TriggerEvent} that was accepted for ingestion. */
    public TriggerEvent getTriggerEvent() {
        return triggerEvent;
    }
}
