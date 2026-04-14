.PHONY: setup up dev down forward check check-full test-one \
	build test test-igw test-igw-deps test-publish test-publish-deps \
	migrate migrate-k8s doctor smoke \
	run-igw run-publish run-parser install-parser \
	debug help _check-env

SERVICE  ?= igw
TEST     ?=
DEBUG_TARGET    ?= deployment/ingestiongatewayservice
DEBUG_NAMESPACE ?= creditiq-dev
K8S_NAMESPACE   ?= creditiq-dev
KIND_CLUSTER    ?= creditiq-dev

PYTHON_CMD ?= python3
ifeq ($(OS),Windows_NT)
PYTHON_CMD := python
endif

# =============================================================================
# Bootstrap .env
# =============================================================================

_check-env:
	@if [ ! -f .env ]; then \
		cp .env.example .env; \
		echo "Created .env from .env.example — update ARTIFACTORY_* and OPENROUTER_API_KEY."; \
	fi

# =============================================================================
# First-time setup
# =============================================================================

## setup: Install all required tools via mise and bootstrap .env.
setup:
	@command -v mise >/dev/null 2>&1 || { echo "ERROR: mise not found. Install: https://mise.jdx.dev"; exit 1; }
	mise install
	@$(MAKE) _check-env
	@echo ""
	@echo "  Next: make up"
	@echo ""

# =============================================================================
# Cluster lifecycle  (kind + Helm)
# =============================================================================

## up: Create kind cluster and deploy base Helm charts (postgresql, minio).
up: _check-env
	set -a && . ./.env && set +a && $(PYTHON_CMD) scripts/up.py
	@$(MAKE) migrate-k8s

## dev: Start Tilt dev loop for one or all services (SERVICE=igw|publish|parser|all).
dev: _check-env
	set -a && . ./.env && set +a && \
	TMP_ENV_FILE="$$(mktemp)" && \
	grep -vE '^(DATABASE_URL|DB_USER|DB_PASSWORD|STAGING_STORE_DB_DSN)=' ./.env > "$$TMP_ENV_FILE" && \
	echo "DATABASE_URL=$${K8S_DATABASE_URL:-jdbc:postgresql://postgresql.$${DB_NAMESPACE:-creditiq-postgress}.svc.cluster.local:$${K8S_DB_PORT:-5432}/$${K8S_DB_NAME:-$${POSTGRES_DB:-creditiq}}}" >> "$$TMP_ENV_FILE" && \
	echo "DB_USER=$${K8S_DB_USER:-$${POSTGRES_USER:-creditiq}}" >> "$$TMP_ENV_FILE" && \
	echo "DB_PASSWORD=$${K8S_DB_PASSWORD:-$${POSTGRES_PASSWORD:-creditiq}}" >> "$$TMP_ENV_FILE" && \
	echo "STAGING_STORE_DB_DSN=$${K8S_STAGING_STORE_DB_DSN:-postgresql://$${K8S_DB_USER:-$${POSTGRES_USER:-creditiq}}:$${K8S_DB_PASSWORD:-$${POSTGRES_PASSWORD:-creditiq}}@postgresql.$${DB_NAMESPACE:-creditiq-postgress}.svc.cluster.local:$${K8S_DB_PORT:-5432}/$${K8S_DB_NAME:-$${POSTGRES_DB:-creditiq}}}" >> "$$TMP_ENV_FILE" && \
	NAMESPACE="$${K8S_NAMESPACE:-$(K8S_NAMESPACE)}" && \
	kubectl create secret generic creditiq-env --from-env-file="$$TMP_ENV_FILE" -n "$$NAMESPACE" --dry-run=client -o yaml | kubectl apply -f - && \
	rm -f "$$TMP_ENV_FILE" && \
	KIND_EXPERIMENTAL_PROVIDER=podman tilt up -- --services=$(SERVICE)

## down: Destroy the local kind cluster.
down:
	kind delete cluster --name $(KIND_CLUSTER)

## forward: Port-forward k8s infra to localhost for local service runs.
## Run in a separate terminal before run-igw / run-publish / run-parser.
## Pass TEMPORAL=true to also forward Temporal.
forward: _check-env
	set -a && . ./.env && set +a && $(PYTHON_CMD) scripts/forward.py

# =============================================================================
# Verification
# =============================================================================

## doctor: Validate all required local developer tools.
doctor:
	$(PYTHON_CMD) scripts/doctor.py

## smoke: Check that k8s workloads are ready in the dev namespace.
smoke:
	set -a && . ./.env && set +a && K8S_NAMESPACE=$(K8S_NAMESPACE) $(PYTHON_CMD) scripts/smoke.py

## check: Fast pre-commit gate — JVM tests + parser syntax.
check:
	mise exec -- ./mvnw -pl services/ingestiongatewayservice,services/publishworker test
	$(PYTHON_CMD) -m compileall services/parsingworker/parsingworker

## check-full: Broader check including full reactor deps.
check-full:
	mise exec -- ./mvnw -pl services/ingestiongatewayservice,services/publishworker -am test
	$(PYTHON_CMD) -m compileall services/parsingworker/parsingworker

# =============================================================================
# Build & test
# =============================================================================

## build: Compile all JVM modules (no tests).
build:
	mise exec -- ./mvnw install -DskipTests

## test: Run all JVM unit tests.
test:
	mise exec -- ./mvnw test

## test-igw: Run ingestion gateway tests (this module only).
test-igw:
	mise exec -- ./mvnw -pl services/ingestiongatewayservice test

## test-igw-deps: Run ingestion gateway tests including required reactor deps.
test-igw-deps:
	mise exec -- ./mvnw -pl services/ingestiongatewayservice -am test

## test-publish: Run publish worker tests (this module only).
test-publish:
	mise exec -- ./mvnw -pl services/publishworker test

## test-publish-deps: Run publish worker tests including required reactor deps.
test-publish-deps:
	mise exec -- ./mvnw -pl services/publishworker -am test

## test-one: Run a single JVM test class or method (SERVICE=igw|publish TEST=Class[#method]).
test-one:
	@if [ -z "$(TEST)" ]; then echo "ERROR: provide TEST=ClassName or TEST=ClassName#method"; exit 1; fi
	@if [ "$(SERVICE)" = "igw" ]; then \
		mise exec -- ./mvnw -pl services/ingestiongatewayservice -Dtest=$(TEST) test; \
	elif [ "$(SERVICE)" = "publish" ]; then \
		mise exec -- ./mvnw -pl services/publishworker -Dtest=$(TEST) test; \
	else \
		echo "ERROR: test-one supports SERVICE=igw|publish"; exit 1; \
	fi

# =============================================================================
# Database migrations
# =============================================================================

## migrate: Apply pending SQL migrations via Flyway.
migrate: _check-env
	@set -a && . ./.env && set +a && \
	flyway \
	  -baselineOnMigrate=true \
	  -url="jdbc:postgresql://$${DB_HOST:-localhost}:$${DB_PORT:-5432}/$${DB_NAME:-creditiq}" \
	  -user="$${DB_USER:-creditiq}" \
	  -password="$${DB_PASSWORD:-creditiq}" \
	  -locations="filesystem:./migrations" \
	  migrate
	@echo "Migrations applied."

## migrate-k8s: Apply pending SQL migrations to in-cluster PostgreSQL via temporary port-forward.
migrate-k8s: _check-env
	@set -a && . ./.env && set +a && \
	DB_NS="$${DB_NAMESPACE:-creditiq-postgress}" && \
	DB_LOCAL_PORT="$${K8S_DB_LOCAL_PORT:-15432}" && \
	DB_NAME="$${K8S_DB_NAME:-$${POSTGRES_DB:-creditiq}}" && \
	DB_USER="$${K8S_DB_USER:-$${POSTGRES_USER:-creditiq}}" && \
	DB_PASSWORD="$${K8S_DB_PASSWORD:-$${POSTGRES_PASSWORD:-creditiq}}" && \
	(kubectl -n "$$DB_NS" port-forward svc/postgresql "$$DB_LOCAL_PORT:5432" >/tmp/creditiq-db-port-forward.log 2>&1 & \
	PF_PID=$$!; \
	trap 'kill $$PF_PID >/dev/null 2>&1 || true' EXIT; \
	flyway \
	  -connectRetries=30 \
	  -baselineOnMigrate=true \
	  -url="jdbc:postgresql://localhost:$$DB_LOCAL_PORT/$$DB_NAME" \
	  -user="$$DB_USER" \
	  -password="$$DB_PASSWORD" \
	  -locations="filesystem:./migrations" \
	  migrate)
	@echo "Kubernetes migrations applied."

# =============================================================================
# Run services locally  (requires: make up && make forward)
# =============================================================================

## run-igw: Run the Ingestion Gateway Service locally.
run-igw: _check-env
	mise exec -- ./mvnw -pl services/ingestiongatewayservice -am install -DskipTests -q
	set -a && . ./.env && set +a && mise exec -- ./mvnw -pl services/ingestiongatewayservice org.springframework.boot:spring-boot-maven-plugin:run

## run-publish: Run the Publish Worker locally.
run-publish: _check-env
	mise exec -- ./mvnw -pl services/publishworker -am install -DskipTests -q
	set -a && . ./.env && set +a && mise exec -- ./mvnw -pl services/publishworker org.springframework.boot:spring-boot-maven-plugin:run

## install-parser: Install Python deps for the parsing worker (run once after clone or dep change).
install-parser:
	cd services/parsingworker && uv sync --extra staging-db

## run-parser: Run the parsing worker locally (requires install-parser first).
run-parser: _check-env
	cd services/parsingworker && \
	  set -a && . ../../.env && set +a && \
	  uv run python -m parsingworker

# =============================================================================
# Remote debug (mirrord)
# =============================================================================

## debug: Run a local command inside a remote pod context via mirrord.
## Example: make debug DEBUG_TARGET=deployment/publishworker DEBUG_CMD="./mvnw -pl services/publishworker spring-boot:run"
debug:
	@if [ -z "$(DEBUG_CMD)" ]; then echo "ERROR: provide DEBUG_CMD='...'"; exit 1; fi
	MIRRORD_TARGET=$(DEBUG_TARGET) MIRRORD_NAMESPACE=$(DEBUG_NAMESPACE) MIRRORD_CMD="$(DEBUG_CMD)" $(PYTHON_CMD) scripts/debug.py

# =============================================================================
# Help
# =============================================================================

## help: Show this help.
help:
	@echo ""
	@echo "CreditIQ — quick start:"
	@echo ""
	@echo "  make setup            Install tools, bootstrap .env"
	@echo "  make up               Create cluster + deploy infra (once)"
	@echo "  make dev              Start Tilt dev loop"
	@echo "  make dev SERVICE=igw  Start one service in Tilt"
	@echo "  make forward          Port-forward infra to localhost"
	@echo "  make check            Run local tests"
	@echo "  make smoke            Check k8s workloads are ready"
	@echo "  make down             Destroy cluster"
	@echo ""
	@echo "All targets:"
	@echo ""
	@grep -E '^## ' $(MAKEFILE_LIST) | sed 's/## /  /' | column -t -s ':'
	@echo ""
