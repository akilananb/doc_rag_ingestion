from __future__ import annotations

import io

import docx as python_docx


def extract_docx(raw: bytes) -> str:
    """Extract plain text from a DOCX file, one paragraph per line."""
    doc = python_docx.Document(io.BytesIO(raw))
    return "\n".join(p.text for p in doc.paragraphs if p.text).strip()
