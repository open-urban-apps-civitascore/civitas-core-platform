# ngsi-ld-guard (APISIX plugin)

The plugin enforces the boundary between Datasets on an NGSI-LD named API route.
All Datasets share one tenant of the NGSI-LD broker (Scorpio). The boundary is
the Dataset in the IDs:

- entity: `urn:ngsi-ld:<datasetId>:<entityType>:<localId>`
- subscription: `urn:ngsi-ld:Subscription:<datasetId>:<owner>:<localId>`
  (`owner` = `sub` of the token, or `anonymous`)

OPA decides the Permissions before the plugin runs (`opa` has priority 2001,
this plugin 1990). The plugin decides only the Dataset boundary and the form
of the requests. Spec: epic-295 lean variant, section 11.4.

## What it does

| Request | Rule |
|---|---|
| Every request | Removes `NGSILD-Tenant` and `Accept-Encoding`. Works on the decoded path (`ctx.var.uri`). Rejects `;`, `%` and `\` in the decoded path (400). Rejects bodies above `max_body_bytes` (413). Checks every `rel=context` value of the `Link` header (only own contexts, at most one) and rewrites it to the internal URL |
| IDs in the path | Must have the Dataset prefix, else 404 |
| `GET /entities`, `GET /temporal/entities` | `id` list: every ID with the prefix, else 400. `idPattern`: rule below, else 400. Without both: `idPattern=^urn:ngsi-ld:<ds>:.*` |
| `idPattern` | Must start with `^urn:ngsi-ld:<ds>:` (`\:`/`\-` escapes allowed). The rest: no `|`, balanced groups, no `(?` other than `(?:`, no nested brackets, only escapes that mean the same in Java and POSIX. Sent as `^urn:ngsi-ld:<ds>:(?:<rest>)` |
| `join`, `joinLevel` | `joinLevel` > `max_join_level` → 400. Response filter: top-level entities of other Datasets are removed; with `join=inline` an embedded entity of another Dataset is removed, the Relationship keeps its `object`. The same applies to the `features[]` of a GeoJSON response (`Accept: application/geo+json`) |
| Responses that are filtered (G-2) | Entity reads (`GET /entities[/{id}]`, the POST queries, temporal reads) and `/subscriptions/{id}`: the plugin calls the broker itself and filters the answer before the client gets it. Fail closed: when a 2xx answer is not JSON (`Content-Type`), cannot be decoded (for example deeper than the decoder limit of 1000 levels) or cannot be encoded again, the client gets **502** with the problem type `InternalError` and the title "response could not be checked", and the denial is logged. The unfiltered body is never sent. Error answers of the broker (status ≥ 300) pass with only the context URLs rewritten |
| Context URLs (D1, R-7) | Accepted: the core context, the internal URL `<context_internal_base>/<context ID>` of an entity type, and the public URL `<context_public_base>/<slug>/ngsi-ld/v1/jsonldContexts/<context ID>` of such a context, where `<slug>` has the shape of a named API slug (lower-case letters, digits, inner hyphens, at most 32 characters; X-2). The context ID is `<URN of the Data structure version>:<entity type>`: each entity type has its own context, with an explicit term for the type (V-2) (any named API of the Dataset). In requests only `@context` members and the `Link` header are rewritten to the internal URL, never other strings (a notification target keeps its URL). Subscriptions: see `POST /subscriptions`. In responses the internal base becomes the public path of the named API of the request |
| `GET /jsonldContexts/{id}` (D1, AC-3, AC-12) | The plugin answers it: for the context ID of an entity type of the Dataset it loads the document from `<context_internal_base>/<context ID>` and returns it as `application/ld+json`, `Cache-Control: private`. Any other ID → 404; a draft version (internal 404) → 404. OPA checks READ first (anonymous only on open data) |
| Writes | Keys must be compact (no `:`, `/`, `@…` except `@context`). `@context` only own contexts or the core context. Entity ID with prefix, type of the Dataset, declared attributes only, NGSI-LD type as declared, value valid against `value_schemas`. Forms: normalized, concise, keyValues (`options=keyValues`, `format=simplified`) |
| Values (G-5) | Same rules as the Pipeline (NiFi `ValueSchemas`): `format` `date-time`, `date` and `time` are checked by the plugin (forms of java.time `ISO_OFFSET_DATE_TIME`, `ISO_LOCAL_DATE`, `ISO_OFFSET_TIME`: seconds optional, offset required for `date-time` and `time`, real calendar days); other formats are annotations only. `[]` is only an array and `{}` only an object (the bodies are decoded with the array metatable of cjson) |
| `/entities/{id}/attrs[/{attr}]` (POST, PATCH, PUT, DELETE) without `Link` context and without `@context` in the body | The plugin sets the `Link` header to the `context_url` (internal form) of the entity type in the ID (`urn:ngsi-ld:<ds>:<type>:…`). Unknown type → 400 |
| Other writes without `@context` and without `Link` context | The plugin inserts the `context_url` (internal form) of the entity type into the body and sends it as `application/ld+json` (AC-43). The type comes from the body, else from the entity ID (`urn:ngsi-ld:<ds>:<type>:…`, also the ID in the path). Unknown type → 400 |
| Batch (`/entityOperations/{create,upsert,update,merge,delete}`) | Valid entries go to the broker (one call by the plugin), invalid ones become errors; the client gets one `BatchOperationResult` (207 if any error). The default context is inserted for each entity |
| `POST /entityOperations/query`, `POST /temporal/entityOperations/query` | Entity selectors limited like queries; without selectors one selector per type of the Dataset. The temporal query needs `history_enabled` (else 503) |
| `GET /types[/{t}]`, `GET /attributes[/{a}]` | Answered by the plugin, with count queries limited to the Dataset; types without entities are left out |
| `/temporal/**` | 503 when `history_enabled` is false; GET only, except the temporal query above |
| `POST /subscriptions` | Plugin sets the ID; entity selectors limited; notification target must match the allowlist and must not be a private or cluster target; with `resolve_targets` the host name is resolved (see below); anonymous: `expiresAt` capped by `anonymous_max_lifetime_seconds`; no limit on the number of anonymous subscriptions (Q18), so no count and no lock. With `subscriptions_enabled` false: create and `PATCH` → 403; read and delete stay possible (R-43, AC-55). Context (Q23, needs the patched Scorpio): the plugin chooses one context — the client `jsonldContext`, else the one entity type context of the request (`@context` or `Link`), else (create) the type when the selectors name exactly one type of the Dataset, else (`PATCH`) the stored `jsonldContext`, else the core context. A request context that differs from `jsonldContext`, or two type contexts → 400. The broker gets `jsonldContext` = the public URL `<context_public_base>/<slug of the request>/ngsi-ld/v1/jsonldContexts/<context ID>`, always built by the plugin: a client value never goes to the broker, which writes it into the `Link` header of the notifications (X-2), no body `@context`, the internal URL in the `Link` header and `Content-Type: application/json`. Scorpio announces `jsonldContext` in notifications and does not load it |
| `GET/PATCH/DELETE /subscriptions/{id}` | Dataset in the ID = route, owner = `sub`, or manager (second OPA decision on `…/subscription-management`); else 404. Anonymous clients: 403. A PATCH with `isActive` removes the platform pause marker: without a `notification` in the body, the plugin reads the stored subscription and sends its notification without the marker and without the read-only members (`status`, `timesSent`, `timesFailed`, `last*`), because Scorpio replaces the whole member |
| Pause marker | `receiverInfo` entry `X-Civitas-Paused-By-Platform`, as an array entry or as a single object: 400 in requests, removed from responses |
| `GET /subscriptions` | Plugin reads all pages from the broker, keeps the own (or, for a manager, all) subscriptions of the Dataset, paginates itself |
| Blocked | `csourceRegistrations`, `csourceSubscriptions`, `entityMap`, `jsonldContexts` (except `GET /jsonldContexts/{id}`), `notifications` → 403; other paths → 404. OPA has no pattern for these paths and denies first: 401 for anonymous clients, 403 for logged-in clients (AC-12) |

### Notification targets

One rule set, also used by the portal (contract section 10):

- scheme `https`, or `http` when the allowlist entry is `http`; port 1–65535;
  no user information; no `..`, `%2e`, `%2f`, `\` in the path;
- the host matches an allowlist entry. `*` must be a whole label and matches
  one or more whole labels: `https://*.example.com/` matches
  `a.example.com` and `a.b.example.com`, not `example.com` or
  `evilexample.com`. An entry such as `https://*allowed.example.com/` is
  invalid and matches nothing;
- the host is not `localhost`, `*.localhost`, `*.local`, `*.internal`,
  `*.localdomain`, `*.home.arpa`, `*.svc`, `*.cluster.local`, a single-label
  name, or an IP literal in a private, loopback, link-local, CGNAT, reserved,
  documentation or benchmark range (IPv4 and IPv6, all notations);
- with `resolve_targets` (default): the plugin resolves the host (A and
  AAAA) with `resty.dns.resolver` and the nameservers of APISIX (else
  `/etc/resolv.conf`). For a name with fewer dots than `ndots`, the names
  with the search domains are resolved too, as the broker does. Every address
  must be outside the blocked ranges. No answer, NXDOMAIN or a DNS error → 403
  (fail closed). Answers (also NXDOMAIN) are cached per worker for 60 s, keyed
  by host; errors are not cached.
- The plugin resolves with the resolver, the search domains and `ndots` of the
  **APISIX pod**, not of the broker pod. When the two differ, the broker can
  get other addresses than the plugin checked.

Every denial is logged with `core.log.warn` as JSON:
`{"decision":"deny","plugin":"ngsi-ld-guard","dataset_id","sub","method","path","reason"}`.
Payloads are never logged.

## Configuration

The config adapter (`config-adapter-apisix`) writes the configuration into
`plugins["ngsi-ld-guard"]` of each NGSI-LD route.

| Key | Required | Default | Meaning |
|---|---|---|---|
| `dataset_id` | yes | | Dataset UUID (lower case) |
| `broker_url` | yes | | Internal broker URL, e.g. `http://civitas-scorpio:9090` (no path). Self-made calls go to `<broker_url>/ngsi-ld/v1/<rest>` |
| `entity_types` | yes | | List of `{type, context_url, attributes{name: NGSI-LD type}, value_schemas{name: JSON Schema of the value}, required[]}`. `context_url` is the internal form `<context_internal_base>/<URN>:<entity type>` |
| `context_public_base` | no | | Public prefix of the Dataset, `<api base>/v1/datasets/<dataset_id>`; the public context URL is `<prefix>/<slug>/ngsi-ld/v1/jsonldContexts/<URN>:<entity type>` |
| `context_internal_base` | no | | Internal base of the context documents (portal-backend). The broker, NiFi and the plugin load them from here; APISIX does not route to it |
| `core_context` | no | NGSI-LD core context v1.9 | Accepted core context URL |
| `notification_allowlist` | no | empty (no subscription possible) | Entries `scheme://host[:port]/path`; `*` is a whole host label and matches one or more labels |
| `resolve_targets` | no | true | Resolve notification target hosts and reject private, cluster and reserved addresses |
| `subscriptions_enabled` | no | false | "Enable subscriptions" of the named API (R-43). Off: `POST /subscriptions` and `PATCH /subscriptions/{id}` → 403 |
| `anonymous_max_lifetime_seconds` | no | 3600 | Maximum lifetime of anonymous subscriptions |
| `max_join_level` | no | 1 | Maximum `joinLevel` |
| `history_enabled` | no | false | Temporal API on or off |
| `opa_url`, `opa_policy` | no | –, `civitas/authz/decision` | OPA for the manager decision. Without `opa_url` nobody is manager |
| `max_body_bytes` | no | 1048576 | Request body limit |
| `max_batch_entities` | no | 1000 | Batch size limit |
| `timeout_ms` | no | 10000 | Timeout of the plugin's own calls (broker, OPA) |
| `max_response_bytes` | no | 10485760 | Size limit of the answers the plugin reads itself (filtered responses, lists, counts, batch results, OPA). Checked against `Content-Length` and the real size. Larger → 502 `InternalError` "response could not be checked" and a logged denial (fail closed) |

Value schemas use only draft-07 keywords (`core.schema` of APISIX is draft-07).
The plugin schema needs at least one entry in `entity_types`.

Example route plugin block:

```json
"ngsi-ld-guard": {
  "dataset_id": "3f6c2a1e-0000-4000-8000-000000000001",
  "broker_url": "http://civitas-scorpio:9090",
  "context_public_base": "http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001",
  "context_internal_base": "http://portal-backend:8080/v1/contexts",
  "entity_types": [
    { "type": "ParkingSpot",
      "context_url": "http://portal-backend:8080/v1/contexts/urn:…:1.0.0:ParkingSpot",
      "attributes": { "status": "Property", "refParkingSite": "Relationship" },
      "value_schemas": { "status": { "type": "string" } },
      "required": ["status"] }
  ],
  "notification_allowlist": ["https://*.stadt-x.de/"],
  "opa_url": "http://civitas-opa:8181"
}
```

The route needs `proxy-rewrite` with
`regex_uri: ["^/v1/datasets/<id>/<slug>/ngsi-ld/(.*)$", "/ngsi-ld/$1"]`. The plugin
reads the client path from `ctx.var.uri` and rebuilds the query of
`upstream_uri` from the checked arguments.

The route must also carry the `opa` plugin with `with_route: true` and
`with_service: true` (as the shared `plugin_config` does). For the manager
decision the plugin builds the same input with
`apisix.plugins.opa.helper.build_opa_input`.

## Install

The plugin is two Lua files:

```
apisix/plugins/ngsi-ld-guard.lua
apisix/plugins/ngsi-ld-guard/rules.lua
```

### Docker / dev environment

Mount this folder and add it to the Lua path and to the plugin list in
`config.yaml`:

```yaml
apisix:
  extra_lua_path: "/opt/civitas-plugins/ngsi-ld-guard/?.lua"
plugins:
  # … the existing list …
  - ngsi-ld-guard
```

```yaml
volumes:
  - ../../apisix-plugins/ngsi-ld-guard:/opt/civitas-plugins/ngsi-ld-guard:ro
```

`plugins` replaces the default list: keep all plugins that are already in use.

The plugin needs no shared dict. Its caches (configuration index, DNS answers)
are per worker (`resty.lrucache`).

### Rate limiting (operator task)

The plugin has no rate limit. Unauthenticated requests cause broker calls
and DNS queries (subscription creates). The operator limits the request rate
with an APISIX global rule, for example `limit-count` or `limit-req` per
client address on the NGSI-LD routes.

### Helm (apache/apisix chart)

Put both files into a ConfigMap and use the chart's custom plugin
mechanism:

```yaml
apisix:
  customPlugins:
    enabled: true
    luaPath: "/opts/custom_plugins/?.lua"
    plugins:
      - name: ngsi-ld-guard
        attrs: {}
        configMap:
          name: ngsi-ld-guard
          mounts:
            - key: ngsi-ld-guard.lua
              path: /opts/custom_plugins/apisix/plugins/ngsi-ld-guard.lua
            - key: rules.lua
              path: /opts/custom_plugins/apisix/plugins/ngsi-ld-guard/rules.lua
```

```bash
kubectl create configmap ngsi-ld-guard \
  --from-file=ngsi-ld-guard.lua=apisix/plugins/ngsi-ld-guard.lua \
  --from-file=rules.lua=apisix/plugins/ngsi-ld-guard/rules.lua
```

Check the value names against the chart version in use. The plugin uses only
libraries that ship with APISIX and OpenResty (`apisix.core`, `resty.http`,
`cjson`, `resty.jit-uuid`, `resty.dns.resolver`, `resty.lrucache`).

## Tests

Unit tests for `rules.lua` run with `resty` in the APISIX image (no nginx
server, no extra library). `t/test_handlers.lua` loads the plugin itself with
stubs for `apisix.core`, `resty.http` and `ngx`, and tests the request
handlers (for now the switch `subscriptions_enabled`):

```bash
docker run --rm \
  -v "$PWD/apisix-plugins/ngsi-ld-guard:/plugin:ro" -w /plugin \
  --entrypoint /usr/local/openresty/bin/resty apache/apisix:3.17.0-debian \
  -I /plugin -I /usr/local/apisix/deps/share/lua/5.1 t/run.lua
```

The runner prints `PASS`/`FAIL` per test and exits with 1 when a test fails.
Every boundary rule has an allowed and a blocked case. Regression tests cover
the findings of the verify report of the full variant (encoded paths, `;`
path parameters, prefixed and full IRI keys, second `Link` context, loopback
and private targets).

## Known limits

- The DNS check runs when a subscription is created or changed. A later
  change of the DNS answer (DNS rebinding) is not detected here. Only the
  egress NetworkPolicy of the broker stops DNS rebinding: it must block
  private and cluster ranges.
- The DNS check uses the resolver of the APISIX pod, not of the broker pod
  (see Notification targets).
- Regular expressions (`pattern`): the plugin uses PCRE, the Pipeline
  `java.util.regex`. Some classes differ (for example `[[:digit:]]`).
- `join` in the `notification` member of a subscription is rejected, because
  the plugin cannot filter notifications.
- The `id` of an `EntityType` or `Attribute` in `/types` and `/attributes`
  is the short name, not the expanded IRI. `GET /types?details=true` also
  returns `entityCount`.
