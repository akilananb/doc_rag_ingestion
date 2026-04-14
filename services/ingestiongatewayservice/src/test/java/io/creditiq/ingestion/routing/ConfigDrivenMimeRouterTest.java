package io.creditiq.ingestion.routing;

import io.creditiq.ingestion.activity.ParseDocumentActivity;
import io.creditiq.ingestion.config.IngestionGatewayProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigDrivenMimeRouterTest {

    @Test
    void resolveExactMimeMatchPdfRule() {
        ConfigDrivenMimeRouter router = new ConfigDrivenMimeRouter(
                List.of(pdfRule()), ParseDocumentActivity.TASK_QUEUE_TEXT);

        String queue = router.resolve("application/pdf");

        assertEquals(ParseDocumentActivity.TASK_QUEUE_PDF, queue);
    }

    @Test
    void resolveCaseAndParametersMatchPdfRule() {
        ConfigDrivenMimeRouter router = new ConfigDrivenMimeRouter(
                List.of(pdfRule()), ParseDocumentActivity.TASK_QUEUE_TEXT);

        String queue = router.resolve(" APPLICATION/PDF; charset=binary ");

        assertEquals(ParseDocumentActivity.TASK_QUEUE_PDF, queue);
    }

    @Test
    void resolveUnknownMimeFallsBackToDefault() {
        ConfigDrivenMimeRouter router = new ConfigDrivenMimeRouter(
                List.of(pdfRule()), ParseDocumentActivity.TASK_QUEUE_TEXT);

        String queue = router.resolve("image/png");

        assertEquals(ParseDocumentActivity.TASK_QUEUE_TEXT, queue);
    }

    @Test
    void resolveBlankMimeFallsBackToDefault() {
        ConfigDrivenMimeRouter router = new ConfigDrivenMimeRouter(
                List.of(pdfRule()), ParseDocumentActivity.TASK_QUEUE_TEXT);

        String queue = router.resolve("   ");

        assertEquals(ParseDocumentActivity.TASK_QUEUE_TEXT, queue);
    }

    private static IngestionGatewayProperties.MimeRule pdfRule() {
        IngestionGatewayProperties.MimeRule rule = new IngestionGatewayProperties.MimeRule();
        rule.setMimeTypes(List.of("application/pdf"));
        rule.setParser(ParseDocumentActivity.TASK_QUEUE_PDF);
        return rule;
    }
}
