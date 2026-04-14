package io.creditiq.ingestion.config;

import io.creditiq.connector.SourceConnector;
import io.creditiq.connector.composite.CompositeConnector;
import io.creditiq.connector.s3.S3Connector;
import io.creditiq.connector.filenet.FileNetConnector;
import io.creditiq.connector.sharepoint.SharePointConnector;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Registers all {@link SourceConnector} implementations as Spring beans and exposes a
 * pre-indexed {@code Map<String, SourceConnector>} registry keyed by
 * {@link SourceConnector#connectorType()}.
 *
 * <p>To add a new connector, create its module, implement {@code SourceConnector}, and declare it
 * as a Spring {@code @Bean} (here or in its own {@code @Configuration}). The
 * {@code connectorRegistry} bean auto-collects every {@code SourceConnector} bean in the
 * application context — no manual list update required.
 */
@Configuration
public class ConnectorRegistryConfig {

    @Bean
    public S3Connector s3Connector() {
        return new S3Connector();
    }

    @Bean
    public FileNetConnector fileNetConnector() {
        return new FileNetConnector();
    }

    @Bean
    public SharePointConnector sharePointConnector() {
        return new SharePointConnector();
    }

    /**
     * Composite connector: no sub-connectors wired by default (stub mode).
     * Wire real child connectors here once the composite fetch is fully implemented.
     */
    @Bean
    public CompositeConnector compositeConnector() {
        return new CompositeConnector(List.of());
    }

    /**
     * Pre-indexed registry used by {@link io.creditiq.ingestion.activity.FetchDocumentActivityImpl}.
     * Keys are {@link SourceConnector#connectorType()} values.
     *
     * <p>Spring auto-collects every {@code SourceConnector} bean in the application context into
     * {@code allConnectors}, so adding a new connector only requires declaring it as a {@code @Bean}.
     */
    @Bean
    public Map<String, SourceConnector> connectorRegistry(List<SourceConnector> allConnectors) {
        return allConnectors.stream()
                .collect(Collectors.toUnmodifiableMap(SourceConnector::connectorType, Function.identity()));
    }
}

