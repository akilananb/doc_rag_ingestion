# CreditIQ — Design Pattern Analysis

Analysed April 9, 2026 against the current codebase.
Primary objective: **readability · scalability · modularity · optimisation**

Codebase: Multi-module Maven (Java 21 + Spring Boot + Temporal + Camel) + Python async worker.
Pipeline: broker event → `IngestionWorkflowImpl` (fetch → parse → publish → cleanup) → AIF.

---

## Patterns Already In Use (keep as-is)

| Pattern | Where | Verdict |
|---|---|---|
| **Factory** | `TriggerEventFactory` — 3 factory methods producing `TriggerEvent` variants with shared normalisation | Well placed; don't change |
| **Strategy** | `StagingStore` + `StagingStoreConfig` switching `db` / `object-store` / `filesystem` at boot | Correct |
| **Registry** | `ConnectorRegistryConfig.connectorRegistry()` → `Map<String,SourceConnector>` | Correct |
| **Adapter** | All four `SourceConnector` impls bridging vendor APIs to the uniform interface | Correct |
| **Facade** | `IngestionWorkflowStarter` wrapping Temporal `WorkflowClient`; `StagingStoreConfig` hiding S3Client wiring | Correct — don't complicate |
| **Builder** (Temporal) | `ActivityOptions.Builder` chain in `IngestionWorkflowImpl` | Framework-provided; fine |

---

## Summary Table

| Pattern | Category | Verdict | Reason |
|---|---|---|---|
| **Strategy (MimeRouter)** | Behavioral | **MANDATORY** | Dead config code meant to drive routing; hardcoded switch is a scaling block |
| **Builder (toBuilder)** | Creational | **Good to have** | `DocumentRef` and `TriggerEvent` reconstruction is fragile to field additions |
| **Decorator (StagingStore)** | Structural | **Good to have** | Adds metrics/cache/circuit-breaker without polluting implementations |
| **Composite (CompositeConnector)** | Structural | **Good to have** | Natural fit when the connector stub is implemented |
| **Observer (lifecycle events)** | Behavioral | **Good to have** | Clean extension point for audit/alerting without touching core classes |
| **Template Method** | Behavioral | **Good to have** | Only if workflow variants are introduced |
| **Factory Method** | Creational | **Not necessary** | Existing `TriggerEventFactory` is clean; no new factories needed |
| **Abstract Factory** | Creational | **Not necessary** | Spring `@ConditionalOn*` already serves this role |
| **Prototype** | Creational | **Not necessary** | Immutable records move by value |
| **Singleton** | Creational | **Not necessary** | Spring `@Bean` and static `Tika` already handle this correctly |
| **Bridge** | Structural | **Not necessary** | `StagingStore` interface/impl separation sufficient |
| **Flyweight** | Structural | **Not necessary** | Immutable records are already shared cheaply |
| **Proxy** | Structural | **Not necessary now** | Revisit when connector initialisation becomes expensive |
| **Chain of Responsibility** | Behavioral | **Not necessary** | 3 MIME rules; Strategy list is simpler and more readable |
| **Command** | Behavioral | **Not necessary** | `TriggerEvent` + Temporal already serve this role |
| **Iterator** | Behavioral | **Not necessary** | Native Java streams suffice |
| **Mediator** | Behavioral | **Not necessary** | Temporal + Camel are already the mediators |
| **Memento** | Behavioral | **Not necessary** | No undo use case |
| **State** | Behavioral | **Not necessary** | Temporal workflow IS the state machine |
| **Visitor** | Behavioral | **Not necessary** | No heterogeneous object tree |

---

## CREATIONAL

### Factory Method — Not necessary

`TriggerEventFactory` is a concrete class with three factory methods and works cleanly. The connector instantiation in `ConnectorRegistryConfig` uses hardcoded `@Bean` declarations for `S3Connector`, `FileNetConnector`, `SharePointConnector`. `CompositeConnector` is **completely absent from the registry despite existing as a class** — that is a functional gap and not a pattern problem. Register it.

**Action:** No new pattern needed. Fix the `CompositeConnector` registration omission.

---

### Abstract Factory — Not necessary

Spring `@Configuration` + `@ConditionalOnMissingBean` already handles the "family of related objects per environment" use case (staging store variants, Temporal OTel config). A formal Abstract Factory on top would be redundant ceremony.

---

### Builder — Good to have

`DocumentRef` (5 fields) and `TriggerEvent` (10 fields) are records. In `FetchDocumentActivityImpl`, `DocumentRef` is reconstructed with a populated `stagingKey` and `mimeType` by copying all other fields manually. That reconstruction is fragile — add a new field to `DocumentRef` and every copy site silently omits it.

**Concrete fix:** Add Lombok `@Builder(toBuilder=true)` to `DocumentRef` and `TriggerEvent`. If they remain `record` types use a companion builder. This makes reconstructions safe against field additions:

```java
// Before (fragile — silent omission on schema change)
return new DocumentRef(ref.sourceType(), ref.sourceRef(), ref.connectorConfigId(), stagingKey, detectedMime);

// After (safe)
return ref.toBuilder().stagingKey(stagingKey).mimeType(detectedMime).build();
```

---

### Prototype — Not necessary

No cloning use case. Records are immutable; pass-by-value semantics cover it.

---

### Singleton — Not necessary (already handled)

Spring `@Bean` scoping provides singleton lifecycle. The static `Tika` instance in `AdminUploadController` is correct — `Tika` is thread-safe and expensive to initialise. No further work needed.

---

## STRUCTURAL

### Adapter — Already correctly applied

`SourceConnector` is a textbook Adapter: uniform `fetch()` and `connectorType()` over heterogeneous backends. Python SDK mirrors the Java interface as an ABC. No change needed.

---

### Bridge — Not necessary

`StagingStore` already provides interface/implementation separation. A formal Bridge abstraction on top adds indirection with no gain.

---

### Composite — Good to have (when `CompositeConnector` is implemented)

`CompositeConnector` exists as a stub with `connectorType() = "composite"` but is not registered in `ConnectorRegistryConfig`. When it graduates from stub to real, the natural implementation is Composite: a list of child `SourceConnector`s tried in order (primary → fallback). That makes `CompositeConnector` look like any other connector from the outside while being composed internally.

---

### Decorator — Good to have

The three `StagingStore` implementations have no instrumentation. As the system scales you will want Micrometer metrics (read/write latency, byte count), write-through cache for hot reads, and circuit-breaker around object-store calls. A `MetricsStagingStore` decorator is far cleaner than adding those concerns to each implementation:

```java
class MetricsStagingStore implements StagingStore {
    MetricsStagingStore(StagingStore delegate, MeterRegistry registry) { ... }
    // delegate + timer.record(...)
}
```

Wire it conditionally in `StagingStoreConfig`. This is the main structural gain available.

---

### Facade — Already correctly applied

`IngestionWorkflowStarter` and `StagingStoreConfig` serve this role cleanly. No additions needed.

---

### Flyweight — Not necessary

`ConnectorConfig` and `DocumentRef` are immutable records. No memory-sharing concern at this scale.

---

### Proxy — Not necessary now

When real connectors perform expensive initialisation (connection pools, OAuth token refresh), a **virtual proxy** that defers initialisation until first `fetch()` call would be worth it. Revisit when connectors are no longer stubs.

---

## BEHAVIORAL

### Strategy — MANDATORY

This is the single strongest refactoring available.

**Current situation:** `IngestionWorkflowImpl.resolveParseTaskQueue(String mimeType)` is a hardcoded switch. Meanwhile, `IngestionGatewayProperties.ConnectorConfig.MimeRoutingConfig` and `MimeRule` exist in the config class — evidently designed to drive this routing — but **nothing reads them**. They are dead code and the hardcoding makes routing a compile-time concern.

**Impact of activating this:**
- MIME routing becomes operator-configurable without redeployment
- Adding a new parser (`xlsx-parse-worker`) is a config change, not a code change
- `resolveParseTaskQueue()` becomes a one-liner: `return mimeRouter.resolve(mimeType)`
- The config model already has `defaultAction` for the fallback case

**Concrete implementation:**

```java
// New interface
public interface MimeRouter {
    String resolve(String mimeType);  // returns task queue name
}

// Config-driven implementation
public class ConfigDrivenMimeRouter implements MimeRouter {
    private final List<MimeRule> rules;
    private final String defaultQueue;

    public String resolve(String mimeType) {
        return rules.stream()
            .filter(r -> r.mimeTypes().contains(mimeType))
            .map(MimeRule::parser)
            .findFirst()
            .orElse(defaultQueue);
    }
}
```

Register as a `@Bean`. Since Temporal workflow classes (`IngestionWorkflowImpl`) are not Spring-managed, pass routing decisions through `TriggerEvent.metadata` or as a field on `ParseDocumentRequest`.

> The `MimeRoutingConfig` / `MimeRule` structures in `IngestionGatewayProperties` were the original intent. This is a completion task, not a new abstraction.

---

### Chain of Responsibility — Not necessary

MIME resolution currently has 3 types. CoR is the right shape when rules grow complex (MIME + file size + connector type combining to pick a parser). With 3 fixed types, a `List<MimeRule>` Strategy is simpler and more readable. Revisit if rule count grows past ~10.

---

### Command — Not necessary

`TriggerEvent` is already structurally a command object. Temporal's workflow model IS a durable command executor. No additional layer needed.

---

### Iterator — Not necessary

Standard Java stream/iterator is available everywhere.

---

### Mediator — Not necessary

Temporal acts as mediator between workflow and activity workers. Camel acts as mediator between broker and workflow starter. Both are already in the codebase as infrastructure choices.

---

### Memento — Not necessary

No undo/redo use case in a document ingestion pipeline.

---

### Observer — Good to have (for internal lifecycle events)

Currently there is no internal event bus. OTel spans (wired via `TemporalOtelConfig`) handle external observability. If internal hooks are needed — audit log on workflow failure, alerting on staging-store quota breach, metrics on MIME type distribution — Spring's `ApplicationEventPublisher` / `@EventListener` is the right pattern (Observer). Does not need a custom implementation.

Hook points: `IngestionWorkflowStarter.start()` and `AdminUploadController.upload()` could publish `DocumentReceivedEvent`; subscribers add behaviour without touching those classes.

**Not needed now** — note the hook for when telemetry requirements grow.

---

### State — Not necessary

`IngestionWorkflowImpl` IS the state machine. Temporal maintains execution state durably. Duplicating it as an explicit `State` pattern object would add complexity with no gain.

---

### Template Method — Good to have (only if workflow variants are introduced)

`IngestionWorkflowImpl.execute()` is structurally a template method: fixed skeleton of fetch → parse → publish → cleanup (`finally`). Currently there is one workflow implementation. If `BatchIngestionWorkflow` or `RescanWorkflow` ever shares the cleanup + publish steps but varies the fetch/parse behaviour, extract an abstract `BaseIngestionWorkflow`. Premature to introduce now.

---

### Visitor — Not necessary

No heterogeneous object tree requiring multiple algorithmic passes.

---

## Structural Defects Found (not pattern issues, worth fixing alongside)

1. **`CompositeConnector` not registered** in `ConnectorRegistryConfig` — implemented as a stub but invisible to the runtime registry.
2. **Duplicate `TriggerType` enum** — `io.creditiq.ingestion.trigger.TriggerType` and the nested `IngestionGatewayProperties.TriggerType` have identical values with no shared reference. Divergence risk.
3. **`WorkflowPolicy.ActivityRetry.initialInterval` and `backoffCoefficient` config fields are never consumed** — `IngestionWorkflowImpl` hardcodes its `RetryOptions` despite properties classes claiming to expose them. Wire the config or delete the dead fields.
