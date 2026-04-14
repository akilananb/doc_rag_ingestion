import pytest
from creditiq.connector import (
    ConnectorConfig,
    ConnectorException,
    FetchedDocument,
    SourceConnector,
)


class MockConnector(SourceConnector):
    def fetch(self, source_ref: str, config: ConnectorConfig) -> FetchedDocument:
        return FetchedDocument(
            source_ref=source_ref,
            source_system="mock",
            version="v1",
            raw_bytes=b"mock document content",
            detected_mime_type="text/plain",
        )

    def connector_type(self) -> str:
        return "mock"


def test_fetch_returns_fetched_document():
    connector = MockConnector()
    config = ConnectorConfig(connector_type="mock", properties={"endpoint": "http://mock"})
    result = connector.fetch("doc-001", config)

    assert result.source_ref == "doc-001"
    assert result.source_system == "mock"
    assert result.detected_mime_type == "text/plain"
    assert len(result.raw_bytes) > 0


def test_connector_type():
    assert MockConnector().connector_type() == "mock"


def test_connector_config_get():
    config = ConnectorConfig(connector_type="mock", properties={"key": "value"})
    assert config.get("key") == "value"
    assert config.get("missing") is None
    assert config.get("missing", "default") == "default"
