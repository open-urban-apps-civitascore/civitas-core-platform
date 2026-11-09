#!/usr/bin/env bash
# Tests the broker image SCORPIO_IMAGE: starts the test stack (docker-compose.yml), runs checks.sh,
# restarts Scorpio, runs the checks after the restart, and removes the stack.
#   SCORPIO_IMAGE=<image> ./run.sh
#   KEEP=true      keeps the stack for a look afterwards
#   LOG_FILE=...   where the log of Scorpio goes (default ../target/image-test-scorpio.log)
set -uo pipefail
cd "$(dirname "$0")"

export SCORPIO_IMAGE=${SCORPIO_IMAGE:?SCORPIO_IMAGE is the image under test}
export RUN_ID=${RUN_ID:-$(date +%s)}
LOG_FILE=${LOG_FILE:-../target/image-test-scorpio.log}
INITDB=${INITDB:-../../dev-environment/ngsi-ld/initdb/01-scorpio.sql}

compose() { docker compose -p "${COMPOSE_PROJECT:-scorpio-image-test}" "$@"; }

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
compose exec -T db psql -q -v ON_ERROR_STOP=1 -U ngb -d ngb < "$INITDB" || exit 1
compose up -d scorpio || exit 1
rc=0
compose run --rm --build checks before || rc=1
compose restart scorpio
compose run --rm checks after || rc=1
exit "$rc"
