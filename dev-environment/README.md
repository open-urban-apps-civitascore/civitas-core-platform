# CIVITAS CORE – Development Environment

Docker Compose setup for running the **CIVITAS CORE Platform** locally.

---

## Structure

```
dev-environment/
├── apps/       # Application services (Config Adapter, Portal Backend, Service Gateway) as Docker containers
├── backend/    # Full backend stack — all services in Docker (CI/demos)
├── authz/      # AuthZ test data and integration tests
├── kafka/      # Kafka only
├── postgres/   # Shared PostgreSQL/PostGIS server and service databases
├── keycloak/   # Keycloak only
├── apisix/     # API Gateway + Authorization (OPA, AuthZ Repository)
├── frost/      # FROST IoT Server
├── trino/          # SQL query layer for dashboards and SQL access
├── superset/       # Dashboard tool
├── geoserver/  # GeoServer OGC Services (OWS)
├── nifi/       # Apache NiFi (data integration / pipeline engine)
└── ngsi-ld/    # NGSI-LD: Scorpio broker and the context backend (database "ngb" on the central PostgreSQL)
```

---

## Prerequisites

**Required:**
* Docker + Docker Compose v2

**Additionally required for cmd/IDE mode (running services locally without Docker):**
* Java 25+ JDK (Temurin, OpenJDK, Oracle, GraalVM)
* Maven 3.6+

> The default Docker (`auto`) mode builds JARs inside a containerized Maven + JDK 25
> image, so no local Java or Maven installation is needed for the Quick Start path.

**Optional:**
* jq (for dev-mode scripts)
* `/etc/hosts` entry for the API gateway virtual host (issue #1368):

  ```
  127.0.0.1  api.localhost
  ```

  Chrome/Firefox resolve `*.localhost` automatically, but `curl`, the JDK HTTP client, and Bruno's CLI need this entry. All APISIX routes are served under `api.localhost`:
  * `api.localhost/v1/*` — portal-backend catch-all (static)
  * `api.localhost/v1/datasets/{id}/*` — FROST proxy (created dynamically by the APISIX saga; the more specific URI wins)

Supported platforms: **Linux**, **macOS** (including Apple Silicon / ARM), and **Windows** (WSL / Git Bash).

---

## Quick Start

### Option A: Full Docker (CI, demos)

```bash
cd dev-environment
./start-portal-dev.sh
```

This script:
1. Starts infrastructure services (Kafka, PostgreSQL, Keycloak, APISIX, OPA, FROST, NiFi, Trino and Superset).
   Trino and Superset start independently of each other. `--no-trino` or `--no-superset` skips
   one of them; `--modeling` skips both, together with the Config Adapter, NiFi, FROST and
   GeoServer.
2. Asks how you want to start each backend service:
   - **auto** (recommended): builds JARs and runs as Docker containers — no local JDK required at runtime
   - **ide**: prints IDE setup instructions for debugging in Eclipse/IntelliJ (requires Java 25+ & Maven locally)
3. Optionally starts the portal frontend

### Command-line Options

All interactive prompts can be bypassed with command-line flags, which is useful for scripting or quick restarts:

```
Usage: start-portal-dev.sh [OPTIONS]

Options:
  --config-adapter=auto|cmd|ide    Config Adapter startup (default: prompt)
  --backend=auto|cmd|ide           Portal Backend startup (default: prompt)
  --frontend=auto|cmd|manual       Portal Frontend startup (default: prompt)
  --keycloak-secret=SECRET         Keycloak client secret for portal-frontend
  -h, --help                       Show this help message

Startup modes:
  auto = Docker container (recommended, no local JDK at runtime)
  cmd  = Command line (java -jar / mvn spring-boot:run, requires Java 25+)
  ide  = Manual/IDE debugging (requires Java 25+)
```

**Examples:**

```bash
# Fully non-interactive: start everything automatically (Docker)
./start-portal-dev.sh --config-adapter=auto --backend=auto --frontend=auto

# Legacy command-line mode (java -jar in new terminal windows)
./start-portal-dev.sh --config-adapter=cmd --backend=cmd --frontend=manual

# Run backend in IDE, start frontend manually later
./start-portal-dev.sh --config-adapter=ide --backend=ide --frontend=manual

# Provide the Keycloak client secret directly
./start-portal-dev.sh --backend=auto --keycloak-secret=<secret>
```

### Keycloak Client Secret

The portal frontend requires a Keycloak client secret. If not yet configured in
`portal-frontend/.env.local`, the script will prompt for it (or accept it via
`--keycloak-secret`). The secret can be found in the Keycloak Admin UI:

> Realm: `civitas-core` → Clients → `portal-frontend` → Credentials

### Stopping All Services

```bash
cd dev-environment
./stop-portal-dev.sh
```

### Shared PostgreSQL/PostGIS

The `/postgres` Compose stack is the only database server in the local development
environment. It runs PostGIS and creates separate databases and roles for the portal,
Keycloak, FROST, GeoServer, Superset, Model Forge, and the NiFi demo. The services connect
to `postgis-dev-env` on `civitas-network`. Host tools connect to `localhost:5432`.

Start this stack before you start an individual service Compose file. The main
`start-portal-dev.sh` script starts it first. To start only the database, create the shared
network and then start the Compose service:

```bash
docker network create civitas-network 2>/dev/null || true
cd dev-environment/postgres && docker compose up -d
```

Trino reads the PostGIS sink database (`geoserver`) with its own role `postgis_trino_reader`, not
with GeoServer's account. The role can read only the readable dataset views, which the Config
Adapter grants to it. `postgres/initdb/03-create-postgis-trino-reader.sh` creates it, and
`start-portal-dev.sh` runs that script at each start, so an existing volume gets the role too. Set
its password with `POSTGIS_TRINO_READER_PASSWORD` in `trino/.env`.

The old per-service database volumes are no longer used. The development database volume
can be reset with `docker compose down -v` from `dev-environment/postgres`; this deletes all
local development database data.

---

## Full Stack Mode (All in Docker)

All services run in Docker containers. No hot-reload for backend changes.

```bash
cd backend
./start.sh
```

Starts: Kafka, PostgreSQL, Keycloak, APISIX, OPA, AuthZ Repository,
Portal Backend, and Config Adapter.

### Option B: Portal Dev Mode (recommended for development)

Starts all infrastructure in Docker, prompts for backend/frontend startup
and authorization mode.

```bash
./start-portal-dev.sh                # Interactive prompts
./start-portal-dev.sh --authz=full   # Full AuthZ (enforce permissions)
./start-portal-dev.sh --authz=allowall  # Allow-all (any logged-in user can do anything)
```

On Linux, new terminal windows are opened via `gnome-terminal` or `xterm`.
On macOS, new terminal windows are opened via `Terminal.app`.

### Command-line Options

All interactive prompts can be bypassed with command-line flags, which is useful for scripting or quick restarts:

```
Usage: start-portal-dev.sh [OPTIONS]

Options:
  --authz=full|allowall            AuthZ mode (default: prompt, default answer: allowall)
  --config-adapter=auto|cmd|ide    Config Adapter startup (default: prompt)
  --backend=auto|cmd|ide           Portal Backend startup (default: prompt)
  --frontend=auto|cmd|manual       Portal Frontend startup (default: prompt)
  --keycloak-secret=SECRET         Keycloak client secret for portal-frontend
  -h, --help                       Show this help message
```

**Examples:**

```bash
# Fully non-interactive: start everything automatically (Docker)
./start-portal-dev.sh --authz=allowall --config-adapter=auto --backend=auto --frontend=auto

# Legacy command-line mode (java -jar in new terminal windows)
./start-portal-dev.sh --authz=allowall --config-adapter=cmd --backend=cmd --frontend=manual

# Run backend in IDE, start frontend manually later
./start-portal-dev.sh --config-adapter=ide --backend=ide --frontend=manual

# Provide the Keycloak client secret directly
./start-portal-dev.sh --backend=auto --keycloak-secret=<secret>
```

### Authorization Modes

| Mode | Flag | Behavior |
|------|------|----------|
| **Full** | `--authz=full` | OPA enforces per-endpoint permissions. Users need role assignments. |
| **Allow-all** | `--authz=allowall` | Any logged-in user can access all endpoints. OPA still runs (logs decisions) but uses null-permission data. APISIX injects wildcard scope header. |

Both modes require a valid JWT (Keycloak login). Allow-all is useful when
working on features unrelated to authorization. Integration tests
(`authz/integration-test.sh`) require full mode.

### Keycloak Client Secret

The portal frontend requires a Keycloak client secret. If not yet configured in
`portal-frontend/.env.local`, the script will prompt for it (or accept it via
`--keycloak-secret`). The secret can be found in the Keycloak Admin UI:

> Realm: `civitas-core` → Clients → `portal-frontend` → Credentials

---

## Run Individual Services

```bash
cd kafka     && docker compose up -d
cd postgres  && docker compose up -d
cd keycloak  && docker compose up -d
cd apisix    && docker compose up -d
cd trino     && docker compose up -d
cd superset  && docker compose up -d
```

`start-portal-dev.sh` starts Trino and Superset with the other services. The two stacks are
independent: each has its own Compose file, `.env` and Keycloak client, and each starts without
the other. `--no-trino` and `--no-superset` skip one of them. Superset shows dashboard data only
while Trino runs. Superset uses the CIVITAS Superset image from the registry that
`superset/docker-compose.yml` names.

The Superset image adds the Trino SQLAlchemy driver. Local Python configuration and
bootstrap files are mounted into the container. The Config Adapter creates or updates
Superset's `CORE` Trino connection through the Superset API when it registers a dataset;
Superset startup does not create a second connection.

---

## Key URLs

| Service          | URL                                             | Notes |
|------------------|-------------------------------------------------|-------|
| Keycloak         | http://localhost:8080                           | admin / admin |
| Portal Backend   | http://localhost:8089                           | Swagger: /v1/swagger-ui.html |
| Config Adapter   | http://localhost:8088                           | |
| Trino UI         | https://localhost:8446/ui/                      | OIDC via Keycloak, self-signed dev certificate |
| Superset         | http://localhost:8092                           | OIDC via Keycloak |
| APISIX Gateway   | http://localhost:9080                           | Routes to backend via OPA authz |
| OPA              | http://localhost:8181                           | Policy decision point |
| AuthZ Repository | http://localhost:8091                           | User authorization context |
| Service Gateway  | http://localhost:8093/health                    | Always started; management (readiness, metrics) on :8096 |
| Kafka UI         | http://localhost:8090                           | |
| FROST Server     | http://localhost:8085/FROST-Server/v1.1         | |
| GeoServer Admin  | http://localhost:8082/geoserver/web             | admin / see geoserver/.env |
| GeoServer OWS    | http://localhost:9080/geoserver/{workspace}/ows | via APISIX |
| Apache NiFi      | https://localhost:8443/nifi                     | OIDC via Keycloak (no single-user login) |
| NGSI-LD API      | http://api.localhost:9080/v1/datasets/{id}/{slug}/ngsi-ld/v1/... | via APISIX (plugin ngsi-ld-guard) → Scorpio |
| NGSI-LD @context | http://api.localhost:9080/v1/datasets/{id}/{slug}/ngsi-ld/v1/jsonldContexts/{elementUrn}:{entityType} | via the named NGSI-LD API, access rules of the Dataset. The old path `/v1/contexts/*` stays denied; APISIX answers 404 |
| Context backend, read  | http://localhost:9095/{datasetId}/{elementUrn}:{entityType} | GET and HEAD only; debugging only |
| Context backend, write | http://localhost:9096/ | Basic Auth, **dev only**: `config-adapter-ngsild` / `dev-only-context-store-password` |
| Scorpio (direct) | http://localhost:9090/ngsi-ld/v1/types          | header `NGSILD-Tenant: <datasetId>` selects the Dataset; no checks; debugging only |
| NGSI-LD database | localhost:5432, database `ngb`                  | on the central PostgreSQL; Scorpio uses `scorpio` / `scorpio` |

---

## Dashboard Login

For Trino Web UI and Superset OIDC login, use the central dev user of the
`civitas-core` realm:

- Username: `dev@civitas.local`
- Password: `dev123`

## Stopping

```bash
./stop-portal-dev.sh            # Stop all services (prompts to remove volumes)
```

## Resource limits

The local Compose services have per-container memory ceilings; their combined limits are
about 18 GiB. The containerized Maven build is capped at 2 GiB of container memory and a
1.25 GiB Java heap, keeping the combined configured limits at about 20 GiB. These are limits,
not reserved memory. All local stacks use the shared PostgreSQL/PostGIS service in
`postgres/docker-compose.yml`.
If a service repeatedly exits with code 137, inspect its logs and raise only that
service's `mem_limit` in its Compose file.

The Maven build limits can be overridden for a run with `MAVEN_CONTAINER_MEMORY`,
`MAVEN_CONTAINER_CPUS`, and `MAVEN_CONTAINER_OPTS`.

Or manually per service:

```bash
cd apisix    && docker compose down && docker compose -f docker-compose.authz.yml down
cd kafka     && docker compose down
cd keycloak  && docker compose down
cd postgres  && docker compose down
cd frost     && docker compose down
cd superset  && docker compose down
cd trino     && docker compose down
cd geoserver && docker compose down
cd ngsi-ld   && docker compose down
```

---

## NGSI-LD

`ngsi-ld/docker-compose.yml` starts the NGSI-LD storage (skip it with `--no-ngsild`):

* **Scorpio** is the image of the platform (`../scorpio`: All-in-One with Kafka, built from the
  pinned source with the patches in `scorpio/patches`). The first start builds it (several minutes);
  later starts reuse the image. Behind a proxy, pass Maven proxy settings:
  `docker compose build --build-arg MAVEN_OPTS="-Dhttps.proxyHost=... -Dhttps.proxyPort=..."`.
* **One Scorpio tenant per Dataset.** The tenant is the Dataset ID; Scorpio keeps each tenant in its
  own schema `ngb_<hash>` of the database `ngb` (`SCORPIO_TENANT_ISOLATION=schema`) and creates the
  schema on the first access. Scorpio connects as `scorpio`, the owner of `ngb` (no superuser, no
  `CREATEDB`). The database is on the central PostgreSQL server; `postgres/initdb` creates it only on
  an empty volume. With an older volume, create it once with `docker compose down -v` in `postgres/`
  (this removes all local data) or with the commands of `postgres/initdb/02-create-shared-databases.sh`.
* APISIX authorizes NGSI-LD routes like the FROST and GeoServer routes: OPA (`civitas/authz/decision`)
  checks the Dataset ID in the path and the operation, and the route labels for "Enable data writes"
  and "Enable subscriptions". The APISIX plugin **ngsi-ld-guard** (`apisix-plugins/ngsi-ld-guard`,
  mounted into APISIX) sets the tenant header from the route, maps the public `@context` URLs to the
  context backend, and asks OPA (`civitas/ngsild/decision`, `authz/rego/policy/ngsild.rego`) for the
  rules of the NGSI-LD content: owner of a subscription, notification allowlist, and the check of
  written entities against the Data structure. The config adapter puts it on every NGSI-LD route.
* The **context backend** `civitas-ngsild-contexts` (NGINX, image `nginxinc/nginx-unprivileged`,
  configuration in `ngsi-ld/context-backend/`) holds the `@context` documents of the released
  Datasets: one folder per Dataset, `/<datasetId>/<elementUrn>:<entityType>`, on the volume
  `ngsild_contexts_volume`. The release saga writes the folder, unrelease and delete remove it.
  Read listener 8080 (GET and HEAD) for APISIX, Scorpio and NiFi; write listener 8081 (Basic Auth,
  WebDAV PUT and DELETE, JSON listing of `/`) for the config adapter. It runs without root and
  with a read-only root file system. The credentials in `ngsi-ld/context-backend/htpasswd` and
  `apps/docker-compose.yml` (`NGSILD_CONTEXT_STORE_*`) are for the local dev environment only.
  When the volume is lost, unrelease and release the affected Datasets.
* History (Temporal API) comes from Scorpio. It is on by default (D-e), in the dev environment
  (`NGSILD_HISTORY_ENABLED=true`) and in Helm.

A Dataset gets NGSI-LD through the pipeline editor: a Data sink "NGSI-LD" per entity type and a named
API with the standard NGSI-LD. The Bruno folder `api/portal-backend/bruno-api/dataset-saga-ngsild` checks the
whole path with two Datasets in the CI job `api-test-backend`.

## Troubleshooting

**Something isn't working after pulling new changes?**

```bash
./stop-portal-dev.sh            # say "yes" to remove volumes
./start-portal-dev.sh
```

This wipes stale Keycloak state, database data, and cached configs. Fixes most issues.

**Keycloak login redirects fail or tokens are rejected?**

Re-copy the frontend env template — the Keycloak issuer URL may have changed:

```bash
cp portal-frontend/.env.local.template portal-frontend/.env.local
```

**Running from a VM (not localhost)?**

Override the Keycloak hostname before starting:

```bash
export KC_HOSTNAME=http://<your-vm-ip>:8080
./start-portal-dev.sh
```

---

## Common Commands

```bash
docker compose up --build       # Rebuild and start
docker compose down             # Stop services
docker compose down -v          # Stop and remove volumes
docker compose logs -f          # Follow logs
docker compose ps               # List running services
```

---
