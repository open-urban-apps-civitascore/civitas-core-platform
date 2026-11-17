#!/usr/bin/env bash
# Tests the broker image SCORPIO_IMAGE: starts the test stack (docker-compose.yml), runs checks.sh,
# drops a tenant schema and runs the checks of the drop, restarts Scorpio, runs the checks after the
# restart, and removes the stack.
#   SCORPIO_IMAGE=<image> ./run.sh
#   KEEP=true      keeps the stack for a look afterwards
# The log of Scorpio goes to ../target/image-test-scorpio.log.
set -uo pipefail
cd "$(dirname "$0")"

export SCORPIO_IMAGE=${SCORPIO_IMAGE:?SCORPIO_IMAGE is the image under test}
export RUN_ID=${RUN_ID:-$(date +%s)}
LOG_FILE=../target/image-test-scorpio.log

compose() { docker compose -p scorpio-image-test "$@"; }

finish() {
    mkdir -p "$(dirname "$LOG_FILE")"
    compose logs --no-color scorpio > "$LOG_FILE" 2>&1 || true
    if [ "${KEEP:-false}" != true ]; then
        compose down -v --remove-orphans >/dev/null 2>&1 || true
    fi
}
trap finish EXIT

if ! compose up -d --wait --wait-timeout 300 db kafka wiremock; then
    compose ps -a
    exit 1
fi
# The rights of the deployment: Scorpio owns its database and is no superuser.
compose exec -T db psql -q -v ON_ERROR_STOP=1 -U ngb -d ngb < ../../dev-environment/ngsi-ld/initdb/01-scorpio.sql || exit 1
compose up -d scorpio || exit 1
rc=0
compose run --rm --build checks before || rc=1
# The failed-write check of checks.sh needs both updates in one batch, which then fails.
logs=$(compose logs --no-color scorpio)
if grep -qF "Failed to write a history batch of 2 entities in tenant image-test-history-$RUN_ID;" <<<"$logs"; then
    echo "  PASS  the broker writes the failed batch again entity by entity"
else
    echo "  FAIL  the broker writes the failed batch again entity by entity (no failed batch of 2 entities in the log)"
    rc=1
fi
# The drop procedure of the Operator (patches/README.md) on a tenant with data, while Scorpio runs.
drop_tenant_schema() {
    compose exec -T db psql -q -v ON_ERROR_STOP=1 -U ngb -d ngb -v tenant="image-test-drop-$RUN_ID" <<'SQL'
SELECT format('DROP SCHEMA %I CASCADE', 'ngb_' || left(encode(sha256(convert_to(:'tenant', 'UTF8')), 'hex'), 32)) \gexec
DELETE FROM tenant WHERE tenant_id = :'tenant';
SQL
}
if drop_tenant_schema; then
    compose run --rm checks dropped || rc=1
    schemas=$(compose exec -T db psql -qtA -U ngb -d ngb -v tenant="image-test-drop-$RUN_ID" <<'SQL'
SELECT count(*) FROM pg_namespace WHERE nspname = 'ngb_' || left(encode(sha256(convert_to(:'tenant', 'UTF8')), 'hex'), 32);
SQL
)
    if [ "$schemas" = 1 ]; then
        echo "  PASS  the broker creates the dropped tenant schema again"
    else
        echo "  FAIL  the broker creates the dropped tenant schema again (schemas: '$schemas')"
        rc=1
    fi
else
    echo "  FAIL  drop the tenant schema"
    rc=1
fi
compose restart scorpio
compose run --rm checks after || rc=1
exit "$rc"
