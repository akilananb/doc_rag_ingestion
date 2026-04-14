# parsingworker — ParsingWorker

**Language**: Python and/or Go (polyglot)  
**Role**: Temporal worker(s)

## Responsibility

MIME-type-routed Temporal activity workers. Each worker registers on a specific Temporal task queue (e.g., `pdf-parse-worker`, `text-parse-worker`) and handles `ParseDocumentActivity` for that MIME class.

## Activities

- `ParseDocumentActivity(ParseDocumentRequest) → ParsedDocument`
  - Receives a `ParseDocumentRequest` (`staging_key` + metadata) from IngestionGatewayService
  - Extracts plain text appropriate to the MIME type
  - Returns `ParsedDocument` with extracted text and metadata

## Cross-Language Contract

Input/output types are `pydantic.BaseModel` classes defined in `parsingworker/main.py`
(`ParseDocumentRequest`, `ParsedDocument`). Pydantic validates the JSON payload at the
Temporal activity boundary — a `ValidationError` is raised immediately if the JVM side
serializes an unexpected shape. The mirror Java records live in `libs/ingestion-trigger/`.

## MIME Routing

The routing table is in `workflow-config.yaml` (`mime_routing` section). This worker does NOT detect MIME types — MIME detection happens before routing in IngestionGatewayService.

## Local Dev

Run in the local cluster after `make up`, then start Tilt with `make dev SERVICE=parser` (or `make dev SERVICE=all`).
