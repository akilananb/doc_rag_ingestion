# ingestiongatewayservice — IngestionGatewayService

**Language**: JVM (Java / Kotlin)  
**Framework**: Spring Boot or Quarkus

## Responsibility

Normalizes all document ingestion triggers into a `TriggerEvent` and starts `IngestionWorkflow` via Temporal. This is the **only** service that starts ingestion workflows.

## Three Trigger Models

| Trigger Type | How it arrives | Handled by |
|---|---|---|
| **Event** | MQ message (Solace, Kafka, RabbitMQ) or webhook | Apache Camel `IngestionRouteBuilder` |
| **Poll** | Temporal Schedule fires on cron | Planned: scheduled poll worker (not yet implemented in this module) |
| **Manual** | User uploads via Admin UI → `UploadStore` | `AdminUploadController` + `TriggerEventFactory` |

All trigger paths normalise to a `TriggerEvent` proto (from `libs/contracts/`) before calling `TemporalClient.start(IngestionWorkflow, workflowId, triggerEvent)`.

## Deduplication

Workflow ID = `SHA-256(source_system + ":" + source_ref + ":" + version)` (hex). Temporal rejects duplicate starts — no external dedup registry needed.

## Configuration

Reads Spring Boot application configuration under the `creditiq.*` prefix. Performs lightweight
startup validation (version + required event trigger fields) before registering workers or routes.

Example:

```yaml
creditiq:
	version: "1"
	connectors:
		- id: sharepoint-hr
			connector_type: sharepoint
			trigger:
				type: event
				event:
					camel_endpoint_uri: "solace:queue:creditiq/ingest/sharepoint/hr"
```

## Temporal Configuration

Uses the Temporal Spring Boot starter. Configure the target and namespace via Spring properties:

```yaml
spring:
	temporal:
		connection:
			target: localhost:7233
		namespace: default
```

## Poll Cursor State

The `connector_state` table (PostgreSQL) stores per-connector `last_cursor` and `last_poll_at`. See `migrations/V002__connector_state.sql`.

## Previous Name

This service was previously referenced as SVC2 in architecture diagrams. Use `ingestiongatewayservice` everywhere.
