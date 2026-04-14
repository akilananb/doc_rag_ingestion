from __future__ import annotations


def extract_text(raw: bytes) -> str:
    """Decode raw bytes as UTF-8 plain text, replacing undecodable bytes."""
    return raw.decode("utf-8", errors="replace").strip()
