# CIVITAS AuthZ Rego Policies

OPA (Open Policy Agent) policies for authorization decisions in the CIVITAS CORE Platform.

## Overview

This directory contains Rego policies that evaluate authorization requests from APISIX. OPA acts as the Policy Decision Point (PDP) - it receives requests, evaluates them against policies and user context, and returns allow/deny decisions.

**Key Design Principles:**
- **Fail-secure**: Unknown endpoints, invalid paths, and missing data result in denial
- **Multi-backend**: Provider architecture supports different API styles (REST, OData)
- **Defense-in-depth**: Path validation even though APISIX normalizes URLs
- **Separation of concerns**: Library → Providers → Dispatcher → Policy

## Directory Structure

```
authz/rego/
├── policy/                      # Core policy modules
│   ├── main.rego                # Entry point: allow/deny decision with reason
│   ├── permission_eval.rego     # Permission lookup and evaluation
│   ├── request_facts.rego       # Decodes the request facts header set by the gateway
│   ├── facts_rules.rego         # Rules that depend on request facts (data pools)
│   ├── resource_mapping.rego    # Dispatcher: routes to backend providers
│   └── system_authz.rego        # Locks OPA's own REST API (--authorization=basic)
│
├── lib/                         # Shared libraries
│   ├── authz_repository.rego    # GET lookups against the AuthZ Repository (timeout, cache)
│   └── genericrestmapper.rego   # Reusable REST path parsing (/v1/resource/{id})
│
├── providers/                   # Backend-specific implementations
│   ├── portal_backend.rego      # Portal Backend API (REST)
│   └── frost_server.rego        # FROST Server stub (OData - F-005)
│
├── data/                        # OPA data directory (data.* namespace)
│   └── backends/                # Endpoint → permission mappings (data.backends.*)
│       ├── portal_backend/
│       │   └── data.json        # → data.backends.portal_backend.endpoints
│       └── frost_server/
│           └── data.json        # → data.backends.frost_server.endpoints
│
├── test/                        # Unit tests (mirrors source structure)
│   ├── lib/
│   ├── providers/
│   └── policy/
│
├── .manifest                    # OPA bundle manifest
├── build-bundle.sh              # Bundle build with pre-flight checks
└── run-tests.sh                 # Test runner (Docker-based)
```

## Architecture

### User Context (M5)

OPA needs user context (groups, roles, permissions) to evaluate authorization. This comes from two sources:

1. **JWT claims from Keycloak**: Contains system roles and group memberships
2. **AuthZ Repository lookup**: Maps Keycloak `sub` (externalId) to internal userId and fetches full permission hierarchy from database

**M5 Integration**:
- APISIX validates JWT and passes claims to OPA via the OPA plugin
- OPA extracts `sub` from JWT claims
- OPA calls AuthZ Repository (`http.send`) to get user's permissions: `GET /api/v1/user-context/{externalId}`
- AuthZ Repository does the externalId→userId mapping and returns groups/assignments/permissions
- OPA evaluates policies with the combined context

**Why two sources?**
- JWT contains Keycloak-managed data (system roles, group memberships)
- AuthZ Repository contains platform-managed data (fine-grained permissions, scope assignments)
- The split allows Keycloak to handle identity while the platform manages authorization

### Request Flow

```
APISIX Request → resource_mapping.rego (dispatcher)
                        │
                        ├─ input.service.name: "portal-backend"
                        │       └→ portal_backend.rego → genericrestmapper.rego
                        │
                        └─ input.service.name: "frost-server"
                                └→ frost_server.rego (stub, denies all)

                        ↓
                 permission_eval.rego
                 (lookup permission from backend data)
                        ↓
                    main.rego
                 (final decision)
```

Backend identification uses APISIX Service metadata (`with_service=true` in the OPA plugin).
OPA reads `input.service.name` to dispatch to the correct provider.

### Why This Architecture?

**Problem**: Different backends have different URL patterns:
- Portal Backend: REST style `/v1/users/123`
- FROST Server: OData style `/v1.1/Things(123)/Datastreams`

**Solution**: Provider pattern with shared library:
1. `genericrestmapper.rego` - Handles common REST `/version/resource/{id}` patterns
2. Each provider wraps the library or implements custom parsing
3. `resource_mapping.rego` dispatches based on `input.service.name` (APISIX service metadata)
4. FROST provider is a stub until OData parsing is implemented (F-005)

### Data Path Convention

Backend data files must be at `data/backends/{backend_id}/data.json` to resolve as `data.backends.{backend_id}.*`:

```
data/backends/portal_backend/data.json  →  data.backends.portal_backend.endpoints
data/backends/frost_server/data.json    →  data.backends.frost_server.endpoints
                                         +  data.backends.frost_server.api_host  (issue #1368)
```

The `frost_server` backend additionally exposes an `api_host` key (e.g. `api.localhost`) that the
provider uses as a host guard: only requests arriving on the configured API virtual host match
the FROST path pattern. If `api_host` is empty or the request's `Host` header does not match it,
the provider fails closed (`path_pattern == ""`). Deployments should inject the
environment-specific API host via Helm/Kustomize overlay.

### Decisions on Request Content

The APISIX `opa` plugin never sends the body, but some permissions depend on an object the body names, for example the data pool a dataset moves to. The gateway plugin `civitas-request-facts` (`apisix-plugins/civitas-request-facts/`) copies allow-listed JSON pointers of the body into one header:

```
x-civitas-request-facts: base64url({"v": 1, "status": "ok", "facts": {"/datapoolId": "<uuid>"}})
```

| Part | Task |
|---|---|
| Gateway plugin | Sets the header on every request, so a client copy never arrives. It copies a fixed list of body fields, so a plugin config is `{}`. Values are ids only: a string, null or a list of strings. `status` names why facts are unusable (`not_json`, `too_large`, …). |
| `request_facts.rego` | Only reader of the header. Anything but `v: 1` and `status: "ok"` leaves the facts undefined. |
| `facts_rules.rego` | One rule per case, selected per endpoint and method by `_facts_rules` in `data.json`. A rule adds to the route's own permission, so it can only narrow a decision. |
| Backend | Executes only the values OPA saw (`RequestFactsVerifier`). Where it executes a body value, a missing header or a different value answers 403. |

Rules (tenant-wide = TENANT or unscoped assignment; it also satisfies every pool check):

| Request | Rule |
|---|---|
| `POST /v1/datasets` | `DATASET_CREATE` on the body's `datapoolId`; tenant-wide when it is null or absent |
| `POST /v1/datasets/{id}/move` `{"datapoolId": B}` | `DATASET_UPDATE` on the dataset (route permission), plus `DATASET_RELEASE` if it is AVAILABLE; `DATAPOOL_UPDATE` on the stored pool A unless the dataset has none; `DATASET_CREATE` on B, tenant-wide when B is null. |
| `POST`/`PUT`/`PATCH /v1/datasources[/{id}]`, `PATCH …/released/meta` | `DATAPOOL_READ` on every pool in `datapoolScope.datapoolIds`, no condition when the list is absent or null; and `DATASTRUCTURE_READ` on the data structure of `dataStructureVersionId`, unless it is null, absent or the version the data source already has; and `DATASTRUCTURE_READ` on the data structure of every `connector.apiCalls[].dataStructureVersionId`, also an unchanged one, no condition when `apiCalls` is absent |
| `POST /v1/datastructures/{id}/versions/{id}/duplicate-as-datastructure` | `DATASTRUCTURE_READ` on the source data structure (route permission); `DATASTRUCTURE_CREATE` tenant-wide. The rule reads no request fact, so a missing or unusable header does not deny it. |
| `POST /v1/use-cases` | `DATASET_CREATE` and `DATAPOOL_READ` on the body's `datapoolId`; no condition when it is null or absent. Denied when the body has another field with a fact. The backend vouches for the data structure versions that the install creates in the same request, and for the checked pool. |

A dataset's pool is set on create and changed only by a move; the edit routes accept only the current pool. A move counts as "delete here, create there": leaving a pool needs the right to manage it, arriving needs the same right as a create there.

- **Denials:** the client gets `permission_denied` as for any other missing right. On an endpoint with a facts rule, the decision log also shows `facts_status`: the gateway status, `missing` when the header is absent or cannot be decoded, or `unreadable` when it has no status.
- **Size limit:** the header holds at most 4096 base64 characters (plugin `max_header_size`), about 75 ids. Above that the status is `too_many` and the request is denied.

To add a case:

1. Add the pointer to the plugin's field list and to `RequestFactPointers` (portal-backend; `RequestFactsContractTest` keeps both lists equal).
2. Add the rule to `facts_rules.rego` and the `_facts_rules` flag to `data.json`.
3. Compare the executed value in the backend.

## Usage

### Running Tests

```bash
./run-tests.sh
```

Runs all unit tests via Docker (no local OPA installation required).

### Building a Bundle

```bash
./build-bundle.sh              # Auto-generates revision from git SHA
./build-bundle.sh v1.0.0       # Explicit revision
```

Pre-flight checks:
1. `opa fmt --diff` - Formatting
2. `opa check --strict` - Type checking
3. `opa test policy lib providers test data ../../apisix-plugins/ngsi-ld-guard/t/operation-cases.json cases/payload-read-cases.json -v` - Unit tests (the NGSI-LD operations are shared with the plugin tests, the read right on a dataset with the NGSI-LD config adapter)

Output: `bundle.tar.gz` containing compiled policies and data.

### Testing Manually

```bash
# Start AuthZ stack (OPA + APISIX + AuthZ Repository)
cd dev-environment/authz && docker compose up -d

# Query a decision
curl -X POST http://localhost:8181/v1/data/civitas/authz/decision \
  -H "Content-Type: application/json" \
  -d '{
    "input": {
      "request": {
        "method": "GET",
        "path": "/v1/users",
        "headers": {}
      },
      "service": {"name": "portal-backend"}
    }
  }'
```

## Adding a New Backend

1. **Create provider** at `providers/{backend_id}.rego`:
   ```rego
   package civitas.authz.providers.my_backend

   import data.civitas.authz.lib.restmapper

   endpoints := data.backends.my_backend.endpoints
   path_pattern := restmapper.match_pattern(input.request.path, endpoints)
   ```

2. **Create data file** at `data/backends/{backend_id}/data.json`:
   ```json
   {
     "_version": "1.0.0",
     "_backend_id": "my-backend",
     "endpoints": {
       "/v1/things": {"GET": "THING_READ", "POST": "THING_CREATE"},
       "/v1/things/{id}": {"GET": "THING_READ", "DELETE": "THING_DELETE"},
       "/v1/things/{id}/publish": {"POST": ["THING_UPDATE", "THING_PUBLISH"]}
     }
   }
   ```

   **Naming convention**: `ENTITY_ACTION` (e.g., `THING_READ`, not `READ_THING`).
   **AND-permissions**: Use JSON arrays for endpoints requiring multiple permissions simultaneously (e.g., `["THING_UPDATE", "THING_PUBLISH"]`). The user must hold **all** listed permissions.

3. **Register in dispatcher** (`policy/resource_mapping.rego`):
   ```rego
   import data.civitas.authz.providers.my_backend

   path_pattern := my_backend.path_pattern if {
       backend_data_key == "my_backend"
   }

   backend_endpoints := my_backend.endpoints if {
       backend_data_key == "my_backend"
   }
   ```

4. **Add tests** at `test/providers/{backend_id}_test.rego`

5. **Update docker-compose.yml** if needed for volume mounts

## Security Notes

- **Backend ID validation**: Only alphanumeric, dashes, underscores allowed
- **Path validation**: Rejects `..`, null bytes, backslashes, paths > 2048 chars
- **Fail-secure defaults**: Unknown backends/endpoints/paths → deny
- **No filesystem access**: `data.backends[key]` is in-memory lookup, not file read
- **Locked OPA API**: OPA runs with `--authorization=basic`, and `policy/system_authz.rego` allows
  only `POST` on the documents in `decision_paths` (the gateway decisions, the Trino decisions
  `civitas/trino/allow` and `civitas/trino/row_filters/result`, the Superset rules of
  `civitas/superset`; no query parameters) and `GET /health`. Every other
  request, including any write to policies or data, gets 401. A new decision document needs an
  entry in `decision_paths`, or its caller gets 401
- **Trino bypass of the config adapter**: `policy/trino.rego` gives the Superset service account
  of the config adapter (OPA config key `trino_local_admin_user`, default
  `civitas-config-adapter`) the metadata of all Dataset schemas in the catalogs `geodata` and
  `sensordata`, also before a reader has a right. It needs this to register the Superset datasets
  of a new Dataset. The bypass has no access to other catalogs (for example `system`) or other
  schemas (for example `public`). It may run a `SELECT` on a Dataset table, because Superset runs
  the SQL of a virtual (FROST) dataset to find its columns, but the row filter `false` gives it no
  rows. The name must be the same as `superset.service.username` of the config adapter. To disable
  the bypass, set `"trino_local_admin_user": ""` in the OPA config (`data.config`); the config
  adapter then cannot register Superset datasets before a reader right exists

## Key Files Reference

| File | Purpose |
|------|---------|
| `policy/main.rego` | Entry point, produces `{allowed: bool, reason: string}` |
| `policy/permission_eval.rego` | Checks if user has required permission(s) — supports AND-permission sets |
| `policy/request_facts.rego` | Decodes `x-civitas-request-facts`; fails secure on anything but status ok |
| `policy/facts_rules.rego` | Rules that narrow a route's permission: dataset create and move, data source pool scope and data structures, data structure copy into a new data structure, use case install |
| `policy/resource_mapping.rego` | Identifies backend, dispatches to provider |
| `lib/authz_repository.rego` | `lookup(base_url, id)` against the AuthZ Repository, used by the dataset and data structure fetchers |
| `lib/genericrestmapper.rego` | Path validation, `/version/resource/{id}` matching |
| `data/backends/*/data.json` | Endpoint → permission mappings per backend |

## Related Documentation

- ADR-001: Collection Endpoint Filtering — see official ADR repository
- AuthZ Deployment Guide — see MR comments (Team 3)
