# publishworker — PublishWorker

**Language**: JVM (Java / Kotlin)  
**Framework**: Spring Boot or Quarkus

## Responsibility

Receives `ParsedDocument` from the `IngestionWorkflow` and publishes the extracted plain text to AIF via `POST /documents`. This is the only service that calls the AIF `/documents` endpoint.

## Activities

- `PublishDocumentActivity(PublishDocumentRequest) → PublishDocumentResult`
  - Posts plain text + metadata to AIF `POST /documents`
  - Records `{source_ref, version, aif_doc_id, published_at}` in app DB for traceability
  - Returns AIF-assigned document ID on success

## AIF Dependency

Calls AIF exclusively via `POST /documents`. Does NOT perform chunking, embedding, or any vector operations — AIF handles all of that internally.

On 2xx response: record the AIF document ID and complete the activity.  
On non-2xx: fail the activity and let Temporal retry per configured policy.

## Temporal Configuration

Uses the Temporal Spring Boot starter. Configure the target and namespace via Spring properties:

```yaml
spring:
  temporal:
    connection:
      target: localhost:7233
    namespace: default
```

## Previous Name

This service was called `VectorWorker` in the original architecture. That name is retired. Use `publishworker` / `PublishWorker` everywhere.
