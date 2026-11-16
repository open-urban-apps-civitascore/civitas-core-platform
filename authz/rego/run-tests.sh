#!/bin/bash
# Run OPA Rego unit tests
# Uses Docker to run tests (no local OPA installation required)

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo "Running OPA Rego tests..."
docker run --rm \
  -v "${SCRIPT_DIR}/policy:/rego/policy:ro" \
  -v "${SCRIPT_DIR}/lib:/rego/lib:ro" \
  -v "${SCRIPT_DIR}/providers:/rego/providers:ro" \
  -v "${SCRIPT_DIR}/data/backends:/rego/data/backends:ro" \
  -v "${SCRIPT_DIR}/test:/rego/test:ro" \
  -v "${SCRIPT_DIR}/../../apisix-plugins/ngsi-ld-guard/t/operation-cases.json:/rego/shared/operation-cases.json:ro" \
  -v "${SCRIPT_DIR}/cases/payload-read-cases.json:/rego/shared/payload-read-cases.json:ro" \
  openpolicyagent/opa:1.21.1-static \
  test /rego/policy /rego/lib /rego/providers /rego/test /rego/data /rego/shared/operation-cases.json /rego/shared/payload-read-cases.json -v

echo ""
echo "All tests passed!"
