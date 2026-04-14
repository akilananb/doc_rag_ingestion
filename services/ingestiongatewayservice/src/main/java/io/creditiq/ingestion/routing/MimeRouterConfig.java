package io.creditiq.ingestion.routing;

import io.creditiq.ingestion.activity.ParseDocumentActivity;
import io.creditiq.ingestion.config.IngestionGatewayProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Spring configuration that registers the {@link MimeRouter} bean from application config.
 *
 * <p>The router is built from {@code creditiq.mime_routing} in {@code application.yml}.
 * If no routing config is present, a fallback router that mirrors the former hardcoded switch
 * behaviour (PDF → pdf-parse-worker, DOCX → docx-parse-worker, everything else →
 * text-parse-worker) is registered instead, preserving backward compatibility.
 */
@Configuration
public class MimeRouterConfig {

    @Bean
    @ConditionalOnMissingBean(MimeRouter.class)
    public MimeRouter mimeRouter(IngestionGatewayProperties properties) {
        IngestionGatewayProperties.MimeRoutingConfig routing = properties.getMimeRouting();

        List<IngestionGatewayProperties.MimeRule> rules;
        String defaultQueue;

        if (routing != null && routing.getRules() != null && !routing.getRules().isEmpty()) {
            rules = routing.getRules();
            defaultQueue = routing.getDefaultAction() != null
                    ? routing.getDefaultAction()
                    : ParseDocumentActivity.TASK_QUEUE_TEXT;
        } else {
            // Backward-compatible fallback: mirrors the hardcoded switch that this pattern replaces.
            rules = buildFallbackRules();
            defaultQueue = ParseDocumentActivity.TASK_QUEUE_TEXT;
        }
        return new ConfigDrivenMimeRouter(rules, defaultQueue);
    }

    private List<IngestionGatewayProperties.MimeRule> buildFallbackRules() {
        IngestionGatewayProperties.MimeRule pdfRule = new IngestionGatewayProperties.MimeRule();
        pdfRule.setMimeTypes(List.of("application/pdf"));
        pdfRule.setParser(ParseDocumentActivity.TASK_QUEUE_PDF);

        IngestionGatewayProperties.MimeRule docxRule = new IngestionGatewayProperties.MimeRule();
        docxRule.setMimeTypes(List.of(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/msword"));
        docxRule.setParser(ParseDocumentActivity.TASK_QUEUE_DOCX);

        return List.of(pdfRule, docxRule);
    }
}
