#!/usr/bin/env python3
import json
import os
import subprocess
import sys

NAMESPACE = os.environ.get("K8S_NAMESPACE", "creditiq-dev")
TEMPORAL_K8S_NAMESPACE = os.environ.get("TEMPORAL_K8S_NAMESPACE", "creditiq-temporal")
DEPLOYMENTS = ["ingestiongatewayservice", "publishworker", "parsingworker"]


def kubectl_json(args):
    cmd = ["kubectl", *args, "-o", "json"]
    res = subprocess.run(cmd, capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(res.stderr.strip() or "kubectl failed")
    return json.loads(res.stdout)


def ready_replicas(name):
    data = kubectl_json(["-n", NAMESPACE, "get", "deployment", name])
    status = data.get("status", {})
    return int(status.get("readyReplicas", 0)), int(status.get("replicas", 1))


def service_exists(name, namespace):
    res = subprocess.run(["kubectl", "-n", namespace, "get", "svc", name], capture_output=True, text=True)
    return res.returncode == 0


def main() -> int:
    print(f"Running k8s smoke checks in namespace '{NAMESPACE}'")

    failed = False
    for dep in DEPLOYMENTS:
        try:
            ready, replicas = ready_replicas(dep)
            if ready < 1:
                print(f"[FAIL] deployment/{dep} readyReplicas={ready} replicas={replicas}")
                failed = True
            else:
                print(f"[OK] deployment/{dep} readyReplicas={ready}")
        except Exception as exc:
            print(f"[FAIL] deployment/{dep} check error: {exc}")
            failed = True

    if service_exists("temporal-frontend", TEMPORAL_K8S_NAMESPACE):
        print(f"[OK] service/temporal-frontend exists in namespace '{TEMPORAL_K8S_NAMESPACE}'")
    else:
        print(f"[WARN] service/temporal-frontend missing in namespace '{TEMPORAL_K8S_NAMESPACE}' (Temporal may be intentionally skipped in bootstrap)")

    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
