# Patches to Scorpio

The image build applies every `*.patch` in this directory to the pinned Scorpio source
(`git apply`, in name order) and runs the tests that the patches add (`Civitas*Test`). A patch
that does not fit the source stops the build. Check every patch again when you update Scorpio.

| Patch | Why | Spec |
|---|---|---|
| `0001-keep-jsonldContext-of-subscriptions.patch` | The context URL of a subscription is the same in both directions: the `jsonldContext` that the client sends is the URL in the notifications (`Link` header, `@context`) and in `GET /subscriptions/{id}`. Scorpio does not load it, because the public URL needs credentials; it compacts with the context of the request, which the guard plugin sets to the internal form of the same document. Also: the `Link` header after a PATCH (upstream sends none), and the tenant header only for a named tenant (upstream sends its internal key of the default tenant after a restart) | epic-295, Q23 (option A) |
| `0002-tenant-schema-isolation.patch` | One PostgreSQL schema for each tenant instead of one database, selected with `SCORPIO_TENANT_ISOLATION`. Each Dataset is one tenant (the gateway sets `NGSILD-Tenant`). The Scorpio user needs no `CREATEDB` | epic-295, D18 |
| `0003-load-subscription-context-of-tenants.patch` | Upstream fault: a subscription in a named tenant stops Scorpio at the next start (NullPointerException), in both isolation modes. Scorpio stores every context in the default tenant, but loads it from the tenant | epic-295, D18 |
| `0004-blocking-subscription-sync-handlers.patch` | Upstream fault: the Kafka handlers of the subscription sync run on the event loop. When the first sync or alive message arrives while Scorpio starts, it creates the subscription service there, whose start blocks; the start fails and the readiness stays DOWN. With many tenants the start takes longer, so this happens often. The handlers now run on a worker thread (`@Blocking`) | epic-295, D18 |
| `0005-history-in-order.patch` | Upstream fault: the history loses updates. It writes the buffered events of a tenant in batches by kind, all at the same time, and starts the next flush while the last one still writes. An update that reaches the database before the create of its entity fails, takes the other updates of its batch with it, and is logged at DEBUG only. The history now writes the events of a tenant in their order, each batch in one transaction | epic-295, D-d |
| `0006-delete-removes-history.patch` | Deleting an entity deletes its history; deleting an attribute deletes its values from the history. Upstream keeps the values and adds `deletedAt` marks (NGSI-LD), so personal data cannot be erased | epic-295, decision of 2026-11-05 |
| `0007-delete-attribute-with-datasetid.patch` | Upstream fault: deleting the instance of an attribute with a `datasetId` always answers 404, so neither its value nor its history can be deleted. The condition of the update writes its parameters into a string literal, where PostgreSQL does not replace them; it now binds them | epic-295, decision of 2026-11-05 |
| `0008-netty-with-security-fixes.patch` | Netty of Quarkus 3.28.4 (4.1.127.Final) has a fixable CRITICAL vulnerability, which fails the container scan. The parent POM imports the Netty BOM of a later 4.1 release before the Quarkus BOM | Container scan of the image |

The image test (`../test/`) checks the patches in the built image, against PostgreSQL and Kafka.

## Changes of patch 0001

| File | Change |
|---|---|
| `SubscriptionController` (create) | The context of the subscription is the context of the request. Upstream loads `jsonldContext` and uses it instead |
| `SubscriptionService.createSubscription` | Keeps the `jsonldContext` of the client as the URL of the notifications. Without one, the URL of the implicit context (upstream) |
| `SubscriptionService.updateSubscription` | Sets the `Link` header (stored `jsonldContext`) and the tenant header, as a reload does |
| `SubscriptionService` reload and sync | Tenant header only for a named tenant |
| `SubscriptionTools.getContextForNotification` | Always the stored context of the subscription; never loads `jsonldContext` |
| `CivitasJsonldContextTest` (new) | Plain unit tests: create with and without `jsonldContext`, notification context not loaded, PATCH headers for the default and a named tenant |

Contract with the `ngsi-ld-guard` plugin: on create the plugin sends `jsonldContext` (the public
URL) in the body, no `@context` in the body, and the internal URL of the same document in the
`Link` header (`Content-Type: application/json`). On PATCH it sends no `jsonldContext` (Scorpio
rejects the member in an update) and the internal URL of the stored `jsonldContext` in the `Link`
header, because a PATCH without a context replaces the stored compaction context with the core
context. The context of a subscription never changes.

## Changes of patch 0002

`SCORPIO_TENANT_ISOLATION` (`scorpio.tenant.isolation`):

| Value | Behaviour |
|---|---|
| `database` (default) | Upstream: Scorpio creates one database `ngb<hash>` for each tenant |
| `schema` | Scorpio creates one schema `ngb_<32 hex>` for each tenant in the configured database (`DBNAME`) |

Any other value stops the start. In schema mode, the first access to a tenant (read or write, header
`NGSILD-Tenant`) creates its schema, so a tenant without data reads as empty, not as 404
`TenantNotFound` (database mode: upstream, only a write creates the tenant). The gateway sets the
tenant from the route, so a client cannot create schemas. The
default tenant (no header) stays in the schema `public`.

| File | Change |
|---|---|
| `ConnectionManager` | In schema mode: `CREATE SCHEMA IF NOT EXISTS` instead of `CREATE DATABASE` (a parallel create by another instance counts as success). All named tenants share one pool of the configured database, without a cache of prepared statements (a cached plan keeps the row types of its schema): each use checks that the schema still has the migration it had when the tenant became ready and sets the `search_path` `<schema>,public` on the connection, in one statement, and the statements run as upstream, each in its own transaction. When the check fails, Scorpio forgets the tenant and uses it once more as on its first access. One pool for each tenant would need connections in the number of tenants. The first access of a tenant creates and migrates its schema once (parallel requests share it), with Flyway on a worker thread and a JDBC data source that is closed afterwards. A schema with the last migration of the default tenant needs no Flyway run, so the start stays fast with many tenants. The table `tenant` keeps the schema name in `database_name`. Database mode is unchanged |
| `CivitasTenantSchema` (new) | Schema name: `ngb_` and the first 16 bytes of the SHA-256 of the tenant name. Upstream uses `String.hashCode()`, so two tenant names with the same hash code (for example `Aa` and `BB`) would share one database. Resource provider for Flyway that replaces `public.` in the migrations with the tenant schema (the migrations name the Scorpio tables and functions with `public.`) |
| `CivitasTenantSchemaTest` (new) | Plain unit tests: mode, schema name, `search_path` and the check of the schema, JDBC URL, rewrite of the migrations |

Fail closed: the `search_path` of a tenant ends with `public`, because PostGIS is in `public`. An
object that is missing in the tenant schema would resolve to the object of the default tenant.
So after the migration, Scorpio compares the tables, views and functions of the tenant schema
with those of `public` (objects of extensions do not count). When the migration fails or an object
is missing, Scorpio does not use the tenant: at start, Scorpio does not start (tested); when the
tenant is created at run time, the request fails with an internal error (not tested). Do not create other tables or functions in `public` of the Scorpio database.

Missing schema: PostgreSQL ignores a schema or table in the `search_path` that does not exist, so
when a tenant schema disappears while Scorpio runs, the statements of the tenant would use the tables
of the default tenant. Each use of a tenant checks, in the statement that sets the `search_path`, that
the schema still has the migration it had when the tenant became ready (no additional round trip).
When the check fails, Scorpio forgets the tenant and handles it as on its first access: it creates and
migrates the schema, or waits until that is done, without a restart (tested). When the check fails
also then, the request fails with an internal error. Limits: when the schema disappears while a
request of the tenant runs, the remaining statements of this request can use the tables of the
default tenant; changes of the tenant that still wait in the history buffer create the schema again and
write their history into it, so the new schema can hold history of entities from before the drop; the subscriptions of the tenant stay in the memory of Scorpio and notify until the next restart; the API does not show or delete them.

Rights of the database user (`DBUSER`):

| Mode | Rights |
|---|---|
| `database` | `CREATEDB`. The new databases need PostGIS (`CREATE EXTENSION postgis` in every new database: superuser, or PostGIS in `template1`) |
| `schema` | Owner of the database `DBNAME`, or `CREATE` on it. No `CREATEDB`, no superuser. PostGIS once in `DBNAME` (as for the default tenant). Scorpio has no API to delete a tenant. To remove the empty schema of a deleted Dataset, the owner runs in one transaction `DELETE FROM tenant WHERE tenant_id = '<tenant>'`, then `DROP SCHEMA <schema> CASCADE` (the schema name is in `database_name`). A running Scorpio needs no restart: when a request or a scheduled task still reaches the tenant, Scorpio creates a new, empty schema; drop it the same way |

For example (as the administrator of the database server):

```sql
CREATE ROLE scorpio LOGIN PASSWORD '...' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE DATABASE ngb OWNER scorpio;
\c ngb
CREATE EXTENSION IF NOT EXISTS postgis;
```

In the deployment (civitas-core-deployment, `components/scorpio/databases.yaml`), the user
`ngsild` is the owner of its database; schema mode needs no other right.

Not changed: a switch of the mode does not move existing tenants. A tenant created in database
mode is not found in schema mode, and the reverse. Switch only on an empty broker, or move the
data yourself.

## Changes of patch 0003

| File | Change |
|---|---|
| `SubscriptionInfoDAO.loadSubscriptions` | When the context of a subscription is not in the tenant, read it from the table `contexts` of the default tenant (as `RegistrySubscriptionInfoDAO` does for the registry subscriptions) |

Without the patch, Scorpio 6.0.1 does not start again after a subscription was created in a named
tenant: `Failed to read context for subscription … on tenant …`, then a NullPointerException.
Verified with the unpatched source and the in-memory build (2026-10-28).

## Changes of patch 0005

| File | Change |
|---|---|
| `HistoryMessagingBase.checkBuffer` | One flush of a tenant at a time: while a flush runs, the events of the tenant wait for the next one. Upstream starts a flush every 5 s, also while the last one still writes. A flush that runs longer than 60 s is logged at WARN once a minute; it keeps the lock |
| `CivitasHistoryFlush` (new) | Splits the events of a flush into steps in their order: consecutive events of the same kind (create, upsert, update and append, delete) are one batch, as upstream; attribute delete, replace and partial update are one step each. A step starts when the previous one has ended. A batch gets copies of the payloads (the DAO changes the maps it gets); when it fails, its entities are written again one by one. What stays lost is logged at WARN with tenant, number of entities and the error message |
| `HistoryDAO.batchUpsertHistoryEntity` | The statements of a batch run one after the other in one transaction, so a failed batch writes nothing. Upstream runs them at the same time, each in its own transaction. An update without a type first adds a missing history entity from the entity, for example after a stop of Scorpio lost the create. Upstream loses every later update without a type of such an entity |
| `HistoryDAO.addMissingHistoryEntity` (new) | Adds a missing history entity from the entity, for the updates that the flush writes one by one. A deleted entity gets no history entity |
| `ConnectionManager.inTransaction` (new) | Runs work in one transaction in the schema or database of a tenant |
| `HistoryEntityService.handleInternal(Batch)Request` | A failure of a batch, an attribute delete or an update goes to the flush. Upstream logs it at DEBUG and goes on. An update that the flush writes one by one first adds a missing history entity |
| `CivitasHistoryFlushTest` (new) | Plain unit tests: order of the steps, a step waits for the previous one, retry of a failed batch with the original payloads, a failed single event does not stop the flush, the next flush of a tenant waits, also after 60 s, every kind of write has a step |

## Changes of patch 0006

| File | Change |
|---|---|
| `HistoryDAO.deleteBatchHistoryEntity` | Entity delete: `DELETE FROM temporalentity`; the attribute instances go by `ON DELETE CASCADE`. Upstream (`setDeletedBatchHistoryEntity`) sets `deletedat` |
| `HistoryDAO.deleteAttributeHistory` | Attribute delete: deletes the instances of the attribute with the rules of `DELETE /temporal/entities/{id}/attrs/{attr}` (`datasetId`, `deleteAll`). Upstream (`setAttributeDeleted`) adds an instance with `deletedAt` |
| `HistoryEntityService.handleInternal(Batch)Request` | Calls the methods above. The flush writes an entity delete always as a batch, and a merge patch reaches the history as an attribute delete and an append, so `setEntityDeleted` and `setMergePatch` stay as upstream |
