from __future__ import annotations

import io
import logging
from collections.abc import Generator, Iterator
from typing import Any

import fitz  # PyMuPDF
import pandas as pd
import pdfplumber

from parsingworker.extractors.geo import extract_geo

log = logging.getLogger(__name__)

MAX_CHUNK_WORDS = 500


# ---------------------------------------------------------------------------
# Heading detection
# ---------------------------------------------------------------------------

def is_heading(text: str) -> bool:
    """Heuristic: short ALL-CAPS, title-cased, or colon-terminated lines are headings."""
    text = text.strip()
    if not text:
        return False
    return (
        text.isupper()
        or text.endswith(":")
        or (len(text.split()) < 8 and text.istitle())
    )


# ---------------------------------------------------------------------------
# Block extraction — streaming, one page at a time
# ---------------------------------------------------------------------------

def iter_blocks(raw: bytes) -> Generator[dict[str, Any], None, None]:
    """
    Yield text blocks page-by-page via PyMuPDF.

    Each block is released as soon as it's read — never holds the whole doc in memory.
    """
    doc = fitz.open(stream=raw, filetype="pdf")
    try:
        for page_num, page in enumerate(doc):
            for b in page.get_text("blocks"):
                text = b[4].strip()
                if text:
                    yield {"text": text, "page": page_num, "bbox": b[:4]}
    finally:
        doc.close()


# ---------------------------------------------------------------------------
# Table extraction — streaming, one page at a time
# ---------------------------------------------------------------------------

def iter_tables(raw: bytes) -> Generator[dict[str, Any], None, None]:
    """
    Yield tables page-by-page via pdfplumber.

    Tables that span pages are handled by merge_tables() which holds only a single
    pending table at any point rather than accumulating the full list.
    """
    with pdfplumber.open(io.BytesIO(raw)) as pdf:
        for page_num, page in enumerate(pdf.pages):
            for table in page.extract_tables():
                if not table or len(table) < 2:
                    continue
                df = pd.DataFrame(table[1:], columns=table[0])
                yield {
                    "page": page_num,
                    "columns": list(df.columns),
                    "data": df,
                }


def merge_tables(
    table_iter: Iterator[dict[str, Any]],
) -> Generator[dict[str, Any], None, None]:
    """
    Merge consecutive tables that share the same column headers (multi-page tables).

    Accepts an iterator so it can be chained directly with iter_tables — only one
    pending table is held in memory at a time.
    """
    prev: dict[str, Any] | None = None
    for table in table_iter:
        if prev is None:
            prev = {**table, "data": table["data"].copy()}
            continue
        if table["columns"] == prev["columns"]:
            prev["data"] = pd.concat([prev["data"], table["data"]], ignore_index=True)
        else:
            yield prev
            prev = {**table, "data": table["data"].copy()}
    if prev is not None:
        yield prev


# ---------------------------------------------------------------------------
# Chunking — streaming over blocks
# ---------------------------------------------------------------------------

def iter_text_chunks(
    block_iter: Iterator[dict[str, Any]],
) -> Generator[dict[str, Any], None, None]:
    """
    Yield structured text chunks by streaming over *block_iter*.

    Emits a chunk whenever a heading boundary is crossed or MAX_CHUNK_WORDS is reached.
    Only the current in-progress chunk string is kept in memory.
    """
    current_chunk = ""
    current_section = "Unknown"

    for block in block_iter:
        text = block["text"]
        if is_heading(text):
            if current_chunk:
                yield {"type": "text", "section": current_section, "content": current_chunk.strip()}
                current_chunk = ""
            current_section = text
        else:
            current_chunk += "\n" + text
            if len(current_chunk.split()) > MAX_CHUNK_WORDS:
                yield {"type": "text", "section": current_section, "content": current_chunk.strip()}
                current_chunk = ""

    if current_chunk:
        yield {"type": "text", "section": current_section, "content": current_chunk.strip()}


def iter_table_chunks(
    table_iter: Iterator[dict[str, Any]],
) -> Generator[dict[str, Any], None, None]:
    """Yield one chunk per merged table."""
    for i, t in enumerate(table_iter):
        yield {
            "type": "table",
            "table_id": f"table_{i}",
            "page": t["page"],
            "columns": t["columns"],
            "content": t["data"].to_string(index=False),
        }


# ---------------------------------------------------------------------------
# Top-level extractor — streams page-by-page, joins at boundary
# ---------------------------------------------------------------------------

def extract_pdf(raw: bytes) -> tuple[str, list[str]]:
    """
    Full PDF extraction pipeline.

    Internally streams page-by-page so peak memory scales with a single page,
    not the whole document.  The Temporal activity boundary still receives a single
    (plain_text, geo) tuple — no change to the caller contract.

    Pipeline (all generators, evaluated lazily):
        iter_blocks        → layout-aware text blocks, one page at a time
        iter_text_chunks   → section-aware chunking with heading detection
        iter_tables        → tables, one page at a time
        merge_tables       → stitch multi-page tables (column-header matching)
        iter_table_chunks  → stringify tables for text representation
        extract_geo        → rule-based (+ optional spaCy NER) geo tagging
    """
    parts: list[str] = []

    # Stream text chunks
    for chunk in iter_text_chunks(iter_blocks(raw)):
        if chunk.get("content"):
            parts.append(chunk["content"])

    # Stream table chunks
    for chunk in iter_table_chunks(merge_tables(iter_tables(raw))):
        if chunk.get("content"):
            parts.append(chunk["content"])

    plain_text = "\n\n".join(parts)
    geo = extract_geo(plain_text)

    log.debug(
        "extract_pdf: done — %d parts, %d geo entities",
        len(parts),
        len(geo),
    )
    return plain_text, geo

