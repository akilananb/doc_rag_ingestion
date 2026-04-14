package io.creditiq.ingestion.routing;

import io.creditiq.ingestion.activity.ParseDocumentActivity;
import io.creditiq.ingestion.config.IngestionGatewayProperties;

import java.util.List;
import java.util.Locale;

/**
 * Config-driven {@link MimeRouter} implementation.
 *
 * <p>Rules are loaded at startup from {@code creditiq.mime_routing} in {@code application.yml}.
 * Each {@link IngestionGatewayProperties.MimeRule} maps a list of MIME types to a parse-worker
 * task queue name. The first matching rule wins; unmatched types fall through to
 * {@code defaultQueue}.
 * Matching is normalization-aware: comparison is case-insensitive and ignores MIME parameters
 * (for example, {@code application/pdf; charset=binary} matches {@code application/pdf}).
 *
 * <p>Example configuration:
 * <pre>
 * creditiq:
 *   mime_routing:
 *     default_action: text-parse-worker
 *     rules:
 *       - mime_types: [application/pdf]
 *         parser: pdf-parse-worker
 *       - mime_types:
 *           - application/vnd.openxmlformats-officedocument.wordprocessingml.document
 *           - application/msword
 *         parser: docx-parse-worker
 * </pre>
 */
public class ConfigDrivenMimeRouter implements MimeRouter {

    private final List<IngestionGatewayProperties.MimeRule> rules;
    private final String defaultQueue;

    public ConfigDrivenMimeRouter(
            List<IngestionGatewayProperties.MimeRule> rules,
            String defaultQueue) {
        this.rules = rules != null ? rules : List.of();
        this.defaultQueue = defaultQueue != null ? defaultQueue : ParseDocumentActivity.TASK_QUEUE_TEXT;
    }

    @Override
    public String resolve(String mimeType) {
        String normalizedInput = normalizeMimeType(mimeType);
        if (normalizedInput.isBlank()) {
            return defaultQueue;
        }
        return rules.stream()
                .filter(r -> matchesRule(r, normalizedInput))
                .map(IngestionGatewayProperties.MimeRule::getParser)
                .findFirst()
                .orElse(defaultQueue);
    }

    private static boolean matchesRule(IngestionGatewayProperties.MimeRule rule, String normalizedInput) {
        if (rule == null || rule.getMimeTypes() == null || rule.getMimeTypes().isEmpty()) {
            return false;
        }
        return rule.getMimeTypes().stream()
                .map(ConfigDrivenMimeRouter::normalizeMimeType)
                .anyMatch(normalizedInput::equals);
    }

    private static String normalizeMimeType(String mimeType) {
        if (mimeType == null) {
            return "";
        }
        String normalized = mimeType.trim().toLowerCase(Locale.ROOT);
        int semicolonIdx = normalized.indexOf(';');
        if (semicolonIdx >= 0) {
            normalized = normalized.substring(0, semicolonIdx).trim();
        }
        return normalized;
    }
}
