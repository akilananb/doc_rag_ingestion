#!/usr/bin/env bash
# setup-solace-tls.sh — Generate self-signed TLS certs and configure a local
# Solace PubSub+ Docker container to use them.
#
# What this script does:
#   1. Generates a local CA + server cert with SAN=localhost
#   2. Builds a JKS trust store (client side) and a JKS key store (mutual TLS)
#   3. Recreates the Solace container with port 55443 (SMFS/TLS) exposed and
#      the certs directory mounted read-only at /certs
#   4. Configures the server certificate via SEMP v2 PATCH /broker
#   5. Restarts the container so TLS activates
#   6. Writes scripts/certs/connection.properties ready for SolaceVerifier
#
# Usage:
#   chmod +x scripts/setup-solace-tls.sh
#   ./scripts/setup-solace-tls.sh
#
# Environment overrides (all optional):
#   SOLACE_CONTAINER   container name   (default: solace)
#   SOLACE_IMAGE       Docker image     (default: solace/solace-pubsub-standard)
#   SEMP_HOST          SEMP hostname    (default: localhost)
#   SEMP_PORT          SEMP port        (default: 8080)
#   SEMP_USER          SEMP username    (default: admin)
#   SEMP_PASS          SEMP password    (default: admin)
#   TRUST_STORE_PASS   trust store pw   (default: changeit)
#   CLIENT_STORE_PASS  key store pw     (default: clientpass)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CERTS_DIR="$SCRIPT_DIR/certs"

CONTAINER_NAME="${SOLACE_CONTAINER:-solace}"
SOLACE_IMAGE="${SOLACE_IMAGE:-solace/solace-pubsub-standard}"
SEMP_HOST="${SEMP_HOST:-localhost}"
SEMP_PORT="${SEMP_PORT:-8080}"
SEMP_USER="${SEMP_USER:-admin}"
SEMP_PASS="${SEMP_PASS:-admin}"
SEMP_URL="http://${SEMP_HOST}:${SEMP_PORT}/SEMP/v2/config"
TRUST_PASS="${TRUST_STORE_PASS:-changeit}"
CLIENT_PASS="${CLIENT_STORE_PASS:-clientpass}"

SEMP_WAIT_SECS=120  # max seconds to wait for SEMP after container (re)start
DOCKER_MIN_MEM_GIB=3  # Solace requires 2.42 GiB; leave headroom

# ── colour helpers ─────────────────────────────────────────────────────────────
info()  { printf '\033[0;36m[INFO]\033[0m  %s\n' "$*"; }
ok()    { printf '\033[0;32m[ OK ]\033[0m  %s\n' "$*"; }
warn()  { printf '\033[0;33m[WARN]\033[0m  %s\n' "$*" >&2; }
die()   { printf '\033[0;31m[FAIL]\033[0m  %s\n' "$*" >&2; exit 1; }

semp_wait() {
  local label="$1"
  info "Waiting for SEMP API ($label)..."
  local elapsed=0
  until curl -sf -u "${SEMP_USER}:${SEMP_PASS}" "${SEMP_URL}/broker" >/dev/null 2>&1; do
    sleep 3; elapsed=$((elapsed + 3))
    [[ $elapsed -lt $SEMP_WAIT_SECS ]] || die "SEMP not ready after ${SEMP_WAIT_SECS}s — check: docker logs $CONTAINER_NAME"
    printf '.'
  done
  printf '\n'
  ok "SEMP ready ($label)."
}

# ── prereq check ───────────────────────────────────────────────────────────────
for cmd in openssl keytool docker curl; do
  command -v "$cmd" >/dev/null 2>&1 || die "Required tool not found: $cmd. Install it and retry."
done

# ── Docker memory preflight ────────────────────────────────────────────────────
# Solace PubSub+ Standard requires 2.42 GiB of cgroup virtual memory.
# On Docker Desktop for macOS the VM memory IS the cgroup limit.
DOCKER_MEM_GIB=$(docker info 2>/dev/null \
  | awk '/Total Memory/ { gsub(/GiB/,""); print int($3) }')
if [[ -z "$DOCKER_MEM_GIB" || "$DOCKER_MEM_GIB" -lt "$DOCKER_MIN_MEM_GIB" ]]; then
  warn "Docker memory: ~${DOCKER_MEM_GIB:-?} GiB — Solace recommends 3+ GiB."
  warn "Continuing with solace_var_permit_root_config_failure=yes to bypass POST check."
  SOLACE_PERMIT_LOW_MEM=yes
else
  ok "Docker memory: ${DOCKER_MEM_GIB} GiB (sufficient)."
  SOLACE_PERMIT_LOW_MEM=no
fi

printf '\n'
info "=== CreditIQ Solace TLS Setup ==="
info "Container : $CONTAINER_NAME  ($SOLACE_IMAGE)"
info "Certs dir : $CERTS_DIR"
printf '\n'

mkdir -p "$CERTS_DIR"
cd "$CERTS_DIR"

# ── 1. Certificate Authority ───────────────────────────────────────────────────
info "Generating Certificate Authority..."
openssl genrsa -out ca.key 4096 2>/dev/null
openssl req -new -x509 -days 3650 \
  -key ca.key -out ca.crt \
  -subj "/C=US/ST=Dev/O=CreditIQ/CN=CreditIQ-LocalCA" 2>/dev/null
ok "CA cert      : $CERTS_DIR/ca.crt"

# ── 2. Solace server certificate ──────────────────────────────────────────────
info "Generating Solace server certificate..."
openssl genrsa -out server.key 2048 2>/dev/null
openssl req -new -key server.key -out server.csr \
  -subj "/C=US/ST=Dev/O=CreditIQ/CN=localhost" 2>/dev/null

# SAN extension — process substitution works on both macOS (LibreSSL) and Linux (OpenSSL)
openssl x509 -req -days 365 \
  -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial \
  -out server.crt -sha256 \
  -extfile <(printf '[v3_san]\nsubjectAltName=DNS:localhost,DNS:solace,IP:127.0.0.1') \
  -extensions v3_san 2>/dev/null

# Solace reads a single PEM with cert + PKCS#1 key concatenated
cat server.crt server.key > server.pem
ok "Server PEM   : $CERTS_DIR/server.pem"

# ── 3. Client trust store (JKS) — import the CA cert ─────────────────────────
info "Creating client TrustStore (JKS)..."
TRUST_STORE="$CERTS_DIR/client-truststore.jks"
rm -f "$TRUST_STORE"
keytool -import -trustcacerts -alias solace-ca \
  -file ca.crt -keystore "$TRUST_STORE" \
  -storepass "$TRUST_PASS" -noprompt 2>/dev/null
ok "TrustStore   : $TRUST_STORE  (password: $TRUST_PASS)"

# ── 4. Client key store (JKS) — for optional mutual TLS ──────────────────────
info "Generating client certificate (mutual TLS)..."
openssl genrsa -out client.key 2048 2>/dev/null
openssl req -new -key client.key -out client.csr \
  -subj "/C=US/ST=Dev/O=CreditIQ/CN=creditiq-client" 2>/dev/null
openssl x509 -req -days 365 \
  -in client.csr -CA ca.crt -CAkey ca.key -CAcreateserial \
  -out client.crt -sha256 2>/dev/null

openssl pkcs12 -export \
  -in client.crt -inkey client.key \
  -out client.p12 -name creditiq-client \
  -passout "pass:${CLIENT_PASS}" 2>/dev/null

KEY_STORE="$CERTS_DIR/client-keystore.jks"
rm -f "$KEY_STORE"
keytool -importkeystore \
  -srckeystore client.p12 -srcstoretype PKCS12 -srcstorepass "$CLIENT_PASS" \
  -destkeystore "$KEY_STORE" -deststorepass "$CLIENT_PASS" \
  -noprompt 2>/dev/null
ok "KeyStore     : $KEY_STORE  (password: $CLIENT_PASS)"

# ── 5. Recreate Solace container ──────────────────────────────────────────────
printf '\n'
info "Recreating Solace container with SMFS port 55443 and /certs volume..."
if docker inspect "$CONTAINER_NAME" >/dev/null 2>&1; then
  warn "Stopping and removing existing container '$CONTAINER_NAME'..."
  docker stop "$CONTAINER_NAME" >/dev/null
  docker rm   "$CONTAINER_NAME" >/dev/null
fi

PERMIT_FLAG=""
[[ "$SOLACE_PERMIT_LOW_MEM" == yes ]] && PERMIT_FLAG="--env solace_var_permit_root_config_failure=yes"

# shellcheck disable=SC2086
docker run -d \
  -p 8080:8080   \
  -p 55555:55555 \
  -p 55443:55443 \
  -p 8008:8008   \
  -p 1883:1883   \
  -p 8000:8000   \
  -p 5672:5672   \
  -p 9000:9000   \
  --shm-size=2g  \
  --ulimit nofile=2448:1048576 \
  --name="$CONTAINER_NAME" \
  -v "${CERTS_DIR}:/certs:ro" \
  $PERMIT_FLAG \
  "$SOLACE_IMAGE" >/dev/null
ok "Container '$CONTAINER_NAME' started."

semp_wait "initial startup"

# ── 6. Configure server certificate via SEMP ──────────────────────────────────
printf '\n'
info "Patching broker TLS server certificate via SEMP v2..."
HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" \
  -X PATCH -u "${SEMP_USER}:${SEMP_PASS}" \
  -H "Content-Type: application/json" \
  "${SEMP_URL}/broker" \
  -d '{"tlsServerCertFilename": "/certs/server.pem"}')

if [[ "$HTTP_CODE" == "200" ]]; then
  ok "SEMP PATCH succeeded (HTTP 200)."
else
  warn "SEMP PATCH returned HTTP $HTTP_CODE."
  warn "Manual CLI alternative inside container:"
  warn "  docker exec -it $CONTAINER_NAME /usr/sw/loads/currentload/bin/cli -A"
  warn "  > en; conf; ssl; server-certificate /certs/server.pem; exit"
fi

# ── 7. Restart container so TLS activates ─────────────────────────────────────
printf '\n'
info "Restarting container to activate TLS cert..."
docker restart "$CONTAINER_NAME" >/dev/null
semp_wait "post-restart"

# ── 8. Smoke-check SMFS port 55443 ────────────────────────────────────────────
printf '\n'
if nc -z localhost 55443 2>/dev/null; then
  ok "Port 55443 (SMFS/TLS) is reachable."
else
  warn "Port 55443 not responding. Possible causes:"
  warn "  - Solace still initialising (wait 10s then rerun the verifier)"
  warn "  - Cert format issue — check: docker logs $CONTAINER_NAME | grep -i cert"
  warn "  - Try --skip-tls-validate on the verifier for a quick diagnostic"
fi

# ── 9. Write connection.properties ────────────────────────────────────────────
PROPS_FILE="$CERTS_DIR/connection.properties"
cat > "$PROPS_FILE" << EOF
# Generated by scripts/setup-solace-tls.sh — do not commit (in .gitignore)

host=tcps://localhost:55443
vpn=default
username=default
password=

tls.enabled=true
tls.validateCertificate=true
tls.trustStorePath=${TRUST_STORE}
tls.trustStorePassword=${TRUST_PASS}

# Uncomment for mutual TLS (client-certificate auth):
# tls.clientCertPath=${KEY_STORE}
# tls.clientKeyPassword=${CLIENT_PASS}
EOF
ok "Connection properties: $PROPS_FILE"

# ── Done ──────────────────────────────────────────────────────────────────────
printf '\n'
info "====================================================================="
info "TLS setup complete. Run the verifier:"
info ""
info "  ./mvnw -pl connectors/solace-verifier -am compile exec:java \\"
info "    -Dexec.args=\"--props scripts/certs/connection.properties --queue test-queue\""
info ""
info "If certificate validation fails (SAN mismatch), add --skip-tls-validate:"
info ""
info "  ./mvnw -pl connectors/solace-verifier -am compile exec:java \\"
info "    -Dexec.args=\"--props scripts/certs/connection.properties --queue test-queue --skip-tls-validate\""
info "====================================================================="
printf '\n'
