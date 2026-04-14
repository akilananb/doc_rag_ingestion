#!/usr/bin/env python3
"""Port-forward k8s infra services to localhost.

Replaces compose-based infra for local service development.
Run this in a separate terminal before `make run-igw` etc.

Usage:
  make forward
  make forward TEMPORAL=true   # also forward Temporal (if installed)
"""
import os
import signal
import subprocess
import sys
import time

NAMESPACE = os.environ.get("K8S_NAMESPACE", "creditiq-dev")
TEMPORAL_K8S_NAMESPACE = os.environ.get("TEMPORAL_K8S_NAMESPACE", "creditiq-temporal")
INCLUDE_TEMPORAL = os.environ.get("TEMPORAL", "false").lower() in {"1", "true", "yes"}

FORWARDS = [
    (NAMESPACE, "svc/ingestiongatewayservice", "18080:8081", "Ingestion API"),
    (NAMESPACE, "svc/postgresql",  "5432:5432", "PostgreSQL"),
    (NAMESPACE, "svc/minio",       "9000:9000", "MinIO S3"),
    (NAMESPACE, "svc/minio",       "9001:9001", "MinIO Console"),
]

if INCLUDE_TEMPORAL:
    FORWARDS.append((TEMPORAL_K8S_NAMESPACE, "svc/temporal-frontend", "7233:7233", "Temporal"))

procs: list[subprocess.Popen] = []


def stop_all(sig=None, frame=None):
    for p in procs:
        p.terminate()
    print("\nPort-forwards stopped.")
    sys.exit(0)


signal.signal(signal.SIGINT, stop_all)
signal.signal(signal.SIGTERM, stop_all)

print(f"Starting port-forwards (default namespace: '{NAMESPACE}')\n")
for namespace, resource, ports, label in FORWARDS:
    cmd = ["kubectl", "port-forward", "-n", namespace, resource, ports]
    print(f"  {label:20s}  {ports}  (ns: {namespace})")
    procs.append(subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL))

print(f"\n{len(procs)} active.  Ctrl+C to stop.\n")
print("Connection strings:")
print("  Ingestion API: localhost:18080")
print("  PostgreSQL:   localhost:5432  (user: creditiq  db: creditiq)")
print("  MinIO S3:     http://localhost:9000")
print("  MinIO UI:     http://localhost:9001")
if INCLUDE_TEMPORAL:
    print("  Temporal:     localhost:7233")

try:
    while True:
        time.sleep(1)
except KeyboardInterrupt:
    stop_all()
