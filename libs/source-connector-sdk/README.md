# libs/source-connector-sdk

The `SourceConnector` plugin interface. Connectors under `connectors/` implement this interface to plug into the ingestion pipeline without modifying any service code.

## Interface

### JVM (`src/main/java/io/creditiq/connector/`)

```java
public interface SourceConnector {
    RawDocument fetch(String sourceRef, ConnectorConfig config) throws ConnectorException;
    String connectorType();
}
```

### Python (`python/creditiq/connector/__init__.py`)

```python
class SourceConnector(ABC):
    @abstractmethod
    def fetch(self, source_ref: str, config: ConnectorConfig) -> RawDocument: ...

    @abstractmethod
    def connector_type(self) -> str: ...
```

## Implementing a new connector

1. Create a directory under `connectors/<type>/`
2. Implement `SourceConnector` in your language
3. Return `connectorType()` = the string key used in `workflow-config.yaml`
4. Depend only on `libs/source-connector-sdk` and your source-system client library — no imports from `services/`

**JVM example:**

```java
public class MyConnector implements SourceConnector {
    @Override
    public RawDocument fetch(String sourceRef, ConnectorConfig config) throws ConnectorException {
        String endpoint = config.get("base_url");
        // ... fetch bytes from source system ...
        return RawDocument.newBuilder()
            .setSourceRef(sourceRef)
            .setRawBytes(ByteString.copyFrom(bytes))
            .setDetectedMimeType(detectMime(bytes))
            .build();
    }

    @Override
    public String connectorType() { return "my-connector"; }
}
```

**Python example:**

```python
class MyConnector(SourceConnector):
    def fetch(self, source_ref: str, config: ConnectorConfig) -> RawDocument:
        endpoint = config.get("base_url")
        # ... fetch bytes from source system ...
        return RawDocument(
            source_ref=source_ref,
            raw_bytes=bytes_content,
            detected_mime_type=detect_mime(bytes_content),
            ...
        )

    def connector_type(self) -> str:
        return "my-connector"
```

## MIME type detection

MIME detection MUST be performed inside `fetch()` on the raw bytes using `libmagic` (Python) or Apache Tika (JVM). Do NOT trust `Content-Type` headers from the source system.

## Running tests

**JVM**: `./mvnw -pl libs/source-connector-sdk test`  
**Python**: `cd libs/source-connector-sdk/python && pytest`
