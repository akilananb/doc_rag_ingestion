from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from typing import Optional


@dataclass
class ConnectorConfig:
    """Per-deployment connector configuration loaded from workflow-config.yaml."""
    connector_type: str
    properties: dict[str, str] = field(default_factory=dict)

    def get(self, key: str, default: Optional[str] = None) -> Optional[str]:
        return self.properties.get(key, default)


@dataclass
class FetchedDocument:
    """
    Raw document returned by a connector fetch operation.

    This is the connector SDK's internal transfer type. It carries raw bytes from
    the source system. The FetchDocumentActivity in IngestionGatewayService is
    responsible for writing these bytes to the configured StagingStore and producing
    a proto RawDocument with a staging_key — bytes never travel through Temporal.
    """
    source_ref: str
    source_system: str
    version: str
    raw_bytes: bytes
    detected_mime_type: str
    metadata: dict[str, str] = field(default_factory=dict)


class ConnectorException(Exception):
    """Raised when a document cannot be fetched from the source system."""
    pass


class SourceConnector(ABC):
    """
    Plugin interface for all document source systems.

    Implementations live under connectors/<type>/ and MUST NOT import
    service-internal code from services/ or Temporal/Protobuf types from
    libs/contracts/. Connectors are pure source-system adapters.

    The fetch() method is called inside the FetchDocumentActivity Temporal
    activity. The activity writes the returned bytes to the configured
    StagingStore and produces a proto RawDocument with a staging_key.
    """

    @abstractmethod
    def fetch(self, source_ref: str, config: ConnectorConfig) -> FetchedDocument:
        """
        Fetch a document from the source system.

        Args:
            source_ref: source-native document identifier (from TriggerEvent.source_ref)
            config: connector configuration from workflow-config.yaml

        Returns:
            FetchedDocument with raw bytes and metadata

        Raises:
            ConnectorException: if the document cannot be fetched
        """

    @abstractmethod
    def connector_type(self) -> str:
        """
        The connector type identifier. Must match connector_type in workflow-config.yaml.
        """
        ...
