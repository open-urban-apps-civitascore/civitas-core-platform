# NGSI-LD Config Adapter

Saga command handler for the NGSI-LD storage of a Dataset in the Scorpio broker. Each Dataset is one broker tenant. The handler checks the broker, writes the `@context` documents of the Dataset to the context backend, and deletes entities, history, subscriptions and `@context` folders. Entity ingest belongs to the pipeline adapter. Request authorization belongs to the gateway.

The module registers a `SagaCommandHandler` under the name `ngsild` and no `ConfigAdapter`. It consumes no topic. Do not put `ngsild` in `adapters`: a name without a registered `ConfigAdapter` fails startup.

## Operations

| Operation | Effect |
|---|---|
| `PROVISION` | Checks that Scorpio answers in the tenant of the Dataset, rewrites the `@context` folder of the Dataset, and deletes the subscriptions that the release no longer allows. See [Subscriptions at the release](#subscriptions-at-the-release) |
| `PRUNE` | Deletes the entities and the history of each entity type that no `NGSI_LD` Data storage of the payload has. Subscriptions stay |
| `REMOVE_CONTEXTS` | Deletes the `@context` folder of the Dataset. It makes no broker call, so entities, history and subscriptions stay |
| `UNPROVISION` | Deletes every subscription, every entity whose type the adapter can read with its history, and the `@context` folder of the Dataset. As `COMPENSATE_STEP`, it deletes the `@context` folder only |
| `RECONCILE` | Deletes the subscriptions and the `@context` folders that are no longer allowed, over all Datasets. See [RECONCILE](#reconcile) |

An unknown operation fails the step. A successful step returns no result data and no compensation data, except `PROVISION` (`ngsiLdSlug`, the slug of the released NGSI-LD API; the portal stores it) and `RECONCILE`.

| Payload field | Read by | Role |
|---|---|---|
| `datasetId` | All operations except `RECONCILE` | Required. It is the broker tenant and the folder name. A value that is not a UUID fails the step before the first request |
| `datasinks[]` | `PROVISION`, `PRUNE` | `NGSI_LD` entries only. `PRUNE` reads `configuration.entityType`. `PROVISION` also reads `configuration.element` (the versioned CORE URN of the Data structure version), the inlined `dataStructure`, and `context`, the finished JSON-LD document |
| `namedApis[]` | `PROVISION` | The entry with the `standard` `NGSI_LD` (any case): `subscriptionsEnabled` (JSON `true` is on; a missing entry, flag or another value is off), `notificationAllowlist` and `slug` |
| `releasedNgsiLdSlug` | `PROVISION` | The slug of the NGSI-LD API at the last release, stored by the portal. Another slug now deletes every subscription of the platform |

An entry whose `id` has the logical URN of an earlier entry is the same Data storage, and the adapter reads it once. Data storages with the same entity type give one document.

These payloads fail the step:

- `datasinks` that is not a list, or an entry that is not an object.
- An `NGSI_LD` entry whose `configuration.entityType` is missing, does not match `^[A-Za-z][A-Za-z0-9_]{0,62}$`, or is a term of the NGSI-LD core context.
- For `PROVISION` only, the adapter checks these before it changes the folder:
  - an `NGSI_LD` entry without `configuration.element`;
  - an `NGSI_LD` entry without a non-empty `dataStructure`;
  - an `NGSI_LD` entry without a `context` object with the key `@context`;
  - two entries with the same entity type and different `element` values.
- For `PROVISION` only, after the folder delete: an `element` that is not a valid versioned CORE URN.

## Subscriptions at the release

`PROVISION` deletes every subscription of the tenant when subscriptions are off. Otherwise it handles only IDs of the form `urn:ngsi-ld:Subscription:<owner>:<localId>`, and the first rule that applies decides:

| Rule | Effect |
|---|---|
| `releasedNgsiLdSlug` differs from the slug of the API | Delete |
| No entry of `notificationAllowlist` allows the target | Delete |
| The slug in `jsonldContext` differs from the slug of the API | Delete |
| The context ID in `jsonldContext` is no document that this release writes | Delete |
| Else | Keep |

A new Data structure version or another entity type gives the type a new context ID. The old document is gone after the release, and the broker cannot change the context of a subscription. So the release deletes these subscriptions, and the owner creates a new one. A `jsonldContext` of another form, for example the core context, keeps the subscription. The portal does not change the entity type or the Data structure version of an existing entry, so such a change is a new entity type.

## Saga participation

The orchestrator calls the handler in-process. The orchestrator owns the order, the gates and the compensation chains: see [../config-adapter-flowable/README.md](../config-adapter-flowable/README.md).

| Saga | Step | Runs when | Compensation |
|---|---|---|---|
| Create (release) | `PROVISION`, then `PRUNE`, before `CREATE_ROUTE` | `hasNgsiLdSink` | `UNPROVISION` as `COMPENSATE_STEP` |
| Create (release) | `UNPROVISION` of the pending Data storages, as the last step | `hasPendingNgsiLdSink` and not `hasNgsiLdSink` | — |
| Unrelease | `REMOVE_CONTEXTS`, after `DELETE_ROUTE` and a wait of 65 s | `hasNgsiLdSink`, and no earlier step failed | — |
| Delete | `UNPROVISION`, as the last step | `hasNgsiLdSink` | — |
| Timer `ngsild-reconcile` | `RECONCILE` | Every `ngsild.reconcile.interval` | — |

- **The compensation never deletes broker data.** `UNPROVISION` as `COMPENSATE_STEP` deletes only the `@context` folder. A failure of `PROVISION`, of `PRUNE` or of a later create step runs it.
- **`PRUNE` and a forward `UNPROVISION` have no compensation.** Deleted data cannot be restored.
- **Switched off.** A blank `ngsild.scorpio.url` switches the handler off. The application does not register it and logs this at INFO. The unrelease and delete sagas then skip their NGSI-LD step with a warning, and the data stays in the broker. The create saga fails when it reaches an NGSI-LD step. The orchestrator does not deploy the timer process; a timer process from an earlier start skips its step.
- **Failed start.** A missing required property or an invalid `ngsild.context.reconcile.grace` stops only this handler, logged at ERROR. The application starts. The handler is then absent but not switched off: every NGSI-LD step fails, the unrelease and delete steps too. The orchestrator does not deploy the timer process; a timer process from an earlier start skips its step.

## Behaviour

- **One broker tenant per Dataset.** Every request to Scorpio carries `NGSILD-Tenant: <datasetId>`. Scorpio creates the tenant on its first use. So the reachability check of `PROVISION` (`GET /ngsi-ld/v1/types`, a 2xx answer expected) also creates it, and reads of a Dataset without data return empty results. Scorpio has no API to delete a tenant, so `UNPROVISION` leaves the empty tenant.
- **Context backend layout.** The backend has one folder per Dataset and one document per entity type: `<ngsild.context.store.url>/<datasetId>/<element>:<entityType>`. The adapter checks the Dataset ID and the context ID before it builds a URL, so no request can leave the folder of its Dataset. It writes a document with `PUT` and `Content-Type: application/ld+json`, and NGINX creates the folder. It deletes a folder with `DELETE <url>/<datasetId>/` and `Depth: infinity`. The trailing slash is necessary: NGINX answers HTTP 409 to a collection `DELETE` without it. Every request carries Basic Auth.
- **`PROVISION` rewrites the folder.** It deletes the folder of the Dataset and then writes one document per entity type. The folder then holds exactly the documents of this release, and a repeated step gives the same result. The rewrite also sets a new modification time, which `RECONCILE` reads.
- **Subscriptions are deleted, never paused.** No operation changes a subscription. `PROVISION` with subscriptions off and `UNPROVISION` delete every subscription of the tenant, whatever the form of its ID. `RECONCILE` handles only IDs of the form `urn:ngsi-ld:Subscription:<owner>:<localId>`. `REMOVE_CONTEXTS` keeps the subscriptions: without the route and the Pipelines no data changes, so no notification fires.
- **Entity cleanup finds the entities in Scorpio.** `PRUNE` keeps the entity types of the `NGSI_LD` Data storages in the payload. `UNPROVISION` keeps none. The adapter reads all entities in pages of 1000 with `POST /ngsi-ld/v1/entityOperations/query` and only the `idPattern` `.*`. When Scorpio answers HTTP 400 to this query without a type, the adapter reads `GET /ngsi-ld/v1/types` and then each type with `GET /ngsi-ld/v1/entities?type=…`. For each batch of up to 1000 IDs, it deletes the history of each entity (`DELETE /ngsi-ld/v1/temporal/entities/{id}`) and then the batch (`POST /ngsi-ld/v1/entityOperations/delete`). Then it reads the entities with history (`POST /ngsi-ld/v1/temporal/entityOperations/query`, `lastN=1`) and deletes the history of the entities that no longer exist.
- **Entity cleanup repeats.** Scorpio keeps no stable page order when timestamps are equal, so one read can return an ID twice and miss another. The cleanup repeats until a read finds nothing more to delete. When entities remain after 10 passes, the step fails.
- **Type matching.** An entity stays when its type is a kept type, or an IRI that ends with `/` or `#` and a kept type: Scorpio returns a type as a full IRI when it is not a term of the core context. A type that only ends with the name, for example `SmartDevice` for `Device`, does not match. An entity with several types stays when one of them is kept. An entity whose type the adapter cannot read stays, in `PRUNE` and in `UNPROVISION`.
- **`PRUNE` without an `NGSI_LD` Data storage deletes nothing.** An empty set of kept types would delete every entity. So `PRUNE` logs a warning and makes no broker call.
- **History switch.** With `ngsild.history.enabled` on, HTTP 400 or 404 from the temporal query and HTTP 400 from a history delete fail the step. With the switch off, these answers mean "no history", and the cleanup continues. HTTP 404 from the history delete of one entity always means "no history of this entity".
- **Absent is success.** HTTP 404 from a subscription delete, a history delete or a folder delete means that the object is already gone. A batch delete answered with HTTP 207 succeeds when each entry of `errors` is "not found": status 404, or a type that ends with `/ResourceNotFound`. A repeated `UNPROVISION` succeeds.
- **Best effort with a full report.** `UNPROVISION` runs its three parts (subscriptions, entities with history, folder) also when an earlier part fails. Then it fails the step with all failures. In `PROVISION` and `UNPROVISION`, a failed subscription delete does not stop the next ones.
- **Request bodies to Scorpio have no charset parameter.** They carry `Content-Type: application/json`. OkHttp adds `; charset=utf-8` to a string body, and Scorpio can reject it with HTTP 415.

## RECONCILE

The timer process sends `RECONCILE` without a Dataset. The step has two parts: subscriptions and folders. A failure of one part does not stop the other. A failure of one Dataset, subscription or folder does not stop the next ones: the adapter counts it, and one or more failures fail the step. The next run repeats the work.

The facts come from the two authz-repository endpoints that OPA reads: the Dataset state (`poolId`, `openDataAccess`, `status`, `subscriptionsEnabled`, `notificationAllowlist`, `ngsiLdSlug`, `sagaInFlight`) and the user context of an owner. HTTP 404 or 400 means that the Dataset or the user does not exist. Another error is a failure and changes nothing. A missing field of the Dataset state is an unknown fact. A user context without `groups` grants no Permission.

**Subscriptions.** The adapter visits the tenants of the folders in the context backend whose name is a UUID: one folder for each released Dataset with an NGSI-LD Data storage. When the listing fails, both parts fail and change nothing. The subscription part reads each fact once per Dataset and once per owner. For each subscription with a platform ID, the first rule that applies decides:

| Condition | Outcome |
|---|---|
| The Dataset does not exist | Keep |
| `subscriptionsEnabled` is `false` | Delete |
| No entry of `notificationAllowlist` allows the notification target | Delete |
| `jsonldContext` names another slug than `ngsiLdSlug` | Delete |
| Owner `anonymous`, and `openDataAccess` is `false` or `expiresAt` is not after now | Delete |
| Owner `anonymous`, all other cases | Keep |
| `subscriptionsEnabled` is unknown | Keep |
| The owner does not exist, or has no `DATASET_PAYLOAD_READ` on the Dataset | Delete |
| The owner has `DATASET_PAYLOAD_READ` on the Dataset | Keep |

An `expiresAt` that the adapter cannot read is not expired. An Assignment gives `DATASET_PAYLOAD_READ` when it carries the Permission and has no scope, the Platform scope (`TENANT`), the scope of the Dataset, or the scope of its Data pool; the scope ID must match exactly. The tests of the OPA policy and of this copy check the same cases (`authz/rego/cases/payload-read-cases.json`). The rules do not read the Dataset status. The adapter logs each deleted subscription with its masked ID and the rule, also at `PROVISION`.

**Folders.** The adapter lists the root of the context backend with `GET <url>/`. NGINX answers with an autoindex JSON listing, with an RFC 1123 `mtime` for each entry.

| Condition | Outcome |
|---|---|
| The entry is a file, or its name is not a UUID | Not touched, not counted |
| `mtime` is missing, unreadable, or younger than `ngsild.context.reconcile.grace` | Keep, no lookup |
| The Dataset does not exist | Delete |
| `status` is present and not `AVAILABLE`, and `sagaInFlight` is `false` | Delete |
| `status` is `AVAILABLE` or unknown, or `sagaInFlight` is `true` or unknown | Keep |

The grace period covers a short lag of the authz-repository behind a release. `RECONCILE` cannot write a missing document, because it has no source for it.

A successful step returns the counts `checked`, `deleted` and `failed` for the subscriptions, and `contextFoldersChecked`, `contextFoldersDeleted` and `contextFoldersFailed` for the folders.

## Configuration

Keys carry the `ngsild.` prefix. The values that ship, env-var names and secret handling live in [../DEPLOYMENT.md](../DEPLOYMENT.md).

| Property | Role |
|---|---|
| `ngsild.scorpio.url` | Scorpio base URL. A blank value switches the handler off |
| `ngsild.authz.user-context.url` | User context endpoint of the authz-repository. The adapter appends the owner as a path segment |
| `ngsild.portal.dataset-state.url` | Dataset state endpoint of the authz-repository. The adapter appends the Dataset ID as a path segment |
| `ngsild.context.store.url` | Root URL of the write listener of the context backend |
| `ngsild.context.store.username` / `.password` | Basic Auth of the write listener. The adapter uses the password verbatim, does not decrypt `ENC(…)`, and never logs it |
| `ngsild.history.enabled` | Whether Scorpio keeps the history. No value or `true` (any case) is on; any other value is off |
| `ngsild.context.reconcile.grace` | ISO-8601 duration, zero or more. `RECONCILE` keeps a younger folder |
| `ngsild.reconcile.interval` | Read by the orchestrator, not by this module: the cycle of the timer process |

When `ngsild.scorpio.url` is set, the two authz-repository URLs and the three context store values MUST resolve non-blank. The adapter trims the URLs and the username, and removes trailing slashes from the URLs. A missing value, or a grace that is not an ISO-8601 duration or is negative, stops the handler at start with a message that names the key. While the handler is registered, a `ngsild.reconcile.interval` that is not an ISO-8601 duration or is not positive stops the start of the saga orchestrator.

## Error codes

The module raises no `AdapterErrorCode`. A failed step returns a step failure with an error message, and the orchestrator handles it. The message follows these rules:

- An HTTP error carries the operation and the status code, never the response body: a broker answer can echo stored data. An error of Scorpio or of the context backend also carries the reason phrase.
- A batch delete answered with HTTP 207 reports only the number of failed entities.
- A subscription ID in a log or an error has a masked owner part, because the owner is the `sub` of a user. An ID of another form is masked as a whole.
- No log and no error shows the context store password.

## Testing

```bash
mvn test -pl config-adapter-ngsild          # unit tests, no Docker
mvn -pl config-adapter-ngsild -am verify    # adds the integration test, requires Docker
```

Unit tests run the handler against `FakePlatform` on MockWebServer. It is an in-memory fake of Scorpio with one store per tenant, of the two authz-repository endpoints, and of the write listener of the context backend. It rejects a Scorpio request without `NGSILD-Tenant` with HTTP 400. `ContextStoreClientIT` runs the context store client against NGINX with the configuration and the dev-only credentials of `dev-environment/ngsi-ld/context-backend/`, so the test and the dev environment cannot drift apart. `TestContainerImages` pins the image. No test of this module runs against a real Scorpio.
