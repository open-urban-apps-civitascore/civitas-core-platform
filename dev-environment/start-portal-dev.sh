#!/bin/bash
# CIVITAS CORE Platform - Portal Development Start Script
#
# This script starts the infrastructure services required for portal development
# and optionally starts the config-adapter and portal-backend either as Docker
# containers (default) or allows manual startup in an IDE for debugging.
#
# Structure:
#   Phase 1: Prerequisites check
#   Phase 2: Interactive questions (collected up front, before any Docker output)
#   Phase 3: Infrastructure startup (Docker services)
#   Phase 4: Application build & start (Docker containers or IDE)
#   Phase 5: Smoke test
#   Phase 6: Service URLs & info

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

OS_TYPE=$(uname -s)

# ---- Docker-on-Windows path helpers ---------------------------------
# Git Bash / MSYS rewrites a lone "/foo" command-line arg into a Windows path
# (e.g. C:/Program Files/Git/foo), which corrupts container-internal paths passed to
# `docker run` (-w, -v targets, in-container tool args). A leading "//" is left untouched
# by MSYS and still resolves to "/foo" inside Linux. Bind-mount HOST paths additionally
# need to be real Windows paths, so convert them with cygpath. On Linux/macOS CP="/" and
# winhost() is a plain echo, so behaviour there is byte-for-byte unchanged.
CP="/"
case "$OS_TYPE" in MINGW*|MSYS*|CYGWIN*) CP="//" ;; esac
winhost() { case "$OS_TYPE" in MINGW*|MSYS*|CYGWIN*) cygpath -m "$1" ;; *) printf '%s' "$1" ;; esac; }

# ---- CLI Arguments ---------------------------------------------------

authz_arg=""
config_adapter_arg=""
backend_arg=""
frontend_arg=""
keycloak_secret_arg="dev-only-portal-frontend-secret"
skip_build_arg=""
no_clean_arg=""

# Optional infra services (default: start them). These are Kafka-decoupled from the modeling
# path (frontend → APISIX → backend → Keycloak/Postgres/Kafka), so they
# can be skipped when you only need to model DataStructures/Datasets/Pipelines and don't deploy.
# Turned off by --no-frost/--no-geoserver/--no-nifi/--no-trino/--no-superset, or all at once (plus
# config-adapter) by --modeling.
START_FROST=true
START_GEOSERVER=true
START_NIFI=true
# NGSI-LD stack (Scorpio broker and its PostGIS database); off with --no-ngsild.
START_NGSILD=true
# Trino (SQL query layer) and Superset (dashboards) are independent stacks. Both start by default.
START_TRINO=true
START_SUPERSET=true
# Model Forge Admin UI — the registry console (dev-environment/apps: model-forge-admin-ui on :8094,
# pointed at portal-backend's model_forge schema). Part of the MODELING path (it inspects/edits what
# modeling creates), so it stays ON under --modeling; turn it off with --no-admin-ui.
START_ADMIN_UI=true
# pgAdmin — optional web DB console for the portal Postgres (schemas public + model_forge). OFF by
# default (it is a debugging convenience, not part of any path); enable with --pgadmin (:5050).
START_PGADMIN=false

usage() {
    echo "Usage: $(basename "$0") [OPTIONS]"
    echo
    echo "Options:"
    echo "  --authz=full|allowall            AuthZ mode (default: prompt, default answer: allowall)"
    echo "  --config-adapter=auto|cmd|ide|none  Config Adapter startup (default: prompt)"
    echo "                                   auto = Docker container (recommended)"
    echo "                                   cmd  = command line (java -jar, requires Java 25+)"
    echo "                                   ide  = manual/IDE debugging (requires Java 25+)"
    echo "                                   none = do not start it (alias: --no-config-adapter)"
    echo "  --backend=auto|cmd|ide           Portal Backend startup (default: prompt)"
    echo "                                   auto = Docker container (recommended)"
    echo "                                   cmd  = command line (mvn spring-boot:run, requires Java 25+)"
    echo "                                   ide  = manual/IDE debugging (requires Java 25+)"
    echo "  --frontend=auto|cmd|manual       Portal Frontend startup (default: prompt)"
    echo "                                   auto = Docker container (production build)"
    echo "                                   cmd  = command line (pnpm dev, requires Node.js)"
    echo "  --keycloak-secret=SECRET         Keycloak client secret for portal-frontend"
    echo "  --skip-build                     Reuse the already-built JARs/images and just"
    echo "                                   (re)start the containers (no Maven build, no"
    echo "                                   'docker build'). Use after a first full run when"
    echo "                                   nothing changed — much faster startup."
    echo "  --no-clean                       Incremental Maven build (drop 'clean'); only"
    echo "                                   changed modules recompile (default: clean build)."
    echo "  --no-frost                       Do not start the FROST server"
    echo "  --no-geoserver                   Do not start GeoServer"
    echo "  --no-nifi                        Do not start Apache NiFi"
    echo "  --no-ngsild                      Do not start the NGSI-LD stack (Scorpio)"
    echo "  --no-trino                       Do not start Trino"
    echo "  --no-superset                    Do not start Superset"
    echo "  --no-config-adapter              Do not start the Config Adapter"
    echo "  --no-admin-ui                    Do not start the Model Forge Admin UI (:8094)"
    echo "  --pgadmin                        Also start pgAdmin (optional DB console, :5050)"
    echo "  --modeling                       Modeling-only: skip config-adapter, NiFi, FROST,"
    echo "                                   GeoServer, Trino and Superset (the deployment side). They"
    echo "                                   are Kafka-decoupled, so modeling DataStructures/Datasets/"
    echo "                                   Pipelines still works."
    echo "  -h, --help                       Show this help message"
    echo
    echo "Examples:"
    echo "  $0 --authz=allowall --config-adapter=auto --backend=auto --frontend=auto"
    echo "  $0 --config-adapter=cmd --backend=cmd --frontend=manual"
    echo "  $0 --backend=auto --frontend=auto --modeling      # just the modeling stack"
    echo "  $0 --backend=auto --keycloak-secret=abc123"
    exit 0
}

while [ $# -gt 0 ]; do
    case "$1" in
        --authz=*)
            val="${1#*=}"
            case "$val" in
                full)     authz_arg="1" ;;
                allowall) authz_arg="2" ;;
                *) echo "ERROR: --authz must be 'full' or 'allowall'"; exit 1 ;;
            esac ;;
        --config-adapter=*)
            val="${1#*=}"
            case "$val" in
                auto) config_adapter_arg="1" ;;
                cmd)  config_adapter_arg="2" ;;
                ide)  config_adapter_arg="3" ;;
                none) config_adapter_arg="0" ;;
                *) echo "ERROR: --config-adapter must be 'auto', 'cmd', 'ide', or 'none'"; exit 1 ;;
            esac ;;
        --no-config-adapter) config_adapter_arg="0" ;;
        --no-frost)     START_FROST=false ;;
        --no-geoserver) START_GEOSERVER=false ;;
        --no-nifi)      START_NIFI=false ;;
        --no-ngsild)    START_NGSILD=false ;;
        --no-trino)     START_TRINO=false ;;
        --no-superset)  START_SUPERSET=false ;;
        --no-admin-ui)  START_ADMIN_UI=false ;;
        --pgadmin)      START_PGADMIN=true ;;
        --modeling)
            # Modeling-only: skip the deployment side. Only default the config-adapter to "none"
            # so an explicit --config-adapter=... still wins.
            [ -z "$config_adapter_arg" ] && config_adapter_arg="0"
            START_FROST=false; START_GEOSERVER=false; START_NIFI=false; START_NGSILD=false; START_TRINO=false; START_SUPERSET=false ;;
        --backend=*)
            val="${1#*=}"
            case "$val" in
                auto) backend_arg="1" ;;
                cmd)  backend_arg="2" ;;
                ide)  backend_arg="3" ;;
                *) echo "ERROR: --backend must be 'auto', 'cmd', or 'ide'"; exit 1 ;;
            esac ;;
        --frontend=*)
            val="${1#*=}"
            case "$val" in
                auto)   frontend_arg="1" ;;
                cmd)    frontend_arg="2" ;;
                manual) frontend_arg="3" ;;
                *) echo "ERROR: --frontend must be 'auto', 'cmd', or 'manual'"; exit 1 ;;
            esac ;;
        --keycloak-secret=*)
            keycloak_secret_arg="${1#*=}" ;;
        --skip-build) skip_build_arg="true" ;;
        --no-clean) no_clean_arg="true" ;;
        -h|--help) usage ;;
        *)
            echo "ERROR: Unknown option: $1"
            echo "Run with --help for usage."
            exit 1 ;;
    esac
    shift
done

# ---- Build vs. reuse -------------------------------------------------
# By default every run rebuilds the Maven artifacts (clean) and the Docker images.
# --skip-build reuses the already-built JARs/images and only (re)starts the containers.
SKIP_BUILD="${skip_build_arg:-false}"
if [ "$SKIP_BUILD" = "true" ]; then COMPOSE_BUILD=""; else COMPOSE_BUILD="--build"; fi
# --no-clean drops the Maven 'clean' goal for incremental builds. Default keeps 'clean',
# so an unchanged invocation behaves exactly as before.
NO_CLEAN="${no_clean_arg:-false}"
if [ "$NO_CLEAN" = "true" ]; then MVN_CLEAN=""; else MVN_CLEAN="clean"; fi
# Wrapper around mvn_in_container that no-ops when --skip-build is set.
mvn_build() {
    if [ "$SKIP_BUILD" = "true" ]; then
        echo "  (--skip-build) reusing existing artifacts, skipping build of ${1##*/}"
        return 0
    fi
    mvn_in_container "$@"
}

echo "======================================================"
echo "CIVITAS CORE Platform - Portal Development Setup"
echo "======================================================"
echo

# ---- Phase 1: Prerequisites -----------------------------------------

echo "Checking prerequisites..."

# Docker (always required)
if ! command -v docker >/dev/null 2>&1; then
    echo "ERROR: Docker is not installed."
    exit 1
fi
echo "  Docker found"

# Docker Compose v2 (always required)
if docker compose version >/dev/null 2>&1; then
    DOCKER_COMPOSE="docker compose"
    echo "  Docker Compose v2 found"
else
    echo "ERROR: Docker Compose v2 is required (docker compose)."
    exit 1
fi

# Java — only required for cmd/IDE mode (running services locally with Java 25+).
# Docker mode uses containerized Maven (JDK 25 inside Docker) — no local Java needed.
JAVA_AVAILABLE=false
if command -v java >/dev/null 2>&1; then
    # Auto-detect JDK if JAVA_HOME not set or invalid.
    # Supports Temurin, OpenJDK, Oracle, GraalVM, SDKMAN-installed JDKs (25+).
    if [ -z "$JAVA_HOME" ] || [ ! -x "$JAVA_HOME/bin/java" ]; then
        JAVA_HOME=""
        if [ "$OS_TYPE" = "Darwin" ]; then
            # macOS: java_home returns the highest installed JDK
            if [ -x /usr/libexec/java_home ]; then
                JAVA_HOME=$(/usr/libexec/java_home 2>/dev/null || true)
            fi
        else
            # Linux / WSL: search common JDK locations, pick newest >= 25
            best_ver=0
            for jdk_dir in /usr/lib/jvm/temurin-*-jdk-* \
                            /usr/lib/jvm/java-*-openjdk-* \
                            /usr/lib/jvm/jdk-* \
                            /usr/lib/jvm/graalvm-* \
                            "$HOME/.sdkman/candidates/java"/*/; do
                if [ -x "$jdk_dir/bin/java" ]; then
                    ver=$("$jdk_dir/bin/java" -version 2>&1 | awk -F '"' '/version/ {print $2}' | cut -d'.' -f1)
                    if [ "$ver" -ge 25 ] 2>/dev/null && [ "$ver" -gt "$best_ver" ]; then
                        best_ver=$ver
                        JAVA_HOME="$jdk_dir"
                    fi
                fi
            done
        fi
        if [ -n "$JAVA_HOME" ]; then
            export JAVA_HOME
            export PATH="$JAVA_HOME/bin:$PATH"
        fi
    else
        # JAVA_HOME was already set — ensure PATH is consistent
        export PATH="$JAVA_HOME/bin:$PATH"
    fi
    JAVA_VERSION=$(java -version 2>&1 | awk -F '"' '/version/ {print $2}' | cut -d'.' -f1)
    if [ "$JAVA_VERSION" -ge 25 ] 2>/dev/null; then
        JAVA_AVAILABLE=true
        echo "  Java $JAVA_VERSION found (JAVA_HOME=${JAVA_HOME:-system default})"
    else
        echo "  Java $JAVA_VERSION found (Java 25+ needed for cmd/IDE mode only)"
        JAVA_AVAILABLE=false
    fi
else
    echo "  Java not found (not required for Docker mode — containerized Maven is used)"
fi

# Maven — only required for cmd/IDE mode (local builds).
# Docker mode uses containerized Maven inside a JDK 25 container.
MVN_AVAILABLE=false
if command -v mvn >/dev/null 2>&1; then
    MVN_VERSION=$(mvn -version 2>&1 | awk '/Apache Maven/ {print $3; exit}')
    MVN_MAJOR=$(echo "$MVN_VERSION" | cut -d'.' -f1)
    MVN_MINOR=$(echo "$MVN_VERSION" | cut -d'.' -f2)
    if [ "$MVN_MAJOR" -gt 3 ] || { [ "$MVN_MAJOR" -eq 3 ] && [ "$MVN_MINOR" -ge 6 ]; }; then
        MVN_AVAILABLE=true
        echo "  Maven $MVN_VERSION found"
    else
        echo "  Maven $MVN_VERSION found (3.6+ needed for cmd/IDE mode)"
    fi
else
    echo "  Maven not found (not required for Docker mode — containerized Maven is used)"
fi

# Node.js (for frontend)
if ! command -v node >/dev/null 2>&1; then
    echo "  WARNING: Node.js is not installed. Frontend cannot be started."
    NODE_AVAILABLE=false
else
    NODE_VERSION=$(node -v | sed 's/v//' | cut -d'.' -f1)
    if [ "$NODE_VERSION" -lt 18 ] 2>/dev/null; then
        echo "  WARNING: Node.js 18+ recommended. Found Node.js $NODE_VERSION."
    fi
    echo "  Node.js $(node -v) found"
    NODE_AVAILABLE=true
fi

# pnpm (for frontend)
if ! command -v pnpm >/dev/null 2>&1; then
    echo "  WARNING: pnpm is not installed. Frontend cannot be started."
    PNPM_AVAILABLE=false
else
    echo "  pnpm $(pnpm -v) found"
    PNPM_AVAILABLE=true
fi

echo

# ---- Containerized Maven Helper ------------------------------------
# Runs Maven inside a JDK 25 container so the host doesn't need Java 25.
# Uses a named Docker volume for the Maven cache to speed up subsequent builds.

MVN_CACHE_VOLUME="civitas-dev-mvn-cache"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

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
        --network civitas-network \
        --memory="${MAVEN_CONTAINER_MEMORY:-2g}" \
        --cpus="${MAVEN_CONTAINER_CPUS:-4}" \
        -v "$(winhost "$PROJECT_ROOT"):${CP}project" \
        -v "$MVN_CACHE_VOLUME:${CP}var/maven/.m2" \
        -e "MAVEN_CONFIG=${CP}var/maven/.m2" \
        -e "MAVEN_OPTS=${MAVEN_CONTAINER_OPTS:--Xms256m -Xmx1280m -XX:MaxMetaspaceSize=384m}" \
        -w "${CP}project/$rel_path" \
        maven:3.10.2-eclipse-temurin-25@sha256:fdb6138e3d3600784c9e5f540d34d89c5c7c6074f80f611abd2c6025d9b81ef7 \
        sh -c "
            chown -R $host_uid:$host_gid /var/maven/.m2 && \
            exec setpriv --reuid=$host_uid --regid=$host_gid --clear-groups \
                mvn -Duser.home=/var/maven \"\$@\"
        " -- "$@"
}

# ---- Terminal Helper -----------------------------------------------
# Opens a command in a new terminal window, with platform-specific support.
# Falls back to background execution with log redirection.

start_in_new_terminal() {
    local title="$1"
    local script="$2"
    local logfile="$3"  # optional: log file for background fallback
    if [ "$OS_TYPE" = "Darwin" ]; then
        osascript -e "tell application \"Terminal\" to do script \"bash -l '$script'\"" 2>/dev/null && return 0
    else
        if command -v ptyxis >/dev/null 2>&1; then
            ptyxis -- bash -l "$script" >/dev/null 2>&1 & disown
            return 0
        fi
        gnome-terminal --title="$title" -- bash -l "$script" 2>/dev/null && return 0
        xterm -T "$title" -e "bash -l '$script'" 2>/dev/null && return 0
    fi
    # Fallback: run in background with log redirection
    if [ -n "$logfile" ]; then
        echo "  No terminal emulator available. Starting in background (log: $logfile)..."
        bash -l "$script" > "$logfile" 2>&1 &
    else
        echo "  No terminal emulator available. Starting in background..."
        bash -l "$script" &
    fi
}

# ---- Phase 2: Interactive Questions (all up front) -------------------

echo "======================================================"
echo "Configuration"
echo "======================================================"
echo

# Q1: AuthZ mode
if [ -n "$authz_arg" ]; then
    authz_option="$authz_arg"
    echo "Authorization: $([ "$authz_option" = "1" ] && echo 'full' || echo 'allow-all') (--authz)"
else
    echo "How should authorization work?"
    echo
    echo "  1) Full AuthZ (enforce permissions per endpoint)"
    echo "  2) Allow-all (any logged-in user can do anything)  [default]"
    echo
    read -p "Select option [1/2] (default: 2): " authz_option
    authz_option="${authz_option:-2}"
fi

echo

# Q2: Config Adapter mode
if [ -n "$config_adapter_arg" ]; then
    config_adapter_option="$config_adapter_arg"
    case "$config_adapter_option" in
        0) echo "Config Adapter: disabled (--config-adapter=none)" ;;
        1) echo "Config Adapter: Docker (--config-adapter=auto)" ;;
        2) echo "Config Adapter: Command line (--config-adapter=cmd)" ;;
        3) echo "Config Adapter: IDE (--config-adapter=ide)" ;;
    esac
else
    echo "How would you like to start the Config Adapter?"
    echo
    echo "  1) Docker (build & run as container)  [recommended]"
    echo "  2) Command line (java -jar in terminal — requires Java 25+)"
    echo "  3) Manual / IDE (for debugging — requires Java 25+)"
    echo "  0) None (skip — not needed for modeling; it only deploys to NiFi/FROST/GeoServer)"
    echo
    read -p "Select option [1/2/3/0]: " config_adapter_option
fi

echo

# Q3: Backend mode
if [ -n "$backend_arg" ]; then
    backend_option="$backend_arg"
    case "$backend_option" in
        1) echo "Portal Backend: Docker (--backend=auto)" ;;
        2) echo "Portal Backend: Command line (--backend=cmd)" ;;
        3) echo "Portal Backend: IDE (--backend=ide)" ;;
    esac
else
    echo "How would you like to start the Portal Backend?"
    echo
    echo "  1) Docker (build & run as container)  [recommended]"
    echo "  2) Command line (mvn spring-boot:run in terminal — requires Java 25+)"
    echo "  3) Manual / IDE (for debugging — requires Java 25+)"
    echo
    read -p "Select option [1/2/3]: " backend_option
fi

echo

# Validate Java 25+ and Maven availability if cmd or ide mode was selected
if [ "$config_adapter_option" = "2" ] || [ "$config_adapter_option" = "3" ] || \
   [ "$backend_option" = "2" ] || [ "$backend_option" = "3" ]; then
    if [ "$JAVA_AVAILABLE" = false ]; then
        echo "ERROR: cmd/IDE mode requires Java 25+. Install any JDK >= 25 (Temurin, OpenJDK, Oracle, GraalVM) or set JAVA_HOME."
        exit 1
    fi
    if [ "$MVN_AVAILABLE" = false ]; then
        echo "ERROR: cmd/IDE mode requires Maven 3.6+. Install Maven or use Docker mode instead."
        exit 1
    fi
fi

# Q4: Frontend — .env.local setup + Keycloak secret + mode
FRONTEND_DIR="$SCRIPT_DIR/../portal-frontend"
keycloak_secret=""

if [ ! -f "$FRONTEND_DIR/.env.local" ]; then
    if [ -f "$FRONTEND_DIR/.env.local.template" ]; then
        echo "Creating .env.local from template..."
        cp "$FRONTEND_DIR/.env.local.template" "$FRONTEND_DIR/.env.local"
        echo "  .env.local created"
    else
        echo "WARNING: .env.local.template not found in portal-frontend/"
    fi
fi

if [ -f "$FRONTEND_DIR/.env.local" ]; then
    CURRENT_SECRET=$(grep '^KEYCLOAK_CLIENT_SECRET=' "$FRONTEND_DIR/.env.local" | cut -d'=' -f2)
    if [ "$CURRENT_SECRET" = "dev-only-portal-frontend-secret" ] || [ -z "$CURRENT_SECRET" ]; then
        if [ -n "$keycloak_secret_arg" ]; then
            keycloak_secret="$keycloak_secret_arg"
        else
            echo
            echo "The Keycloak client secret is not configured in .env.local."
            echo "You can find it in Keycloak Admin (http://localhost:8080):"
            echo "  Realm: civitas-core > Clients > portal-frontend > Credentials"
            echo
            read -p "Enter Keycloak client secret (or press Enter to skip): " keycloak_secret
        fi
        if [ -n "$keycloak_secret" ]; then
            perl -i -pe "s|^KEYCLOAK_CLIENT_SECRET=.*|KEYCLOAK_CLIENT_SECRET=$keycloak_secret|" "$FRONTEND_DIR/.env.local"
            echo "  Keycloak client secret updated in .env.local"
        else
            echo "  Skipped. Update KEYCLOAK_CLIENT_SECRET in portal-frontend/.env.local before using the frontend."
        fi
    fi
fi

echo

frontend_option=""
if [ -n "$frontend_arg" ]; then
    frontend_option="$frontend_arg"
    case "$frontend_option" in
        1) echo "Portal Frontend: Docker (--frontend=auto)" ;;
        2) echo "Portal Frontend: Command line (--frontend=cmd)" ;;
        3) echo "Portal Frontend: Manual (--frontend=manual)" ;;
    esac
else
    echo "How would you like to start the Portal Frontend?"
    echo
    echo "  1) Docker (build & run as container)  [recommended]"
    if [ "$NODE_AVAILABLE" = true ] && [ "$PNPM_AVAILABLE" = true ]; then
        echo "  2) Command line (pnpm dev in terminal)"
    else
        echo "  2) Command line (pnpm dev — NOT AVAILABLE: Node.js/pnpm missing)"
    fi
    echo "  3) Manual (start later)"
    echo
    read -p "Select option [1/2/3]: " frontend_option
fi

# Validate cmd mode requires Node/pnpm
if [ "$frontend_option" = "2" ]; then
    if [ "$NODE_AVAILABLE" = false ] || [ "$PNPM_AVAILABLE" = false ]; then
        echo "ERROR: Command-line frontend mode requires Node.js and pnpm."
        exit 1
    fi
fi

# Print configuration summary
echo
echo "------------------------------------------------------"
echo "Configuration Summary"
echo "------------------------------------------------------"
echo "  AuthZ mode:      $([ "$authz_option" = "1" ] && echo 'Full AuthZ' || echo 'Allow-all')"
case "$config_adapter_option" in
    0) echo "  Config Adapter:  disabled" ;;
    1) echo "  Config Adapter:  Docker" ;;
    2) echo "  Config Adapter:  Command line" ;;
    3) echo "  Config Adapter:  Manual/IDE" ;;
esac
case "$backend_option" in
    1) echo "  Portal Backend:  Docker" ;;
    2) echo "  Portal Backend:  Command line" ;;
    3) echo "  Portal Backend:  Manual/IDE" ;;
esac
case "$frontend_option" in
    1) echo "  Portal Frontend: Docker" ;;
    2) echo "  Portal Frontend: Command line" ;;
    3) echo "  Portal Frontend: Manual" ;;
esac
skipped_infra=""
[ "$START_FROST" = "true" ]     || skipped_infra="$skipped_infra FROST"
[ "$START_GEOSERVER" = "true" ] || skipped_infra="$skipped_infra GeoServer"
[ "$START_NIFI" = "true" ]      || skipped_infra="$skipped_infra NiFi"
[ "$START_TRINO" = "true" ]     || skipped_infra="$skipped_infra Trino"
[ "$START_SUPERSET" = "true" ]  || skipped_infra="$skipped_infra Superset"
[ "$START_ADMIN_UI" = "true" ]  || skipped_infra="$skipped_infra Admin-UI"
[ -n "$skipped_infra" ] && echo "  Skipped infra:  $skipped_infra"
[ "$START_ADMIN_UI" = "true" ]  && echo "  Model Forge Admin UI: http://localhost:8094"
[ "$START_PGADMIN" = "true" ]   && echo "  pgAdmin:              http://localhost:5050 (admin@civitas.com / admin)"
echo "------------------------------------------------------"
echo

DEV_VERSION="1.0.0-dev"
BACKEND_MODULE_VERSIONS=("-Dconfig-adapter.version=$DEV_VERSION" "-Dportal-model.version=$DEV_VERSION" "-Dmodel-forge.version=$DEV_VERSION")

# ---- Phase 3: Infrastructure Startup --------------------------------

echo "Ensuring Docker network exists..."
docker network create civitas-network 2>/dev/null && \
    echo "  Created civitas-network" || \
    echo "  civitas-network already exists"

echo
echo "Starting infrastructure services..."
echo "  - Kafka (KRaft) + Kafka UI"
echo "  - Shared PostgreSQL/PostGIS (all service databases) + Flyway migrations"
echo "  - Keycloak"
echo "  - APISIX + etcd"
echo "  - OPA + AuthZ Repository"
echo "  - FROST Server"
echo "  - Apache NiFi"
echo "  - Trino"
echo "  - Superset"
echo

# The shared PostGIS server provisions the databases and roles used by these stacks.
# Seed the example env files before starting it so custom passwords stay consistent.
for env_dir in frost geoserver trino superset; do
    if [ ! -f "$SCRIPT_DIR/$env_dir/.env" ] && [ -f "$SCRIPT_DIR/$env_dir/.env.example" ]; then
        cp "$SCRIPT_DIR/$env_dir/.env.example" "$SCRIPT_DIR/$env_dir/.env"
        echo "  Created $env_dir/.env from .env.example"
    fi
done
if [ "${GEOSERVER_DB_PASSWORD+x}" != x ]; then
    GEOSERVER_DB_PASSWORD=$(sed -n 's/^GEOSERVER_DB_PASSWORD=//p' "$SCRIPT_DIR/geoserver/.env" | tail -n 1)
    export GEOSERVER_DB_PASSWORD
fi

cd "$SCRIPT_DIR/postgres"
# Remove the old `postgres-portal` service container during the rename to
# `postgis-dev-env`. It uses the same persistent volume, so the data stays intact.
$DOCKER_COMPOSE \
    --env-file "$SCRIPT_DIR/frost/.env" \
    --env-file "$SCRIPT_DIR/geoserver/.env" \
    --env-file "$SCRIPT_DIR/superset/.env" \
    --env-file "$SCRIPT_DIR/trino/.env" \
    up -d --remove-orphans
echo "  PostgreSQL started"

# Run Flyway migrations to ensure database schema exists.
# AuthZ Repository shares the portal_backend database but doesn't own the schema —
# portal-backend's Flyway migrations create the tables. Running them here ensures
# AuthZ services can query the database on a cold start (before the backend runs).
# Flyway is idempotent — already-applied migrations are skipped automatically.
PG_READY=false
for i in $(seq 1 30); do
    if docker exec postgis-dev-env pg_isready -U admin -d portal_backend -q 2>/dev/null; then
        PG_READY=true
        break
    fi
    sleep 1
done
if [ "$PG_READY" = false ]; then
    echo "  ERROR: PostgreSQL not ready after 30s"
    exit 1
fi

# Ensure all shared service databases have completed initialization before starting consumers.
for database_name in keycloak sensorthings geoserver model_forge_admin nifi_demo; do
    DATABASE_READY=false
    for i in $(seq 1 30); do
        if docker exec postgis-dev-env psql -U admin -d portal_backend -tAc \
            "SELECT 1 FROM pg_database WHERE datname='$database_name'" 2>/dev/null | grep -q 1; then
            DATABASE_READY=true
            break
        fi
        sleep 1
    done
    if [ "$DATABASE_READY" = false ]; then
        echo "  ERROR: Shared database '$database_name' was not created."
        echo "         Check: cd dev-environment/postgres && docker compose logs postgis-dev-env"
        exit 1
    fi
done

# Ensure the Flowable saga database exists (config-adapter's embedded engine).
# PostgreSQL has no "CREATE DATABASE IF NOT EXISTS", so guard with a catalog check.
# On a fresh volume the database is created race-free by postgres/initdb/; this block
# covers PRE-EXISTING volumes (created before Flowable was introduced) where the init
# scripts no longer run. It also retries: pg_isready can report "ready" while the
# entrypoint is still finishing its bootstrap, so a single CREATE DATABASE may transiently
# fail — we retry instead of silently warning. Idempotent, same spirit as Flyway below.
echo "  Ensuring Flowable database exists..."
FLOWABLE_DB_READY=false
for i in $(seq 1 10); do
    if docker exec postgis-dev-env psql -U admin -d portal_backend -tAc \
        "SELECT 1 FROM pg_database WHERE datname='flowable'" 2>/dev/null | grep -q 1; then
        echo "  Flowable database already present"
        FLOWABLE_DB_READY=true
        break
    fi
    CREATE_OUTPUT=$(docker exec postgis-dev-env psql -U admin -d portal_backend -c \
        "CREATE DATABASE flowable OWNER admin" 2>&1)
    if echo "$CREATE_OUTPUT" | grep -q "CREATE DATABASE"; then
        echo "  Flowable database created"
        FLOWABLE_DB_READY=true
        break
    fi
    # A concurrent creator (init script / another start) may have won the race meanwhile.
    if echo "$CREATE_OUTPUT" | grep -q "already exists"; then
        echo "  Flowable database already present"
        FLOWABLE_DB_READY=true
        break
    fi
    sleep 1
done
if [ "$FLOWABLE_DB_READY" = false ]; then
    echo "  ERROR: Could not create Flowable database after 10 attempts; last psql output:"
    echo "    $CREATE_OUTPUT"
    echo "  config-adapter will fail to start — create it manually with:"
    echo "    docker exec postgis-dev-env psql -U admin -d portal_backend -c 'CREATE DATABASE flowable OWNER admin'"
    exit 1
fi

# Trino reads PostGIS with postgis_trino_reader, not with GeoServer's account. The init script
# creates the role only on a fresh volume; it is idempotent, so run it at each start. This covers
# volumes from before the role and a changed POSTGIS_TRINO_READER_PASSWORD.
echo "  Ensuring the Trino reader role for PostGIS exists..."
if docker exec postgis-dev-env sh /docker-entrypoint-initdb.d/03-create-postgis-trino-reader.sh >/dev/null; then
    echo "  Trino reader role for PostGIS ready"
else
    echo "  WARNING: Could not set up postgis_trino_reader; Trino will not read PostGIS data."
fi

# The init script creates all service databases after the server becomes reachable.
# Wait for the last one so later services never race database provisioning.
echo "  Waiting for shared service databases..."
for database_name in keycloak sensorthings geoserver superset model_forge_admin nifi_demo; do
    DATABASE_READY=false
    for i in $(seq 1 30); do
        if docker exec postgis-dev-env psql -U admin -d portal_backend -tAc \
            "SELECT 1 FROM pg_database WHERE datname='$database_name'" 2>/dev/null | grep -q 1; then
            DATABASE_READY=true
            break
        fi
        sleep 1
    done
    if [ "$DATABASE_READY" = false ]; then
        echo "  ERROR: Shared database '$database_name' was not created."
        echo "         Check: cd dev-environment/postgres && docker compose logs postgis-dev-env"
        exit 1
    fi
done

# The migrations include Java classes, so Flyway compiles portal-backend. Install the modules it
# compiles against from this checkout first; without them Maven takes stale SNAPSHOTs from the cache.
echo "Building Java artifacts (containerized Maven)..."
if ! mvn_build "$SCRIPT_DIR/../portal-model" $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION -q; then
    echo "ERROR: Portal Model build failed"
    exit 1
fi
echo "  Portal Model built"
if ! mvn_build "$SCRIPT_DIR/../config-adapter" $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION -Pdist -q; then
    echo "ERROR: Config Adapter build failed"
    exit 1
fi
echo "  Config Adapter built"
# Also the source of the Admin UI fat JAR: the reactor build packages core-model-forge-admin-ui.
if ! mvn_build "$SCRIPT_DIR/../model-forge" $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION -Dspotless.check.skip=true -Dspotbugs.skip=true -q; then
    echo "ERROR: Model Forge build failed"
    exit 1
fi
echo "  Model Forge built"

echo "  Running database migrations..."
if mvn_in_container "$SCRIPT_DIR/../portal-backend" \
    "${BACKEND_MODULE_VERSIONS[@]}" \
    -Dflyway.url=jdbc:postgresql://postgis-dev-env:5432/portal_backend \
    -Dflyway.user=admin \
    -Dflyway.password=admin \
    -DskipTests compile flyway:migrate; then
    echo "  Database migrations complete"
else
    echo "  WARNING: Database migrations failed (AuthZ services may not work until backend starts)"
fi

cd "$SCRIPT_DIR/kafka"
$DOCKER_COMPOSE up -d
echo "  Kafka started"

cd "$SCRIPT_DIR/keycloak"
$DOCKER_COMPOSE up -d
echo "  Keycloak started"

# Apply AuthZ mode configuration
if [ "$authz_option" = "2" ]; then
    echo "  Configuring ALLOW-ALL mode (wildcard scope, null-permission data)"
    bash "$SCRIPT_DIR/../authz/rego/generate-allowall.sh"
    export OPA_DATA_DIR="../../authz/rego/data/backends-allowall"
    SEED_ROUTES_ALLOWALL="--allowall"
else
    SEED_ROUTES_ALLOWALL=""
    echo "  Configuring FULL AUTHZ mode (enforce permissions)"
fi

# Build AuthZ Repository JAR (required by its Dockerfile)
# Uses containerized Maven (JDK 25) so the host doesn't need Java 25 installed.
echo "Building AuthZ Repository..."
if ! mvn_build "$SCRIPT_DIR/../authz/repository" $MVN_CLEAN package -DskipTests -DskipITs -Dportal-model.version=$DEV_VERSION -q; then
    echo "ERROR: AuthZ Repository build failed"
    exit 1
fi
echo "  AuthZ Repository built successfully"

# Start AuthZ services (OPA + AuthZ Repository)
cd "$SCRIPT_DIR/apisix"
$DOCKER_COMPOSE -f docker-compose.authz.yml up -d $COMPOSE_BUILD
echo "  AuthZ services started (OPA + AuthZ Repository)"

# Start APISIX gateway
cd "$SCRIPT_DIR/apisix"
$DOCKER_COMPOSE up -d
echo "  APISIX started"

if [ "$START_FROST" = "true" ]; then
    cd "$SCRIPT_DIR/frost"
    if [ ! -f .env ] && [ -f .env.example ]; then
        cp .env.example .env
        echo "  Created frost/.env from .env.example (set FROST_DB_PASSWORD to change the password)"
    fi
    if $DOCKER_COMPOSE up -d 2>&1; then
        echo "  FROST Server started"
    else
        echo "  WARNING: FROST Server failed to start (may not support this architecture)"
        echo "           Portal development works fine without it."
    fi
else
    echo "  Skipping FROST Server (--no-frost/--modeling)"
fi

if [ "$START_GEOSERVER" = "true" ]; then
    cd "$SCRIPT_DIR/geoserver"
    if [ ! -f .env ] && [ -f .env.example ]; then
        cp .env.example .env
        echo "  Created geoserver/.env from .env.example (set GEOSERVER_ADMIN_PASSWORD to change the password)"
    fi
    if $DOCKER_COMPOSE up -d 2>&1; then
        echo "  GeoServer started"
    else
        echo "  WARNING: GeoServer failed to start"
        echo "           Portal development works fine without it."
    fi
else
    echo "  Skipping GeoServer (--no-geoserver/--modeling)"
fi

if [ "$START_NGSILD" = "true" ]; then
    cd "$SCRIPT_DIR/ngsi-ld"
    # The first start builds Scorpio from source (several minutes); later starts reuse the image.
    if $DOCKER_COMPOSE up -d $COMPOSE_BUILD 2>&1; then
        echo "  NGSI-LD stack started (Scorpio)"
    else
        echo "  WARNING: NGSI-LD stack failed to start"
        echo "           Datasets with an NGSI-LD storage will not deploy."
    fi
else
    echo "  Skipping NGSI-LD stack (--no-ngsild/--modeling)"
fi

if [ "$START_NIFI" = "true" ]; then
cd "$SCRIPT_DIR/nifi"
# Seed the NiFi credentials file from the checked-in example
if [ ! -f .env ] && [ -f .env.example ]; then
    cp .env.example .env
    echo "  Created nifi/.env from .env.example (edit to change credentials)"
fi

if [ -f .env ]; then
    # shellcheck disable=SC1091
    set -a; . ./.env; set +a
fi

echo "  Building the NiFi NARs and JDBC drivers..."
if ! mvn_build "$SCRIPT_DIR/../nifi-extensions" $MVN_CLEAN package -DskipTests -DskipITs -q; then
    echo "ERROR: NiFi extensions build failed"
    exit 1
fi
if [ "$SKIP_BUILD" != "true" ]; then
    rm -f "$SCRIPT_DIR/nifi/extensions"/nifi-*-nar-*.nar
    cp "$SCRIPT_DIR/../nifi-extensions"/nifi-*-nar/target/nifi-*-nar-*.nar "$SCRIPT_DIR/nifi/extensions/"
    echo "  NiFi NARs copied to nifi/extensions"
    cp "$SCRIPT_DIR/../nifi-extensions"/nifi-jdbc-drivers/target/drivers/*.jar "$SCRIPT_DIR/nifi/drivers/"
    echo "  JDBC drivers copied to nifi/drivers"
fi

if $DOCKER_COMPOSE up -d 2>&1; then
    echo "  Apache NiFi started"
    # The MQTT-TLS flows resolve their truststore password from a parameter context that the
    # snapshot deliberately carries no value for, so it has to exist before the first deploy.
    echo "  Waiting for NiFi to become healthy to provision parameter contexts..."
    nifi_healthy=false
    for _ in $(seq 1 60); do
        if [ "$(docker inspect --format='{{.State.Health.Status}}' civitas-nifi 2>/dev/null)" = "healthy" ]; then
            nifi_healthy=true
            break
        fi
        sleep 5
    done
    if [ "$nifi_healthy" = true ] && $DOCKER_COMPOSE run --rm nifi-parameter-contexts 2>&1; then
        echo "  NiFi parameter contexts provisioned"
    else
        echo "  WARNING: could not provision NiFi parameter contexts"
        echo "           MQTT sources with TLS enabled will fail to deploy."
    fi
else
    echo "  WARNING: Apache NiFi failed to start"
    echo "           Dataset pipeline deployment will not work."
fi
else
    echo "  Skipping Apache NiFi (--no-nifi/--modeling)"
fi

# Trino and Superset were one Compose project (trino-superset) before. Remove its containers once,
# so the two new projects can use the same container names.
old_dashboard_containers=$(docker ps -aq --filter label=com.docker.compose.project=trino-superset)
if [ -n "$old_dashboard_containers" ]; then
    docker rm -f $old_dashboard_containers >/dev/null
    echo "  Removed the containers of the old trino-superset stack"
fi

# Trino and Superset are independent: each starts on its own and does not wait for the other.
# Superset shows dashboard data only while Trino runs.
if [ "$START_TRINO" = "true" ]; then
    cd "$SCRIPT_DIR/trino"
    if $DOCKER_COMPOSE up -d --no-build trino; then
        echo "  Trino started"
    else
        echo "  WARNING: Trino failed to start"
        echo "           SQL access and dashboard data will not work."
    fi
else
    echo "  Skipping Trino (--no-trino/--modeling)"
fi

if [ "$START_SUPERSET" = "true" ]; then
    cd "$SCRIPT_DIR/superset"
    # Use the CIVITAS Superset image pinned in this Compose file.
    if $DOCKER_COMPOSE up -d --no-build superset; then
        echo "  Superset started"
    else
        echo "  WARNING: Superset failed to start"
        echo "           Dashboards will not work."
    fi
else
    echo "  Skipping Superset (--no-superset/--modeling)"
fi

cd "$SCRIPT_DIR"

echo
echo "Infrastructure services started."
echo

# ---- Setup APISIX Routes ------------------------------------------

echo "Seeding APISIX routes..."

if [ -x "$SCRIPT_DIR/apisix/seed-routes.sh" ]; then
    if "$SCRIPT_DIR/apisix/seed-routes.sh" $SEED_ROUTES_ALLOWALL; then
        echo "  APISIX routes seeded successfully"
    else
        echo "  WARNING: Could not seed APISIX routes (run manually: apisix/seed-routes.sh $SEED_ROUTES_ALLOWALL)"
    fi
else
    echo "  WARNING: apisix/seed-routes.sh not found"
fi

echo

# ---- Wait for infrastructure to be healthy -------------------------

echo "Waiting for services to be healthy..."

wait_for_service() {
    local name=$1
    local url=$2
    local max_attempts=${3:-30}
    local attempt=1

    while [ $attempt -le $max_attempts ]; do
        if curl -s -f "$url" >/dev/null 2>&1; then
            echo "  $name is ready"
            return 0
        fi
        sleep 2
        attempt=$((attempt + 1))
    done
    echo "  ERROR: $name did not become ready (timeout after $max_attempts attempts)"
    exit 1
}

wait_for_service "Keycloak" "http://localhost:8080/realms/master" 60
wait_for_service "Kafka UI" "http://localhost:8090" 30
wait_for_service "OPA" "http://localhost:8181/health" 30
wait_for_service "AuthZ Repository" "http://localhost:8091/actuator/health" 120

# macOS: disable Keycloak https requirement on master realm on macos
if [ "$OS_TYPE" = "Darwin" ]; then
    # The container-local kcadm cache can be left incomplete when an earlier
    # non-interactive startup was interrupted. Recreate it for this short-lived CLI call.
    docker exec civitas-keycloak rm -f /opt/keycloak/.keycloak/kcadm.config
    docker exec civitas-keycloak /opt/keycloak/bin/kcadm.sh config credentials --server http://localhost:8080 --realm master --user admin --password admin
    docker exec civitas-keycloak /opt/keycloak/bin/kcadm.sh update realms/master -s sslRequired=NONE
fi

echo

# ---- Phase 4: Application Build & Start -----------------------------

# Kill any leftover processes from a previous run to avoid port conflicts.
# Without this, the health check may hit an old backend and falsely report success.
echo "Checking for leftover application processes..."

# Stop any leftover Docker app containers from previous run
docker rm -f civitas-config-adapter 2>/dev/null || true
docker rm -f civitas-connection-tester 2>/dev/null || true
docker rm -f civitas-portal-backend 2>/dev/null || true
docker rm -f civitas-portal-frontend 2>/dev/null || true
docker rm -f civitas-service-gateway 2>/dev/null || true
docker rm -f civitas-model-forge-admin-ui 2>/dev/null || true
sleep 1

# PIDs of the processes that listen on a TCP port. Processes with only a client connection to the
# port are not in the list.
listening_pids() {
    if command -v lsof >/dev/null 2>&1; then
        lsof -ti "tcp:$1" -sTCP:LISTEN 2>/dev/null
    elif command -v ss >/dev/null 2>&1; then
        ss -Hltnp "sport = :$1" 2>/dev/null | grep -o 'pid=[0-9]*' | cut -d= -f2
    else
        echo "  WARNING: lsof and ss are missing; cannot check port $1 for leftover processes" >&2
    fi
}

# Kill remaining non-Docker processes on application ports. 8092 belongs to Superset.
# Kill only Java and Node processes (the processes this script starts). Other processes, for
# example the port forwarder of a Docker engine, stay alive: killing them stops the engine.
for port in 8087 8088 8089 3000 8094; do
    if docker ps --filter "publish=$port" --format '{{.ID}}' 2>/dev/null | grep -q .; then
        echo "  Port $port is published by a Docker container; leaving it alone"
        continue
    fi
    for pid in $(listening_pids "$port" | sort -u); do
        # The program is the first word of the command line (Node can rename its main thread,
        # so the comm name is not enough). "next dev" sets its title to "next-server (vX)".
        name=$(ps -p "$pid" -o args= 2>/dev/null || true)
        name=${name%% *}
        case "${name##*/}" in
            java|node|next-server)
                echo "  Killing leftover process on port $port (PID $pid, ${name##*/})"
                kill "$pid" 2>/dev/null
                sleep 1
                # Force-kill if still alive
                kill -0 "$pid" 2>/dev/null && kill -9 "$pid" 2>/dev/null
                ;;
            *)
                echo "  WARNING: Port $port is in use by PID $pid (${name:-unknown}); not killed. Stop it yourself if the start fails."
                ;;
        esac
    done
done
echo

# ---- Build & Start (Docker mode) ------------------------------------

# Docker mode: build JARs via containerized Maven (JDK 25), then
# start containers via docker compose. No local Java 25 required.
if [ "$config_adapter_option" = "1" ] || [ "$backend_option" = "1" ] || [ "$START_ADMIN_UI" = "true" ] || [ "$START_PGADMIN" = "true" ]; then
    echo "Building Java artifacts for Docker images (containerized Maven)..."

    # The Admin UI image copies the fat JAR straight out of target/, and both ways that can go
    # wrong surface as a confusing COPY error: no JAR at all (--skip-build never runs the build
    # above), or two of them (--no-clean keeps the JAR of a previous ${revision} next to the new
    # one). Fail here with the actionable message instead.
    if [ "$START_ADMIN_UI" = "true" ]; then
        ADMIN_UI_JARS=("$SCRIPT_DIR/../model-forge/model-forge-admin-ui/target"/core-model-forge-admin-ui-*.jar)
        if [ ! -f "${ADMIN_UI_JARS[0]}" ]; then
            echo "ERROR: no Admin UI JAR in model-forge/model-forge-admin-ui/target/"
            echo "       Run once without --skip-build, or start with --no-admin-ui."
            exit 1
        elif [ "${#ADMIN_UI_JARS[@]}" -gt 1 ]; then
            echo "ERROR: model-forge/model-forge-admin-ui/target/ holds several Admin UI JARs, so"
            echo "       the image build cannot pick one. Run once without --no-clean."
            exit 1
        fi
        if [ "$SKIP_BUILD" = "true" ]; then
            echo "  (--skip-build) Admin UI JAR present — note it may be STALE; drop --skip-build to rebuild"
        fi
    fi

    # Portal Backend JAR (needed by portal-backend Dockerfile)
    if [ "$backend_option" = "1" ]; then
        if ! mvn_build "$SCRIPT_DIR/../portal-backend" $MVN_CLEAN package -DskipTests -DskipITs "${BACKEND_MODULE_VERSIONS[@]}" -q; then
            echo "ERROR: Portal Backend build failed"
            exit 1
        fi
        echo "  Portal Backend JAR built"
    fi

    echo

    # Start the services via docker compose
    echo "Starting application services in Docker..."
    cd "$SCRIPT_DIR/apps"

    # Build compose services list based on user selection
    COMPOSE_SERVICES=""
    if [ "$config_adapter_option" = "1" ]; then
        COMPOSE_SERVICES="$COMPOSE_SERVICES config-adapter connection-tester"
    fi
    if [ "$backend_option" = "1" ]; then
        COMPOSE_SERVICES="$COMPOSE_SERVICES portal-backend"
    fi
    if [ "$START_ADMIN_UI" = "true" ]; then
        COMPOSE_SERVICES="$COMPOSE_SERVICES model-forge-admin-ui"
    fi
    if [ "$START_PGADMIN" = "true" ]; then
        COMPOSE_SERVICES="$COMPOSE_SERVICES pgadmin"
    fi

    # Portal Backend initialization publishes user/group sync events and waits for their
    # Config Adapter results. Start the adapter first so a cold start cannot time out those
    # requests while Flowable and its Kafka consumers are still initializing.
    if [ "$config_adapter_option" = "1" ] && [ "$backend_option" = "1" ]; then
        echo "Starting Config Adapter before Portal Backend..."
        $DOCKER_COMPOSE --env-file "$SCRIPT_DIR/trino/.env" --env-file "$SCRIPT_DIR/superset/.env" --env-file "$SCRIPT_DIR/geoserver/.env" up -d $COMPOSE_BUILD config-adapter

        CONFIG_ADAPTER_READY=false
        for i in $(seq 1 90); do
            adapter_health=$(docker inspect civitas-config-adapter --format '{{.State.Health.Status}}' 2>/dev/null || true)
            if [ "$adapter_health" = "healthy" ]; then
                CONFIG_ADAPTER_READY=true
                break
            fi
            sleep 2
        done
        if [ "$CONFIG_ADAPTER_READY" = false ]; then
            echo "ERROR: Config Adapter did not become healthy before Portal Backend startup."
            echo "       Check: docker compose -f apps/docker-compose.yml logs config-adapter"
            exit 1
        fi
        echo "  Config Adapter is ready for Portal Backend initialization"
    fi

    $DOCKER_COMPOSE --env-file "$SCRIPT_DIR/trino/.env" --env-file "$SCRIPT_DIR/superset/.env" --env-file "$SCRIPT_DIR/geoserver/.env" up -d $COMPOSE_BUILD $COMPOSE_SERVICES
    echo "  Application containers started: $COMPOSE_SERVICES"
    echo
fi

# ---- Service gateway (always, Docker) --------------------------------
# Spec specs/2649-service-gateway.md. No dependency: the scopes come from APISIX in headers.
# The image copies the jar from service-gateway-application/target/.
echo "Building and starting the service gateway..."
if ! mvn_build "$SCRIPT_DIR/../service-gateway" $MVN_CLEAN package -DskipTests -DskipITs -q; then
    echo "ERROR: Service gateway build failed"
    exit 1
fi
if [ ! -f "$SCRIPT_DIR/../service-gateway/service-gateway-application/target/service-gateway.jar" ]; then
    echo "ERROR: no service-gateway.jar in service-gateway/service-gateway-application/target/"
    echo "       Run once without --skip-build."
    exit 1
fi
cd "$SCRIPT_DIR/apps"
$DOCKER_COMPOSE --env-file "$SCRIPT_DIR/geoserver/.env" up -d $COMPOSE_BUILD service-gateway
cd "$SCRIPT_DIR"
wait_for_service "Service gateway" "http://localhost:8093/health" 60
echo

# ---- Command Line Mode (cmd) — build & run in new terminal -----------

if [ "$config_adapter_option" = "2" ] || [ "$backend_option" = "2" ]; then
    echo "Building Java artifacts for command line mode..."

    # portal-model is a dependency for both services
    cd "$SCRIPT_DIR/../portal-model"
    if ! mvn $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION -q; then
        echo "ERROR: Portal Model build failed"
        exit 1
    fi
    echo "  Portal Model built"

    if [ "$config_adapter_option" = "2" ]; then
        cd "$SCRIPT_DIR/../config-adapter"
        if ! mvn $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION -Pdist; then
            echo "ERROR: Config Adapter build failed"
            exit 1
        fi
        echo "  Config Adapter built"
    fi

    if [ "$backend_option" = "2" ]; then
        cd "$SCRIPT_DIR/../portal-backend"
        if ! mvn $MVN_CLEAN package -DskipTests -DskipITs -Dconfig-adapter.version=$DEV_VERSION -Dportal-model.version=$DEV_VERSION; then
            echo "ERROR: Portal Backend build failed"
            exit 1
        fi
        echo "  Portal Backend built"
    fi
    echo
fi

if [ "$config_adapter_option" = "2" ]; then
    echo "Starting Config Adapter (command line)..."
    cd "$SCRIPT_DIR/../config-adapter"

    CONFIG_ADAPTER_JAR="$(pwd)/config-adapter-application/target/config-adapter-application-$DEV_VERSION.jar"

    # Create a startup script with environment variables
    # TODO: Add nifi to list of adapter once implemented in CA
    cat > /tmp/start-config-adapter.sh << SCRIPT_EOF
#!/bin/bash
# Config Adapter environment variables (from application.properties)
export HEALTHCHECK_PORT=8088
# Master key for decrypting ENC(...) credentials (e.g. a datasource DB password) at deploy time.
# MUST match portal-backend's civitas.master-key — the local profile (application-local.yaml) and
# apps/docker-compose.yml both use this dev value. Without it the NiFi/GeoServer saga fails with
# "encrypted credentials present but CIVITAS_MASTER_KEY is not configured".
export CIVITAS_MASTER_KEY=${CIVITAS_MASTER_KEY:-0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef}
export ADAPTERS=keycloak,apisix,frost
export CIVITAS_MASTER_KEY=${CIVITAS_MASTER_KEY:-0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef}
export EVENTHANDLER_NAME=kafka
export KAFKA_BOOTSTRAP_SERVERS=localhost:9092
export KAFKA_GROUP_ID=config-adapter-group
export KAFKA_RETRY_MAX_ATTEMPTS=3
export KAFKA_RETRY_INITIAL_BACKOFF_MS=1000
export KAFKA_DLQ_TOPIC=de.civitascore.idm.dlq
# Flowable saga engine — dedicated 'flowable' database on the portal PostgreSQL
export FLOWABLE_JDBC_URL=jdbc:postgresql://localhost:5432/flowable
export FLOWABLE_JDBC_USERNAME=admin
export FLOWABLE_JDBC_PASSWORD=admin
export KEYCLOAK_URL=http://localhost:8080
export KEYCLOAK_REALM=master
export KEYCLOAK_USERNAME=admin
export KEYCLOAK_PASSWORD=admin
export KEYCLOAK_CLIENT_ID=admin-cli
export KEYCLOAK_TOPICS=de.civitascore.idm.user.created,de.civitascore.idm.user.updated,de.civitascore.idm.user.deleted,de.civitascore.idm.group.created,de.civitascore.idm.group.updated,de.civitascore.idm.group.deleted
export KEYCLOAK_INVITATION_CLIENT_ID=portal-frontend
export KEYCLOAK_INVITATION_REDIRECT_URI=http://localhost:3000/
export APISIX_ADMIN_URL=http://localhost:9180
export APISIX_ADMIN_KEY=edd1c9f034335f136f87ad84b625c8f1
# Dev-only public API host (issue #1368). Required — adapter fails fast when unset.
# Needs a matching /etc/hosts entry: 127.0.0.1 api.localhost
export APISIX_API_HOST=api.localhost
export APISIX_API_PUBLIC_URL=http://api.localhost:9080
export APISIX_PLUGIN_CONFIG_ID=1
export APISIX_SERVICE_ID=svc-frost-server
# Headers the saga's route-level proxy-rewrite must strip in lieu of plugin_config 1
# (Route-over-PluginConfig precedence overrides plugin_config's proxy-rewrite).
export APISIX_PROXY_REWRITE_HEADERS_REMOVE=X-Allowed-Scope-Ids,X-Allowed-Pool-Ids
# FROST upstream auth APISIX injects into proxy-rewrite for private dataset routes.
export APISIX_FROST_API_KEY=dev-frost-api-key
export APISIX_FROST_API_KEY_HEADER=X-API-Key
export APISIX_TOPICS=de.civitascore.api.backend.created,de.civitascore.api.backend.updated,de.civitascore.api.backend.deleted
export FROST_URL=http://localhost:8085/FROST-Server/v1.1
export FROST_PUBLIC_URL=http://civitas-frost:8080/FROST-Server/v1.1
export FROST_API_KEY=dev-frost-api-key
export FROST_API_KEY_HEADER=X-API-Key
export FROST_TOPICS=de.civitascore.data.thing.created,de.civitascore.data.thing.updated,de.civitascore.data.thing.deleted,de.civitascore.data.location.created,de.civitascore.data.location.updated,de.civitascore.data.location.deleted,de.civitascore.data.sensor.created,de.civitascore.data.sensor.updated,de.civitascore.data.sensor.deleted,de.civitascore.data.observedproperty.created,de.civitascore.data.observedproperty.updated,de.civitascore.data.observedproperty.deleted,de.civitascore.data.datastream.created,de.civitascore.data.datastream.updated,de.civitascore.data.datastream.deleted
export NIFI_URL=https://localhost:8443
# config-adapter authenticates to NiFi via the OIDC client-credentials grant (Keycloak).
export NIFI_OIDC_TOKEN_URI=http://localhost:8080/realms/civitas-core/protocol/openid-connect/token
export NIFI_OIDC_CLIENT_ID=nifi
export NIFI_OIDC_CLIENT_SECRET=${NIFI_OIDC_CLIENT_SECRET:-nifi-dev-secret}
# FROST as seen from inside the NiFi container (the flow's HTTP legs run there),
# not the host-mapped localhost:8085.
export NIFI_FROST_URL=http://civitas-frost:8080/FROST-Server/v1.1
export NIFI_TOPICS=de.civitascore.data.pipeline.created,de.civitascore.data.pipeline.updated,de.civitascore.data.pipeline.deleted
# PostGIS sink connection for the DEPLOYED NiFi flow (PutDatabaseRecord). The flow runs INSIDE the
# NiFi container, so this must be the docker name + internal port (like apps/docker-compose.yml) —
# not localhost/5432. Without it the POSTGIS sink stage fails: "no platform database connection URL".
export NIFI_POSTGIS_URL=${NIFI_POSTGIS_URL:-jdbc:postgresql://postgis-dev-env:5432/geoserver}
export NIFI_POSTGIS_USER=${NIFI_POSTGIS_USER:-geoserver}
export NIFI_POSTGIS_PASSWORD=${NIFI_POSTGIS_PASSWORD:-${GEOSERVER_DB_PASSWORD:-geoserver}}
export GEOSERVER_URL=http://localhost:8082/geoserver
export GEOSERVER_ADMIN_USER=admin
export GEOSERVER_ADMIN_PASSWORD=geoserver
# GeoServer datastore connection: the adapter only relays these to GeoServer via REST; the
# GeoServer CONTAINER opens the actual DB connection over the docker network, so this must be
# the container name + internal port (NOT localhost / the host-published port, which from inside
# the GeoServer container would point at GeoServer itself). Var name is GEOSERVER_POSTGIS_DATABASE
# (dots->underscores of geoserver.postgis.database), matching apps/docker-compose.yml.
export GEOSERVER_POSTGIS_HOST=postgis-dev-env
export GEOSERVER_POSTGIS_PORT=5432
export GEOSERVER_POSTGIS_DATABASE=geoserver
export GEOSERVER_POSTGIS_USER=geoserver
export GEOSERVER_POSTGIS_PASSWORD=${GEOSERVER_DB_PASSWORD:-geoserver}
# PostGIS adapter DDL connection — opened by the config-adapter ITSELF (runs on the host in cmd
# mode), so it uses the host-published port 5432. Same physical DB as the datastore above.
export POSTGIS_JDBC_URL=jdbc:postgresql://localhost:5432/geoserver
export POSTGIS_JDBC_USER=geoserver
export POSTGIS_JDBC_PASSWORD=${GEOSERVER_DB_PASSWORD:-geoserver}

# Data source connection test: same JAR, its own main class and health port.
HEALTHCHECK_PORT=8087 java -cp "$CONFIG_ADAPTER_JAR" de.civitascore.configadapter.application.ConnectionTestApplication > /tmp/connection-tester.log 2>&1 &
java -jar "$CONFIG_ADAPTER_JAR"
exec bash
SCRIPT_EOF
    chmod +x /tmp/start-config-adapter.sh

    start_in_new_terminal "Config Adapter" "/tmp/start-config-adapter.sh" "/tmp/config-adapter.log"

    echo "  Waiting for Config Adapter to start..."
    sleep 10
    echo
fi

if [ "$backend_option" = "2" ]; then
    echo "Starting Portal Backend (command line)..."
    cd "$SCRIPT_DIR/../portal-backend"

    BACKEND_DIR="$(pwd)"
    cat > /tmp/start-portal-backend.sh << SCRIPT_EOF
#!/bin/bash
cd "$BACKEND_DIR"
export SPRING_DATASOURCE_USERNAME=admin
export SPRING_DATASOURCE_PASSWORD=admin
export SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:5432/portal_backend?sslmode=disable&gssEncMode=disable"
# Disable enforced TOTP/OTP setup for local development
export KEYCLOAK_ENFORCE_OTP=false
mvn clean spring-boot:run -Dspring-boot.run.profiles=local,init,postgres -Dconfig-adapter.version=$DEV_VERSION -Dportal-model.version=$DEV_VERSION
exec bash
SCRIPT_EOF
    chmod +x /tmp/start-portal-backend.sh

    start_in_new_terminal "Portal Backend" "/tmp/start-portal-backend.sh" "/tmp/portal-backend.log"
    echo
fi

# ---- IDE Mode (manual startup instructions) --------------------------

if [ "$config_adapter_option" = "3" ]; then
    echo "======================================================"
    echo "Config Adapter - Manual/IDE Setup"
    echo "======================================================"
    echo
    echo "Build first (if not already done):"
    echo "  cd config-adapter"
    echo "  mvn $MVN_CLEAN install -DskipTests -DskipITs -Drevision=$DEV_VERSION"
    echo
    echo "Then start in your IDE:"
    echo "  Project: config-adapter/config-adapter-application"
    echo "  Main class: de.civitascore.configadapter.ConfigAdapterApplication"
    echo
    echo "Environment variables to set in IDE:"
    echo "  HEALTHCHECK_PORT=8088"
    echo "  # must match portal-backend's civitas.master-key (local profile / apps compose)"
    echo "  CIVITAS_MASTER_KEY=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    echo "  KAFKA_BOOTSTRAP_SERVERS=localhost:9092"
    echo "  FLOWABLE_JDBC_URL=jdbc:postgresql://localhost:5432/flowable"
    echo "  FLOWABLE_JDBC_USERNAME=admin"
    echo "  FLOWABLE_JDBC_PASSWORD=admin"
    echo "  KEYCLOAK_URL=http://localhost:8080"
    echo "  KEYCLOAK_REALM=master"
    echo "  KEYCLOAK_USERNAME=admin"
    echo "  KEYCLOAK_PASSWORD=admin"
    echo "  KEYCLOAK_CLIENT_ID=admin-cli"
    echo "  KEYCLOAK_INVITATION_CLIENT_ID=portal-frontend"
    echo "  KEYCLOAK_INVITATION_REDIRECT_URI=http://localhost:3000/"
    echo "  APISIX_ADMIN_URL=http://localhost:9180"
    echo "  APISIX_ADMIN_KEY=edd1c9f034335f136f87ad84b625c8f1"
    echo "  APISIX_API_HOST=api.localhost"
    echo "  APISIX_API_PUBLIC_URL=http://api.localhost:9080"
    echo "  APISIX_PLUGIN_CONFIG_ID=1"
    echo "  APISIX_SERVICE_ID=svc-frost-server"
    echo "  APISIX_PROXY_REWRITE_HEADERS_REMOVE=X-Allowed-Scope-Ids,X-Allowed-Pool-Ids"
    echo "  APISIX_FROST_API_KEY=dev-frost-api-key"
    echo "  APISIX_FROST_API_KEY_HEADER=X-API-Key"
    echo "  FROST_URL=http://localhost:8085/FROST-Server/v1.1"
    echo "  FROST_PUBLIC_URL=http://civitas-frost:8080/FROST-Server/v1.1"
    echo "  FROST_API_KEY=dev-frost-api-key"
    echo "  NIFI_URL=https://localhost:8443"
    echo "  NIFI_OIDC_TOKEN_URI=http://localhost:8080/realms/civitas-core/protocol/openid-connect/token"
    echo "  NIFI_OIDC_CLIENT_ID=nifi"
    echo "  NIFI_OIDC_CLIENT_SECRET=<set; see dev-environment/nifi/.env.example>"
    echo "  # PostGIS sink conn for the deployed NiFi flow (runs in the NiFi container) -> docker name + 5432"
    echo "  NIFI_POSTGIS_URL=jdbc:postgresql://postgis-dev-env:5432/geoserver"
    echo "  NIFI_POSTGIS_USER=geoserver"
    echo "  NIFI_POSTGIS_PASSWORD=\${GEOSERVER_DB_PASSWORD:-geoserver}"
    echo "  GEOSERVER_URL=http://localhost:8082/geoserver"
    echo "  GEOSERVER_ADMIN_USER=admin"
    echo "  GEOSERVER_ADMIN_PASSWORD=geoserver"
    echo "  # datastore conn is relayed to the GeoServer container -> use the docker name + internal port"
    echo "  GEOSERVER_POSTGIS_HOST=postgis-dev-env"
    echo "  GEOSERVER_POSTGIS_PORT=5432"
    echo "  GEOSERVER_POSTGIS_DATABASE=geoserver"
    echo "  GEOSERVER_POSTGIS_USER=geoserver"
    echo "  GEOSERVER_POSTGIS_PASSWORD=\${GEOSERVER_DB_PASSWORD:-geoserver}"
    echo "  # DDL conn is opened by the adapter itself (host) -> host-published port 5432"
    echo "  POSTGIS_JDBC_URL=jdbc:postgresql://localhost:5432/geoserver"
    echo "  POSTGIS_JDBC_USER=geoserver"
    echo "  POSTGIS_JDBC_PASSWORD=\${GEOSERVER_DB_PASSWORD:-geoserver}"
    echo
    echo "Data source connection test: a second run configuration in the same module"
    echo "  Main class: de.civitascore.configadapter.application.ConnectionTestApplication"
    echo "  HEALTHCHECK_PORT=8087, KAFKA_BOOTSTRAP_SERVERS=localhost:9092, CIVITAS_MASTER_KEY as above"
    echo
fi

if [ "$backend_option" = "3" ]; then
    echo "======================================================"
    echo "Portal Backend - Manual/IDE Setup"
    echo "======================================================"
    echo
    echo "Build first (if not already done):"
    echo "  cd portal-model && mvn $MVN_CLEAN install -DskipTests -DskipITs && cd .."
    echo "  cd portal-backend"
    echo "  mvn $MVN_CLEAN package -DskipTests -DskipITs -Dconfig-adapter.version=$DEV_VERSION"
    echo
    echo "Then start in your IDE:"
    echo "  Project: portal-backend"
    echo "  Main class: de.civitascore.portal.PortalBackendApplication"
    echo "  Profiles: local,init,postgres"
    echo
    echo "Environment variables to set in IDE:"
    echo "  SPRING_DATASOURCE_USERNAME=admin"
    echo "  SPRING_DATASOURCE_PASSWORD=admin"
    echo "  SPRING_DATASOURCE_URL=\"jdbc:postgresql://localhost:5432/portal_backend?sslmode=disable&gssEncMode=disable\""
    echo "  KEYCLOAK_ENFORCE_OTP=false"
    echo
fi

cd "$SCRIPT_DIR"

# ---- Wait for Backend Health (both authz modes) ---------------------
# UserInitializer must complete before OPA's is_authenticated check
# can find the dev user. Without this wait, requests get 403 in allow-all mode.

if [ "$backend_option" = "1" ]; then
    echo "Waiting for Portal Backend to be healthy..."
    BACKEND_READY=false
    for i in $(seq 1 90); do
        if curl -s -f "http://localhost:8089/v1/actuator/health" >/dev/null 2>&1; then
            echo "  Portal Backend is ready"
            BACKEND_READY=true
            break
        fi
        sleep 2
    done
    if [ "$BACKEND_READY" = false ]; then
        echo "  WARNING: Portal Backend may not be ready yet (timeout after 180s)"
        echo "           Check: docker compose -f apps/docker-compose.yml logs portal-backend"
    fi
    echo
fi

# The Admin UI logs "Started AdminUiApplication" BEFORE its graph warmup runs, so a failed
# start still looks successful in the log — probe the port instead of trusting the log line.
if [ "$START_ADMIN_UI" = "true" ]; then
    echo "Waiting for Model Forge Admin UI to be healthy..."
    ADMIN_UI_READY=false
    for i in $(seq 1 60); do
        if curl -s -f "http://localhost:8094/" >/dev/null 2>&1; then
            echo "  Model Forge Admin UI is ready"
            ADMIN_UI_READY=true
            break
        fi
        sleep 2
    done
    if [ "$ADMIN_UI_READY" = false ]; then
        echo "  WARNING: Model Forge Admin UI may not be ready yet (timeout after 120s)"
        echo "           Check: docker compose -f apps/docker-compose.yml logs model-forge-admin-ui"
    fi
    echo
fi

if [ "$config_adapter_option" = "1" ]; then
    echo "Waiting for Config Adapter to be healthy..."
    CA_READY=false
    for i in $(seq 1 60); do
        if curl -s -f "http://localhost:8088/health/ready" >/dev/null 2>&1; then
            echo "  Config Adapter is ready"
            CA_READY=true
            break
        fi
        sleep 2
    done
    if [ "$CA_READY" = false ]; then
        echo "  WARNING: Config Adapter may not be ready yet (timeout after 120s)"
        echo "           Check: docker compose -f apps/docker-compose.yml logs config-adapter"
    fi
    echo
fi

# Check if Keycloak client secret needs to be configured
if [ -f "$FRONTEND_DIR/.env.local" ]; then
    CURRENT_SECRET=$(grep '^KEYCLOAK_CLIENT_SECRET=' "$FRONTEND_DIR/.env.local" | cut -d'=' -f2)
    if [ "$CURRENT_SECRET" = "XXXXXXXXXXXXXXXXXXX" ] || [ -z "$CURRENT_SECRET" ]; then
        if [ -n "$keycloak_secret_arg" ]; then
            keycloak_secret="$keycloak_secret_arg"
        else
            echo
            echo "The Keycloak client secret is not configured in .env.local."
            echo "You can find it in Keycloak Admin (http://localhost:8080):"
            echo "  Realm: civitas-core > Clients > portal-frontend > Credentials"
            echo
            read -p "Enter Keycloak client secret (or press Enter to skip): " keycloak_secret
        fi
        if [ -n "$keycloak_secret" ]; then
            perl -i -pe "s|^KEYCLOAK_CLIENT_SECRET=.*|KEYCLOAK_CLIENT_SECRET=$keycloak_secret|" "$FRONTEND_DIR/.env.local"
            echo "  Keycloak client secret updated in .env.local"
        else
            echo "  Skipped. Update KEYCLOAK_CLIENT_SECRET in portal-frontend/.env.local before using the frontend."
        fi
    fi
    echo
fi

# ---- Start Frontend --------------------------------------------------

if [ "$frontend_option" = "1" ]; then
    # Docker mode: build & run production container
    if [ ! -f "$FRONTEND_DIR/.env.local" ]; then
        echo "ERROR: portal-frontend/.env.local is missing." >&2
        exit 1
    fi
    echo "Starting Portal Frontend (Docker)..."
    docker rm -f civitas-portal-frontend 2>/dev/null || true
    cd "$SCRIPT_DIR/apps"
    $DOCKER_COMPOSE --env-file "$SCRIPT_DIR/geoserver/.env" up -d $COMPOSE_BUILD portal-frontend
    echo "  Frontend container started on http://localhost:3000"
    echo "  Logs: cd dev-environment/apps && docker compose logs -f portal-frontend"
    cd "$SCRIPT_DIR"
elif [ "$frontend_option" = "2" ]; then
    # Command line mode: pnpm dev in new terminal
    echo "Starting Portal Frontend (command line)..."
    cd "$SCRIPT_DIR/../portal-frontend"

    # Install dependencies if node_modules doesn't exist
    if [ ! -d "node_modules" ]; then
        echo "Installing dependencies (pnpm install)..."
        pnpm install
    fi

    FRONTEND_START_DIR="$(pwd)"
    cat > /tmp/start-portal-frontend.sh << SCRIPT_EOF
#!/bin/bash
cd "$FRONTEND_START_DIR"
pnpm dev
exec bash
SCRIPT_EOF
    chmod +x /tmp/start-portal-frontend.sh

    start_in_new_terminal "Portal Frontend" "/tmp/start-portal-frontend.sh" "/tmp/portal-frontend.log"
    echo "  Frontend started on http://localhost:3000"
    cd "$SCRIPT_DIR"
elif [ "$frontend_option" = "3" ]; then
    echo "To start the frontend later, run:"
    echo "  cd portal-frontend"
    echo "  pnpm install    # if not done yet"
    echo "  pnpm dev"
fi

echo

# ---- Phase 5: Smoke Test --------------------------------------------
# Quick verification that the backend responds correctly.
# Only runs when backend was auto-started. Non-fatal (warnings only).

if [ "$backend_option" = "1" ] && [ "$BACKEND_READY" = true ]; then
    echo "======================================================"
    echo "Smoke Test"
    echo "======================================================"
    echo

    SMOKE_PASS=0
    SMOKE_FAIL=0
    SMOKE_SKIP=0

    smoke_test() {
        local description=$1
        local expected=$2
        local actual=$3

        if [ "$actual" = "$expected" ]; then
            echo "  PASS  $description (HTTP $actual)"
            SMOKE_PASS=$((SMOKE_PASS + 1))
        else
            echo "  FAIL  $description (expected $expected, got $actual)"
            SMOKE_FAIL=$((SMOKE_FAIL + 1))
        fi
    }

    # Get a token from Keycloak using resource owner password grant.
    # MUST use civitas-keycloak:8080 (not localhost:8080) so the JWT issuer claim
    # matches what APISIX expects from its OIDC discovery URL.
    # Requires /etc/hosts: 127.0.0.1 civitas-keycloak
    TOKEN_RESPONSE=$(curl -s -X POST "http://civitas-keycloak:8080/realms/civitas-core/protocol/openid-connect/token" \
        -H "Content-Type: application/x-www-form-urlencoded" \
        -d "grant_type=password" \
        -d "client_id=portal-frontend" \
        -d "client_secret=dev-only-portal-frontend-secret" \
        -d "username=dev@civitas.local" \
        -d "password=dev123" 2>/dev/null) || true

    ACCESS_TOKEN=$(echo "$TOKEN_RESPONSE" | grep -o '"access_token":"[^"]*"' | cut -d'"' -f4) || true

    if [ -z "$ACCESS_TOKEN" ]; then
        echo "  SKIP  Could not obtain token from Keycloak (is civitas-core realm configured?)"
        echo "        Token endpoint response: $(echo "$TOKEN_RESPONSE" | head -c 200)"
        SMOKE_SKIP=3
    else
        # Test 1: Unauthenticated request should be rejected
        STATUS=$(curl -s -o /dev/null -w "%{http_code}" "http://localhost:9080/v1/users/me" 2>/dev/null) || true
        smoke_test "Unauthenticated /v1/users/me -> 401" "401" "$STATUS"

        # Test 2: Authenticated /users/me should succeed
        STATUS=$(curl -s -o /dev/null -w "%{http_code}" \
            -H "Authorization: Bearer $ACCESS_TOKEN" \
            "http://localhost:9080/v1/users/me" 2>/dev/null) || true
        smoke_test "Authenticated /v1/users/me -> 200" "200" "$STATUS"

        # Test 3: Authenticated /users list should succeed
        STATUS=$(curl -s -o /dev/null -w "%{http_code}" \
            -H "Authorization: Bearer $ACCESS_TOKEN" \
            "http://localhost:9080/v1/users" 2>/dev/null) || true
        smoke_test "Authenticated /v1/users -> 200" "200" "$STATUS"
    fi

    echo
    echo "  Results: $SMOKE_PASS passed, $SMOKE_FAIL failed, $SMOKE_SKIP skipped"
    if [ "$SMOKE_FAIL" -gt 0 ]; then
        echo "  WARNING: Some smoke tests failed. The backend may need more time to initialize."
        echo "           Check: docker compose -f apps/docker-compose.yml logs portal-backend"
    fi
    echo
elif [ "$backend_option" != "1" ]; then
    echo "Smoke test skipped (backend started manually)."
    echo
fi

# ---- Phase 6: Service URLs & Info -----------------------------------

echo "======================================================"
echo "Service URLs"
echo "======================================================"
echo
echo "  Portal Frontend:  http://localhost:3000"
echo "  Portal Backend:   http://localhost:8089"
echo "  Config Adapter:   http://localhost:8088"
echo "  Keycloak Admin:   http://localhost:8080 (admin/admin)"
echo "  Kafka UI:         http://localhost:8090"
echo "  FROST Server:     http://localhost:8085/FROST-Server/v1.1 (HTTP)"
echo "  FROST MQTT:       mqtt://localhost:1883"
echo "  GeoServer Admin:  http://localhost:8082/geoserver/web (admin / geoserver)"
echo "  GeoServer OWS:    http://localhost:9080/geoserver/{workspace}/ows (via APISIX)"
echo "  Shared PostGIS:    localhost:5432  (GeoServer DB: geoserver / geoserver)"
echo "  APISIX Gateway:   http://localhost:9080"
echo "  APISIX Admin API: http://localhost:9180"
echo "  Apache NiFi:      https://localhost:8443/nifi (login via Keycloak / OIDC)"
echo "  OPA:              http://localhost:8181"
echo "  AuthZ Repository: http://localhost:8091"
echo "  Service Gateway:  http://localhost:8093/health (internal, no APISIX route yet)"
echo "                    http://localhost:8096/actuator/health/readiness, /actuator/prometheus"
echo
echo "======================================================"
echo "Default Development User"
echo "======================================================"
echo
echo "  Email:    dev@civitas.local"
echo "  Password: dev123"
echo
# The service gateway always runs in Docker, so this block is always shown.
echo "======================================================"
echo "Application Logs (Docker mode)"
echo "======================================================"
echo
echo "  All app services:  cd dev-environment/apps && docker compose logs -f"
[ "$config_adapter_option" = "1" ] && echo "  Config Adapter:    cd dev-environment/apps && docker compose logs -f config-adapter"
[ "$backend_option" = "1" ] && echo "  Portal Backend:    cd dev-environment/apps && docker compose logs -f portal-backend"
[ "$frontend_option" = "1" ] && echo "  Portal Frontend:   cd dev-environment/apps && docker compose logs -f portal-frontend"
echo "  Service Gateway:   cd dev-environment/apps && docker compose logs -f service-gateway"
echo
echo "======================================================"
echo "Cleanup"
echo "======================================================"
echo
echo "To stop all services, run:"
echo "  $SCRIPT_DIR/stop-portal-dev.sh"
echo
echo "Or manually:"
echo "  cd dev-environment/apps && docker compose down       # application services"
echo "  cd dev-environment/postgres && docker compose down"
echo "  cd dev-environment/kafka && docker compose down"
echo "  cd dev-environment/keycloak && docker compose down"
echo "  cd dev-environment/apisix && docker compose down"
echo "  cd dev-environment/frost && docker compose down"
echo "  cd dev-environment/geoserver && docker compose down"
echo "  cd dev-environment/nifi && docker compose down"
echo
