package io.creditiq.connector.s3;

import io.creditiq.connector.ConnectorConfig;
import io.creditiq.connector.ConnectorException;
import io.creditiq.connector.FetchedDocument;
import io.creditiq.connector.SourceConnector;

import java.util.Map;

/**
 * S3-compatible object store connector stub.
 *
 * Fetches documents from any S3-compatible endpoint — AWS S3, MinIO, Ceph,
 * GCS S3-interop, or any on-prem S3-compatible store. Configure the endpoint
 * via {@code ConnectorConfig} settings ({@code endpoint}, {@code bucket},
 * {@code region}, credentials) to target any backend without code changes.
 *
 * Implement real S3-compatible fetch using the AWS SDK v2 S3 client
 * with a custom {@code endpointOverride} for non-AWS endpoints.
 * Currently returns a hardcoded FetchedDocument for pipeline plumbing only.
 */
public class S3Connector implements SourceConnector {

    @Override
    public FetchedDocument fetch(String sourceRef, ConnectorConfig config) throws ConnectorException {
        // stub — replace with real S3/MinIO object fetch
        // sourceRef is expected to be in the form "bucket/key"
        byte[] stubBytes = ("[S3 stub content for: " + sourceRef + "]").getBytes();
        return new FetchedDocument(
                sourceRef,
                "s3",
                "stub-v1",
                stubBytes,
                "text/plain",
                Map.of("connector", "s3", "stub", "true")
        );
    }

    @Override
    public String connectorType() {
        return "s3";
    }
}
