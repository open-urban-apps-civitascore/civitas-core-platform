# Portal Backend API — Bruno Test Collection

API test collection for the Portal Backend, built with [Bruno](https://www.usebruno.com/).

## Prerequisites

| Service          | URL                        | Required for         |
|------------------|----------------------------|----------------------|
| Portal Backend   | `http://localhost:8089`     | All tests            |
| Keycloak         | `http://localhost:8080`     | Authentication       |
| PostgreSQL       | `localhost:5432`            | Backend persistence  |
| Model Atlas      | `http://localhost:8086`     | DataStructure release/version patch |

Start the backend with:

```bash
cd portal-backend
./gradlew bootRun --args='--spring.profiles.active=local,local-init'
```

## Running Tests

### Full suite (CLI)

```bash
cd api/portal-backend/bruno-api
npx @usebruno/cli run --env local-direct
```

This runs all folders alphabetically: `00-setup` → CRUD folders → `dataset-saga-workflow` → `zz-teardown`.

### Single CRUD folder

CRUD folders (`assignments`, `datasets`, `datasources`, etc.) depend on variables set by `00-setup`. Run setup first:

```bash
npx @usebruno/cli run 00-setup --env local-direct
npx @usebruno/cli run datasets --env local-direct
```

### Saga workflow (standalone)

The saga workflow is self-contained — it includes its own find-first lookup files that resolve all required entity IDs:

```bash
npx @usebruno/cli run dataset-saga-workflow --env local-direct
```

### Bruno GUI

Open the collection in Bruno, select the `local-direct` environment, and send individual requests. For CRUD requests, run the `00-setup` folder first (right-click → "Run Folder") to populate variables.

### Payload API examples

The `payload-api` folder contains a complete external-consumer flow:

1. `get-sta-payload` obtains a bearer token with `username` and `password` through Keycloak's public `api-access` client, then reads a SensorThings `Things` collection.
2. `get-ows-wms-payload` performs the same OAuth2 flow, then sends a WMS `GetCapabilities` query.
3. `get-ows-wfs-payload` performs the same OAuth2 flow, then sends a WFS 2.0.0 `GetCapabilities` query.

`get-api-access-token` remains available when you need to inspect or reuse the token manually; the
three payload requests do not depend on it.

Set `payloadDataSetId` in the selected environment to a real AVAILABLE dataset ID. The default named-API slugs are `things` for STA and `map` for OWS; change `staSlug` or `owsSlug` when the dataset uses different slugs. The requests target `apisixApiUrl`, so the gateway and its routes must be running.

The requests are tagged `payload-example`. The CI full-suite run excludes this tag because its
database is rebuilt for every run and does not contain a stable published dataset ID. Run the
`payload-api` folder explicitly after setting `payloadDataSetId` to exercise the examples.

The CI saga also runs equivalent authenticated WMS and WFS checks (`9k` and `9l`) before its cleanup.
Those checks use the saga's dynamically provisioned dataset ID, STA/OWS APIs, and APISIX routes.

## Folder Structure

```
bruno-api/
├── 00-setup/                    # Find-or-create test entities
│   ├── 00-find-existing-*.bru   # GET lookups (idempotent variable init)
│   ├── 01..07-create-*.bru      # POST creates (tolerate 409)
│   └── 07-fetch-permission-id   # Lookup for permission tests
├── assignments/                 # Assignment CRUD
├── authorities/                 # Authority endpoints
├── datasets/                    # DataSet CRUD + lifecycle
├── datasources/                 # DataSource CRUD + lifecycle
├── datastructures/              # DataStructure + Version CRUD + lifecycle
├── groups/                      # Group CRUD
├── named-api-contract/          # Named-API slug, backing-DataSink and one-per-standard rules + discovery (no saga)
├── permissions/                 # Permission read endpoints
├── pipelines/                   # Pipeline CRUD
├── roles/                       # Role CRUD
├── users/                       # User CRUD
├── dataset-saga-workflow/       # End-to-end saga test (standalone)
│   ├── 0a..0f-find-saga-*.bru   # Find existing entities from prior runs
│   ├── 1..6-create-*.bru        # Create datasource/group/role/dataset/pipeline/assignment
│   ├── 7-stage / 8-release      # Lifecycle transitions (triggers async saga)
│   ├── 9..10-verify-*.bru       # Verify state after saga (incl. named-API gateway behaviour)
│   ├── 11-unrelease / 12-unstage # Reverse lifecycle
│   └── 13..17-cleanup-*.bru     # Delete all created entities
├── dataset-saga-http/           # End-to-end test of HTTP/REST Pipelines (CI stack only)
├── dataset-saga-ngsild/         # End-to-end test of NGSI-LD Data storages (CI stack only)
├── zz-teardown/                 # Delete setup entities
├── environments/
│   └── local-direct.bru         # localhost:8089 (direct, no gateway)
├── collection.bru               # OAuth2 auth config
└── bruno.json                   # Collection metadata
```

## Idempotent / Repeatable Runs

All tests are designed to pass on **repeated runs** without manual cleanup. This is achieved through two patterns:

### 1. Find-first lookups

Before creating entities, lookup files search for existing ones by name. If found, the ID is stored in a variable and the subsequent `POST` simply gets a `409` (which is tolerated). This avoids the problem of `POST` returning `409` without an ID in the response body.

### 2. Multi-status assertions

Tests accept multiple HTTP status codes, each documented with inline comments:

```javascript
// 201=created, 409=already exists from previous run
expect(status === 201 || status === 409).to.be.true;

// 200=released, 400=not in READY state (already released)
expect(status === 200 || status === 400).to.be.true;

// 204=deleted, 404=already gone, 400=not in deletable state
expect(status === 204 || status === 404 || status === 400).to.be.true;
```

This is **not** ignoring errors — each accepted code represents a valid state the entity can be in during a re-run. The test verifies that the API responds correctly for the current state, rather than assuming a clean database.

## CI / GitLab Pipeline

The `api-test-backend` job in `.gitlab/ci/backend.yml` runs the Bruno tests automatically:

- **main / develop**: runs automatically after the backend JAR is built
- **Merge Requests**: manual trigger (when `portal-backend/` or `bruno-api/` files change)

The job spins up a self-contained Docker Compose stack (`dev-environment/ci/docker-compose.api-test.yml`) with PostgreSQL, Keycloak, Kafka, and the Portal Backend, then runs the full Bruno collection against it using the `ci` environment.

## Environments

### `local-direct` (local development)

Connects directly to the backend on the host machine (port 8089), bypassing the APISIX gateway.

| Variable       | Value                              |
|----------------|------------------------------------|
| `baseUrl`      | `http://localhost:8089/v1`         |
| `keycloakUrl`  | `http://localhost:8080`            |
| `realm`        | `civitas-core`                     |
| `username`     | `dev@civitas.local`                |
| `password`     | `dev123`                           |

Payload examples additionally use:

| Variable           | Value                                |
|--------------------|--------------------------------------|
| `payloadDataSetId` | A real AVAILABLE dataset ID           |
| `staSlug`          | `things`                             |
| `owsSlug`          | `map`                                |

### `ci` (GitLab CI)

Uses Docker Compose service names to reach containers within the CI network.

| Variable       | Value                              |
|----------------|------------------------------------|
| `baseUrl`      | `http://portal-backend:8089/v1`   |
| `keycloakUrl`  | `http://keycloak:8080`            |
| `realm`        | `civitas-core`                     |
| `username`     | `dev@civitas.local`                |
| `password`     | `dev123`                           |
| `wiremockUrl`  | `http://wiremock:8080`            |
| `scorpioUrl`   | `http://civitas-scorpio:9090`     |
| `ngsildContextsReadUrl` | `http://civitas-ngsild-contexts:8080` |

`dataset-saga-http` needs `wiremockUrl`, the WireMock of the CI stack, which both the Bruno runner
and NiFi reach. The folder registers the responses of its API calls through the WireMock admin API
and removes them at the end, so a new test case changes only Bruno files. The local environments
have no WireMock.

`dataset-saga-ngsild` needs the NGSI-LD services of the CI stack (`API_TEST_NGSILD=true`): Scorpio,
read directly at `scorpioUrl` with the header `NGSILD-Tenant`, and the read listener of the context
backend at `ngsildContextsReadUrl`. Its Pipelines read WireMock like `dataset-saga-http`, and
WireMock, under the alias `hook.example.test`, receives the NGSI-LD notifications.

Authentication is handled automatically via OAuth2 password grant (configured in `collection.bru`).

### Gateway routing (issue #1368)

FROST published-data routes are served under the configured API virtual host at
`/v1/datasets/{id}/*`. All environments define one variable used by the dataset
saga workflow tests (`9c`, `9d`):

| Variable         | Purpose                                                              |
|------------------|----------------------------------------------------------------------|
| `apisixApiUrl`   | Gateway URL whose hostname matches the `hosts` filter on FROST routes |

The hostname in `apisixApiUrl` (e.g. `api.localhost`) must match the `hosts` value on
the saga-provisioned APISIX routes; that happens automatically when the HTTP client
resolves the hostname (either via Docker network alias in CI or via `/etc/hosts`
locally — see `dev-environment/README.md`).
