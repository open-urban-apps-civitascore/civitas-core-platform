# ngsi-ld-guard (APISIX plugin)

The plugin is the Policy Enforcement Point of an NGSI-LD named API route.

Each Dataset is one tenant of the NGSI-LD broker (Scorpio, one PostgreSQL
schema per tenant). The plugin sets the header `NGSILD-Tenant` to the Dataset
of the route on every request to the broker, also on its own calls. A client
value of the header never reaches the broker. The `proxy-rewrite` of the route
sets the same header, so the Datasets stay apart also when APISIX does not run
the plugin. So the broker keeps the Datasets apart, and any entity ID is
allowed.

The `opa` plugin decides the Permission on the Dataset before this plugin runs
(`opa` has priority 2001, this plugin 1990), as on the FROST and OWS routes:
the Dataset ID of the path and the operation. The route labels
`civitas-ngsild-writes-enabled` and `civitas-ngsild-subscriptions-enabled` of
the named API are checked there too. This plugin then (spec epic-295 lean
variant, 11.0, 11.4, decision D10, contract C11):

1. validates the input, as a backend validates a request body, and answers an
   invalid request itself: the form and the values (path characters, size
   limits, compact keys, values against the value schemas), the closed world
   of the Dataset (entity types, declared and required attributes, `@context`
   documents, the `Link` context), the notification target against the
   allowlist of the API, the history switch and the read-only Temporal API
   (400, 403, 405, 503);
2. for subscription requests only, asks OPA who may use which subscription:
   `POST <opa_url>/v1/data/<opa_policy>`, policy `civitas/ngsild/decision`
   (`authz/rego/policy/ngsild.rego`). OPA decides the owner rules (owner or
   manager, the owner part of a new ID, the lifetime of an anonymous
   subscription) and, in a second call, which subscriptions of the broker list
   the client sees (`visible_subscriptions`). The input holds the identity
   header `X-Userinfo`, the normalized path without the query, the kind of the
   request, the subscription ID and the time;
3. enforces the decision (status and reason of OPA) and rewrites the request
   (`@context`, `Link`, subscription ID, `expiresAt`). When OPA cannot be asked,
   a subscription request gets 503 (fail closed).

The table below lists the rules; "OPA" marks the decisions of OPA.

## What it does

| Request | Rule |
|---|---|
| Every request | Sets `NGSILD-Tenant` to `dataset_id`; removes `Accept-Encoding` (the response is rewritten). Without the plugin metadata → 503 (fail closed). Works on the decoded path (`ctx.var.uri`). Rejects `;`, `%` and `\` in the decoded path (400). Rejects bodies above `max_body_bytes` (413). At most one `rel=context` value in the `Link` header; it must be a context of the Dataset (else 400). The plugin rewrites it to the internal URL. Credentials of the client (`Authorization`, `Cookie`, `X-Userinfo`, …) never go to the broker |
| Reads (`GET /entities[/{id}]`, `GET /types`, `GET /attributes`, `GET /temporal/entities[/{id}]`), `DELETE /entities/{id}` | Forwarded to the broker; the broker answers in the tenant of the Dataset. The query goes as sent (`id`, `idPattern`, `join`, …) |
| Context URLs (D1, R-7) | Accepted: the core context, the internal URL `<context_internal_base>/<context ID>` of an entity type, and the public URL `<context_public_base>/<slug>/ngsi-ld/v1/jsonldContexts/<context ID>` of such a context, where `<slug>` has the shape of a named API slug (lower-case letters, digits, inner hyphens, at most 32 characters; X-2). The context ID is `<URN of the Data structure version>:<entity type>`: each entity type has its own context, with an explicit term for the type (V-2). In requests only `@context` members and the `Link` header are rewritten to the internal URL, never other strings (a notification target keeps its URL). In responses (headers and body) the internal base becomes the public path of the named API of the request; `Location` is rewritten to the path of the named API; paging links (`rel=next`, `prev`) are removed (H-4) |
| `GET /jsonldContexts/{id}` (D1, AC-3, AC-12) | The plugin answers it: for the context ID of an entity type of the Dataset it loads the document from `<context_internal_base>/<context ID>` (the read listener of the context backend, D16) and returns it as `application/ld+json`, `Cache-Control: private`. Any other ID → 404 without a call to the backend. When the backend answers 404 for an ID of the configuration, the document is missing on the backend (for example a lost volume): the client gets **502** `InternalError` and the plugin logs an error with the context ID (D14; repair: unrelease and release the Dataset). Other backend errors → 502; backend not reachable → 503. The `opa` plugin checks READ first (anonymous only on open data) |
| Writes | Form: keys must be compact (no `:`, `/`, `@…` except `@context`); NGSI-LD type as declared, value valid against `value_schemas`, required attributes; `@context` only own contexts or the core context; the types of the entity are types of the Dataset; declared attributes only. The contexts of the request (body `@context` or `Link`, not both) must define every name the write uses: each entity type, each type named in `objectType`, and each attribute with the context of a type that declares it for the entity. The core context alone defines none of them (the broker would expand the names with the default vocabulary). A later context redefines the names it shares with an earlier one, so the context of the entity type comes last (else 400). Every violation → 400. Forms: normalized, concise, keyValues (`options=keyValues`, `format=simplified`) |
| Links between entities (join) | A Relationship or ListRelationship may carry `objectType`: an entity type of the Dataset (or a list of them) whose context the request names, e.g. `"@context": [<context of Device>, <context of WeatherObserved>]` for a WeatherObserved (its own context last). The broker follows a link in `join=inline` and `join=flat` only with `objectType`; it stays in the tenant of the Dataset. A Pipeline sets `objectType` on a field `ref<Type>` when the Dataset has a Data storage of that type |
| `PUT /entities/{id}/attrs/{attr}` | The client sends the standard fragment (`{"type":"Property","value":…}`); the plugin checks it and sends it to the broker as `{"<attr>": {…}}`, with the `@context` at the top. Scorpio 6.0.1 stores the standard fragment under a wrong key |
| Values (G-5) | Same rules as the Pipeline (NiFi `ValueSchemas`): `format` `date-time`, `date` and `time` are checked by the plugin (forms of java.time `ISO_OFFSET_DATE_TIME`, `ISO_LOCAL_DATE`, `ISO_OFFSET_TIME`: seconds optional, offset required for `date-time` and `time`, real calendar days); other formats are annotations only. `[]` is only an array and `{}` only an object (the bodies are decoded with the array metatable of cjson) |
| Writes without type (`PATCH /entities/{id}` without `type`, `/entities/{id}/attrs[/{attr}]`) | Each attribute is checked against the type whose context of the request defines it last (without a context: against every type of the Dataset that declares it). The plugin does not read the stored entity |
| `/entities/{id}/attrs[/{attr}]` without `Link` context and without `@context` in the body | The plugin sets the `Link` header to the `context_url` (internal form) of the only entity type of the Dataset. A Dataset with several types → 400 (send `Link` or `@context`) |
| Other writes without `@context` and without `Link` context | The plugin inserts the `context_url` (internal form) of the entity type of the body and sends it as `application/ld+json` (AC-43). Unknown type → 400 |
| Batch (`/entityOperations/{create,upsert,update,merge,delete}`) | Valid as a whole or not at all: an invalid entry rejects the request (400, the reason names the entry). Every entry needs `id` and `type`, except in `delete`. The default context is inserted for each entity |
| `POST /entityOperations/query`, `POST /temporal/entityOperations/query` | Form of the body and of the entity selectors; the `@context` URLs are contexts of the Dataset. The temporal query needs `history_enabled` |
| `/temporal/**` | 503 when `history_enabled` is false; GET only (405), except the temporal query above (POST only) |
| `POST /subscriptions` | The plugin sets the ID `urn:ngsi-ld:Subscription:<owner>:<localId>` (`owner` = `sub` of the token, or `anonymous`; OPA: a client ID has the own owner); the notification target matches the allowlist (see below); `timeInterval` → 400 (only subscriptions on changes); anonymous: OPA gives `max_expires_at`, the plugin caps `expiresAt`; no limit on the number of anonymous subscriptions (Q18). Context (Q23, needs the patched Scorpio): the plugin chooses one context — the client `jsonldContext`, else the one entity type context of the request (`@context` or `Link`), else the type when the selectors name exactly one type of the Dataset, else the core context. A request context that differs from `jsonldContext`, or two type contexts → 400. The broker gets `jsonldContext` = the public URL `<context_public_base>/<slug of the request>/ngsi-ld/v1/jsonldContexts/<context ID>`, always built by the plugin: a client value never goes to the broker, which writes it into the `Link` header of the notifications (X-2), no body `@context`, the internal URL in the `Link` header and `Content-Type: application/json`. Scorpio announces `jsonldContext` in notifications and does not load it |
| `GET/PATCH/DELETE /subscriptions/{id}` | OPA: owner = `sub`, or manager (`DATASET_SUBSCRIPTION_MANAGE` on the Dataset, its Data pool or the Tenant); else 404. Anonymous clients: 403. `GET` and `DELETE` then go to the broker. A `PATCH` changes only `description`, `isActive`, `expiresAt`, `watchedAttributes` and `notification` (the target is checked as on create); an unchanged `id`, `type`, `@context` or `jsonldContext` may be repeated; any other member → 400 ("create a new subscription"). The entity type and the context stay: the plugin reads the stored `jsonldContext` and sends its internal URL as `Link`, without `jsonldContext` in the body; another context → 400. A stored context that is no context of the Dataset any more (a new Data structure version gives the type a new context ID) → 400, the owner creates a new subscription. The release with the new version deletes such subscriptions (config-adapter-ngsild, `PROVISION`) |
| `GET /subscriptions` | The plugin reads all pages from the broker; OPA decides for each page which subscriptions the client sees (the own ones, or for a manager all of the Dataset); the plugin paginates itself |
| Blocked | `csourceRegistrations`, `csourceSubscriptions`, `entityMap` (also the query parameter), `jsonldContexts` (except `GET /jsonldContexts/{id}`), `notifications` → 403; other paths → 404. The `opa` plugin has no pattern for these paths and denies first: 401 for anonymous clients, 403 for logged-in clients (AC-12) |

### Notification targets

The plugin checks the form of the target: scheme `http` or `https`, a host
name or an IP literal, port 1–65535, only ASCII, no user information, no
fragment, no `..`, `%2e`, `%2f`, `\` in the path (else 400). Then an entry of
`notification_allowlist` must match (else 403): the same scheme (an `http`
entry also allows `https`), `*` is a whole host label and matches one or more
labels, the same port (the default port when the entry has none), and the
path below the path of the entry. An empty allowlist allows no target. The
portal checks the entries when the API is saved and accepts no entry for an
internal host (loopback, private ranges, cluster names), so an allowed target
is never internal by name. The plugin does no DNS lookup; the egress
NetworkPolicy of the broker blocks private and cluster addresses.

The OPA decision log records every decision on a subscription (ADR 032). `authz/rego/policy/mask.rego`
removes the subscription facts, the identity header and the visible
subscriptions, and replaces the owner part of subscription IDs with `***` in the
request path and the reason (the owner part is the user ID). The access log of the
gateway needs the same: `dev-environment/apisix/apisix_conf/config.yaml` sets a
log format with two `map` variables for it. The plugin logs only technical
errors (OPA, broker, context backend), never the user ID, query values or
payloads (D10, R-21).

## Configuration

The configuration has two parts. Both schemas reject unknown and missing
keys, so a renamed or misspelled key fails when it is written, not later with
a default.

### Route configuration (facts of the Dataset)

The config adapter (`config-adapter-apisix`) writes it into
`plugins["ngsi-ld-guard"]` of each NGSI-LD route. All keys are required.

| Key | Meaning |
|---|---|
| `dataset_id` | Dataset UUID (lower case); also the broker tenant |
| `entity_types` | List of `{type, context_url, attributes{name: NGSI-LD type}, value_schemas{name: JSON Schema of the value}, required[]}`, at least one entry. `context_url` is the internal form `<context_internal_base>/<URN>:<entity type>` |
| `context_public_base` | Public prefix of the Dataset, `<api base>/v1/datasets/<dataset_id>`; the public context URL is `<prefix>/<slug>/ngsi-ld/v1/jsonldContexts/<URN>:<entity type>` |
| `context_internal_base` | Internal base of the context documents: the folder of the Dataset on the read listener of the context backend, `<read base>/<dataset_id>` (C3, C12). The broker, NiFi and the plugin load them from here; APISIX does not route to it |
| `notification_allowlist` | Entries `scheme://host[:port]/path`; `*` is a whole host label and matches one or more labels. Empty: no subscription possible |

Value schemas use only draft-07 keywords (`core.schema` of APISIX is draft-07).
`t/route-config.json` is an example; the config adapter test builds exactly
this file.

The route needs `proxy-rewrite` with
`regex_uri: ["^/v1/datasets/<id>/<slug>/ngsi-ld/(.*)$", "/ngsi-ld/$1"]` and
`headers.set: {"NGSILD-Tenant": "<dataset_id>"}`. The plugin reads the client
path from `ctx.var.uri`.

### Plugin metadata (settings of the gateway)

The deployment writes it once for all NGSI-LD routes:
`PUT /apisix/admin/plugin_metadata/ngsi-ld-guard`. A changed value applies to
every route at once, without a release of the Datasets. Without the metadata
every NGSI-LD request gets 503.

| Key | Required | Default | Meaning |
|---|---|---|---|
| `broker_url` | yes | | Internal broker URL, e.g. `http://civitas-scorpio:9090` (no path). Own calls go to `<broker_url>/ngsi-ld/v1/<rest>`. The same URL as the upstream of the NGSI-LD routes (`apisix.ngsild.broker.url` of the config adapter) |
| `opa_url` | yes | | OPA base URL for the subscription decisions (D10). OPA not reachable → 503 for subscription requests |
| `history_enabled` | yes | | Temporal API on or off; the same value as the history switch of the broker |
| `anonymous_max_lifetime_seconds` | yes | | Maximum lifetime of anonymous subscriptions |
| `opa_policy` | no | `civitas/ngsild/decision` | OPA policy path of the decisions (contract C11) |
| `max_body_bytes` | no | 1048576 | Request body limit |
| `max_batch_entities` | no | 1000 | Batch size limit |
| `timeout_ms` | no | 10000 | Timeout of the plugin's own calls (broker, OPA, context backend) |
| `max_response_bytes` | no | 10485760 | Size limit of the answers the plugin reads itself (subscriptions, `@context` documents, OPA). Checked against `Content-Length` and the real size. Larger → 502 `InternalError` (fail closed) |

`t/metadata.json` is an example with the required keys:

```json
{
  "broker_url": "http://civitas-scorpio:9090",
  "opa_url": "http://civitas-opa:8181",
  "history_enabled": true,
  "anonymous_max_lifetime_seconds": 3600
}
```

The route must also carry the `opa` plugin with `with_route: true` and
`with_service: true` (as the shared `plugin_config` does): it decides the
Permission. The plugin builds its own OPA input (contract C11).

## Install

The plugin is two Lua files:

```
apisix/plugins/ngsi-ld-guard.lua
apisix/plugins/ngsi-ld-guard/rules.lua
```

### Docker / dev environment

Mount the plugin files and add them to the Lua path and to the plugin list in
`config.yaml` (as `dev-environment/apisix` does):

```yaml
apisix:
  extra_lua_path: "/opt/civitas-plugins/?.lua"
plugins:
  # … the existing list …
  - ngsi-ld-guard
```

```yaml
volumes:
  - ../../apisix-plugins/ngsi-ld-guard/apisix/plugins/ngsi-ld-guard.lua:/opt/civitas-plugins/apisix/plugins/ngsi-ld-guard.lua:ro
  - ../../apisix-plugins/ngsi-ld-guard/apisix/plugins/ngsi-ld-guard:/opt/civitas-plugins/apisix/plugins/ngsi-ld-guard:ro
```

`plugins` replaces the default list: keep all plugins that are already in use.
`dev-environment/apisix/seed-routes.sh` writes the plugin metadata.

The plugin needs no shared dict. Its configuration index is cached per
route configuration and metadata version.

### Rate limiting (operator task)

The plugin has no rate limit. Unauthenticated requests on open data cause
broker calls. The operator limits the request rate with an APISIX global rule,
for example `limit-count` or `limit-req` per client address on the NGSI-LD
routes.

### Helm (apache/apisix chart)

The plugin goes into an installation in an image of its own (`Dockerfile`:
Alpine, only the two Lua files, world-readable). The pipeline
(`.gitlab/ci/apisix-plugins.yml`) tests, builds, scans and publishes it as
`ngsi-ld-guard` with the version of the repository. The deployment
(civitas-core-deployment, component `apisix`) copies the files out of it in an
init container into `/usr/local/apisix/custom_plugins` and enables the plugin
with the chart's custom plugin mechanism; the APISIX image stays the one
Apache publishes. The configuration job of the deployment writes the plugin
metadata, as it writes the shared `plugin_config` and the global rules.

The plugin uses only libraries that ship with APISIX and OpenResty
(`apisix.core`, `resty.http`, `cjson`, `resty.jit-uuid`).

## Tests

The owner rules of subscriptions are tested in Rego
(`authz/rego/test/policy/ngsild_test.rego`, `./run-tests.sh` in `authz/rego`,
which also loads `t/operation-cases.json`): every rule has an allowed and a blocked case. The shared
vectors `t/target-cases.json` are read by the plugin test (targets) and by the
portal (entries). `t/operation-cases.json` lists the NGSI-LD operations with the
switch each one needs; the plugin test checks that it knows each operation, and
the Rego tests (`authz/rego/test/providers/ngsild_operation_cases_test.rego`)
check that each one has a configured pattern and that each switch turns off
exactly the operations that need it.

Unit tests for `rules.lua` (parsing, input validation, allowlist, rewrites) run with `resty`
in the APISIX image (no nginx server, no extra library).
`t/test_config.lua` checks `t/route-config.json` and `t/metadata.json` against
the two schemas of the plugin, and that unknown and missing keys are rejected.
`t/test_handlers.lua` loads the plugin itself with stubs for `apisix.core`,
`apisix.plugin` (the metadata), `resty.http` and `ngx` and a fake OPA: it
checks the tenant header, 503 without metadata, that only
subscription requests ask OPA and what they send, the input validation (writes, batch, `Link`, Temporal API,
targets), that a denial of OPA is the answer without a broker call, fail
closed, and the use of the decision (lifetime, subscription list, rewrites of
the response):

```bash
docker run --rm \
  -v "$PWD/apisix-plugins/ngsi-ld-guard:/plugin:ro" -w /plugin \
  --entrypoint /usr/local/openresty/bin/resty apache/apisix:3.17.0-debian \
  -I /plugin -I /usr/local/apisix/deps/share/lua/5.1 t/run.lua
```

The runner prints `PASS`/`FAIL` per test and exits with 1 when a test fails.
Regression tests cover the findings of the verify report of the full variant
(encoded paths, `;` path parameters, prefixed and full IRI keys, second `Link`
context, notification target forms).

## Known limits

- An allowlisted host name can resolve to an internal address (DNS
  rebinding). The plugin does not resolve names; the egress NetworkPolicy of
  the broker must block private and cluster ranges.
- Regular expressions (`pattern`): the plugin uses PCRE, the Pipeline
  `java.util.regex`. Some classes differ (for example `[[:digit:]]`).
- A write without type costs one broker read per entity type of the Dataset
  at most (usually one).
