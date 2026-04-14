package io.creditiq.ingestion.config;

import io.creditiq.ingestion.trigger.TriggerEventFactory;
import org.apache.tika.Tika;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TriggerEventFactoryConfig {

    @Bean
    public TriggerEventFactory triggerEventFactory(IngestionGatewayProperties properties) {
        String aifNamespace = "";
        if (properties.getDeployment() != null
                && properties.getDeployment().getAifNamespace() != null) {
            aifNamespace = properties.getDeployment().getAifNamespace();
        }
        return new TriggerEventFactory(aifNamespace);
    }

    /** Shared {@link Tika} instance for server-side MIME detection. */
    @Bean
    public Tika tika() {
        return new Tika();
    }
}
