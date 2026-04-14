# CreditIQ Development Experience Plan (Industry Standard)

## Problem

Too many commands and repeated builds create friction.

## Solution Direction

Adopt a thin developer interface with only three core commands, while preserving robust internals:

1. `make up` -> bootstrap local platform once
2. `make dev SERVICE=...` -> run one service
3. `make check` -> fast verification before commit

This follows standard monorepo practice: hide tool complexity behind stable task entry points.

## New Command Contract

### 1) Environment Bootstrap

```bash
make up
```

Runs infra + migrations + parser dependency install.

### 2) Run Any Service

```bash
make dev SERVICE=igw
make dev SERVICE=publish
make dev SERVICE=parser
```

Single interface for all services instead of memorizing per-service commands.

### 3) Fast Verification

```bash
make check
```

Runs one Maven invocation for both JVM services plus parser syntax sanity.

## Optional Commands

Use these only when needed:

```bash
make check-full
make test-one SERVICE=igw TEST=AdminUploadControllerTest#uploadsAcceptedFile
make test-one SERVICE=publish TEST=AifPublisherRouteBuilderTest
```

## Why This Is Best Practice

- One stable command surface for developers.
- One JVM reactor invocation for both services reduces command overhead.
- Targeted single-test command for fast micro feedback loops.
- Separation of `check` (fast gate) and `check-full` (broader confidence) matches modern CI/local workflows.

## Service Coverage

- Ingestion Gateway: covered in `make check` and `make test-one SERVICE=igw ...`
- Publish Worker: covered in `make check` and `make test-one SERVICE=publish ...`
- Parsing Worker: covered in `make check` via syntax gate, and runtime via `make dev SERVICE=parser`

Note: parsing worker currently has no committed pytest test files in repo; once added, `check` should include `uv run pytest -q`.

## Context7-backed References

- Apache Maven reactor patterns (`-pl`, `-am`) via Context7 `/apache/maven`
- Maven Surefire targeted tests (`-Dtest=Class[#method]`) and reruns (`surefire.rerunFailingTestsCount`) via Context7 `/websites/maven_apache_surefire_maven-surefire-plugin`
- Spring Boot DevTools and trigger-file restart control via Context7 `/spring-projects/spring-boot`

## Windows + Podman Compatibility

The k8s setup is implemented with cross-platform Python entrypoints so it works on macOS and Windows.

Required on Windows:

- Podman (with podman machine configured)
- kind
- kubectl
- helm
- tilt
- python on PATH

Notes:

- kind cluster creation uses Podman provider (`KIND_EXPERIMENTAL_PROVIDER=podman`).
- Makefile uses `python` on Windows and `python3` on Unix-like systems.
- mirrord and Tilt commands are shell-agnostic through Python wrappers.

## Done Criteria Checklist

Mark this migration complete only when all items below are true.

- [x] Official command contract is documented and matches implementation (`make up`, `make dev`, `make check`, plus k8s flow if enabled).
- [x] `make help` shows recommended commands first, then advanced commands.
- [x] `make doctor` (or equivalent) validates required tools/versions on macOS and Windows.
- [x] Windows run path is documented (shell choice + Podman + PATH prerequisites).
- [ ] Duplicate legacy commands are either removed or clearly marked deprecated.
- [ ] `make check` is fast and stable for normal pre-commit use.
- [x] `make check-full` provides broader confidence coverage.
- [ ] CI uses the same Make targets as local verification (no separate hidden logic).
- [x] Helm values layering is clean (`common` + `dev` overrides) with no environment drift.
- [x] mirrord defaults are safe for shared environments.
- [x] Smoke test target exists and verifies core service readiness.
- [x] Troubleshooting runbook exists for common failures (kind, Podman, Tilt, namespace cleanup).

### Remaining Checklist Work

- Deprecate or remove legacy Make targets to reduce command surface area.
- Run and baseline `make check` timing/stability over multiple runs and environments.
- Complete CI alignment so primary verification paths consistently call Make targets.
