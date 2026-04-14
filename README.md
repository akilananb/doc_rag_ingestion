# CreditIQ

A reusable, per-deployment RAG chatbot platform. Teams connect their own document sources, configure an ingestion pipeline, and embed a conversational AI interface — all without modifying source code.

## Architecture

See [ARCHITECTURE.md](ARCHITECTURE.md) for the full platform design, service roles, data flows, and AIF integration contract.

## Monorepo Layout

```
services/
  queryservice/              # RAG query graph (Spring AI + LangGraph4j)
  ingestiongatewayservice/    # Ingestion trigger normalization (JVM)
  parsingworker/             # Document parsing workers (Python/Go, polyglot)
  publishworker/             # AIF document publisher (JVM)
  ui/                        # Chat UI + Admin upload (React)
libs/
  contracts/                 # Cross-language type definitions (JVM records + Python Pydantic models)
  source-connector-sdk/      # SourceConnector plugin interface
connectors/
  filenet/                   # FileNet EDMS connector
  sharepoint/                # SharePoint connector
  s3/                        # S3-compatible object store (AWS S3, MinIO, Ceph, etc.)
  composite/                 # Composite connector (event trigger + metadata store + file store — configurable per source)
migrations/                  # Centralized plain SQL migrations
compose/                     # Podman Compose stacks (local dev)
.devcontainer/               # VS Code devcontainer
openspec/                    # Architecture decision records and specs
```

## Prerequisites

| Tool | Version | Install |
|------|---------|---------|
| Podman | ≥ 4.7 | [podman.io](https://podman.io) |
| docker-compose | ≥ 2.20 | via `mise install` |
| mise | latest | [mise.jdx.dev](https://mise.jdx.dev) |
| Temporal CLI | 1.1.2 | via `mise install` |

## Quick Start

```bash
# 1. Trust mise config and install pinned tools
mise trust && mise install

# 2. Copy env template
cp .env.example .env

# 3. Validate local toolchain
make doctor

# 4. Create cluster + bootstrap base infra
make up

# 5. Start Tilt dev loop
make dev SERVICE=all

# 6. Verify workloads and checks
make smoke
make check

# 7. Run database migrations (optional, when schema changes)
make migrate
```

### Service endpoints (local dev)

| Service | URL |
|---------|-----|
| Temporal UI | http://localhost:8080 |
| MinIO Console | http://localhost:9001 |
| Kibana | http://localhost:5601 |
| PostgreSQL | localhost:5432 |

## Configuration

Each deployment provides Spring Boot application configuration under the `creditiq.*` prefix, describing the source connector, trigger model, MIME routing, and AIF namespace. See `workflow-config.example.yaml` for an annotated example (structured as an `application.yml`).

## Docs

- [ARCHITECTURE.md](ARCHITECTURE.md) — system design and service reference
- [services/README.md](services/README.md) — service directory map
- [libs/source-connector-sdk/README.md](libs/source-connector-sdk/README.md) — how to build a new connector
- [migrations/README.md](migrations/README.md) — database migration guide
- [openspec/](openspec/) — OpenSpec change history and architecture specs
