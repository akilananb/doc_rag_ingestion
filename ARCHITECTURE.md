# CreditIQ — System Architecture

## Overview

CreditIQ is a **reusable, per-deployment RAG chatbot platform**. Each team deploys their own isolated CreditIQ instance, connecting it to their own document sources and an AI Factory (AIF) namespace. CreditIQ handles document ingestion, parsing, and publishing — while delegating all AI capabilities (chunking, embedding, vector indexing, LLM inference) to an external AIF service.

**Key platform properties:**
- **Per-deployment isolation**: each team runs their own instance with their own DB, connectors, and AIF namespace
- **Configurable ingestion**: source connectors, trigger models, and MIME routing are driven by Spring Boot config (`creditiq.*`) — no code changes required to onboard a new deployment
- **AIF black box**: CreditIQ never touches Elasticsearch, embedding models, or LLM providers directly — all AI calls go through AIF's HTTP API

---

## System Diagram

```mermaid
graph TB
    %% ── External actors ──────────────────────────────────────────────
    AdminUser(["👤 Admin"])

    %% ── Event sources (external) ─────────────────────────────────────
    subgraph EventSources["External Event Sources"]
        MQ["MQ Topic\n(Solace / Kafka / RabbitMQ)"]
        Webhook["Webhook"]
    end

    %% ── IngestionGatewayService ────────────────────────────────────────
    subgraph IGW["services/ingestiongatewayservice  (JVM)"]
        direction TB
        UploadCtrl["AdminUploadController\nPOST /api/admin/uploads"]
        UploadDB[("admin_uploads\nDB blob (default)")]
        EventAdapter["IngestionRouteBuilder\n(Camel)"]
        PollAdapter["PollTriggerAdapter\n+ Temporal Schedule"]
        ManualAdapter["ManualUploadTriggerAdapter"]
        WFStarter["IngestionWorkflowStarter\nSHA-256 dedup ID\nREJECT_DUPLICATE"]
        ConnState[("connector_state\nPoll cursor DB")]
        DocProxy["InternalDocumentFetchController\nGET /api/internal/documents/content"]
    end

    %% ── Connector SDK & plugins ──────────────────────────────────────
    subgraph Connectors["connectors/  (SourceConnector SDK)"]
        direction LR
        CNFileNet["filenet/"]
        CNSharePoint["sharepoint/"]
        CNS3["s3/"]
        CNComposite["composite/\nMQ+S3+FileNet"]
    end

    %% ── Temporal cluster ─────────────────────────────────────────────
    Temporal[["☁ Temporal Cluster"]]

    %% ── IngestionWorkflow activities ─────────────────────────────────
    subgraph Workflow["IngestionWorkflow  (Temporal)"]
        direction LR
        ParseAct["ParseDocument\nActivity\nMIME-routed"]
        PublishAct["PublishDocument\nActivity"]
    end

    %% ── ParsingWorker ─────────────────────────────────────────────────
    subgraph PW["services/parsingworker  (Python / Go)"]
        PDFWorker["pdf worker"]
        DocxWorker["docx worker"]
        TextWorker["plain-text worker"]
    end

    %% ── PublishWorker ─────────────────────────────────────────────────
    subgraph PUB["services/publishworker  (JVM)"]
        Publisher["PublishDocumentActivity impl"]
    end

    %% ── AIF (external black-box) ──────────────────────────────────────
    subgraph AIF["AIF — AI Factory  (external, black-box)"]
        AIFDocs["POST /documents\nchunk · embed · index"]
    end

    %% ── App DB ────────────────────────────────────────────────────────
    AppDB[("PostgreSQL\nApp DB")]

    %% ── workflow-config ───────────────────────────────────────────────
    Config[["application.yml (creditiq.*)\nconnector · trigger · mime_routing\nworkflow_policy · aif_namespace"]]

    %% ── Flows ─────────────────────────────────────────────────────────

    %% Admin upload
    AdminUser -->|"POST /api/admin/uploads"| UploadCtrl

    %% Admin upload path (file stored, then workflow triggered immediately — no MinIO intermediary)
    UploadCtrl --> UploadDB
    UploadCtrl --> ManualAdapter

    %% Trigger paths → IGW
    MQ --> EventAdapter
    Webhook --> EventAdapter
    EventAdapter --> WFStarter
    PollAdapter -->|cron| ConnState
    PollAdapter --> WFStarter
    ManualAdapter --> WFStarter

    %% IGW → Temporal → Workflow
    WFStarter -->|StartWorkflow| Temporal
    Temporal --> Workflow

    %% Workflow activities
    ParseAct -->|task queue routing| PW
    PW -->|GET /api/internal/documents/content| DocProxy
    DocProxy -->|upload_id present: read bytes| UploadDB
    DocProxy -->|upload_id absent: connector.fetch| Connectors
    DocProxy -->|raw bytes| PW
    PW -->|ParsedDocument| ParseAct
    ParseAct --> PublishAct
    PublishAct --> Publisher
    Publisher -->|POST /documents| AIFDocs

    %% Config drives IGW
    Config -.->|loaded at startup| IGW

    %% Poll cursor + upload store persisted in AppDB
    ConnState --- AppDB
    UploadDB --- AppDB

    %% Styles
    classDef external fill:#444,stroke:#888,color:#fff
    classDef store fill:#1a3a5c,stroke:#4a8abf,color:#fff
    classDef service fill:#1a4a2e,stroke:#4abf7a,color:#fff
    classDef temporal fill:#3a2a5c,stroke:#8a7abf,color:#fff
    classDef config fill:#3a3a1a,stroke:#bfbf4a,color:#fff

    class AIF,EventSources external
    class AppDB,UploadDB,ConnState store
    class IGW,PW,PUB,Connectors service
    class Temporal,Workflow temporal
    class Config config
```

---

## Services

| Service | Directory | Lang | Responsibility |
|---------|-----------|------|----------------|
| **IngestionGatewayService** | `services/ingestiongatewayservice/` | JVM (Spring Boot + Apache Camel) | Normalizes all ingestion triggers to `TriggerEvent`; starts `IngestionWorkflow` via Temporal; serves internal document proxy API; handles admin uploads |
| **ParsingWorker** | `services/parsingworker/` | Python / Go (polyglot) | MIME-type-routed Temporal workers; fetches and parses raw documents |
| **PublishWorker** | `services/publishworker/` | JVM (Spring Boot + Apache Camel) | Posts parsed plain text to AIF `POST /documents` via Camel `camel-http` producer route |

---

## AIF Integration

AIF (AI Factory) is an **external black-box service** owned by a separate team. CreditIQ interacts with it via one HTTP endpoint:

| Endpoint | Called by | Purpose |
|----------|-----------|-------|
| `POST /documents` | PublishWorker | Publish parsed plain text for chunking, embedding, and indexing (AIF owns all of this) |

CreditIQ does **not** implement chunking, embedding, or vector storage. AIF handles all AI infrastructure internally.

Each deployment is scoped to an AIF **namespace** (`creditiq.deployment.aif_namespace` in application config). All document publishing and search is scoped to that namespace — no cross-deployment data leakage.

---

## Ingestion Pipeline

### Three Trigger Models

All three trigger types normalize to a `TriggerEvent` before starting `IngestionWorkflow`:

```
┌─────────────────────────────────────────────────────┐
│            IngestionGatewayService                  │
│                                                     │
│  [Event]   MQ / webhook ──────────────────────┐    │
│  [Poll]    Temporal Schedule → query source ──┤────► TriggerEvent → IngestionWorkflow
│  [Manual]  Admin UI → POST /api/admin/uploads ──────┘    │
│                                                     │
└─────────────────────────────────────────────────────┘
```

| Trigger Type | Description |
|---|---|
| **Event** | Message arrives on Solace / Kafka / RabbitMQ topic or webhook — consumed by `IngestionRouteBuilder` (Apache Camel) and converted to `TriggerEvent`. The broker endpoint URI is configured per-connector via `camel_endpoint_uri` in application config (`creditiq.connectors[].trigger.event`). |
| **Poll** | Temporal Schedule fires on cron → gateway queries source for docs modified since last cursor → emits one `TriggerEvent` per new doc |
| **Manual** | User uploads file via Admin UI → `POST /api/admin/uploads` on IngestionGatewayService → stored via `UploadStore` (DB blob by default; configurable to object store) → gateway immediately emits `TriggerEvent` |

### TriggerEvent Fields

```
source_system:       string    # e.g. "filenet", "sharepoint", "manual"
source_ref:          string    # source-native document ID
version:             string    # document version / ETag from source
mime_type:           string    # detected MIME type (overwriting source declaration)
connector_config_id: string    # which connector config to use for fetch
trigger_type:        enum      # event | poll | manual
triggered_at:        timestamp
document_ref:        DocumentRef  # lightweight fetch descriptor (see below)
```

### DocumentRef

`DocumentRef` travels inside `TriggerEvent` and tells downstream workers *how* to obtain the raw bytes:

```
source_type:          string   # "filenet", "sharepoint", "s3", "composite", "upload-store"
source_ref:           string   # native document ID (connector-specific)
connector_config_id:  string   # connector config key — no credentials
upload_id:            string?  # non-null when bytes are pre-stored in UploadStore
mime_type:            string   # hint from source; may be empty
```

**Three-case fetch model:**

| Trigger / Connector | IGW behaviour | ParsingWorker behaviour |
|---|---|---|
| Manual upload | Stores bytes in `UploadStore` immediately | Calls IGW proxy with `upload_id`; IGW reads from `UploadStore` |
| Composite connector | Fetches bytes via connector, stores in `UploadStore` | Calls IGW proxy with `upload_id`; IGW reads from `UploadStore` |
| All other connectors | Stores metadata only (`upload_id = null`) | Calls IGW proxy without `upload_id`; IGW calls `connector.fetch()` on demand |

### Deduplication

Workflow ID = `SHA-256(source_system + ":" + source_ref + ":" + version)` (hex). Temporal rejects duplicate `StartWorkflow` calls with the same ID — no external dedup registry needed. A new document version produces a new hash, triggering re-ingestion.

### Ingestion Workflow

```mermaid
sequenceDiagram
    participant GW as IngestionGatewayService
    participant TC as Temporal Cluster
    participant IW as IngestionWorkflow
    participant PW as ParsingWorker
    participant PUB as PublishWorker
    participant AIF as AIF (external)

    GW->>TC: StartWorkflow(workflowId, TriggerEvent{documentRef})
    TC->>IW: dispatch
    IW->>PW: ParseDocumentActivity(documentRef)
    PW->>GW: GET /api/internal/documents/content?connector_config_id=&source_ref=[&upload_id=]
    Note over GW,PW: upload_id present → read from UploadStore<br/>upload_id absent → connector.fetch() on demand
    GW-->>PW: raw bytes (application/octet-stream)
    PW-->>IW: ParsedDocument (plain text)
    IW->>PUB: PublishDocumentActivity(ParsedDocument)
    PUB->>AIF: POST /documents (text + namespace) via Camel AifPublisherRouteBuilder
    AIF-->>PUB: { aif_doc_id }
    PUB-->>IW: PublishDocumentResult
```

---

## Monorepo Structure

```
services/
  ingestiongatewayservice/   # Trigger normalization, workflow starter, admin upload API, internal document proxy (JVM)
  parsingworker/             # Document parsing (Python/Go, polyglot)
  publishworker/             # AIF document publisher (JVM)
libs/
  source-connector-sdk/      # SourceConnector plugin interface
connectors/
  filenet/                   # FileNet EDMS — built-in connector
  sharepoint/                # SharePoint — built-in connector
  s3/                        # S3-compatible object store (AWS S3, MinIO, Ceph, etc.) — built-in connector
  composite/                 # Composite connector (event trigger + metadata store + file store — configurable per source)
migrations/                  # Centralized plain SQL migrations
compose/                     # Local dev Podman Compose stacks
```

### Cross-Language Contracts

All Temporal activity I/O types that cross a language boundary (JVM ↔ Python) are plain Java records (JVM) and `pydantic.BaseModel` classes (Python), both using snake_case JSON serialization via Jackson and Pydantic respectively. The Python models validate the incoming JSON payload at the activity boundary — type mismatches or missing fields raise a `ValidationError` immediately. The canonical field definitions live in `libs/ingestion-trigger/` (JVM) and `services/parsingworker/parsingworker/main.py` (Python).

### Source Connectors

Connectors implement the `SourceConnector` interface from `libs/source-connector-sdk/`. Adding a new source system requires only a new connector under `connectors/` — no changes to IngestionGatewayService or the workflow.

### Database Migrations

All schema changes are plain `.sql` files in `migrations/`, applied by `golang-migrate` CLI as a pre-deploy step. JVM services do not use Flyway auto-migration. Python services do not use Alembic.

---

## Configuration

Each deployment is configured via Spring Boot application config (`application.yml`). Core ingestion
settings live under the `creditiq.*` prefix:

```yaml
creditiq:
  version: "1"
  deployment:
    name: team-alpha
    aif_namespace: team-alpha-prod
  connectors:
    - id: filenet-main
      connector_type: filenet
      trigger:
        type: poll
        poll:
          schedule_cron: "0 */6 * * *"       # every 6 hours
      mime_routing:
        default_action: skip
        rules:
          - mime_types: [application/pdf]
            parser: pdf
  workflow_policy:
    activity_retry:
      max_attempts: 3
```

See `workflow-config.example.yaml`, `workflow-config.example-event.yaml`, and
`workflow-config.example-manual.yaml` for full examples structured as `application.yml`.

---

## Infrastructure (Local Dev)

Current local dev uses **kind + Helm + Tilt**. Start with `make up`, then run `make dev SERVICE=all`.

| Stack | File | Contents |
|-------|------|----------|
| App DB | `compose/db.yaml` | PostgreSQL 16 |
| Temporal | `compose/temporal.yaml` | Temporal server + dedicated PostgreSQL + Temporal UI |
| External sandbox | `compose/sandbox.yaml` | MinIO + Solace Community Edition |
| Query flow | `compose/query-flow.yaml` | **Placeholder** — see note below |

### Local Dev AIF Mock

> **Note (flaw #1 — tracked, not yet fixed)**: `compose/query-flow.yaml` currently runs a raw Elasticsearch + HuggingFace TEI stack. This is architecturally incorrect — production CreditIQ never touches Elasticsearch directly. This stack will be replaced in a dedicated follow-up change with a fake AIF HTTP service exposing `POST /documents`, `POST /search`, and `POST /chat` backed by lightweight ES + embedding. **Do not write service code against direct ES access.**

---

## External Systems

| System | Role |
|--------|------|
| **AIF (AI Factory)** | External black-box AI service. Owns chunking, embedding, vector index, and LLM inference. CreditIQ only calls `/documents`, `/search`, `/chat`. |
| **Solace / Kafka / RabbitMQ** | Optional external event sources for Event trigger model |
| **FileNet** | Enterprise Document Management System — source system for FileNet connector |
| **SC-IDP** | Identity provider — issues OAuth/OIDC tokens for service authentication |
| **MinIO** | S3-compatible object store — used by the `s3` connector (supports any S3-compatible endpoint); also the alternative backend for `StagingStore` when `creditiq.staging_store.backend: object-store` is configured |


