# services/

Runnable application services. Each service is independently buildable and deployable.

| Directory | Name | Lang | Role |
|-----------|------|------|------|
| `ingestiongatewayservice/` | IngestionGatewayService | JVM (Spring Boot or Quarkus) | Normalizes all ingestion triggers to `TriggerEvent`; starts `IngestionWorkflow` via Temporal |
| `parsingworker/` | ParsingWorker | Python / Go (polyglot) | MIME-type-routed Temporal workers; fetch + parse raw documents; return `ParsedDocument` |
| `publishworker/` | PublishWorker | JVM (Spring Boot or Quarkus) | Receives `ParsedDocument`; calls AIF `POST /documents` to publish plain text for indexing |

## Conventions

- Each service has its own `pom.xml` / `pyproject.toml` at service root
- Services depend on `libs/contracts/` for Temporal activity input/output types — no cross-service imports
- Database migration scripts live in `migrations/` (not inside services)
- Local dev: bootstrap with `make up`, then start services via `make dev SERVICE=all` from repo root
