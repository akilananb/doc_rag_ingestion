#!/usr/bin/env python3
import os
import platform
import shutil
import subprocess
import sys
import tempfile

CLUSTER_NAME = os.environ.get("KIND_CLUSTER_NAME", "creditiq-dev")
NAMESPACE = os.environ.get("K8S_NAMESPACE", "creditiq-dev")
DB_NAMESPACE = os.environ.get("DB_NAMESPACE", "creditiq-postgress")
INSTALL_TEMPORAL = os.environ.get("INSTALL_TEMPORAL", "true").lower() in {"1", "true", "yes"}
# Kubernetes namespace where Temporal chart resources are installed.
TEMPORAL_K8S_NAMESPACE = os.environ.get("TEMPORAL_K8S_NAMESPACE", "creditiq-temporal")
KUBECTL_DRY_RUN_ARGS = ["--dry-run=client", "-o", "yaml"]

POSTGRES_USER = os.environ.get("POSTGRES_USER", "creditiq")
POSTGRES_PASSWORD = os.environ.get("POSTGRES_PASSWORD", "")
POSTGRES_DB = os.environ.get("POSTGRES_DB", "creditiq")
MINIO_ROOT_USER = os.environ.get("MINIO_ROOT_USER", "minio")
MINIO_ROOT_PASSWORD = os.environ.get("MINIO_ROOT_PASSWORD", "")

# ---------------------------------------------------------------------------
# Artifactory configuration
# Set ARTIFACTORY_URL to route all image pulls and Helm charts through
# your corporate proxy, e.g.: https://artifactory.company.com
#
#   ARTIFACTORY_URL           Base URL of the Artifactory instance
#   ARTIFACTORY_DOCKER_REPO   Virtual Docker repo name   (default: docker-virtual)
#   ARTIFACTORY_DOCKER_REGISTRY  Full registry host+path used as image prefix
#                               (inferred from URL+repo if not set explicitly)
#   ARTIFACTORY_HELM_REPO_URL Full URL of the virtual Helm repo
#                               (inferred from URL if not set explicitly)
#   ARTIFACTORY_USER          Username / service-account name
#   ARTIFACTORY_PASSWORD      Password or API token
# ---------------------------------------------------------------------------
_ART_URL = os.environ.get("ARTIFACTORY_URL", "").rstrip("/")
_ART_DOCKER_REPO = os.environ.get("ARTIFACTORY_DOCKER_REPO", "docker-virtual")

# schema-less registry string: host/path  — used as image name prefix
ARTIFACTORY_DOCKER_REGISTRY = os.environ.get(
    "ARTIFACTORY_DOCKER_REGISTRY",
    "{}/artifactory/{}".format(_ART_URL.split("//", 1)[-1], _ART_DOCKER_REPO) if _ART_URL else "",
)

# full HTTPS URL registered as the "artifactory" helm repo
ARTIFACTORY_HELM_REPO_URL = os.environ.get(
    "ARTIFACTORY_HELM_REPO_URL",
    "{}/artifactory/helm-virtual".format(_ART_URL) if _ART_URL else "",
)

ARTIFACTORY_USER = os.environ.get("ARTIFACTORY_USER", "")
ARTIFACTORY_PASSWORD = os.environ.get("ARTIFACTORY_PASSWORD", "")
HELM_SKIP_REPO_UPDATE = os.environ.get("HELM_SKIP_REPO_UPDATE", "false").lower() in {"1", "true", "yes"}


def run(cmd):
    print("+", " ".join(cmd))
    subprocess.run(cmd, check=True)


def has(cmd):
    return shutil.which(cmd) is not None


def ensure_tools():
    # Bootstrap only requires core cluster tooling; Tilt/mirrord are optional for later dev loops.
    required = ["kind", "kubectl", "helm", "podman"]
    missing = [t for t in required if not has(t)]
    if missing:
        print("Missing required tools:", ", ".join(missing), file=sys.stderr)
        print("Install them first (Windows users: ensure they are on PATH).", file=sys.stderr)
        sys.exit(1)


def write_cluster_config():
    """Write a kind cluster config to a temp file.

    Injects Artifactory containerd mirror patches when ARTIFACTORY_URL is set,
    so that image pulls from docker.io, registry.k8s.io, quay.io, and ghcr.io
    are transparently routed through the corporate proxy.
    Returns the temp file path (caller must delete it).
    """
    mirror_section = ""
    if ARTIFACTORY_DOCKER_REGISTRY:
        # ARTIFACTORY_URL already includes scheme; build the full endpoint URL.
        scheme = "https" if _ART_URL.startswith("https") else "http"
        endpoint = "{}://{}".format(scheme, ARTIFACTORY_DOCKER_REGISTRY)
        print(f"Artifactory Docker mirror endpoint: {endpoint}")
        mirror_section = (
            "\n  containerdConfigPatches:\n"
            "    - |-\n"
            '      [plugins."io.containerd.grpc.v1.cri".registry]\n'
            '        [plugins."io.containerd.grpc.v1.cri".registry.mirrors]\n'
            '          [plugins."io.containerd.grpc.v1.cri".registry.mirrors."docker.io"]\n'
            f'            endpoint = ["{endpoint}"]\n'
            '          [plugins."io.containerd.grpc.v1.cri".registry.mirrors."registry.k8s.io"]\n'
            f'            endpoint = ["{endpoint}"]\n'
            '          [plugins."io.containerd.grpc.v1.cri".registry.mirrors."quay.io"]\n'
            f'            endpoint = ["{endpoint}"]\n'
            '          [plugins."io.containerd.grpc.v1.cri".registry.mirrors."ghcr.io"]\n'
            f'            endpoint = ["{endpoint}"]'
        )

    content = (
        "kind: Cluster\n"
        "apiVersion: kind.x-k8s.io/v1alpha4\n"
        f"name: {CLUSTER_NAME}\n"
        "nodes:\n"
        "  - role: control-plane\n"
        "    extraPortMappings:\n"
        "      - containerPort: 30080\n"
        "        hostPort: 18080\n"
        "        protocol: TCP\n"
        "      - containerPort: 30443\n"
        "        hostPort: 18443\n"
        "        protocol: TCP"
        + mirror_section
        + "\n"
    )

    tf = tempfile.NamedTemporaryFile(mode="w", suffix=".yaml", delete=False)
    tf.write(content)
    tf.flush()
    tf.close()
    return tf.name


def ensure_cluster():
    out = subprocess.run(["kind", "get", "clusters"], capture_output=True, text=True, check=True)
    clusters = {line.strip() for line in out.stdout.splitlines() if line.strip()}
    if CLUSTER_NAME in clusters:
        print(f"kind cluster '{CLUSTER_NAME}' already exists")
        return

    config_path = write_cluster_config()
    try:
        env = os.environ.copy()
        env["KIND_EXPERIMENTAL_PROVIDER"] = "podman"
        cmd = ["kind", "create", "cluster", "--name", CLUSTER_NAME, "--config", config_path]
        print(f"+ {' '.join(cmd)}")
        first_try = subprocess.run(cmd, text=True, capture_output=True, env=env)
        if first_try.returncode == 0:
            return

        stderr = (first_try.stderr or "") + (first_try.stdout or "")
        if "node(s) already exist for a cluster with the name" in stderr:
            print(f"Found stale kind nodes for '{CLUSTER_NAME}', deleting and retrying once")
            subprocess.run(["kind", "delete", "cluster", "--name", CLUSTER_NAME], check=False, env=env)
            subprocess.run(cmd, check=True, env=env)
            return

        # Re-raise original failure with output for diagnosability.
        print(stderr, file=sys.stderr)
        raise subprocess.CalledProcessError(first_try.returncode, cmd)
    finally:
        os.unlink(config_path)


def ensure_image_pull_secret(namespace):
    """Create a Docker registry imagePullSecret for Artifactory in the namespace.

    Skipped silently if credentials are not configured.
    The secret is named 'artifactory-registry-creds' and applied idempotently.
    """
    if not ARTIFACTORY_DOCKER_REGISTRY or not ARTIFACTORY_USER or not ARTIFACTORY_PASSWORD:
        return

    print(f"Creating imagePullSecret 'artifactory-registry-creds' for {ARTIFACTORY_DOCKER_REGISTRY}")
    scheme = "https" if _ART_URL.startswith("https") else "http"
    server = "{}://{}".format(scheme, ARTIFACTORY_DOCKER_REGISTRY)

    generate = [
        "kubectl", "create", "secret", "docker-registry",
        "artifactory-registry-creds",
        f"--docker-server={server}",
        f"--docker-username={ARTIFACTORY_USER}",
        f"--docker-password={ARTIFACTORY_PASSWORD}",
        "-n", namespace,
        *KUBECTL_DRY_RUN_ARGS,
    ]
    p1 = subprocess.Popen(generate, stdout=subprocess.PIPE)
    p2 = subprocess.Popen(["kubectl", "apply", "-f", "-"], stdin=p1.stdout)
    p2.communicate()
    if p2.returncode != 0:
        sys.exit(p2.returncode)


def ensure_namespace():
    run(["kubectl", "create", "namespace", NAMESPACE, *KUBECTL_DRY_RUN_ARGS])
    apply_cmd = ["kubectl", "create", "namespace", NAMESPACE, *KUBECTL_DRY_RUN_ARGS]
    p1 = subprocess.Popen(apply_cmd, stdout=subprocess.PIPE)
    p2 = subprocess.Popen(["kubectl", "apply", "-f", "-"], stdin=p1.stdout)
    p2.communicate()
    if p2.returncode != 0:
        sys.exit(p2.returncode)


def ensure_namespace_named(namespace):
    run(["kubectl", "create", "namespace", namespace, *KUBECTL_DRY_RUN_ARGS])
    apply_cmd = ["kubectl", "create", "namespace", namespace, *KUBECTL_DRY_RUN_ARGS]
    p1 = subprocess.Popen(apply_cmd, stdout=subprocess.PIPE)
    p2 = subprocess.Popen(["kubectl", "apply", "-f", "-"], stdin=p1.stdout)
    p2.communicate()
    if p2.returncode != 0:
        sys.exit(p2.returncode)


def configure_chart_repo():
    if ARTIFACTORY_HELM_REPO_URL:
        repo_name = "artifactory"
        helm_add = ["helm", "repo", "add", "artifactory", ARTIFACTORY_HELM_REPO_URL]
        if ARTIFACTORY_USER and ARTIFACTORY_PASSWORD:
            helm_add += ["--username", ARTIFACTORY_USER, "--password", ARTIFACTORY_PASSWORD]
        run(helm_add)
        chart_prefix = "artifactory"
    else:
        repo_name = "bitnami"
        run(["helm", "repo", "add", "bitnami", "https://charts.bitnami.com/bitnami"])
        chart_prefix = "bitnami"

    # Update only the repo used by this bootstrap step to avoid touching
    # unrelated internet-backed repos in restricted/proxy environments.
    if not HELM_SKIP_REPO_UPDATE:
        run(["helm", "repo", "update", repo_name])
    else:
        print(f"Skipping helm repo update for '{repo_name}' (HELM_SKIP_REPO_UPDATE=true)")

    return chart_prefix


def install_temporal_chart(global_image_args):
    temporal_chart = "./infra/temporal"
    ensure_namespace_named(TEMPORAL_K8S_NAMESPACE)
    ensure_image_pull_secret(TEMPORAL_K8S_NAMESPACE)
    temporal_image_pull_secret_args = (
        ["--set", "global.imagePullSecrets[0]=artifactory-registry-creds"]
        if ARTIFACTORY_DOCKER_REGISTRY and ARTIFACTORY_USER and ARTIFACTORY_PASSWORD
        else []
    )
    run([
        "helm", "upgrade", "--install", "temporal", temporal_chart,
        "-n", TEMPORAL_K8S_NAMESPACE,
        "--set", "postgresql.enabled=false",
        "--set", f"externalDatabase.host=postgresql.{DB_NAMESPACE}.svc.cluster.local",
        "--set", "externalDatabase.port=5432",
        "--set", f"externalDatabase.user={POSTGRES_USER}",
        "--set", f"externalDatabase.password={POSTGRES_PASSWORD or 'creditiq'}",
        "--set", f"externalDatabase.database={POSTGRES_DB}",
        *global_image_args,
        *temporal_image_pull_secret_args,
    ])


def install_base_charts():
    chart_prefix = configure_chart_repo()

    # Route chart-image pulls through Artifactory when configured.
    global_image_args = (
        ["--set", f"global.imageRegistry={ARTIFACTORY_DOCKER_REGISTRY}"]
        if ARTIFACTORY_DOCKER_REGISTRY else []
    )

    ensure_namespace_named(DB_NAMESPACE)
    ensure_image_pull_secret(DB_NAMESPACE)

    run([
        "helm", "upgrade", "--install", "postgresql", f"{chart_prefix}/postgresql",
        "-n", DB_NAMESPACE,
        "--set", f"auth.username={POSTGRES_USER}",
        "--set", f"auth.password={POSTGRES_PASSWORD or 'creditiq'}",
        "--set", f"auth.database={POSTGRES_DB}",
        *global_image_args,
    ])

    run([
        "helm", "upgrade", "--install", "minio", f"{chart_prefix}/minio",
        "-n", NAMESPACE,
        "--set", f"auth.rootUser={MINIO_ROOT_USER}",
        "--set", f"auth.rootPassword={MINIO_ROOT_PASSWORD or 'minio12345'}",
        "--set", "defaultBuckets=creditiq-staging",
        *global_image_args,
    ])

    if INSTALL_TEMPORAL:
        install_temporal_chart(global_image_args)
    else:
        print("Skipping Temporal chart install (set INSTALL_TEMPORAL=true to enable)")


def print_next_steps():
    print("\nSetup complete.")
    print("Next:")
    print("  make dev SERVICE=all")
    print("  make dev SERVICE=igw")
    if not INSTALL_TEMPORAL:
        print("  Note: Temporal was skipped. Install with project-specific values when ready.")


if __name__ == "__main__":
    print(f"Platform: {platform.system()}")
    ensure_tools()
    ensure_cluster()
    ensure_namespace()
    ensure_image_pull_secret(NAMESPACE)
    install_base_charts()
    print_next_steps()
