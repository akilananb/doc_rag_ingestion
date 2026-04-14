"""
parsingworker — Temporal worker entry point.

This module is thin wiring only. All extraction logic lives in:
  parsingworker.extractors.pdf   — heading detection, chunking, table merging, geo
  parsingworker.extractors.docx  — DOCX paragraph extraction
  parsingworker.extractors.text  — plain-text decoding
  parsingworker.extractors.geo   — rule-based + optional spaCy geo extraction

Environment variables
---------------------
TEMPORAL_HOST               Temporal frontend host:port (default: localhost:7233)
STAGING_STORE_BACKEND       Staging store backend: "db", "object-store", or "filesystem".
STAGING_STORE_DB_DSN        PostgreSQL DSN (required when STAGING_STORE_BACKEND=db)
STAGING_STORE_S3_ENDPOINT   S3-compatible endpoint URL (STAGING_STORE_BACKEND=object-store)
STAGING_STORE_S3_BUCKET     Bucket name (STAGING_STORE_BACKEND=object-store)
STAGING_STORE_S3_ACCESS_KEY Access key (STAGING_STORE_BACKEND=object-store)
STAGING_STORE_S3_SECRET_KEY Secret key (STAGING_STORE_BACKEND=object-store)
STAGING_STORE_FS_ROOT       Filesystem root path (STAGING_STORE_BACKEND=filesystem)
"""

from __future__ import annotations

import asyncio
import logging
import os

from temporalio import activity
from temporalio.client import Client
from temporalio.contrib.pydantic import pydantic_data_converter
from temporalio.worker import Worker

from parsingworker.extractors.docx import extract_docx
from parsingworker.extractors.pdf import extract_pdf
from parsingworker.extractors.text import extract_text
from parsingworker.models import ParsedDocument, ParseDocumentRequest
from parsingworker.staging import fetch_bytes, init_staging_store, write_text_bytes

log = logging.getLogger(__name__)

TASK_QUEUE_PDF = "pdf-parse-worker"
TASK_QUEUE_DOCX = "docx-parse-worker"
TASK_QUEUE_TEXT = "text-parse-worker"


# ---------------------------------------------------------------------------
# Shared helpers (DRY — used by all three activities)
# ---------------------------------------------------------------------------

async def _fetch_raw(request: ParseDocumentRequest) -> tuple[bytes, str]:
    """Fetch raw bytes from StagingStore with a heartbeat, off the event loop."""
    activity.heartbeat("fetching bytes")
    return await asyncio.get_event_loop().run_in_executor(
        None, fetch_bytes, request.document_ref
    )


def _build_result(
    request: ParseDocumentRequest,
    plain_text: str,
    mime_type: str,
    metadata: dict[str, str] | None = None,
) -> ParsedDocument:
    """Write *plain_text* to the StagingStore and construct a ParsedDocument with the staging key."""
    text_staging_key = write_text_bytes(request.document_ref.source_ref, plain_text)
    return ParsedDocument(
        source_ref=request.document_ref.source_ref,
        source_system=request.source_system,
        version=request.version,
        text_staging_key=text_staging_key,
        detected_mime_type=mime_type,
        metadata=metadata or {},
        char_count=len(plain_text),
    )


# ---------------------------------------------------------------------------
# Temporal activities
# ---------------------------------------------------------------------------

@activity.defn(name="Parse")
async def parse_document_pdf(request: ParseDocumentRequest) -> ParsedDocument:
    log.info("parse_document_pdf: sourceRef=%s", request.document_ref.source_ref)
    raw_bytes, mime_type = await _fetch_raw(request)
    activity.heartbeat("extracting PDF text")
    plain_text, geo = await asyncio.get_event_loop().run_in_executor(None, extract_pdf, raw_bytes)
    metadata = {"geo": ", ".join(geo)} if geo else {}
    return _build_result(request, plain_text, mime_type, metadata)


@activity.defn(name="Parse")
async def parse_document_docx(request: ParseDocumentRequest) -> ParsedDocument:
    log.info("parse_document_docx: sourceRef=%s", request.document_ref.source_ref)
    raw_bytes, mime_type = await _fetch_raw(request)
    activity.heartbeat("extracting DOCX text")
    plain_text = await asyncio.get_event_loop().run_in_executor(None, extract_docx, raw_bytes)
    return _build_result(request, plain_text, mime_type)


@activity.defn(name="Parse")
async def parse_document_text(request: ParseDocumentRequest) -> ParsedDocument:
    log.info("parse_document_text: sourceRef=%s", request.document_ref.source_ref)
    raw_bytes, mime_type = await _fetch_raw(request)
    activity.heartbeat("extracting plain text")
    plain_text = await asyncio.get_event_loop().run_in_executor(None, extract_text, raw_bytes)
    return _build_result(request, plain_text, mime_type)


# ---------------------------------------------------------------------------
# Worker entrypoint
# ---------------------------------------------------------------------------

async def _run_worker(task_queue: str, activities: list) -> None:
    temporal_host = (
        os.environ.get("TEMPORAL_HOST")
        or os.environ.get("TEMPORAL_TARGET")
        or "localhost:7233"
    )
    client = await Client.connect(temporal_host, data_converter=pydantic_data_converter)
    worker = Worker(client, task_queue=task_queue, activities=activities)
    log.info("ParsingWorker starting on task_queue=%s temporal=%s", task_queue, temporal_host)
    await worker.run()


async def main() -> None:
    logging.basicConfig(level=logging.INFO)
    init_staging_store()
    await asyncio.gather(
        _run_worker(TASK_QUEUE_PDF, [parse_document_pdf]),
        _run_worker(TASK_QUEUE_DOCX, [parse_document_docx]),
        _run_worker(TASK_QUEUE_TEXT, [parse_document_text]),
    )


if __name__ == "__main__":
    asyncio.run(main())

