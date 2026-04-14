# libs/staging-store

Pluggable **StagingStore** abstraction for transferring raw document bytes between
`FetchDocumentActivity` (IngestionGatewayService, JVM) and `ParseDocumentActivity`
(ParsingWorker, Python) without flowing bytes through Temporal workflow payloads.

## Why this exists

Temporal enforces a default payload size limit of ~2 MB. Enterprise documents
(PDFs, large Office files) routinely exceed this. Instead of embedding raw bytes
in the `DocumentRef` record, the pattern is:

1. **FetchDocumentActivity** — calls the connector, writes bytes to `StagingStore`, returns
   a `DocumentRef` with a short `staging_key`.
2. **ParseDocumentActivity** — receives `DocumentRef.staging_key`, reads bytes from
   `StagingStore`, parses, then deletes the staging entry.

Bytes never appear in a Temporal activity result or workflow state.

## Backends

| Backend | Config value | Description |
|---------|-------------|-------------|
| PostgreSQL `bytea` | `db` (default) | Stored in `document_staging` table. No extra infra needed. |
| S3-compatible | `object-store` | Stored in a configured bucket (AWS S3, MinIO, etc.). |

## Configuration (`workflow-config.yaml`)

```yaml
# Default — no extra config needed, uses app PostgreSQL
staging_store:
  backend: db

# Object-store backend
staging_store:
  backend: object-store
  object_store:
    endpoint: http://minio:9000
    bucket: creditiq-staging
    credentials:
      access_key: ${MINIO_ACCESS_KEY}
      secret_key: ${MINIO_SECRET_KEY}
```

## JVM (IngestionGatewayService)

```java
import io.creditiq.staging.StagingStore;
import io.creditiq.staging.DatabaseBlobStagingStore;

StagingStore store = new DatabaseBlobStagingStore(dataSource);
String key = store.write(sourceRef, fetchedDoc.rawBytes(), fetchedDoc.detectedMimeType());
// key goes into DocumentRef.stagingKey
```

## Python (ParsingWorker)

```python
from creditiq.staging import StagingStoreFactory

store = StagingStoreFactory.from_config(config["staging_store"])
raw_bytes = store.read(raw_document.staging_key)
# ... parse ...
store.delete(raw_document.staging_key)
```

## DB schema

See `migrations/V003__document_staging.sql`.
