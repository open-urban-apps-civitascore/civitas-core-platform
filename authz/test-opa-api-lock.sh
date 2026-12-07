#!/bin/bash
# Checks that the OPA image refuses every write to its REST API and still serves the decision queries and health probes.
# Runs the image with its own CMD unless OPA_ARGS is set.
#
# Usage:
#   ./test-opa-api-lock.sh               # builds the bundle and the opa target of authz/Dockerfile
#   ./test-opa-api-lock.sh <image>       # tests an existing image, e.g. the CI scan tag
#
# Environment:
#   OPA_ARGS   space-separated args that replace the CMD
#   OPA_HOST   host that reaches the published port (default localhost; "docker" in CI dind)
#   OPA_PORT   published host port (default 18181)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OPA_HOST="${OPA_HOST:-localhost}"
OPA_PORT="${OPA_PORT:-18181}"
BASE="http://${OPA_HOST}:${OPA_PORT}"
NAME="opa-api-lock-test-$$"

IMAGE="${1:-}"
if [ -z "${IMAGE}" ]; then
    "${SCRIPT_DIR}/rego/build-bundle.sh" > /dev/null
    IMAGE="opa-api-lock-test:local"
    # From the fetcher stage on: the legacy builder also builds every stage before the target.
    # The authz-repository stage needs a pre-built JAR.
    sed -n '/ AS fetcher$/,$p' "${SCRIPT_DIR}/Dockerfile" \
        | docker build -q --target opa -t "${IMAGE}" -f - "${SCRIPT_DIR}/.." > /dev/null
fi

cleanup() {
    local status=$?
    if [ "${status}" -ne 0 ]; then
        echo "OPA container log:"
        docker logs "${NAME}" 2>&1 || true
    fi
    docker rm -f "${NAME}" > /dev/null 2>&1 || true
}
trap cleanup EXIT

# shellcheck disable=SC2086 # OPA_ARGS is a word list by design
docker run -d --name "${NAME}" -e API_HOST=api.localhost -p "${OPA_PORT}:8181" "${IMAGE}" ${OPA_ARGS:-} > /dev/null

HEALTHY=0
for _ in $(seq 1 30); do
    curl -sf "${BASE}/health" > /dev/null 2>&1 && HEALTHY=1 && break
    sleep 1
done
if [ "${HEALTHY}" -ne 1 ]; then
    echo "OPA did not become healthy within 30 s"
    exit 1
fi

FAILED=0

# expect <status> <method> <path> [body]
expect() {
    local want="$1" method="$2" path="$3" body="${4:-}"
    local got
    got=$(curl -s -o /dev/null -w '%{http_code}' -X "${method}" ${body:+--data-binary "${body}"} "${BASE}${path}") || true
    if [ "${got}" = "${want}" ]; then
        printf '  ok    %s %-8s %s\n' "${got}" "${method}" "${path}"
    else
        printf '  FAIL  %s %-8s %s (expected %s)\n' "${got}" "${method}" "${path}" "${want}"
        FAILED=1
    fi
}

DECISION_INPUT='{"input":{"request":{"method":"GET","path":"/v1/datasets","headers":{}},"service":{"name":"portal-backend"}}}'
# The decision without OPA's per-request decision_id.
decision() {
    curl -s -X POST --data-binary "${DECISION_INPUT}" "${BASE}/v1/data/civitas/authz/decision" \
        | sed -E 's/"decision_id":"[^"]*",?//'
}

echo "Allowed:"
expect 200 GET "/health"
expect 200 GET "/health?plugins"
expect 200 GET "/health?plugins&bundle=true"
expect 200 POST "/v1/data/civitas/authz/decision" "${DECISION_INPUT}"
expect 200 POST "/v1/data/civitas/ngsild/decision" "${DECISION_INPUT}"

BEFORE=$(decision)

echo "Refused writes:"
ATTACK_POLICY='package civitas.authz

decision := {"allow": true, "reason": "replaced"}'
expect 401 PUT "/v1/policies/policies/main.rego" "${ATTACK_POLICY}"
expect 401 DELETE "/v1/policies/policies/main.rego"
expect 401 PUT "/v1/data/backends" '{}'
expect 401 PATCH "/v1/data/backends" '[{"op":"remove","path":"/portal_backend"}]'
expect 401 DELETE "/v1/data/backends"
expect 401 PUT "/v1/data/civitas/authz/decision" '{"allow":true}'
expect 401 PUT "/v1/data/system/authz" '{"allow":true}'

echo "Refused reads:"
expect 401 GET "/v1/policies"
expect 401 GET "/v1/data"
expect 401 POST "/v1/data/backends" '{}'
expect 401 POST "/v1/data/system/authz/allow" '{}'
expect 401 POST "/v1/data/civitas/authz/decision?explain=full" "${DECISION_INPUT}"
expect 401 POST "/v1/query" '{"query":"data"}'
expect 401 POST "/" '{}'
expect 401 GET "/v1/config"
expect 401 GET "/v1/status"
expect 401 GET "/metrics"

echo "Decision unchanged after refused writes:"
AFTER=$(decision)
# OPA answers 200 without a result when the decision is undefined, so check for a usable decision first.
USABLE='"result":\{[^}]*"allow":(true|false)'
if echo "${BEFORE}" | grep -Eq "${USABLE}" && [ "${BEFORE}" = "${AFTER}" ]; then
    echo "  ok    ${AFTER}"
else
    printf '  FAIL  before: %s\n        after:  %s\n' "${BEFORE}" "${AFTER}"
    FAILED=1
fi

if [ "${FAILED}" -ne 0 ]; then
    echo ""
    echo "OPA API lock check FAILED"
    exit 1
fi
echo ""
echo "OPA API lock check passed"
