package io.creditiq.publish.config;

import io.creditiq.staging.DatabaseBlobStagingStore;
import io.creditiq.staging.StagingStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Creates a {@link StagingStore} bean for the publish worker.
 *
 * <p>PublishDocumentActivity uses this to read parsed text written to staging by
 * the Python parsing worker, avoiding large {@code plainText} payloads in Temporal.
 */
@Configuration
public class StagingStoreConfig {

    @Bean
    @ConditionalOnMissingBean(StagingStore.class)
    public StagingStore stagingStore(DataSource dataSource) {
        return new DatabaseBlobStagingStore(dataSource);
    }
}
