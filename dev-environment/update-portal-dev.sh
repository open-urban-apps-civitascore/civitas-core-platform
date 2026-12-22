#!/usr/bin/env bash
# ============================================================================
# update-portal-dev.sh – FOR DOCKER!
# ----------------------------------------------------------------------------
# Rebuild + hot-reload individual application containers (portal-frontend,
# portal-backend, config-adapter, service-gateway) and the NiFi NARs WITHOUT
# re-running the full start-portal-dev.sh.
#
# The dev stack runs production builds inside containers (no hot reload), so a
# source change only shows up after the image is rebuilt AND the container is
# recreated. This script does exactly that for the component(s) you name:
#
#   - portal-frontend : the Next.js production build happens inside the Docker
#                       image (Dockerfile.frontend), so we just rebuild the image.
#   - portal-backend  : the Dockerfile copies a pre-built fat JAR, so we build the
#                       JAR first (containerized Maven, same .m2 volume as the
#                       start script) — model-forge included, so its artifacts are
#                       in the cache — then rebuild the image.
#   - config-adapter  : same as the backend (pre-built fat JAR via -Pdist); also recreates the
#                       connection tester.
#   - service-gateway : the Dockerfile copies a pre-built jar (profile "health"), so we
#                       build the jar first, then rebuild the image.
#   - nifi            : builds the FROST, HTTP and NGSI-LD NARs (PutFrostRecord,
#                       GetHttpApiCall, PutNgsiLdEntity), replaces them in nifi/extensions and
#                       restarts the NiFi container (recreates it when it mounts
#                       another directory). The deployed flows stay as they are.
#
# The app containers are recreated with --force-recreate, because a plain
# `docker compose up -d` keeps the old container when the image tag is unchanged
# and would silently run the old code. NiFi is restarted instead: the NAR keeps
# its version, and NiFi does not load a bundle again whose version it has loaded.
#
# Usage:
#   ./update-portal-dev.sh                 # rebuild + reload everything
#   ./update-portal-dev.sh -g              # only the service gateway
#   ./update-portal-dev.sh -f              # only the frontend
#   ./update-portal-dev.sh -n              # only the NiFi NARs
#   ./update-portal-dev.sh -b -c           # backend + config-adapter
#   ./update-portal-dev.sh -b --skip-model-forge   # backend, reuse the cached model-forge
#   ./update-portal-dev.sh --no-clean      # incremental Maven build (drop 'clean')
#
# Prerequisite: the dev stack was started at least once (start-portal-dev.sh) so
# the shared Maven cache holds portal-model / config-adapter / model-forge.
# ============================================================================

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

OS_TYPE=$(uname -s)

# ---- Docker-on-Windows path helpers (identical to start-portal-dev.sh) ------
# Git Bash / MSYS rewrites a lone "/foo" arg into a Windows path, corrupting
# container-internal paths passed to `docker run`. A leading "//" survives MSYS
# and still resolves to "/foo" inside Linux. Bind-mount HOST paths need real
# Windows paths (cygpath). On Linux/macOS CP="/" and winhost() is a plain echo.
CP="/"
case "$OS_TYPE" in MINGW*|MSYS*|CYGWIN*) CP="//" ;; esac
winhost() { case "$OS_TYPE" in MINGW*|MSYS*|CYGWIN*) cygpath -m "$1" ;; *) printf '%s' "$1" ;; esac; }

PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
APPS_DIR="$SCRIPT_DIR/apps"
MVN_CACHE_VOLUME="civitas-dev-mvn-cache"   # same shared .m2 volume the start script uses
DEV_VERSION="1.0.0-dev"                     # revision for portal-model / config-adapter / backend

# ---- CLI ---------------------------------------------------------------------
DO_FRONTEND=false
DO_BACKEND=false
DO_CONFIG=false
DO_GATEWAY=false
DO_NIFI=false
NO_CLEAN=false
SKIP_MODEL_FORGE=false
component_selected=false

usage() {
    cat <<EOF
Usage: $(basename "$0") [COMPONENTS] [OPTIONS]

Rebuild and reload selected dev-stack components. With no component given,
all of them are rebuilt.

Components:
  -f, --frontend         portal-frontend
  -b, --backend          portal-backend (rebuilds model-forge too)
  -c, --config-adapter   config-adapter and the connection tester
  -g, --service-gateway  service gateway
  -n, --nifi             NiFi NARs (FROST, HTTP, NGSI-LD), then restart NiFi
  -a, --all              all of them (explicit)

Options:
  --skip-model-forge     with --backend, do NOT rebuild model-forge — use when only
                         backend code changed. Requires an earlier run without it:
                         model-forge $DEV_VERSION only ever comes from a local build.
  --no-clean             incremental Maven build (drop the 'clean' goal)
  -h, --help             show this help
EOF
}

while [ $# -gt 0 ]; do
    case "$1" in
        -f|--frontend)        DO_FRONTEND=true; component_selected=true ;;
        -b|--backend)         DO_BACKEND=true;  component_selected=true ;;
        -c|--config-adapter)  DO_CONFIG=true;   component_selected=true ;;
        -g|--service-gateway) DO_GATEWAY=true;  component_selected=true ;;
        -n|--nifi)            DO_NIFI=true;     component_selected=true ;;
        -a|--all)             DO_FRONTEND=true; DO_BACKEND=true; DO_CONFIG=true; DO_GATEWAY=true; DO_NIFI=true; component_selected=true ;;
        --skip-model-forge)   SKIP_MODEL_FORGE=true ;;
        --no-clean)           NO_CLEAN=true ;;
        -h|--help)            usage; exit 0 ;;
        *) echo "Unknown option: $1"; echo; usage; exit 1 ;;
    esac
    shift
done

# Default: rebuild everything when no component was named.
if [ "$component_selected" = "false" ]; then
    DO_FRONTEND=true; DO_BACKEND=true; DO_CONFIG=true; DO_GATEWAY=true; DO_NIFI=true
fi

if [ "$NO_CLEAN" = "true" ]; then MVN_CLEAN=""; else MVN_CLEAN="clean"; fi

# ---- Prerequisites -----------------------------------------------------------
command -v docker >/dev/null 2>&1 || { echo "ERROR: Docker is not installed."; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "ERROR: Docker Compose v2 is required."; exit 1; }
[ -f "$APPS_DIR/docker-compose.yml" ] || { echo "ERROR: $APPS_DIR/docker-compose.yml not found."; exit 1; }

# ---- Containerized Maven (copied from start-portal-dev.sh) -------------------
# Builds inside maven:3.10.2-eclipse-temurin-25 against the shared .m2 volume, so the
# host needs no Java 25 and artifacts land in the same cache the dev stack uses.
mvn_in_container() {
    local work_dir="$1"
    shift
    local rel_path
    case "$work_dir" in
        "$PROJECT_ROOT"/*) rel_path="${work_dir#$PROJECT_ROOT/}" ;;
        "$PROJECT_ROOT")   rel_path="." ;;
        *)
            echo "ERROR: mvn_in_container work dir '$work_dir' is not under PROJECT_ROOT '$PROJECT_ROOT'" >&2
            exit 1
            ;;
    esac

    local host_uid host_gid
    host_uid=$(id -u)
    host_gid=$(id -g)

    docker run --rm \
        -v "$(winhost "$PROJECT_ROOT"):${CP}project" \
        -v "$MVN_CACHE_VOLUME:${CP}var/maven/.m2" \
        -e "MAVEN_CONFIG=${CP}var/maven/.m2" \
        -w "${CP}project/$rel_path" \
        maven:3.10.2-eclipse-temurin-25@sha256:fdb6138e3d3600784c9e5f540d34d89c5c7c6074f80f611abd2c6025d9b81ef7 \
        sh -c "
            chown -R $host_uid:$host_gid /var/maven/.m2 && \
            exec setpriv --reuid=$host_uid --regid=$host_gid --clear-groups \
                mvn -Duser.home=/var/maven \"\$@\"
        " -- "$@"
}

# ---- Build + recreate a docker compose service ------------------------------
# Runs from the apps dir so the compose project name is "apps" (matching the
# images/containers the start script created). --force-recreate is essential:
# without it compose keeps the old container when the image tag is unchanged.
rebuild_image_and_recreate() {
    local service="$1"
    local container="$2"
    echo "  Rebuilding image and recreating container ($service)..."
    ( cd "$APPS_DIR" && docker compose build "$service" && docker compose --env-file "$PROJECT_ROOT/dev-environment/trino/.env" --env-file "$PROJECT_ROOT/dev-environment/superset/.env" up -d --force-recreate --no-deps "$service" )
    wait_healthy "$container"
}

# Poll until the container reports healthy (or has no healthcheck / times out).
wait_healthy() {
    local container="$1"
    local status i=0
    printf "  waiting for %s" "$container"
    while true; do
        status=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$container" 2>/dev/null || echo "missing")
        case "$status" in
            healthy) echo " ... healthy ✓"; return 0 ;;
            none)    echo " ... started (no healthcheck) ✓"; return 0 ;;
            missing) echo " ... NOT FOUND ✗"; return 1 ;;
        esac
        i=$((i + 1))
        if [ "$i" -gt 120 ]; then echo " ... TIMEOUT (status=$status) ✗"; return 1; fi
        printf "."
        sleep 3
    done
}

# Poll an HTTP endpoint until it answers 2xx, for at most <seconds>. Returns 1 on timeout.
wait_http_ready() {
    local name="$1" url="$2" seconds="$3" i=0
    printf "  waiting for %s readiness" "$name"
    until curl -s -f -o /dev/null "$url"; do
        i=$((i + 1))
        if [ "$i" -gt "$seconds" ]; then echo " ... TIMEOUT ($url) ✗"; return 1; fi
        printf "."
        sleep 1
    done
    echo " ... ready ✓"
}

echo "======================================================"
echo "CIVITAS/CORE Platform - Update dev containers"
echo "  frontend=$DO_FRONTEND  backend=$DO_BACKEND  config-adapter=$DO_CONFIG  service-gateway=$DO_GATEWAY  nifi=$DO_NIFI"
[ "$NO_CLEAN" = "true" ] && echo "  (incremental build: no 'clean')"
echo "======================================================"
echo

# ---- config-adapter (pre-built fat JAR via -Pdist) --------------------------
if [ "$DO_CONFIG" = "true" ]; then
    echo "== config-adapter =="
    echo "  Building config-adapter JAR (containerized Maven)..."
    mvn_in_container "$PROJECT_ROOT/config-adapter" $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION -Pdist -q
    rebuild_image_and_recreate config-adapter civitas-config-adapter
    # The connection test runs from the same JAR in a container of its own.
    rebuild_image_and_recreate connection-tester civitas-connection-tester
    echo
fi

# ---- portal-backend (model-forge cache warm + pre-built fat JAR) -------------
if [ "$DO_BACKEND" = "true" ]; then
    echo "== portal-backend =="
    # portal-model is a backend dependency resolved from the shared .m2 cache; rebuild it first so a
    # changed model (new entity/saga-payload field) is picked up. Not gated by --skip-model-forge —
    # that flag is about model-forge, a separate module.
    echo "  Building portal-model ($DEV_VERSION) — backend dependency..."
    mvn_in_container "$PROJECT_ROOT/portal-model" $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION -q
    if [ "$SKIP_MODEL_FORGE" = "false" ]; then
        echo "  Building model-forge ($DEV_VERSION) — backend dependency..."
        mvn_in_container "$PROJECT_ROOT/model-forge" $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION \
            -Dspotless.check.skip=true -Dspotbugs.skip=true -q
    else
        # The backend build below asks for core-model-forge-*:$DEV_VERSION, and the skipped build
        # above is its only producer — no registry holds that coordinate. Fail here rather than in
        # the -q backend build, whose Maven resolution error carries no context.
        if ! docker run --rm -v "$MVN_CACHE_VOLUME:${CP}var/maven/.m2" maven:3.10.2-eclipse-temurin-25@sha256:fdb6138e3d3600784c9e5f540d34d89c5c7c6074f80f611abd2c6025d9b81ef7 \
            sh -c "test -d ${CP}var/maven/.m2/repository/de/civitascore/core-model-forge-spring-boot-starter/$DEV_VERSION"; then
            echo "ERROR: --skip-model-forge needs model-forge $DEV_VERSION in the Maven cache,"
            echo "       and it is not there. Run once without --skip-model-forge."
            exit 1
        fi
        echo "  (--skip-model-forge) reusing the cached model-forge ($DEV_VERSION)"
    fi
    echo "  Building portal-backend JAR (containerized Maven)..."
    mvn_in_container "$PROJECT_ROOT/portal-backend" $MVN_CLEAN package -DskipTests -DskipITs \
        -Dconfig-adapter.version=$DEV_VERSION -Dportal-model.version=$DEV_VERSION -Dmodel-forge.version=$DEV_VERSION -q
    rebuild_image_and_recreate portal-backend civitas-portal-backend
    echo
fi

# ---- service gateway (pre-built jar, profile "health") ----------------------
if [ "$DO_GATEWAY" = "true" ]; then
    echo "== service-gateway =="
    echo "  Building service-gateway jar (containerized Maven)..."
    mvn_in_container "$PROJECT_ROOT/service-gateway" $MVN_CLEAN package -DskipTests -DskipITs -q
    rebuild_image_and_recreate service-gateway civitas-service-gateway
    # The image has no HEALTHCHECK (no curl in the image), so wait_healthy only sees "started".
    # Check readiness on the management port; fail when the gateway does not become ready.
    wait_http_ready "service-gateway" "http://localhost:8096/actuator/health/readiness" 60
    echo
fi

# ---- NiFi NARs (mounted into NiFi's autoload directory) --------------------
# nifi/docker-compose.yml mounts nifi/extensions as nar_extensions. The NARs keep
# their version from build to build, so NiFi only picks the new ones up on a
# restart. If the running container mounts another directory (for example from a
# removed git worktree), it is recreated from this checkout instead; the flows
# stay, they live in the nifi_conf volume.
if [ "$DO_NIFI" = "true" ]; then
    echo "== nifi (FROST, HTTP and NGSI-LD NARs) =="
    echo "  Building the NiFi NARs (containerized Maven)..."
    mvn_in_container "$PROJECT_ROOT/nifi-extensions" $MVN_CLEAN package -DskipTests -q
    for nar in nifi-frost-nar nifi-http-nar nifi-ngsild-nar; do
        rm -f "$SCRIPT_DIR/nifi/extensions/$nar"-*.nar
        cp "$PROJECT_ROOT/nifi-extensions/$nar/target/$nar"-*.nar "$SCRIPT_DIR/nifi/extensions/"
    done
    echo "  NARs copied to nifi/extensions"
    if [ "$(docker inspect -f '{{.State.Running}}' civitas-nifi 2>/dev/null)" = "true" ]; then
        expected="$(cd "$SCRIPT_DIR/nifi/extensions" && pwd -P)"
        mounted="$(docker inspect -f '{{range .Mounts}}{{if eq .Destination "/opt/nifi/nifi-current/nar_extensions"}}{{.Source}}{{end}}{{end}}' civitas-nifi)"
        if [ "$mounted" != "$expected" ]; then
            echo "  NiFi mounts $mounted, not this checkout; recreating the container..."
            (cd "$SCRIPT_DIR/nifi" && docker compose up -d --force-recreate nifi >/dev/null)
        else
            echo "  Restarting NiFi to load the new NARs..."
            docker restart civitas-nifi >/dev/null
        fi
        wait_healthy civitas-nifi
    else
        echo "  NiFi is not running; start-portal-dev.sh loads the NARs on its next start."
    fi
    echo
fi

# ---- portal-frontend (build happens inside the Docker image) ----------------
if [ "$DO_FRONTEND" = "true" ]; then
    echo "== portal-frontend =="
    rebuild_image_and_recreate portal-frontend civitas-portal-frontend
    echo
fi

echo "======================================================"
echo "Update complete."
echo "  Logs: cd dev-environment/apps && docker compose logs -f <service>"
echo "======================================================"
