from __future__ import annotations

import logging
import os

from parsingworker.models import DocumentRef

log = logging.getLogger(__name__)

try:
    from creditiq.staging import StagingStore, StagingStoreFactory  # type: ignore[import]
    _HAS_STAGING_LIB = True
except ImportError:
    _HAS_STAGING_LIB = False
    StagingStore = None  # type: ignore[assignment,misc]

_staging_store: "StagingStore | None" = None


def init_staging_store() -> None:
    """Initialise the StagingStore singleton from environment variables (once at startup)."""
    global _staging_store
    if not _HAS_STAGING_LIB:
        return
    backend = os.environ.get("STAGING_STORE_BACKEND", "").strip()
    if not backend:
        return
    if backend == "db":
        dsn = os.environ["STAGING_STORE_DB_DSN"]
        _staging_store = StagingStoreFactory.from_config({"backend": "db", "db": {"dsn": dsn}})
    elif backend == "object-store":
        _staging_store = StagingStoreFactory.from_config({
            "backend": "object-store",
            "object_store": {
                "endpoint": os.environ.get("STAGING_STORE_S3_ENDPOINT", ""),
                "bucket": os.environ["STAGING_STORE_S3_BUCKET"],
                "credentials": {
                    "access_key": os.environ.get("STAGING_STORE_S3_ACCESS_KEY", ""),
                    "secret_key": os.environ.get("STAGING_STORE_S3_SECRET_KEY", ""),
                },
            },
        })
    elif backend == "filesystem":
        fs_root = os.environ.get("STAGING_STORE_FS_ROOT", "")
        if not fs_root:
            raise ValueError("STAGING_STORE_FS_ROOT must be set when STAGING_STORE_BACKEND=filesystem")
        _staging_store = StagingStoreFactory.from_config({
            "backend": "filesystem",
            "filesystem_root": fs_root,
        })
    else:
        raise ValueError(f"Unknown STAGING_STORE_BACKEND: {backend!r}")
    log.info("StagingStore initialised: backend=%s", backend)


def fetch_bytes(document_ref: DocumentRef) -> tuple[bytes, str]:
    """Return (raw_bytes, mime_type) for *document_ref* via the configured StagingStore."""
    if not document_ref.staging_key:
        raise RuntimeError(
            f"DocumentRef.staging_key is not set for sourceRef={document_ref.source_ref!r}. "
            "FetchDocumentActivity must populate staging_key before ParseDocumentActivity runs."
        )
    if _staging_store is None:
        raise RuntimeError(
            "No StagingStore configured. Set STAGING_STORE_BACKEND (db, object-store, or filesystem) "
            "and the corresponding connection environment variables."
        )
    raw = _staging_store.read(document_ref.staging_key)
    mime = document_ref.mime_type or "application/octet-stream"
    return raw, mime


def write_text_bytes(source_ref: str, plain_text: str) -> str:
    """Write *plain_text* (UTF-8) to the StagingStore and return the generated staging key.

    The key has the form ``<backend>/text/<source_ref>/<uuid>``.
    Raises RuntimeError if no StagingStore is configured.
    """
    if _staging_store is None:
        raise RuntimeError(
            "No StagingStore configured. Set STAGING_STORE_BACKEND (db, object-store, or filesystem) "
            "and the corresponding connection environment variables."
        )
    return _staging_store.write("text/" + source_ref, plain_text.encode("utf-8"), "text/plain")
