package io.creditiq.ingestion.config;

import io.creditiq.ingestion.staging.MetricsStagingStore;
import io.creditiq.staging.DatabaseBlobStagingStore;
import io.creditiq.staging.FilesystemStagingStore;
import io.creditiq.staging.ObjectStoreStagingStore;
import io.creditiq.staging.StagingStore;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import javax.sql.DataSource;
import java.net.URI;
import java.nio.file.Path;
import java.util.Map;

/**
 * Creates the {@link StagingStore} bean based on {@code creditiq.staging_store.backend}:
 * <ul>
 *   <li>{@code db} — {@link DatabaseBlobStagingStore} backed by the auto-configured DataSource</li>
 *   <li>{@code object-store} — {@link ObjectStoreStagingStore} backed by an S3-compatible store</li>
 *   <li>{@code filesystem} — {@link FilesystemStagingStore} backed by a local/NFS-mounted path</li>
 * </ul>
 *
 * <p>The selected backend is wrapped with {@link MetricsStagingStore} (Decorator pattern) to add
 * Micrometer read/write/delete latency metrics without modifying the backend implementations.
 */
@Configuration
public class StagingStoreConfig {

    @Bean
    @ConditionalOnMissingBean(StagingStore.class)
    public StagingStore stagingStore(
            IngestionGatewayProperties properties,
            DataSource dataSource,
            MeterRegistry meterRegistry) {

        StagingStore backend = resolveBackend(properties, dataSource);
        // Decorator: wrap every backend with metrics instrumentation transparently.
        return new MetricsStagingStore(backend, meterRegistry);
    }

    private StagingStore resolveBackend(IngestionGatewayProperties properties, DataSource dataSource) {
        IngestionGatewayProperties.StagingStoreConfig config = properties.getStagingStore();
        if (config == null) {
            return new DatabaseBlobStagingStore(dataSource);
        }

        if ("filesystem".equals(config.getBackend())) {
            String root = config.getFilesystemRoot();
            if (root == null || root.isBlank()) {
                throw new IllegalStateException(
                        "staging_store.backend=filesystem requires staging_store.filesystem_root");
            }
            return new FilesystemStagingStore(Path.of(root));
        }

        if (!"object-store".equals(config.getBackend())) {
            long ttlHours = config.getTtlHours() != null
                    ? config.getTtlHours()
                    : DatabaseBlobStagingStore.DEFAULT_TTL_HOURS;
            return new DatabaseBlobStagingStore(dataSource, ttlHours);
        }

        IngestionGatewayProperties.ObjectStoreConfig os = config.getObjectStore();
        if (os == null || os.getBucket() == null) {
            throw new IllegalStateException(
                    "staging_store.backend=object-store requires staging_store.object_store.bucket");
        }

        String region = os.getRegion() != null && !os.getRegion().isBlank()
                ? os.getRegion()
                : "us-east-1";
        Map<String, String> creds = os.getCredentials() != null ? os.getCredentials() : Map.of();
        S3Client s3Client = S3Client.builder()
                .endpointOverride(os.getEndpoint() != null ? URI.create(os.getEndpoint()) : null)
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(
                                creds.getOrDefault("access_key", ""),
                                creds.getOrDefault("secret_key", ""))))
                .forcePathStyle(true)
                .build();

        return new ObjectStoreStagingStore(s3Client, os.getBucket());
    }
}

