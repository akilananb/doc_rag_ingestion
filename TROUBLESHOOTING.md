# Troubleshooting Runbook

## kind + Podman

- Symptom: cluster creation fails.
- Action:
  - Verify podman is running.
  - Verify kind is using Podman provider.
  - Recreate cluster:

```bash
make down
make up
```

## Tilt stale state

- Symptom: old image or manifest keeps reappearing.
- Action:

```bash
tilt down
tilt up
```

- If needed, delete workload and let Tilt re-apply:

```bash
kubectl -n creditiq-dev delete deploy ingestiongatewayservice publishworker parsingworker
```

## Docker context vs Podman-kind mismatch

- Symptom: Tilt builds succeed but image load/deploy behavior is inconsistent, or `kind load` cannot find nodes.
- Action:

```bash
docker context show
KIND_EXPERIMENTAL_PROVIDER=podman kind get clusters
KIND_EXPERIMENTAL_PROVIDER=podman kind get nodes --name creditiq-dev
```

- If your cluster is Podman-backed, keep Podman as the kind provider and ensure image loads use:

```bash
KIND_EXPERIMENTAL_PROVIDER=podman kind load docker-image <image> --name creditiq-dev
```

- If using Docker Desktop-backed kind instead, recreate cluster under Docker provider and keep tooling consistent.

## Namespace drift

- Symptom: resources spread across wrong namespaces.
- Action:

```bash
kubectl get ns
kubectl -n creditiq-dev get all
```

- Re-run with explicit namespace variables:

```bash
make up K8S_NAMESPACE=creditiq-dev
```

## Local check failures

- Symptom: `make check` fails quickly.
- Action:

```bash
make test-one SERVICE=igw TEST=<ClassOrClass#method>
make test-one SERVICE=publish TEST=<ClassOrClass#method>
```

- If parser check fails:

```bash
python -m compileall services/parsingworker/parsingworker
```

## Windows shell mismatch

- Symptom: make targets fail with shell syntax errors.
- Action:
  - Use WSL or Git Bash.
  - Re-run tool validation:

```bash
make doctor
```
