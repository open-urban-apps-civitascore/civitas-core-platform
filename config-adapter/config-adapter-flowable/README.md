# Flowable Saga Orchestrator

Orchestrates the dataset lifecycle sagas across the FROST, APISIX, PostGIS, GeoServer, NiFi pipeline and Superset adapters. The
Flowable engine runs embedded in the config-adapter JVM — no separate server — with the sagas defined as BPMN 2.0
processes under `src/main/resources/processes/` and state persisted in a PostgreSQL database of its own. Sequencing,
branching and compensation are in scope; the work of a step belongs to that adapter's saga command handler.

## Saga processes

One BPMN process per saga type; the trigger's `sagaType` selects it.

| `sagaType` | Process | Step order | On step failure |
|---|---|---|---|
| `DATASET_CREATE` | `dataset-create` | FROST branch → NGSI-LD `PROVISION` and `PRUNE` when `hasNgsiLdSink` → APISIX `CREATE_ROUTE` → geo branch → pipeline branch → GeoServer `PRUNE_FEATURE_TYPES` when `hasGeoSink` → pending-sink teardown → Superset registration when `hasDashboards` | reverse-order compensation; a failing prune or teardown step triggers it too; a Superset failure compensates only Superset resources and leaves the infrastructure provisioned |
| `DATASET_UPDATE` | `dataset-update` | FROST branch → APISIX `UPDATE_ROUTE` → geo branch → pipeline branch → GeoServer `PRUNE_FEATURE_TYPES` when `hasGeoSink` → dashboard branch when `hasDashboards` | reverse-order compensation; a failing prune is absorbed and the saga still succeeds; the dashboard branch is optional: its failure does not fail the saga; a failure of an earlier step skips it |
| `DATASET_DELETE` | `dataset-delete` | pipeline branch → APISIX `DELETE_ROUTE` → Superset `DEREGISTER_DATASET` when `hasDashboards` → geo teardown → FROST `DELETE_PROJECT` → NGSI-LD `UNPROVISION` when `hasNgsiLdSink` | best-effort: the chain continues, no compensation; the Superset step is optional, so its failure (or a missing Superset handler) does not fail the delete |
| `DATASET_UNRELEASE` | `dataset-unrelease` | pipeline branch → APISIX `DELETE_ROUTE` → Superset `UNPUBLISH_DASHBOARDS` when `hasDashboards` → NGSI-LD `REMOVE_CONTEXTS` when `hasNgsiLdSink` and no earlier step failed | best-effort: the chain continues, no compensation; the Superset step is optional, so its failure does not stop `REMOVE_CONTEXTS` |
| `DATASET_DASHBOARD_SYNC` | `dataset-dashboard-sync` | PostGIS `ENSURE_READABLE_VIEWS` when `hasGeoSink` → Superset `REGISTER_DATASET` | the saga fails at once, no compensation; the failure result carries `dashboardSyncFailed=true` |
| `DATASET_DASHBOARD_CLEANUP` | `dataset-dashboard-cleanup` | Superset `DEREGISTER_DATASET` | the saga fails at once, no compensation; the portal starts it again later |

| Saga | FROST branch (`hasFrostSink`) | Geo branch (`hasGeoSink`) | Pipeline branch (`hasPipelines`) |
|---|---|---|---|
| Create | FROST `CREATE_PROJECT` | PostGIS `PROVISION_SINK` → GeoServer `CREATE_WORKSPACE` → `CREATE_DATASTORE` → `PROVISION_LAYERS` when `hasLayers` | `DEPLOY_PIPELINES` |
| Update | FROST `UPDATE_PROJECT` | GeoServer `UPDATE_WORKSPACE` | `UPDATE_PIPELINES` |
| Delete | — | GeoServer `DELETE_WORKSPACE` → PostGIS `DEPROVISION_SINK` | `DELETE_PIPELINES` |
| Unrelease | — | — | `DELETE_PIPELINES` |

The create and update sagas run the prune behind its own `hasGeoSink` gateway after the pipeline branch: a pruned
feature type cannot be restored, so it MUST follow the last failable step — see
[../config-adapter-geoserver/README.md](../config-adapter-geoserver/README.md). `DATASET_UNRELEASE` tears down ingest
and consumer access only; the data-holding sink — the PostGIS table and the FROST project — and the GeoServer
workspace are kept so a later re-release reuses them. The create saga therefore prunes too: `PROVISION_LAYERS` never
removes a layer, so without the prune a layer deleted between unrelease and re-release stays served. A failed
prune fails the release and compensates it, which deletes the workspace: a successful release has to serve exactly the
Dataset's layers, and a released Dataset cannot be edited to retry the prune.

The create saga then removes the storage of the pending sinks, the Data sinks the portal marked
`pending_unprovision` and sends in `pendingUnprovisionDatasinks` apart from the active ones in `datasinks`:

| Step | Runs when |
|---|---|
| GeoServer `DELETE_WORKSPACE` | `hasPendingGeoSink` and not `hasGeoSink` |
| PostGIS `UNPROVISION_SINKS` | `hasPendingGeoSink` |
| FROST `DELETE_PROJECT` with the trigger's recorded `projectId` | `hasPendingFrostSink` and not `hasFrostSink` |
| NGSI-LD `UNPROVISION` of the Dataset's data | `hasPendingNgsiLdSink` and not `hasNgsiLdSink` |

These steps follow the prune for the same reason: what they remove cannot be restored, so they have no
compensation. A failing one fails the release and compensates the earlier steps; the portal keeps the pending
sinks, so the next release retries the teardown, and every teardown step absorbs objects that are already gone.

Compensation chains run in full reverse order:

| Saga | Chain |
|---|---|
| Create | `DELETE_PIPELINES` → `DELETE_WORKSPACE` → `DEPROVISION_SINK` → `DELETE_ROUTE` → NGSI-LD `UNPROVISION` → `DELETE_PROJECT` |
| Update | `DELETE_PIPELINES` → `RESTORE_WORKSPACE` → `RESTORE_ROUTE` → `RESTORE_PROJECT` |

The update saga has no NGSI-LD step: a Data storage changes only between unrelease and release, so the create saga
runs NGSI-LD `PRUNE` after `PROVISION`. `PRUNE` deletes the entities and the history of entity types the dataset no
longer has an `NGSI_LD` sink for; deleted data cannot be restored, so it has no compensation, and a failed `PRUNE`
compensates the release like a failed `PROVISION`. `PROVISION` writes the `@context` documents of the dataset to the
context backend, so the NGSI-LD steps run before `CREATE_ROUTE`: the documents exist before the route and the pipelines
use them (spec D13). The create saga's NGSI-LD compensation (`UNPROVISION` as `COMPENSATE_STEP`) deletes only the folder of
the dataset in the context backend, never entities. A failed `PROVISION` or `PRUNE` runs it and creates no route; a failed
`CREATE_ROUTE` runs it too. Unrelease (`REMOVE_CONTEXTS`) and delete (`UNPROVISION`) delete the folder after the
pipelines and the route are gone; unrelease keeps the data and the subscriptions (no route and no pipeline, so nothing
changes and no notification fires). When `DELETE_PIPELINES` or `DELETE_ROUTE` of the unrelease failed (`sagaError`
set), the Dataset stays released, so the step is skipped and the folder stays (spec D11).

The dashboard branch of the update saga runs after the last compensable step, as the Superset step of the
create saga does. The Superset step has no compensation in the update saga, so a later failure could not
undo the dashboards it created or deleted. The branch depends on the sinks:

| Condition | Steps |
|---|---|
| `hasDashboards` and `hasGeoSink` | PostGIS `ENSURE_READABLE_VIEWS` → Superset `REGISTER_DATASET` |
| `hasDashboards` and not `hasGeoSink` | Superset `REGISTER_DATASET` |

`ENSURE_READABLE_VIEWS` recreates the readable views of the PostGIS sink tables before Superset reads
them, so the views show the current columns of the tables (see
[../config-adapter-postgis/README.md](../config-adapter-postgis/README.md)). It has no compensation.
When it fails, the saga skips the Superset step, ends successfully and reports
`dashboardSyncFailed=true`, the same as a failed Superset step.

A transient Superset error (5xx, 401, 429, network) is retried up to three times with short
backoff. Other errors fail the step at once. A compensation is not retried. If the step fails, the dataset infrastructure result remains successful and contains
`dashboardSyncFailed=true`. The portal stores this state on the dashboard card. A later dataset
update can attempt the Superset step again.

The Superset compensation of the create saga deletes only the Superset datasets and dashboards that
the failed run created. A re-release reuses the Superset objects of the earlier release, which hold
the charts of the users; compensation keeps them. The delete saga removes every Superset dataset
stamped with the CORE dataset id. Create and update remove the Superset datasets of sinks that the
dataset no longer has.

The portal starts the dashboard sync saga for a change of dashboards or dashboard rights on an
AVAILABLE dataset. It touches no other infrastructure, so it cannot roll back FROST, APISIX,
GeoServer or the pipelines, and it holds the dataset only for the Superset calls. The trigger carries
the active sinks, because `REGISTER_DATASET` deletes the Superset datasets of sinks that are not in
the list.

The delete saga goes on when its Superset step fails. Its success result then carries
`dashboardCleanupFailed=true`. The portal deletes the dataset, keeps its id and the Superset ids of
its dashboards (or the CORE dashboard id, which is the Superset UUID, when it has no Superset id), and starts the dashboard cleanup saga on a schedule until it succeeds. The trigger of
the cleanup saga carries the `sagaId`, so the portal can match the result.

The FROST, GeoServer
and NGSI-LD links of each chain are gated on the same derived flag as the forward branch, so a saga
attempts no compensation for a branch it never ran.

## Branch flags

Derived from the trigger payload by the consumer and never read from it. Gating the geo branch keeps a deployment
without a GeoServer adapter from failing every delete, and avoids a recursive workspace delete on a dataset that has
no geo data. Gating the FROST branch keeps a dataset that stores nothing in FROST from being given a project, and
leaves the APISIX step without an `upstreamUrl` — which it requires only for an `STA` slug.

The active-sink flags gate provisioning, not teardown: `DELETE_PROJECT` runs for every delete saga, keyed on the recorded
`projectId` the trigger carries, so a FROST sink removed before the dataset cannot strand the project. The geo
teardown is the exception, because the table it drops is named only in the sink entry a removal takes away.

| Flag | True when |
|---|---|
| `hasFrostSink` | `datasinks` is a list holding an entry whose `type` is `FROST` |
| `hasGeoSink` | `datasinks` is a list holding an entry whose `type` is `POSTGIS` |
| `hasNgsiLdSink` | `datasinks` is a list holding an entry whose `type` is `NGSI_LD`, or `namedApis` holds an entry whose `standard` is `NGSI_LD` (the unrelease trigger carries no `datasinks`) |
| `hasPendingFrostSink` | `pendingUnprovisionDatasinks` is a list holding an entry whose `type` is `FROST` |
| `hasPendingGeoSink` | `pendingUnprovisionDatasinks` is a list holding an entry whose `type` is `POSTGIS` |
| `hasPendingNgsiLdSink` | `pendingUnprovisionDatasinks` is a list holding an entry whose `type` is `NGSI_LD` |
| `hasLayers` | `layers` is a non-empty list |
| `hasPipelines` | `dataPipelines` or `pipelineIds` is a non-empty list |
| `hasDashboards` | `dashboards`, `dashboardIds` or `deletedDashboardIds` is a non-empty list; for a delete saga also when `datasinks` holds a `POSTGIS` or `FROST` entry |

## Behaviour

- **Steps execute in-process.** A step resolves the adapter's `SagaCommandHandler` from the registry by name and calls
  it directly, so no Kafka round trip is paid per step and no step-level topics exist.
- **`frost` and `apisix` MUST be registered** — the startup check demands both regardless of which sagas the
  deployment runs, and their absence fails startup — every delete saga runs `DELETE_PROJECT`, whatever the dataset's
  sinks are. `nifi`, `geoserver`, `postgis`, `ngsild` and `superset` resolve lazily per step, so a deployment without them boots; a
  forward step reaching an absent handler raises a saga failure routed through the normal path rather than crashing.
  Exception: a step with the field `skipWithoutHandler=true` is skipped with a WARN when its handler is switched off on purpose (for `ngsild`: `ngsild.scorpio.url` unset); a handler that failed to start fails the step. The NGSI-LD `REMOVE_CONTEXTS` (unrelease) and
  `UNPROVISION` (delete) steps use it, so a Data Owner can clean up a dataset after NGSI-LD was switched off.
- **Optional steps.** A step with the field `optional=true` records its failure as `<stepId>_error`
  and routes through its error boundary, but does not set `sagaError`, so the saga still ends
  successfully. The dashboard steps of the update saga (`ensure-readable-views`, `sync-superset`), the
  Superset step of the delete saga (`deregister-superset`) and of the unrelease saga
  (`unpublish-dashboard`) are optional. A failed dashboard step of the update saga is reported as
  `dashboardSyncFailed`. A failure result carries `dashboardSyncFailed=true` when the saga had
  dashboards (`hasDashboards`) and no dashboard step (`register-superset`, `sync-superset`)
  completed. The dashboard steps of the create and update sagas run last, so no later step can fail
  after them. The step delegate records the completed
  steps in the internal variable `_completedSteps`. A dataset works
  without dashboards. A Superset dataset that stays after a delete is closed: OPA cannot resolve its
  schema to a CORE dataset. A dashboard that stays published after
  a failed unpublish is still not public, because OPA allows anonymous access only to dashboards of
  available Open data datasets.
- **Compensation is best-effort.** A teardown that fails or finds no handler is recorded in `compensationErrors` and
  the chain continues; the result then reports `FAILED` rather than `COMPENSATED`. Each step records what it created
  under its own step id and its teardown acts on that record rather than on current configuration.
- **Triggers are idempotent.** The Kafka record coordinate — topic, partition and offset — is the process business
  key, checked against both running and finished instances, so a redelivered record starts no second saga.
- **A malformed trigger is dropped, not retried.** A missing or non-string `sagaType`/`datasetId`, or an unknown saga
  type, is logged and its offset committed. A transient failure instead seeks every partition of the batch back to
  its last safe offset, so nothing is lost.
- **Process deployment is idempotent.** Duplicate filtering means a restart adds a process version only when a BPMN
  file's content changed.
- **Schema creation and crash recovery are automatic.** Flowable creates and updates its own `ACT_`-prefixed tables
  against the configured database and runs its async executor, which is what lets a saga resume after a crash.
- **A success result carries only** `sagaId`, `datasetId` and the keys the step handlers produced, never the original
  trigger payload fields.
- **`DEPROVISION_SINK` drops the per-dataset schema.** It drops the read role, then the sink table, then the dataset's
  own schema with `RESTRICT`, skipping `public`. A schema left non-empty fails the step and nothing is force-dropped;
  in the best-effort delete saga the chain continues past that failure.

The module defines no adapter error codes: a failing step raises a BPMN error routed to the compensation or
best-effort path, and the codes a step produced belong to the adapter that ran it.

## Kafka contract

Only the saga boundary crosses Kafka. `sagaType` is a payload field, not a topic: one trigger topic carries
every saga type, and steps are dispatched in-process from there.

| Topic | Direction | Key | Payload |
|---|---|---|---|
| `de.civitascore.dataset.saga.trigger` | consumed | — | `sagaType`, `datasetId`, and the fields the steps consume: `datasinks`, `pendingUnprovisionDatasinks`, `projectId`, `layers`, `styles`, pipelines |
| `de.civitascore.saga.result` | published | `sagaId` | `SAGA_COMPLETED`, or `SAGA_FAILED` with `status` `FAILED` or `COMPENSATED` |
| named by `pipeline.status-topic` | published | `datasetId/pipelineId` | pipeline runtime status |

The result producer runs with `acks=all` and idempotence enabled.

## Configuration

The values that ship, env vars and database provisioning live in [../DEPLOYMENT.md](../DEPLOYMENT.md).

| Property | Role |
|---|---|
| `flowable.jdbc.url` / `.username` / `.password` | Saga state database |
| `flowable.kafka.group.id` | Consumer group of the saga trigger consumer |
| `kafka.bootstrap.servers` | Broker list, shared with the adapter consumers |
| `pipeline.status-topic` | Topic carrying pipeline state transitions |

All three JDBC properties MUST resolve or startup fails with an incomplete-configuration error. A url and a
username ship with values, so only an unresolved password fails startup; an unset `FLOWABLE_JDBC_URL` connects to
the development database instead. Flowable requires a database of its own, separate from any other component's.

## Testing

```bash
mvn test -pl config-adapter-flowable          # unit and process tests on in-memory H2, no Docker
mvn -pl config-adapter-flowable -am verify    # adds integration tests, requires Docker
```

Test engines run synchronously so process assertions are deterministic; deployed engines run the async
executor. Container image tags live in `TestContainerImages`. The process files carry BPMN DI layout, which a
BPMN 2.0 modeler generates and bpmn.io needs to render them.

## Timer process `ngsild-reconcile`

When the `ngsild` handler is registered, `BpmnProcessDeployer` also deploys `ngsild-reconcile`: a timer start event with the cycle `R/<ngsild.reconcile.interval>`
(default `PT5M`) sends `RECONCILE` to the `ngsild` adapter, without a dataset and without a saga result. The cycle is
written into the process XML at deployment, so a changed interval deploys a new process version that replaces the
timer. Without the `ngsild` handler (NGSI-LD off) the process is not deployed; a timer left from an earlier
deployment skips the step quietly. A failed run ends the instance at
`error-end` and is logged; the next run repeats the work.
