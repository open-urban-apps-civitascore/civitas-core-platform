# Superset Config Adapter

Saga command handler for Apache Superset. In the dataset sagas, it registers the Superset datasets of a
CORE dataset, creates the dashboard shells that the portal defines and keeps their access lists in step with
CORE rights. It works through the Superset REST API with a local service account. It does not create charts:
users add their own charts to a dashboard in Superset. It is a saga handler only; there is no CloudEvent
adapter named `superset`.

## Operations

| Forward | Payload fields | Compensation | Compensation payload |
|---|---|---|---|
| `REGISTER_DATASET` | `datasetId`, `datasetName`, `staticName`, `datasinks`, `projectId` (with a FROST sink), `dashboards`, `artifacts` | `DEREGISTER_DATASET` | `datasetIds`, `dashboardIds` that this run created |
| `DEREGISTER_DATASET` | `datasetId`, `dashboardIds` | — | — |
| `UNPUBLISH_DASHBOARDS` | `dashboardIds` | — | — |

As a forward step in the delete saga and in the dashboard cleanup saga, `DEREGISTER_DATASET` deletes the
given dashboards and every Superset dataset stamped with the CORE `datasetId`. The cleanup saga removes the
Superset objects of a deleted dataset when the Superset step of its delete saga failed.

An entry of `dashboardIds` (`DEREGISTER_DATASET`) and of `deletedDashboardIds` (`REGISTER_DATASET`) is a
Superset dashboard id or a CORE dashboard id (a UUID). The CORE dashboard id is the UUID of the Superset
dashboard. CORE sends it when it never got the Superset id, for example when a run created the dashboard
and then failed. The step then finds the dashboard by its UUID and deletes it only when the service account
created it.

The create and update sagas run `REGISTER_DATASET` together with the other infrastructure. A change of
dashboards or dashboard rights alone runs it in the dashboard sync saga, without the other adapters.

In the unrelease saga, `UNPUBLISH_DASHBOARDS` sets `published` to false on the given dashboards and removes
the Public role from their viewers. The dashboards, their charts and the other viewers stay; a later release
publishes them again. A dashboard that no longer exists is skipped.

`REGISTER_DATASET`:

- Creates one physical Superset dataset per `POSTGIS` sink table, on the readable view in the schema
  `staticName` (see [../config-adapter-postgis/README.md](../config-adapter-postgis/README.md)).
- With a `FROST` sink, creates one virtual Superset dataset per FROST scoped view, in the FROST dataset
  schema `staticName`. The label follows the current `datasetName`; a stamped `frostView` marker finds the
  dataset again after a rename. The dataset catalog is the connection catalog (`superset.trino.catalog`),
  because the connection allows only one catalog; the SQL names the catalog `sensordata` in full.
- Syncs each entry in `dashboards`: an entry without `externalDashboardId` creates a dashboard; an entry with
  one updates that dashboard. When that dashboard no longer exists in Superset, the step creates a
  replacement with the CORE dashboard id as its UUID. Superset keeps a deleted dashboard with its UUID and
  rejects a new one with the same UUID, so the step first restores a deleted dashboard with this UUID
  (`POST /api/v1/dashboard/<uuid>/restore`), with its charts. Any Superset user who can write dashboards
  can set the UUID of a dashboard. So the step adopts or restores a dashboard only when the service account
  created it (`created_by`). Otherwise it deletes a restored dashboard again, logs a security event
  (`Security event: ...` at ERROR) and fails with HTTP 409, which is not retried. The dashboard model in `artifacts` gives title, description and release state; Superset's
  `published` flag follows the CORE release state.
- Writes the editors and viewers of the datasets and dashboards from the CORE rights, and ensures the narrow
  dataset-creator role for dashboard editor groups.
- Creates or updates the `CORE` Trino connection by name (see [../DEPLOYMENT.md](../DEPLOYMENT.md)).
  `superset.trino.url` is required.

`staticName` is required. Only CORE generates it; the adapter never derives a schema name from the dataset
name, so the Superset datasets keep their schema after a rename of the dataset. The SQL of a FROST dataset
contains the name, so the adapters reject a name that does not match the `staticName` pattern and length of
`dataset.schema.json`.

`DEREGISTER_DATASET` deletes only the Superset datasets and dashboards that the failed run created. A
re-release reuses the Superset objects of the earlier release, which hold the charts of the users. A
dashboard rename in an update run is not compensated; the next sync reconciles it. The saga flow is in
[../config-adapter-flowable/README.md](../config-adapter-flowable/README.md).

## Behaviour

- **Authentication.** The handler logs in with `superset.service.username` and `superset.service.password` on the
  first command. Every request that gets HTTP 401 (an expired session) logs in again and is sent once more.
- **Rate limit.** Superset limits the requests per client address. A request that gets HTTP 429 waits for
  `Retry-After` (or a growing pause of 0.5 s to 30 s without it) and is sent again, up to 6 times. All
  pauses of one saga step, over all its attempts, take at most 60 s. Then the step fails with HTTP 429,
  which is retryable. The step runs in the poll thread of the saga trigger consumer, so this limit keeps
  one step short (see `../DEPLOYMENT.md`, section 1.2).
- **Retries.** HTTP 5xx, 401 and 429 answers and network errors return a retryable failure; the saga retries
  the step. Other 4xx answers fail the step at once. A compensation is never retried.
- **Group caches** hold the Subjects of all CORE groups only for the duration of one command. One request
  reads them for all groups.

## Configuration

The properties are in [../DEPLOYMENT.md](../DEPLOYMENT.md) under **Superset**.

## Error codes

| Code | Name | Meaning | Retryable |
|---|---|---|---|
| 3703 | `SUPERSET_AUTH_ERROR` | Login or CSRF token request failed | yes, in a saga step: the handler reports it as HTTP 401 |

API failures in a saga step do not use these codes. They return a step failure with the HTTP status and the
Superset message; the retry rules above decide whether the step is retried.
