---
name: local-environment-setup
description: 'Set up and validate CreditIQ local development environment on macOS or Windows with Podman, kind, Helm, Tilt, and mirrord. Use when onboarding, fixing local setup failures, verifying toolchain readiness, or bootstrapping the k8s dev loop.'
argument-hint: 'Target outcome (e.g., bootstrap kind cluster, validate toolchain, run service dev loop)'
user-invocable: true
---

# Local Environment Setup

## When to Use
- New developer onboarding in this repository
- Local environment drift or setup breakage
- Cross-platform setup on macOS and Windows (Podman-based)
- Preparing to run k8s local dev loop with Tilt and mirrord

## Outcomes
- Required tools are installed and validated
- Local kind cluster and base dependencies are bootstrapped
- Service development loop can be started for one or all services
- Fast verification and smoke checks run successfully
- Common failures can be diagnosed quickly

## Workflow
1. Validate prerequisites.
2. Bootstrap local infrastructure.
3. Start development loop.
4. Run verification and smoke checks.
5. Troubleshoot any failures.

## Step 1: Validate Prerequisites
Run:

```bash
make doctor
```

Pass criteria:
- `podman`, `kind`, `kubectl`, `helm`, `tilt`, `mirrord`, `python`, `make` are all present.

Branching:
- If any tools are missing, install them first and rerun `make doctor`.
- On Windows, use WSL or Git Bash for Makefile POSIX shell targets.

## Step 2: Bootstrap Kubernetes Local Environment
Run:

```bash
make up
```

This should:
- Create/use kind cluster `creditiq-dev`
- Ensure namespace `creditiq-dev`
- Install baseline Helm dependencies (PostgreSQL, MinIO; Temporal optional)

Branching:
- If cluster exists, keep it and continue.
- If bootstrap fails, use [troubleshooting runbook](../../../TROUBLESHOOTING.md).

## Step 3: Start Development Loop
Run one of:

```bash
make dev SERVICE=all
make dev SERVICE=igw
make dev SERVICE=publish
make dev SERVICE=parser
```

Pass criteria:
- Tilt starts and resources are deployed for selected service(s).

## Step 4: Validate Changes
Run:

```bash
make check
make smoke
```

Optional targeted tests:

```bash
make test-one SERVICE=igw TEST=<ClassOrClass#method>
make test-one SERVICE=publish TEST=<ClassOrClass#method>
```

Pass criteria:
- `check` completes without failures.
- `smoke` reports ready deployments/services.

## Step 5: Debug in Remote Context (Optional)
Run:

```bash
make debug DEBUG_TARGET=deployment/ingestiongatewayservice DEBUG_CMD="./mvnw -pl services/ingestiongatewayservice spring-boot:run"
```

Use this only when local cluster behavior differs from shared environment behavior.

## Quality Gates
- Toolchain validated (`make doctor`)
- Bootstrap completed (`make up`)
- Service loop running (`make dev ...`)
- Fast checks and smoke passing (`make check`, `make smoke`)

## Failure Recovery
- Cluster reset:

```bash
make down
make up
```

- If smoke fails with Kubernetes API errors (`localhost:8080` refused/reset), verify kube context and cluster connectivity before rerunning.

## References
- [Kubernetes quickstart](../../../deploy/k8s/README.md)
- [Troubleshooting runbook](../../../TROUBLESHOOTING.md)
- [Development plan checklist](../../../DEV_EXPERIENCE_PLAN.md)
