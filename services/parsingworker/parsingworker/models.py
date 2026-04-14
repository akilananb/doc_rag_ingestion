from __future__ import annotations

from typing import Optional

from pydantic import BaseModel


class DocumentRef(BaseModel):
    source_type: str
    source_ref: str
    connector_config_id: str
    staging_key: Optional[str] = None
    mime_type: str


class ParseDocumentRequest(BaseModel):
    document_ref: DocumentRef
    source_system: str
    version: str


class ParsedDocument(BaseModel):
    source_ref: str
    source_system: str
    version: str
    text_staging_key: Optional[str] = None
    plain_text: Optional[str] = None
    detected_mime_type: str
    metadata: dict[str, str]
    char_count: int
