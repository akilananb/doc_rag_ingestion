"""
creditiq.staging — StagingStore ABC and implementations for ParsingWorker.

ParsingWorker (Python) uses this library to retrieve raw document bytes
from the staging store using the staging_key from the proto RawDocument,
and also to write parsed text back to the store so it can be passed to
PublishDocumentActivity without flowing large payloads through Temporal.

Usage:
    from creditiq.staging import StagingStoreFactory

    store = StagingStoreFactory.from_config(workflow_config["staging_store"])
    raw_bytes = store.read(raw_document.staging_key)
    # ... parse raw_bytes ...
    text_key = store.write("text/" + source_ref, plain_text.encode("utf-8"), "text/plain")
    store.delete(raw_document.staging_key)
"""

from abc import ABC, abstractmethod
from importlib import import_module
import uuid


DEFAULT_TEXT_MIME_TYPE = "text/plain"
BOTOCORE_EXCEPTIONS_MODULE = "botocore.exceptions"


class StagingException(Exception):
    """Raised when a StagingStore operation fails."""
    pass


class StagingStore(ABC):
    """
    Pluggable interface for storing and retrieving document bytes using a staging key.

    ParsingWorker calls read() to fetch raw bytes, write() to store parsed text, and
    delete() to clean up raw bytes after parsing. The JVM FetchDocumentActivity writes
    raw bytes (io.creditiq.staging.StagingStore.write). The JVM CleanupStagingActivity
    deletes text staging keys after successful publish.
    """

    @abstractmethod
    def write(self, document_id: str, data: bytes, mime_type: str = DEFAULT_TEXT_MIME_TYPE) -> str:
        """
        Write bytes to the staging store under a generated key.

        Args:
            document_id: human-readable identifier used to construct the key (need not be unique;
                         a UUID suffix is appended internally to ensure uniqueness)
            data:        bytes to store
            mime_type:   MIME type of the content (stored as metadata)

        Returns:
            opaque staging key (max 255 chars) to pass to read() and delete()

        Raises:
            StagingException: if the write fails
        """

    @abstractmethod
    def read(self, staging_key: str) -> bytes:
        """
        Retrieve bytes for the given staging key.

        Args:
            staging_key: key returned by FetchDocumentActivity or write()

        Returns:
            raw bytes

        Raises:
            StagingException: if the key is not found or the read fails
        """

    @abstractmethod
    def delete(self, staging_key: str) -> None:
        """
        Delete staged bytes after successful parsing.

        Implementations MUST be idempotent — deleting a non-existent key MUST NOT raise.

        Raises:
            StagingException: if the delete fails for a reason other than key not found
        """


class DatabaseBlobStagingStore(StagingStore):
    """
    Reads/writes/deletes from the document_staging table in PostgreSQL.

    Args:
        dsn: PostgreSQL connection string (e.g. "postgresql://user:pass@host/db")
    """

    _DEFAULT_TTL_HOURS = 24

    def __init__(self, dsn: str) -> None:
        try:
            import psycopg2
        except ImportError as e:
            raise ImportError("psycopg2 is required for DatabaseBlobStagingStore") from e
        import psycopg2
        self._conn = psycopg2.connect(dsn)

    def write(self, document_id: str, data: bytes, mime_type: str = DEFAULT_TEXT_MIME_TYPE) -> str:
        import psycopg2
        from datetime import datetime, timedelta, timezone
        staging_key = "db/" + document_id + "/" + str(uuid.uuid4())
        expires_at = datetime.now(timezone.utc) + timedelta(hours=self._DEFAULT_TTL_HOURS)
        try:
            with self._conn.cursor() as cur:
                cur.execute(
                    """
                    INSERT INTO document_staging (staging_key, content, mime_type, expires_at)
                    VALUES (%s, %s, %s, %s)
                    ON CONFLICT (staging_key) DO UPDATE
                        SET content = EXCLUDED.content, expires_at = EXCLUDED.expires_at
                    """,
                    (staging_key, data, mime_type, expires_at),
                )
            self._conn.commit()
            return staging_key
        except psycopg2.Error as e:
            raise StagingException(f"Failed to write staging entry: {staging_key}") from e

    def read(self, staging_key: str) -> bytes:
        import psycopg2
        try:
            with self._conn.cursor() as cur:
                cur.execute(
                    "SELECT content FROM document_staging WHERE staging_key = %s",
                    (staging_key,),
                )
                row = cur.fetchone()
                if row is None:
                    raise StagingException(f"Staging key not found: {staging_key}")
                return bytes(row[0])
        except psycopg2.Error as e:
            raise StagingException(f"Failed to read staging entry: {staging_key}") from e

    def delete(self, staging_key: str) -> None:
        import psycopg2
        try:
            with self._conn.cursor() as cur:
                cur.execute(
                    "DELETE FROM document_staging WHERE staging_key = %s",
                    (staging_key,),
                )
            self._conn.commit()
        except psycopg2.Error as e:
            raise StagingException(f"Failed to delete staging entry: {staging_key}") from e


class ObjectStoreStagingStore(StagingStore):
    """
    Reads/writes/deletes from an S3-compatible object store.

    Args:
        endpoint:   S3 endpoint URL (e.g. "http://minio:9000")
        bucket:     bucket name
        access_key: access key credential
        secret_key: secret key credential
    """

    def __init__(self, endpoint: str, bucket: str, access_key: str, secret_key: str) -> None:
        try:
            boto3 = import_module("boto3")
        except ImportError as e:
            raise ImportError("boto3 is required for ObjectStoreStagingStore") from e
        self._bucket = bucket
        self._s3 = boto3.client(
            "s3",
            endpoint_url=endpoint,
            aws_access_key_id=access_key,
            aws_secret_access_key=secret_key,
        )

    def _to_object_key(self, staging_key: str) -> str:
        if not staging_key.startswith("os/"):
            raise ValueError(f"staging_key does not belong to ObjectStoreStagingStore: {staging_key}")
        return staging_key[3:]

    def write(self, document_id: str, data: bytes, mime_type: str = DEFAULT_TEXT_MIME_TYPE) -> str:
        client_error = import_module(BOTOCORE_EXCEPTIONS_MODULE).ClientError
        staging_key = "os/" + document_id + "/" + str(uuid.uuid4())
        try:
            self._s3.put_object(
                Bucket=self._bucket,
                Key=self._to_object_key(staging_key),
                Body=data,
                ContentType=mime_type,
            )
            return staging_key
        except client_error as e:
            raise StagingException(f"Failed to write staging entry: {staging_key}") from e

    def read(self, staging_key: str) -> bytes:
        client_error = import_module(BOTOCORE_EXCEPTIONS_MODULE).ClientError
        try:
            response = self._s3.get_object(
                Bucket=self._bucket,
                Key=self._to_object_key(staging_key),
            )
            return response["Body"].read()
        except client_error as e:
            raise StagingException(f"Failed to read staging entry: {staging_key}") from e

    def delete(self, staging_key: str) -> None:
        client_error = import_module(BOTOCORE_EXCEPTIONS_MODULE).ClientError
        try:
            self._s3.delete_object(
                Bucket=self._bucket,
                Key=self._to_object_key(staging_key),
            )
        except client_error as e:
            code = e.response.get("Error", {}).get("Code", "")
            if code == "NoSuchKey":
                return  # idempotent
            raise StagingException(f"Failed to delete staging entry: {staging_key}") from e


class FilesystemStagingStore(StagingStore):
    """
    Reads/writes/deletes document bytes stored as files under a local or NFS-mounted path.

    Designed for development environments where both IngestionGatewayService (JVM)
    and ParsingWorker (Python) mount the same directory (e.g. /mnt/nas via Docker
    Compose NFS volume).

    Staging keys have the form: ``fs/<documentId>/<uuid>``

    Args:
        root: absolute path to the mount point (e.g. "/mnt/nas")
    """

    def __init__(self, root: str) -> None:
        import os
        self._root = os.path.abspath(root)

    def _resolve(self, staging_key: str) -> str:
        import os
        resolved = os.path.normpath(os.path.join(self._root, staging_key))
        # Guard against path traversal
        if not resolved.startswith(self._root + os.sep) and resolved != self._root:
            raise StagingException(f"Staging key escapes root path (path traversal): {staging_key}")
        return resolved

    def write(self, document_id: str, data: bytes, mime_type: str = DEFAULT_TEXT_MIME_TYPE) -> str:
        import os
        staging_key = "fs/" + document_id + "/" + str(uuid.uuid4())
        path = self._resolve(staging_key)
        try:
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "wb") as f:
                f.write(data)
            return staging_key
        except OSError as e:
            raise StagingException(f"Failed to write staging file: {path}") from e

    def read(self, staging_key: str) -> bytes:
        import os
        path = self._resolve(staging_key)
        try:
            with open(path, "rb") as f:
                return f.read()
        except FileNotFoundError:
            raise StagingException(f"Staging key not found: {staging_key}")
        except OSError as e:
            raise StagingException(f"Failed to read staging file: {path}") from e

    def delete(self, staging_key: str) -> None:
        import os
        path = self._resolve(staging_key)
        try:
            os.remove(path)
        except FileNotFoundError:
            pass  # idempotent
        except OSError as e:
            raise StagingException(f"Failed to delete staging file: {path}") from e


class StagingStoreFactory:
    """Creates a StagingStore from the staging_store block in workflow-config.yaml."""

    @staticmethod
    def from_config(config: dict) -> StagingStore:
        """
        Args:
            config: the dict under the 'staging_store' key in workflow-config.yaml

        Returns:
            A StagingStore instance for the configured backend

        Raises:
            ValueError: if the backend is unknown or required config is missing
        """
        backend = config.get("backend", "db")
        if backend == "db":
            dsn = config.get("db", {}).get("dsn") or config["db"]["dsn"]
            return DatabaseBlobStagingStore(dsn)
        elif backend == "object-store":
            os_cfg = config["object_store"]
            creds = os_cfg.get("credentials", {})
            return ObjectStoreStagingStore(
                endpoint=os_cfg["endpoint"],
                bucket=os_cfg["bucket"],
                access_key=creds.get("access_key", ""),
                secret_key=creds.get("secret_key", ""),
            )
        elif backend == "filesystem":
            root = config.get("filesystem_root")
            if not root:
                raise ValueError("staging_store.backend=filesystem requires staging_store.filesystem_root")
            return FilesystemStagingStore(root)
        else:
            raise ValueError(
                f"Unknown staging_store backend: {backend!r}. "
                "Expected 'db', 'object-store', or 'filesystem'."
            )
