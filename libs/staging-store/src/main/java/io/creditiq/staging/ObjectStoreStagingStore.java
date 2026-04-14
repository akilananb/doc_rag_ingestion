package io.creditiq.staging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.util.UUID;

/**
 * StagingStore implementation that persists document bytes in an S3-compatible
 * object store (AWS S3, MinIO, etc.).
 *
 * <p>Use this backend when large document volumes make it preferable to keep bytes
 * outside the application database. Configure via {@code staging_store} in
 * {@code workflow-config.yaml}:
 * <pre>
 * staging_store:
 *   backend: object-store
 *   object_store:
 *     endpoint: http://minio:9000
 *     bucket: creditiq-staging
 *     credentials:
 *       access_key: ${MINIO_ACCESS_KEY}
 *       secret_key: ${MINIO_SECRET_KEY}
 * </pre>
 *
 * <p>Staging keys have the form: {@code os/<documentId>/<uuid>}
 */
public class ObjectStoreStagingStore implements StagingStore {

    private static final Logger log = LoggerFactory.getLogger(ObjectStoreStagingStore.class);

    private final S3Client s3Client;
    private final String bucket;

    public ObjectStoreStagingStore(S3Client s3Client, String bucket) {
        this.s3Client = s3Client;
        this.bucket = bucket;
    }

    @Override
    public String write(String documentId, byte[] content, String mimeType) throws StagingException {
        String objectKey = "staging/" + StagingStore.sanitizeKey(documentId) + "/" + UUID.randomUUID();
        String stagingKey = "os/" + objectKey;
        try {
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .contentType(mimeType)
                    .contentLength((long) content.length)
                    .build();
            s3Client.putObject(request, RequestBody.fromBytes(content));
            log.debug("Staged {} bytes to s3://{}/{}", content.length, bucket, objectKey);
            return stagingKey;
        } catch (S3Exception e) {
            throw new StagingException("Failed to write to object store: " + stagingKey, e);
        }
    }

    @Override
    public byte[] read(String stagingKey) throws StagingException {
        String objectKey = toObjectKey(stagingKey);
        try {
            GetObjectRequest request = GetObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .build();
            ResponseBytes<GetObjectResponse> response = s3Client.getObjectAsBytes(request);
            return response.asByteArray();
        } catch (NoSuchKeyException e) {
            throw new StagingException("Staging key not found: " + stagingKey, e);
        } catch (S3Exception e) {
            throw new StagingException("Failed to read from object store: " + stagingKey, e);
        }
    }

    @Override
    public void delete(String stagingKey) throws StagingException {
        String objectKey = toObjectKey(stagingKey);
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .build());
            log.debug("Deleted staging key={}", stagingKey);
        } catch (NoSuchKeyException e) {
            // idempotent
        } catch (S3Exception e) {
            throw new StagingException("Failed to delete from object store: " + stagingKey, e);
        }
    }

    /** Convert a stagingKey like "os/staging/doc/uuid" to the S3 object key "staging/doc/uuid". */
    private String toObjectKey(String stagingKey) {
        if (!stagingKey.startsWith("os/")) {
            throw new IllegalArgumentException("stagingKey does not belong to ObjectStoreStagingStore: " + stagingKey);
        }
        return stagingKey.substring(3);
    }
}
