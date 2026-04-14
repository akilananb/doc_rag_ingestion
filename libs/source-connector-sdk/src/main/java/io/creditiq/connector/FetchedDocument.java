package io.creditiq.connector;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * The result of a {@link SourceConnector#fetch} call.
 *
 * <p>This is the connector SDK's internal transfer type — it carries raw bytes from the
 * source system. It is intentionally separate from {@link io.creditiq.ingestion.trigger.DocumentRef},
 * which carries only a {@code stagingKey} (no bytes) to stay within Temporal's payload size
 * limits.
 *
 * <p>The {@code FetchDocumentActivity} in IngestionGatewayService is responsible for writing
 * these bytes to the configured {@code StagingStore} and returning a populated
 * {@link io.creditiq.ingestion.trigger.DocumentRef} with a {@code stagingKey}.
 */
public record FetchedDocument(
        String sourceRef,
        String sourceSystem,
        String version,
        byte[] rawBytes,
        String detectedMimeType,
        Map<String, String> metadata
) {
    public FetchedDocument {
        metadata = Collections.unmodifiableMap(metadata);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FetchedDocument(String sr, String ss, String v, byte[] rb, String mt, Map<String, String> m))) return false;
        return Objects.equals(sourceRef, sr)
                && Objects.equals(sourceSystem, ss)
                && Objects.equals(version, v)
                && Arrays.equals(rawBytes, rb)
                && Objects.equals(detectedMimeType, mt)
                && Objects.equals(metadata, m);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(sourceRef, sourceSystem, version, detectedMimeType, metadata);
        result = 31 * result + Arrays.hashCode(rawBytes);
        return result;
    }

    @Override
    public String toString() {
        return "FetchedDocument[" +
                "sourceRef=" + sourceRef +
                ", sourceSystem=" + sourceSystem +
                ", version=" + version +
                ", rawBytes=" + Arrays.toString(rawBytes) +
                ", detectedMimeType=" + detectedMimeType +
                ", metadata=" + metadata +
                ']';
    }
}
