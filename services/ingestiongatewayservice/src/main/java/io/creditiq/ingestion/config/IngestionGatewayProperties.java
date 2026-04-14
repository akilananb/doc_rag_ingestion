package io.creditiq.ingestion.config;

import io.creditiq.ingestion.trigger.TriggerType;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Spring-bound configuration for IngestionGatewayService.
 *
 * <p>All values are loaded from {@code application.yml} under the {@code creditiq} prefix.
 */
@Component
@ConfigurationProperties(prefix = "creditiq")
public class IngestionGatewayProperties {

    private String version;
    private Deployment deployment;
    private List<ConnectorConfig> connectors = new ArrayList<>();
    private WorkflowPolicy workflowPolicy;
    private StagingStoreConfig stagingStore;
    /** Global MIME-type routing rules that drive {@code MimeRouter} (activates dead config code). */
    private MimeRoutingConfig mimeRouting;

    @PostConstruct
    public void validate() {
        if (version == null || !"1".equals(version)) {
            throw new IllegalStateException(
                    "Unsupported config version '" + version + "'. Expected '1'.");
        }
        if (deployment == null || isBlank(deployment.getAifNamespace())) {
            throw new IllegalStateException(
                    "creditiq.deployment.aif_namespace must be configured and non-empty. "
                    + "All documents are published to AIF under this namespace.");
        }
        if (connectors != null) {
            for (ConnectorConfig connector : connectors) {
                validateConnector(connector);
            }
        }
    }

    private void validateConnector(ConnectorConfig connector) {
        TriggerConfig trigger = connector.trigger;
        if (trigger == null || trigger.type == null) {
            throw new IllegalStateException(
                    "Connector '" + safe(connector.id) + "' is missing trigger.type");
        }
        if (trigger.type == TriggerType.EVENT
                && (trigger.event == null || isBlank(trigger.event.camelEndpointUri))) {
            throw new IllegalStateException(
                    "Connector '" + safe(connector.id) + "' uses trigger.type=event but "
                    + "trigger.event.camel_endpoint_uri is missing or empty.");
        }
        if (trigger.type == TriggerType.POLL
                && (trigger.poll == null || isBlank(trigger.poll.scheduleCron))) {
            throw new IllegalStateException(
                    "Connector '" + safe(connector.id) + "' uses trigger.type=poll but "
                    + "trigger.poll.schedule_cron is missing or empty.");
        }
    }

    private static final int DEFAULT_ACTIVITY_MAX_ATTEMPTS = 3;

    public int resolveActivityMaxAttempts() {
        if (workflowPolicy == null || workflowPolicy.activityRetry == null
                || workflowPolicy.activityRetry.maxAttempts == null) {
            return DEFAULT_ACTIVITY_MAX_ATTEMPTS;
        }
        return workflowPolicy.activityRetry.maxAttempts;
    }

    public String resolveActivityInitialInterval() {
        if (workflowPolicy == null || workflowPolicy.activityRetry == null
                || workflowPolicy.activityRetry.initialInterval == null) {
            return null;
        }
        return workflowPolicy.activityRetry.initialInterval;
    }

    public Double resolveActivityBackoffCoefficient() {
        if (workflowPolicy == null || workflowPolicy.activityRetry == null
                || workflowPolicy.activityRetry.backoffCoefficient == null) {
            return null;
        }
        return workflowPolicy.activityRetry.backoffCoefficient;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String safe(String value) {
        return value == null ? "<unknown>" : value;
    }

    // ---------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------

    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }

    public Deployment getDeployment() { return deployment; }
    public void setDeployment(Deployment deployment) { this.deployment = deployment; }

    public List<ConnectorConfig> getConnectors() { return connectors; }
    public void setConnectors(List<ConnectorConfig> connectors) { this.connectors = connectors; }

    public WorkflowPolicy getWorkflowPolicy() { return workflowPolicy; }
    public void setWorkflowPolicy(WorkflowPolicy workflowPolicy) { this.workflowPolicy = workflowPolicy; }

    public StagingStoreConfig getStagingStore() { return stagingStore; }
    public void setStagingStore(StagingStoreConfig stagingStore) { this.stagingStore = stagingStore; }

    public MimeRoutingConfig getMimeRouting() { return mimeRouting; }
    public void setMimeRouting(MimeRoutingConfig mimeRouting) { this.mimeRouting = mimeRouting; }

    // ---------------------------------------------------------------------
    // Nested types
    // ---------------------------------------------------------------------

    public static class Deployment {
        private String name;
        private String aifNamespace;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }

        public String getAifNamespace() { return aifNamespace; }
        public void setAifNamespace(String aifNamespace) { this.aifNamespace = aifNamespace; }
    }

    public static class ConnectorConfig {
        private String id;
        private String connectorType;
        private Map<String, String> credentials;
        private Map<String, Object> settings;
        private TriggerConfig trigger;
        private MimeRoutingConfig mimeRouting;

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public String getConnectorType() { return connectorType; }
        public void setConnectorType(String connectorType) { this.connectorType = connectorType; }

        public Map<String, String> getCredentials() { return credentials; }
        public void setCredentials(Map<String, String> credentials) { this.credentials = credentials; }

        public Map<String, Object> getSettings() { return settings; }
        public void setSettings(Map<String, Object> settings) { this.settings = settings; }

        public TriggerConfig getTrigger() { return trigger; }
        public void setTrigger(TriggerConfig trigger) { this.trigger = trigger; }

        public MimeRoutingConfig getMimeRouting() { return mimeRouting; }
        public void setMimeRouting(MimeRoutingConfig mimeRouting) { this.mimeRouting = mimeRouting; }
    }

    public static class TriggerConfig {
        private TriggerType type;
        private PollConfig poll;
        private EventConfig event;

        public TriggerType getType() { return type; }
        public void setType(TriggerType type) { this.type = type; }

        public PollConfig getPoll() { return poll; }
        public void setPoll(PollConfig poll) { this.poll = poll; }

        public EventConfig getEvent() { return event; }
        public void setEvent(EventConfig event) { this.event = event; }
    }

    public static class PollConfig {
        private String scheduleCron;
        private String cursorField;

        public String getScheduleCron() { return scheduleCron; }
        public void setScheduleCron(String scheduleCron) { this.scheduleCron = scheduleCron; }

        public String getCursorField() { return cursorField; }
        public void setCursorField(String cursorField) { this.cursorField = cursorField; }
    }

    public static class EventConfig {
        private String camelEndpointUri;

        public String getCamelEndpointUri() { return camelEndpointUri; }
        public void setCamelEndpointUri(String camelEndpointUri) { this.camelEndpointUri = camelEndpointUri; }
    }

    public static class MimeRoutingConfig {
        private String defaultAction;
        private List<MimeRule> rules = new ArrayList<>();

        public String getDefaultAction() { return defaultAction; }
        public void setDefaultAction(String defaultAction) { this.defaultAction = defaultAction; }

        public List<MimeRule> getRules() { return rules; }
        public void setRules(List<MimeRule> rules) { this.rules = rules; }
    }

    public static class MimeRule {
        private List<String> mimeTypes = new ArrayList<>();
        private String parser;

        public List<String> getMimeTypes() { return mimeTypes; }
        public void setMimeTypes(List<String> mimeTypes) { this.mimeTypes = mimeTypes; }

        public String getParser() { return parser; }
        public void setParser(String parser) { this.parser = parser; }
    }

    public static class WorkflowPolicy {
        private ActivityRetry activityRetry;

        public ActivityRetry getActivityRetry() { return activityRetry; }
        public void setActivityRetry(ActivityRetry activityRetry) { this.activityRetry = activityRetry; }
    }

    public static class ActivityRetry {
        private Integer maxAttempts;
        private String initialInterval;
        private Double backoffCoefficient;

        public Integer getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(Integer maxAttempts) { this.maxAttempts = maxAttempts; }

        public String getInitialInterval() { return initialInterval; }
        public void setInitialInterval(String initialInterval) { this.initialInterval = initialInterval; }

        public Double getBackoffCoefficient() { return backoffCoefficient; }
        public void setBackoffCoefficient(Double backoffCoefficient) { this.backoffCoefficient = backoffCoefficient; }
    }

    public static class StagingStoreConfig {
        private String backend;
        private ObjectStoreConfig objectStore;
        /** Absolute mount path used when backend=filesystem (e.g. /mnt/nas). */
        private String filesystemRoot;
        /**
         * TTL (hours) applied to staging entries written by {@code DatabaseBlobStagingStore}.
         * Entries that are not explicitly deleted by CleanupStagingActivity will expire after
         * this duration. Defaults to {@link io.creditiq.staging.DatabaseBlobStagingStore#DEFAULT_TTL_HOURS}
         * when not set.
         */
        private Long ttlHours;

        public String getBackend() { return backend; }
        public void setBackend(String backend) { this.backend = backend; }

        public ObjectStoreConfig getObjectStore() { return objectStore; }
        public void setObjectStore(ObjectStoreConfig objectStore) { this.objectStore = objectStore; }

        public String getFilesystemRoot() { return filesystemRoot; }
        public void setFilesystemRoot(String filesystemRoot) { this.filesystemRoot = filesystemRoot; }

        public Long getTtlHours() { return ttlHours; }
        public void setTtlHours(Long ttlHours) { this.ttlHours = ttlHours; }

        /**
         * Cron schedule for the Temporal staging GC workflow.
         * Uses standard 5-field cron syntax (minute hour dom month dow).
         * Defaults to hourly ({@code "0 * * * *"}) when not set.
         */
        private String gcCron;

        public String getGcCron() { return gcCron; }
        public void setGcCron(String gcCron) { this.gcCron = gcCron; }
    }

    public static class ObjectStoreConfig {
        private String endpoint;
        private String bucket;
        private Map<String, String> credentials;
        /**
         * AWS/S3-compatible region name (e.g. {@code us-east-1}, {@code eu-west-1}).
         * Defaults to {@code us-east-1} when not set — set this explicitly for
         * non-default regions and MinIO/Ceph deployments.
         */
        private String region;

        public String getEndpoint() { return endpoint; }
        public void setEndpoint(String endpoint) { this.endpoint = endpoint; }

        public String getBucket() { return bucket; }
        public void setBucket(String bucket) { this.bucket = bucket; }

        public Map<String, String> getCredentials() { return credentials; }
        public void setCredentials(Map<String, String> credentials) { this.credentials = credentials; }

        public String getRegion() { return region; }
        public void setRegion(String region) { this.region = region; }
    }
}
