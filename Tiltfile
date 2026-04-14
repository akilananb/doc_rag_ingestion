allow_k8s_contexts("kind-creditiq-dev")  # type: ignore[name-defined]

config.define_string_list("services")  # type: ignore[name-defined]
cfg = config.parse()  # type: ignore[name-defined]
selected = cfg.get("services", [])

COMMON_IGNORES = ["**/target", ".git", ".vscode"]
JVM_IGNORES = COMMON_IGNORES + ["services/parsingworker"]

k8s_yaml(helm("./infra/helm", values=["./infra/helm/values.yaml"]))  # type: ignore[name-defined]

# Use custom_build so that KIND_EXPERIMENTAL_PROVIDER=podman is set
# when Tilt calls "kind load docker-image". Without this, kind cannot
# find the Podman-backed cluster nodes and the load fails.
CLUSTER = "creditiq-dev"

custom_build(  # type: ignore[name-defined]
    "creditiq/ingestiongatewayservice",
    "docker build --platform linux/arm64 -t $EXPECTED_REF -f infra/docker/ingestiongatewayservice.Dockerfile . && DEPLOY_REF=$(tilt dump image-deploy-ref $EXPECTED_REF) && docker tag $EXPECTED_REF $DEPLOY_REF && KIND_EXPERIMENTAL_PROVIDER=podman kind load docker-image $DEPLOY_REF --name " + CLUSTER,
    ["."],
    ignore=JVM_IGNORES,
    disable_push=True,
)

k8s_resource("ingestiongatewayservice", port_forwards=["18080:8081"])  # type: ignore[name-defined]

custom_build(  # type: ignore[name-defined]
    "creditiq/publishworker",
    "docker build --platform linux/arm64 -t $EXPECTED_REF -f infra/docker/publishworker.Dockerfile . && DEPLOY_REF=$(tilt dump image-deploy-ref $EXPECTED_REF) && docker tag $EXPECTED_REF $DEPLOY_REF && KIND_EXPERIMENTAL_PROVIDER=podman kind load docker-image $DEPLOY_REF --name " + CLUSTER,
    ["."],
    ignore=JVM_IGNORES,
    disable_push=True,
)

k8s_resource("publishworker", port_forwards=["18081:8080"])  # type: ignore[name-defined]

custom_build(  # type: ignore[name-defined]
    "creditiq/parsingworker",
    "docker build --platform linux/arm64 -t $EXPECTED_REF -f infra/docker/parsingworker.Dockerfile . && DEPLOY_REF=$(tilt dump image-deploy-ref $EXPECTED_REF) && docker tag $EXPECTED_REF $DEPLOY_REF && KIND_EXPERIMENTAL_PROVIDER=podman kind load docker-image $DEPLOY_REF --name " + CLUSTER,
    ["."],
    ignore=COMMON_IGNORES,
    disable_push=True,
)

k8s_resource("parsingworker")  # type: ignore[name-defined]

if len(selected) > 0:
    mapped = []
    for s in selected:
        if s == "igw":
            mapped.append("ingestiongatewayservice")
        elif s == "publish":
            mapped.append("publishworker")
        elif s == "parser":
            mapped.append("parsingworker")
    if len(mapped) > 0:
        config.set_enabled_resources(mapped)  # type: ignore[name-defined]
