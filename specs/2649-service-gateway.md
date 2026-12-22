---
id: 2649
title: Service gateway with modules
summary: The Operator runs one HTTP service gateway between APISIX and the platform backends whose image contains only the modules that its build profile selects; APISIX authenticates and checks the call with OPA; the shared core gives every module the caller (or anonymous), the allowed scopes that OPA sets through APISIX, limits, audit, a configuration per module, an error format per route and health.
source: work-items
epic: none
areas: [service-gateway, helm, ci]
phase: designed
ai_label: AI::AMBER
created: 2026-11-09
updated: 2026-11-11
work_items:
  - work_item: civitas-core-platform#2649
    title: Service gateway core and the module health
    depends_on: []
    phase: verified
  - work_item: civitas-core-deployment#413
    title: Helm component and APISIX upstream of the service gateway
    depends_on: [2649]
    phase: delivered
---

# 2649 · Service gateway with modules

> AI:AMBER. Specified in the interview of 2026-11-09 and approved by the product architect on 2026-11-09. Design and the refinements of 2026-11-10 (AC-6, AC-7, AC-10, AC-11, AC-12, AC-16, AC-17) approved by the product architect on 2026-11-10. **Refined again on 2026-11-10 for the metadata feature (D21, D24–D26, O-41 of `specs/metadata-integration/07-decisions-2026-11-09.md`): access mode `optional`, POST and HEAD as reads, configuration per module, error renderer per route, priority against FROST (AC-3, AC-10, AC-12, AC-13 changed; AC-18 to AC-24 new). These changes need the approval of the Product Owner in an MR. Section 11 was extended with `/design` and approved by the developer on 2026-11-10.** The spec lives on the branch `feat/service-gateway`. The MRs of SG-1 and SG-2 merge into `feat/service-gateway` (in each repository), not into `develop`. **Refined on 2026-11-11 after the review with the security team: APISIX asks OPA, and OPA gives the allowed scopes to the gateway in headers, as for the portal backend; the core no longer asks OPA (AC-5 removed; AC-7, AC-12, AC-16 to AC-20 changed). #2649 carries the change; verified again in rounds 11 and 12. The changed criteria need the approval of the Product Owner in the MR.** Work items: civitas-core-platform#2649 (SG-1) and civitas-core-deployment#413 (SG-2). The drafts they were filed from are in [2649-service-gateway.work-items.md](2649-service-gateway.work-items.md).

## 1. Problem and goal

Several features need an HTTP service between APISIX and a backend or a database that the portal backend must not serve: first the metadata interfaces (DCAT-AP, CSW, search; NGSI-Interfaces, ...), later other interfaces that read or write. Today each such feature would need its own service with its own security setup, image, chart and pipeline, or it would go into the portal backend and put external load on the management API.

After this feature, one service gateway exists. Authentication and the access check of the call stay in APISIX, as for the portal backend. The gateway holds the shared parts once: the caller that APISIX gives, the allowed scopes that OPA gives through APISIX and with which a module filters its result, limits, error format, logging, health and metrics. Each functional interface is a module. A build profile selects the modules of an image. The first module, `health`, proves the module contract and gives an internal status endpoint.

## 2. User stories

- As an **Operator**, I want one gateway image whose modules I can see and switch off, so that I run only the interfaces that my installation needs.
- As an **Operator**, I want an internal status endpoint of the gateway, so that Kubernetes and the APISIX health check see whether the gateway and the services it depends on answer, and I find the cause when the gateway is degraded. The endpoint is not reachable from outside. It reports only the gateway and its own dependencies, not the other platform components.
- As a **Developer of another service provider**, I want a documented module contract, so that I add an interface as a module without a change to the core or to other modules.

## 3. Scope

### In scope

- The service gateway as a new Spring Boot application in `civitas-core-platform`, with:
  - the core: module contract, the caller from the header `X-Userinfo` that APISIX sets after its token check (the gateway checks no token), the allowed scopes from the headers `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids` that OPA sets through APISIX (the same mechanism as for the portal backend), with which a module filters its result; the gateway has no connection to OPA, request limits, error format, logging, liveness and readiness, metrics;
  - two access modes per route: `authenticated` (default; a caller is required) and `optional` (the module gets the caller when the request had a token, else `anonymous`). APISIX treats both the same (one plugin configuration); OPA decides per request whether a caller or `anonymous` may call the route. No mode ignores a sent caller (Decision log, 2026-11-11);
  - secure defaults of the core: a route needs a caller unless its module declares it as `optional`; every request on a route that needs a caller (also a rejected one without a caller), every request whose module read the allowed scopes (also for `anonymous`) and every write (also an anonymous one) goes into the access log; an anonymous read that does not read the scopes gets no entry; an invalid scope header, or a missing one when the request has a caller, gives 403, never an unfiltered result; an anonymous request without a scope header gets empty scopes; CORS is off unless a module switches it on for a route with a list of origins; a token in the URL is rejected; a hardened XML parser (no external entities, no DTD) for modules that read XML;
  - module selection: a build profile selects the modules in the image; a configuration switch can switch off a module in the image, but cannot add one;
  - read and write requests: the core accepts all HTTP methods; each module declares its routes and methods, and the Operation (read or write) of each route goes into the access log. A module can declare a POST route as a read (for example the CSW `GetRecords` search); `GET` and `HEAD` are always reads;
  - rules for writes in the core: a body size limit per route with a secure default (also for reads with a body); every write is audited, also an anonymous one: a `started` entry before the module code and the result entry after it (caller or `anonymous`, route, Operation, result, correlation id, no body); a write gets 503 when the `started` entry cannot be written; the access log is a structured log on stdout with its own logger name, not a separate store. Idempotency and transactions over more than one backend are the task of each module;
  - a configuration per module: the values of a module under `gateway.modules.<name>.*` (for example its data source and the CORS origins of its routes); the module code declares which routes allow CORS, and the configuration gives the origins (empty by default, so CORS stays off). A dependency that a module declares as required makes the readiness "not ready" while it does not answer;
  - an error renderer per route: the core sets the status and a generic content of every error; the format is RFC 9457 by default, and a module can give a route its own renderer (for example `ows:ExceptionReport` for the CSW). The renderer applies also to the errors of the core on its route (401, 405, 413, 503, a 404 that the module gives) and of the container; a path without a route has no renderer and gets RFC 9457;
  - the module `health`: an internal status endpoint, not reachable through APISIX;
  - a test module, only on the test classpath and in no image: one route that needs a caller, one route that filters its result with the allowed scopes, one POST route, routes declared as optional (also one that writes), one POST route declared as a read, one route without a declaration, one route with CORS, one route with its own error renderer. It proves AC-6, AC-7, AC-10 to AC-13, AC-17, AC-18 and AC-20 to AC-23 and is the example of the module contract;
  - container image and CI jobs.
- The Helm component in `civitas-core-deployment`, with the APISIX upstream and its health check, and one APISIX plugin configuration for all module routes of the gateway, the same as for the other platform routes today: it removes `X-Userinfo`, `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids` that come from outside; `openid-connect` with `unauth_action: pass` checks a token when one comes and sets `X-Userinfo`, and lets a request without a token pass as anonymous; `opa` checks the route for the caller or `anonymous` and sets the scope headers. The routes of the gateway on `api.<domain>/v1/<module>/` have a higher priority than the FROST route `/v1/*`. The values follow one pattern for all modules: `modules.<name>.*`, one Secret and one network policy per module (for example to CNPG).

### Out of scope

- The metadata modules (DCAT-AP feeds, CSW, search) — `specs/metadata-integration/`, on `feat/metadata-integration`.
- Write operations of the metadata modules. The metadata modules only read; metadata changes go through the portal backend and the config adapter (metadata spec, decision D8). This rule is for metadata only. Other modules can write.
- A productive write module in SG-1. The module `health` only reads; the test module proves the write path of the core (AC-10). The first productive write module comes with the feature that needs it, and brings its own idempotency and transaction rules.
- The token check and the route check of APISIX on a module route (expired or wrongly signed token gives 401; a route that OPA denies gives 403). They are proven with the first module route that needs a caller; SG-1 and SG-2 have no such route.
- Facts from the request body for the route check. They are the task of APISIX (draft ADR civitas-connect/civitas-core/documentation#199), not of the gateway.
- A move of the NGSI-LD routes (#2544, #2639) or other APISIX plugins into the gateway. That is a decision of its own.
- Load of modules at runtime (plugins from outside the image).
- A health view in the portal frontend, and a public status endpoint.
- Public routes of modules. Each module brings its routes with its feature, under `api.<domain>/v1/<module>/…`.
- Status of other platform components (backend, Keycloak, Kafka, NiFi). Monitoring belongs to the Operator.

### Work items

| Work item | Delivers | Depends on | Merges into | After the merge |
|---|---|---|---|---|
| civitas-core-platform#2649 (SG-1) | Core, module contract, build profiles, module `health`, image, CI | — | `feat/service-gateway` of `civitas-core-platform` | The branch builds the image. The gateway runs in docker compose and answers on the health endpoint. Nothing in a cluster changes. |
| civitas-core-deployment#413 (SG-2) | Helm component, APISIX upstream with health check, the APISIX plugin configuration of the module routes, network policies, values | #2649 | `feat/service-gateway` of `civitas-core-deployment` | The Operator can switch on the gateway. Off by default. No public route yet. |

`develop` does not change through this feature. The merge of the feature branches into `develop` is a separate decision later, when SG-2 is done.

No source work items stay outside the spec.

## 4. Acceptance criteria

```gherkin
Feature: Service gateway with modules

  Background:
    Given the service gateway runs behind APISIX
    And its image was built with the module "health"

  # AC-1 · SG-1
  Scenario: The image contains only the modules of its build profile
    Given the image was built with the profile "health"
    When the gateway starts
    Then the start log lists the active modules "health"
    And a request to the path of a module that is not in the image gets 404

  # AC-2 · SG-1
  Scenario: A switched-off module does not answer
    Given the image contains the module "health"
    And the Operator switched off the module "health"
    When a caller requests the health endpoint of the module
    Then the caller gets 404
    And the start log says that the module "health" is off

  # AC-3 · SG-2 (moved from SG-1 on 2026-11-10: SG-1 has no APISIX route; proven with AC-15)
  Scenario: The health endpoint is not reachable from outside
    Given the gateway runs with the module "health"
    When a caller outside the cluster requests the health path through APISIX
    Then the caller gets 404
    And the gateway gets no request

  # AC-4 · SG-1
  Scenario: Internal caller gets the status of each dependency
    Given the caller is inside the cluster network and is allowed by the network policy
    When the caller requests the health endpoint without a token
    Then the answer contains the overall status "UP", "DEGRADED" or "DOWN"
    And the answer contains the status of each dependency of the gateway
    And the HTTP status is 200 for "UP" and "DEGRADED", and 503 for "DOWN"

  # ~~AC-5~~ removed, see Decision log (2026-11-11): the gateway has no connection to OPA.

  # AC-6 · SG-1
  Scenario: No caller on a route that needs a caller
    Given the test module with a route that needs a caller
    When a request without the header "X-Userinfo" reaches the gateway
    Then the caller gets 401
    And the gateway does not fall back to anonymous access
    When a request with a malformed "X-Userinfo" reaches the gateway
    Then the caller gets 401
    When a request with a token as a query parameter in the URL reaches the gateway
    Then the caller gets 401
    And the access log does not contain the token

  # AC-7 · SG-1 (changed on 2026-11-11: scopes from headers; changed on 2026-11-23: only routes with the access mode "authenticated", #2806)
  Scenario: The allowed scopes are missing or invalid
    Given the test module with a route that filters its result with the allowed scopes
    When a request with a caller from APISIX and without the header "X-Allowed-Scope-Ids" reaches the route, and the route has the access mode "authenticated"
    Then the caller gets 403 and no data
    And the access log has an entry "rejected" with the correlation id
    When the header "X-Allowed-Scope-Ids" or "X-Allowed-Pool-Ids" contains a value that is not a UUID, and is not "*" in "X-Allowed-Scope-Ids", on a route with any access mode
    Then the caller gets 403 and no data

  # AC-8 · SG-1
  Scenario: Request limits
    When a caller sends a request body larger than the configured limit
    Then the caller gets 413
    And errors use the format of RFC 9457 without stack traces

  # AC-9 · SG-1
  Scenario: A method that the module does not declare
    Given the module "health" declares its route for reading only
    When a caller sends a POST, PUT, PATCH or DELETE request to the route
    Then the caller gets 405
    And the code of the module is not called

  # AC-10 · SG-1
  Scenario: Write request through the core
    Given the test module with a POST route that needs a caller
    When a request with a caller from APISIX sends a POST request within the body size limit
    Then the access log contains an entry "started" before the module code and an entry with the result after it
    And both entries contain caller, route, Operation "write" and correlation id, and the second one the result
    And no entry contains the body
    When the access log cannot be written
    Then the caller gets 503 and the code of the module is not called
    When a request without a caller sends a POST request to a write route declared as optional
    Then the access log contains the same two entries with the caller "anonymous"
    When the caller sends a body larger than the limit of the route
    Then the caller gets 413 and the code of the module is not called

  # AC-11 · SG-1
  Scenario: Deny by default
    Given the test module has a route without a declaration of access
    When a request without a caller reaches the route
    Then the caller gets 401
    When a request with a caller from APISIX reaches the route
    Then the module code is called with that caller
    And a route that the test module declares as optional answers without a caller

  # AC-12 · SG-1
  Scenario: Every request on a route with a caller is in the access log
    When a request with a caller reads the allowed scopes
    And another request on a route that reads the scopes has no scope header
    And a third request without a caller reaches a route that needs a caller
    Then the access log contains one entry for each of the three requests
    And a request that the core rejects (method, origin) on such a route also has one entry
    And each entry contains caller (or "anonymous"), route, Operation, result and correlation id
    And no entry contains a token, the Authorization header or a body

  # AC-13 · SG-1
  Scenario: CORS only where a module switches it on
    Given the test module allows CORS on one route
    And the configuration of the test module gives the origin "https://allowed.example"
    When a browser sends a preflight request from "https://allowed.example" to that route
    Then the answer allows the origin
    When a browser sends a preflight request from "https://other.example" to that route
    Then the answer does not allow the origin
    When a browser sends a preflight request to any other route
    Then the answer does not allow any origin

  # AC-14 · SG-2
  Scenario: The gateway is off after an upgrade
    Given an installation without the service gateway
    When the Operator upgrades to the release with the service gateway and changes no value
    Then no service gateway pod runs
    And APISIX has no upstream and no route to the service gateway

  # AC-15 · SG-2
  Scenario: Operator switches on the gateway
    Given the Operator sets the value that switches on the service gateway
    When the deployment is done
    Then the APISIX upstream of the gateway uses the internal health endpoint as its health check
    And the health endpoint is not reachable through APISIX from outside
    And in the cluster network only APISIX and the kubelet probes can reach the gateway

  # AC-16 · SG-2 (changed on 2026-11-11: also the scope headers)
  Scenario: APISIX removes a forged caller and forged scopes
    Given the Operator switched on the service gateway
    When a caller outside the cluster sends a request with the headers "X-Userinfo", "X-Allowed-Scope-Ids" and "X-Allowed-Pool-Ids" on a module route to the gateway
    Then the request reaches the gateway without these headers, or with the values that OPA set

  # AC-17 · SG-1 (changed on 2026-11-11: scopes from headers)
  Scenario: A module shows only what the allowed scopes allow
    Given the test module with a route that returns the entries "A", "B" and "C", each in its own scope, filtered with the allowed scopes
    When the header "X-Allowed-Scope-Ids" contains the scopes of "A" and "C"
    Then the caller gets the entries "A" and "C" and not "B"
    When the header "X-Allowed-Scope-Ids" is empty
    Then the caller gets no entries and no error
    When the header "X-Allowed-Scope-Ids" is "*"
    Then the caller gets the entries "A", "B" and "C"
    When the header "X-Allowed-Pool-Ids" contains the pool of "B" and the scope header is empty
    Then the caller gets the entry "B"
    When the caller adds a filter for "B" to the request with the scopes of "A" and "C"
    Then the caller still gets no entry "B"
  # AC-18 · SG-1 (changed on 2026-11-11: scopes from headers; anonymous without scope header; changed on 2026-11-23: caller without scope header, #2806)
  Scenario: A route with the access mode "optional"
    Given the test module with a route declared as optional
    When a request with a caller from APISIX reaches the route
    Then the module code is called with that caller
    When a request without the header "X-Userinfo" reaches the route
    Then the module code is called with the caller "anonymous"
    And the caller gets only the entries of the scopes that APISIX gives for "anonymous"
    When a request without the header "X-Userinfo" and without the header "X-Allowed-Scope-Ids" reaches the route
    Then the module gets empty allowed scopes and the caller gets no entry of a scope
    When a request with a caller from APISIX and without the header "X-Allowed-Scope-Ids" reaches the route
    Then the module gets empty allowed scopes and the Data pools of the header "X-Allowed-Pool-Ids"
    When a request with a malformed "X-Userinfo" reaches the route
    Then the caller gets 401 and the module code is not called

  # AC-19 · SG-2 (changed on 2026-11-11: one plugin configuration for all module routes)
  Scenario: APISIX on a module route of the gateway
    Given a route to the gateway with the plugin configuration of the gateway
    When a caller sends a request with a valid token
    Then the request reaches the gateway with the header "X-Userinfo" of that caller
    When a caller sends a request without a token and OPA allows the route for "anonymous"
    Then the request reaches the gateway without the header "X-Userinfo"
    When a caller sends a request without a token and OPA does not allow the route for "anonymous"
    Then the caller gets 401 and the request does not reach the gateway
    When a caller sends a request with an invalid or expired token
    Then the caller gets 401 and the request does not reach the gateway
    When a caller sends a forged header "X-Userinfo" and no token
    Then the request reaches the gateway without the header "X-Userinfo"
    And with or without a token, APISIX asked OPA, and the request has only the scope headers that OPA set

  # AC-20 · SG-1
  Scenario: A POST route declared as a read
    Given the test module with a POST route declared as a read
    When a caller sends a POST request within the body size limit
    Then the access log entry has the Operation "read"
    And the access log has no entry "started"
    And the request is not refused when the access log cannot be written
    When the caller sends a body larger than the limit of the route
    Then the caller gets 413 and the code of the module is not called

  # AC-21 · SG-1
  Scenario: Configuration per module
    Given the configuration gives the test module the value "greeting" and the CORS origin "https://allowed.example"
    When the gateway starts
    Then the test module gets its value "greeting" and no value of another module
    And the route of the test module that allows CORS accepts the origin "https://allowed.example"
    When the configuration names a module that is not in the image
    Then the gateway does not start and names the value
    When a required dependency of the test module does not answer
    Then the readiness is "not ready"

  # AC-22 · SG-2 (changed on 2026-11-19 after the first verification of #413: the gateway gets the Secret only when the module is on; approved by the Product Owner on 2026-11-20)
  Scenario: Helm values, Secret and network policy per module
    Given the Operator sets values under "modules.<name>" for a module in the image
    When the deployment is done
    Then the gateway gets the values of the module as its configuration
    And the gateway gets the Secret of the module only when the module is in the image and on
    And the core gives the module only its own settings and not the settings of another module
    And the network policy of the module lets the gateway reach the services of the module only when the module is on

  # AC-23 · SG-1
  Scenario: Error renderer per route
    Given the test module gives one route its own error renderer
    When a request to that route gets 401, 403, 405, 413, 503 or an error of the container
    Then the answer has the status of the core in the format of the renderer
    And the answer contains no detail of the error
    And the answers of all other routes use RFC 9457
    When the renderer itself fails
    Then the answer uses RFC 9457

  # AC-24 · SG-2
  Scenario: A module route reaches the gateway and not FROST
    Given FROST has its route "/v1/*" on "api.<domain>"
    And the Operator switched on the service gateway with a module route "/v1/<module>/..."
    When a caller requests the module route
    Then the request reaches the service gateway and not FROST
    And the other paths under "/v1/" still reach FROST
```

## 5. Edge cases

- **No module in the profile:** the build fails. An image without a module has no purpose.
- **Two modules claim the same path prefix:** the gateway does not start and names both modules.
- **Unknown module name in the switch:** the gateway does not start and names the value. A typo must not run an unwanted module silently (same rule as `adapters` in the config adapter).
- **Dependency of a module is down at start** (for example the database of a later metadata module): the gateway starts; readiness is "not ready" until the dependency answers. The core itself has no dependency; it has no connection to OPA.
- **A module brings a route with the same path as the health endpoint:** the gateway does not start. The health path is reserved.
- **OPA is slow or down:** APISIX denies the request (ADR 023); the gateway gets no request.
- **Scope header missing or invalid** on a route whose module reads the scopes (the request did not come through APISIX and OPA, or OPA gave no scope header): 403 and no data, never an unfiltered result (AC-7). An empty header is valid and means "no scopes". On a route with the access mode `optional`, a missing scope header means "no scopes" (AC-18, #2806).
- **Very many scopes:** the scope header grows with the scopes of the caller. The gateway accepts headers up to 256 KB (about 7,000 scope ids); above it the container answers 400. Accepted limit (Decision log, 2026-11-11).
- **Write request to a route that a module declares as read-only:** 405, and the module code is not called.
- **Write request with a decision that depends on the request content** (for example a move of a Dataset to another Data pool): APISIX gives the facts from the body to OPA (draft ADR civitas-connect/civitas-core/documentation#199). The module gives no facts to OPA.
- **A module reads XML with an external entity or a DTD:** the hardened parser of the core rejects it with 400. Unit test in SG-1, because SG-1 has no XML route.
- **Audit entry cannot be written** (stdout fails): the write request fails with 503 and the module code is not called. A write without an audit entry must not happen. When stdout blocks, the write of the entry waits and the request waits with it; there is no 503 (limit A-2, contract 6).
- **Invalid or expired token on any module route:** APISIX answers 401. An invalid token never becomes anonymous access (AC-19).
- **Anonymous request without a scope header** (OPA allowed the route for `anonymous` and, as for the open-data payload today, set no scope header): the module gets empty allowed scopes. With a caller, the same is true on a route with the access mode `optional`; on a route with the access mode `authenticated`, a missing scope header stays 403 (AC-7, AC-18).
- **Empty header from OPA:** APISIX does not forward a header that OPA returns with an empty value. The gateway sees a missing header (#2806).
- **Malformed `X-Userinfo` on a route with the access mode `optional`:** 401 from the core, never anonymous access (AC-18).
- **A POST route declared as a read with a large body:** the body limit applies (AC-20).
- **Configuration for a module that is not in the image:** the gateway does not start and names the value (AC-21), as for the switch.
- **The error renderer of a route fails:** the answer uses RFC 9457 (AC-23).
- **A mapping condition (`params`, `consumes`, `headers`, `produces`) leads Spring MVC to the handler of another route** than the one whose rules the core applied: 404, and the module code does not run. The rules of one route never apply to the code of another.
- **Upgrade:** the gateway is new. No data, no migration.

## 6. Permissions and Tenant boundary

| Operation | Resource | Scope | Allowed for | Blocked for |
|---|---|---|---|---|
| read status | service gateway health | platform | callers in the cluster network that the network policy allows (APISIX, kubelet) | every caller outside the cluster, other pods |

No change to Permissions and Roles. On a route with the access mode `optional`, OPA decides per route whether `anonymous` may call it (permission map, as `_open_data` for the payload today) and gives an anonymous caller the scopes of `anonymous`, usually none. Which entries of a list are open (for metadata: `openDataAccess` of the Dataset) is a fact of each entry; the module shows an anonymous caller only open entries, and its spec defines "open". OPA cannot check each entry of a list. The health endpoint has no login and no OPA check; the network policy and the missing APISIX route protect it. The routes of later modules bring their own Permissions: an entry in the permission map for the route check in APISIX, and the Rego that allows the route (also for `anonymous` where it is open) and sets the scope headers. AC-17 is the allowed and blocked scenario of the result filter with the test module.

The gateway is not Tenant-specific in SG-1. The modules of later features (metadata) bring their own Tenant rules.

## 7. Security and compliance

> Proposal of 2026-11-09 from `shared-context/tr-03187-level1.md`. The security team must confirm it.

### TR-03187 requirements that apply

"Where": **core** = SG-1, the core gives it to every module; **SG-2** = Helm and network; **module** = each later module; **Operator** = outside the product.

| Req. | What the service gateway does | Where | Proof |
|---|---|---|---|
| AR-1, AUT-3 | Own service account and own Kubernetes identity. Each module gets its own database role with only the rights it needs (for example read-only for the metadata modules). | SG-2, module | AC-15 |
| AR-3, CT-1 | The build profile puts only the selected modules into the image. The test module is in no image. | core | AC-1 |
| AR-4, ORG-6 | Versions pinned in Maven and in the image digest; Renovate and the SBOM (CycloneDX) as for the portal backend. | core | CI |
| AR-8 | APISIX checks the token (`openid-connect`, as for the portal backend). The gateway takes the caller only from `X-Userinfo` and keeps no sessions. | SG-2, module, core | AC-6, AC-16 |
| AR-12 | Token check with the APISIX plugin `openid-connect`; input validation with the framework. No own code for these. | SG-2, core | review |
| AR-14, W-1 | All mechanisms on by default. A route that does not say otherwise needs a caller. A route without a required caller must be declared as `optional` in the module. OPA denies a route that has no entry in the permission map, also for `anonymous`. | core, SG-2 | AC-11, AC-18, AC-19 |
| AR-15, CT-9, AR-13 | Traffic between pods is encrypted by the service mesh (ADR 024). The gateway has no connection to Keycloak. | SG-2 | AC-15 |
| AR-16, DH-3 | Only APISIX and the kubelet reach the gateway. The gateway trusts `X-Userinfo` only because of this. APISIX removes a `X-Userinfo` that a caller sends. APISIX removes scope headers from outside, and only OPA sets them. The gateway has no connection to OPA; it reaches only the services of its active modules. | SG-2 | AC-15, AC-16 |
| AR-17 | Image built and signed by the existing CI pipeline. | core | CI |
| AUT-1 | APISIX checks tokens of the same Keycloak realm with the same trust level as for the portal backend. No other login method (no API keys, no basic auth). | SG-2, module | AC-6 |
| AUT-6, W-8 | The gateway keeps no sessions and cannot revoke a token. It relies on short-lived tokens from Keycloak. A revoked Assignment takes effect at once, because APISIX asks OPA on each request, and OPA sets the scopes for each request. | core, Operator | AC-17 |
| AR-5, AR-6, W-7 | Not applicable: the gateway creates no sessions. | — | — |
| CT-2, CT-3, CT-4, CT-8 | Image from the pinned Temurin Alpine base, as the other Java images; Trivy scan in CI; runs as a non-root user. | core | CI |
| CT-5, DH-2 | No secrets in the image. Secrets (for example database passwords of modules) come at runtime from Kubernetes Secrets. | SG-2 | AC-15 |
| L-1, L-2 | The core logs every request on a route with a caller, every request whose module read the allowed scopes (with the number of scopes) and every write, with caller, route, Operation and correlation id. APISIX logs the failed logins and the denied route checks. The audit entry of a write (AC-10) is one of these entries. | core, SG-2 | AC-12 |
| L-3 | Logs go to stdout. The Operator collects and protects them. | Operator | — |
| L-4, W-21 | No token, no `Authorization` header and no body in the logs. A token in the URL (query parameter) is rejected. | core | AC-6, AC-12 |
| W-2, W-3, AUT-5 | One access control mechanism: OPA, through APISIX (ADR 023). APISIX checks the call and gives the allowed scopes from OPA in headers, as for the portal backend; the module filters the result with them. The module does not decide itself. | core, SG-2 | AC-7, AC-17 |
| W-4 | CORS is off by default. A module declares which routes allow CORS; the Operator gives the origins in the configuration of the module (empty by default). | core, SG-2 | AC-13, AC-21 |
| W-5, W-6 | The gateway serves no files and no directory listing. | core | review |
| W-9, W-13 | Modules with a database use prepared statements. The core gives a maximum page size that a module cannot exceed. | module, core | module |
| W-10, W-12, W-15 | Request bodies are read only into declared types; no polymorphic deserialization. the core gives a hardened XML parser (no external entities, no DTD) for modules that read XML. | core | unit test |
| W-16 | The gateway calls only configured addresses. No address comes from a request. | core | review |
| W-18, W-19 | Errors in RFC 9457 (or the format of the error renderer of the route) without stack traces, class names or versions. No `Server` header with version. The health endpoint with details is internal only. | core | AC-3, AC-8, AC-23 |
| W-20 | Only the methods that a module declares are allowed; all others give 405. `TRACE` is off. | core | AC-9 |

### Triggers from the Secure Development Guide ("When to involve security")

- **Authentication and authorization:** APISIX checks the tokens and the routes and gives the allowed scopes from OPA; the core takes the caller and the scopes from the headers of APISIX for every module.
- **New external integration and plugin mechanism:** the gateway is a new entry point behind APISIX, and the module contract is a plugin mechanism.

The security team reviews the spec and the core in the MR of SG-1.

### Personal data

None in SG-1. The access log contains the user id of an authenticated caller (L-2). That is personal data; ADR 034 decides how long it stays and who reads it.

### Secure defaults

- The gateway is off in the Helm values.
- A route needs a caller, unless the module declares it as `optional`. APISIX checks it with OPA.
- An invalid token gives 401 in APISIX, also on an `optional` route; a missing caller gives 401 in the gateway on an `authenticated` route; a malformed `X-Userinfo` gives 401 on every route that reads it; never anonymous access by error.
- APISIX removes `X-Userinfo`, `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids` that a caller sends.
- OPA timeout or error gives "deny" in APISIX; a missing or invalid scope header gives 403 in the gateway, never an unfiltered result.
- Request limits and the maximum page size are on: body 64 KB per route by default, the body budget, 500 entries per page.
- CORS is off: no origins in the configuration of a module.
- The values, Secret and network policy of a module have effect only when the module is in the image and on.
- The health endpoint has no public route; the network policy allows only APISIX and the kubelet.

## 8. Operator impact

- New component `service-gateway` in `civitas-core-deployment`, off by default. Values: switch on/off, modules that are off, limits, resources, and per module `modules.<name>.*` (for example data source, CORS origins) with one Secret and one network policy per module. Secure default for each, see section 7.
  - As built (#413): the component is switched on by the list `components` of the deployment; switching off needs the removal of the releases, then of the entry (README of the component). The namespace (`<instanceSlug>-service-gateway`, or `<instanceSlug>` with `singleNamespace`), the ports (8080, 8081) and the names (`service-gateway`) of the gateway are fixed; the chart stops for other values. The modules of the image are in `images.yaml` next to the tag; `health` cannot be off.
  - The gateway reaches only DNS, the targets of its modules that are on, and the Linkerd control plane (egress policy). A cluster with another DNS set-up (for example NodeLocal DNSCache) needs `egress.dns`.
  - A hook Job after each install and upgrade sends requests through APISIX to start the health check; it needs Linkerd with native sidecars to end in a meshed namespace, as the APISIX configuration Job.
  - The APISIX routes of a module are static entries of the component: when the Operator switches a module off with `modules.<name>.enabled: false`, its routes stay in APISIX and the gateway answers them with 404 (switched-off module, AC-2).
  - The component names its APISIX upstream objects in `apisix-upstreams.yaml`; switching the component off deletes them.
- The routes of the gateway on `api.<domain>/v1/<module>/` take priority over the FROST route `/v1/*`.
- `gateway.limits.buffered-bodies`: memory for all request bodies at the same time (default a quarter of the heap); above it, a request with a body gets 503.
- The log format must stay structured (`logging.structured.format.console`, default `ecs`); without it the gateway does not start. Liveness is down while stdout fails.
- New APISIX upstream with an active health check on the internal health endpoint. No public route in this feature. Later modules add routes under `api.<domain>/v1/<module>/…`.
- Migration: none.
- Resource footprint: one more JVM pod. Estimate 150–250 MB RAM for the image with `health`, not measured. To be measured in SG-1.

## 9. Open questions

- [x] Q-1: What does the module `health` report? — Decided 2026-11-09, see the Decision log.
- [x] Q-2: Which host and path does APISIX give the gateway? — Decided 2026-11-09, see the Decision log.
- [x] Q-3: Which OPA rule decides the detail view of `health`? — Not needed: the health endpoint is internal (Decision log, 2026-11-09).
- [x] Q-4: One MR for spec and SG-1, or first a docs-only MR? — Decided 2026-11-09 for now, see the Decision log.
- [x] Q-6: Which rules does the core give to write modules? — Decided 2026-11-09, see the Decision log. The security team must still confirm the content of the audit entry.
- [x] Q-7: How does SG-1 prove the shared login and the OPA check of the core? — Decided 2026-11-09, see the Decision log.
- [x] Q-5: Name of the component? — Decided 2026-11-09: service gateway (`service-gateway`).
- [x] Q-8: ADR amendment to ADR 023: the service gateway asks OPA directly for result lists (OPA stays the only PDP, APISIX stays the PEP for the call); its module routes use `/v1/<module>/` on `api.<domain>` (ADR 040). It complements the draft ADR documentation#199 (facts from the body in APISIX). Owner: architecture board. Filed as civitas-connect/civitas-core/documentation#203 on 2026-11-10. The merge of `feat/service-gateway` into `develop` waits for the decision. → Not needed: the gateway no longer asks OPA; the scopes come in headers through APISIX, as ADR 023 says. documentation#203 is to be closed with a link to this decision; the module paths `/v1/<module>/` stay recorded in the Decision log of 2026-11-09 (2026-11-11).
- [x] Q-9: Audience of the gateway? — Not needed: APISIX checks the token (Decision log, 2026-11-10).
- [ ] Q-10: Section 7 does not match the CI of today: AR-17 says "image signed", but the CI has no image signing; AR-4/ORG-6 say "SBOM (CycloneDX)", and Syft writes it, but its upload is off (issue 728). Correct section 7 with `/refine-spec`, or the security team confirms that this is enough for level 1.
- [x] Q-11: APISIX keeps the authentication, and the work items merge into `feat/service-gateway` (Decision log, 2026-11-10). With `/refine-spec`: sections 1 and 3 (no login in the core; the caller comes from APISIX; the Work items table names the target branch), AC-6 (token check in APISIX, the gateway checks `X-Userinfo`), AC-11 ("no token" becomes "no caller"), AC-12 (the failed login is in the APISIX log), section 7 (AR-8, AR-12, AUT-1, AR-15 and L-2 move from "core" to APISIX and SG-2). → Done with `/refine-spec`: sections 1, 3, 4 (AC-6, AC-11, AC-12, new AC-16), 6 unchanged, 7 (2026-11-10).
- [x] Q-12: Prometheus endpoint of the gateway. It needs the new dependency `micrometer-registry-prometheus`; SG-1 exposes the Actuator endpoint `metrics` instead (section 12). Decide: add the dependency (and the same for the portal backend?), or keep `metrics`. → Prometheus: the gateway gets `micrometer-registry-prometheus` and exposes `prometheus` on the management port, as contract 5 says. The portal backend is not part of this feature (2026-11-10).

## 10. Decision log

| Date | Decision | Reason | Decided by (role) |
|---|---|---|---|
| 2026-11-09 | One gateway with modules, not one service per interface | Shared security, image, chart and pipeline once. The metadata interfaces and later interfaces (also ones that write) use the same core. | Product architect |
| 2026-11-09 | Spring Boot, not a service without a framework | Public interface with optional login: JWT check, CORS, content negotiation, limits, health and metrics come tested from the framework. Same stack as `portal-backend` (ADR 009). Without a framework an estimated 2,000–4,000 lines of own infrastructure code, with the security risk for the JWT check. The config adapter has no inbound API and so does not need a framework. | Product architect |
| 2026-11-09 | Module principle from the config adapter: a module is one Maven module; the build profile selects the modules; a switch can only switch a module off | Same principle as `ServiceLoader` and the profile `dist` in the config adapter, with Spring Boot auto-configuration. A module cannot reach another module. | Product architect |
| 2026-11-09 | The gateway reads and writes. Only the metadata modules are read-only | Other interfaces (for example NGSI) write. The "no writes" rule of the metadata spec (D8) is for metadata, not for the gateway. | Product architect |
| 2026-11-09 | The module `health` reports only the gateway and its own dependencies (today OPA; later the dependencies of the active modules), not other platform components | A central status page needs network access to all components and makes the gateway a monitoring tool. Monitoring belongs to the Operator. | Product architect |
| 2026-11-09 | Public routes of modules on `api.<domain>`, with the prefix `/v1/<module>/`. The paths come with the implementation of each module | Data plane after ADR 040. No new DNS entry or certificate for the Operator. External harvesters keep stable URLs. | Product architect |
| 2026-11-09 | The health endpoint stays internal: no APISIX route; APISIX uses it as the health check of the upstream | It shows the status of dependencies; that is information for the Operator, not for the public. | Product architect |
| 2026-11-09 | A test module proves login and OPA check of the core (AC-6, AC-7). It is only on the test classpath and in no image | The shared security is the main reason for the early MR to `develop`; it must be tested and reviewed there. The test module is also the example of the module contract, as `config-adapter-examples`. It opens no public route. | Product architect |
| 2026-11-09 | The core gives write modules: Operation `write` to OPA, body size limit per route, one audit entry per write without the body, a hook for facts from the body to OPA. Idempotency and transactions stay with the module. The test module has a POST route (AC-10) | The same rules for every write module, and they cannot be forgotten. Idempotency and transactions depend on the domain of the module. | Product architect |
| 2026-11-09 | Audit entries are structured log entries with their own marker, no separate audit store | Same way as the backend (`ScopeAccessAuthorizer` logs each decision). The Operator collects logs. A separate audit store would be a topic for the architecture board. | Product architect |
| 2026-11-09 | ~~First a docs-only MR with the spec to `develop`~~ Changed the same day: no docs-only MR to `develop`. The spec lives on the branch `feat/service-gateway` and reaches `develop` together with the code and the design in the MR of SG-1 | The gateway is a feature of its own, also for other features than metadata. The approval gate of the spec (SSDLC, TR-03187) moves into the review of the SG-1 MR: Product Owner and security team review spec and code there. | Product architect |
| 2026-11-09 | Name: service gateway (`service-gateway`), not "edge gateway" | APISIX is at the edge of the platform, and the project already calls APISIX "the gateway". "Service gateway" keeps "gateway" and avoids the wrong "edge". The name is fixed from SG-1 on (Maven modules, image, Helm component, logs). | Product architect |
| 2026-11-09 | Taken from TR-03187 into the core: deny by default (W-1), access log of every decision and failed login (L-2), CORS off by default (W-4), no token in the URL (W-21), hardened XML parser (W-12). The audit entry of a write is the access log entry of the write | Section 7. The backend already logs each decision. One log for all decisions instead of a separate write audit. | Product architect |
| 2026-11-09 | First module `health`; metadata modules later on `feat/metadata-integration` | The core goes to `develop` first, so that other features can use it. | Product architect |
| 2026-11-09 | Work on `feat/service-gateway`, local first. The spec of the gateway lives on this branch, not on `feat/metadata-integration`. The metadata modules use the core when SG-1 is on `develop` (or by merge of this branch, if the metadata work needs the core earlier) | The gateway is a feature of its own. | Product architect |
| 2026-11-10 | ~~The direct OPA call of the gateway is a deviation from ADR 023. A `type::adr` work item proposes an amendment; the merge of `feat/service-gateway` into `develop` waits for the decision of the architecture board~~ Replaced on 2026-11-11: no direct OPA call | ADR 023 makes APISIX the only PEP. A second PEP and a new network path to OPA change the authorization architecture. | Product architect |
| 2026-11-10 | AC-15 through an internal APISIX route `service-gateway-upstream-check` (internal host, path without a handler, 404) and one request from the configuration Job after its creation | APISIX starts an active health check only with the first request on an upstream. Without a route, the check would be configured but not run. | Product architect |
| 2026-11-10 | Own Maven build `service-gateway/` with the modules api, core, module-health, module-test and application; modules depend only on the api (Maven Enforcer) | Same layout as `config-adapter`; no root pom in the repository. The rule makes "a module cannot reach another module" a build error. | Product architect |
| 2026-11-10 | APISIX keeps the authentication (`openid-connect`); the gateway checks no token and takes the caller from `X-Userinfo`. Only the authorization is new code in the gateway | Same split as for the portal backend and in ADR 023. No Keycloak connection and no token code in the gateway. Needs two controls in SG-2: only APISIX reaches the gateway, and APISIX removes a forged `X-Userinfo`. | Product architect |
| 2026-11-10 | ~~Access modes only `authenticated` (default) and `public`; no mode `optional`~~ Replaced on 2026-11-10 by the mode `optional` (see below, metadata D21) | With the authentication in APISIX, the gateway sees only "caller or no caller". Whether the CSW serves callers with and without a token (metadata D7) is decided by its APISIX route. The metadata spec adds a mode if it needs one; the contract needs no backward compatibility. | Product architect |
| 2026-11-10 | SG-1 and SG-2 merge only into `feat/service-gateway` of their repository, also the code; `develop` does not change through this feature | The feature stays together until the ADR amendment and the corrected spec are ready. | Product architect |
| 2026-11-10 | ~~Replaced on 2026-11-11.~~ OPA input with the caller from `X-Userinfo`, module, route, Operation and facts; policy `civitas/gateway/<module>/allow`; a query with a result for rules such as `readable_scopes`; timeout 2 s, no retry, no cache | Fits metadata O-01. Only `true` is allow (fail closed). No production Rego in SG-1: an undefined result is deny. | Product architect |
| 2026-11-10 | `/health` on the application port in the module `health`; probes and metrics with Actuator on a separate management port; OPA down gives `DEGRADED` and does not change readiness (the OPA part is replaced on 2026-11-11: the gateway has no OPA dependency) | The APISIX check needs the upstream port. Public routes still work without OPA. Readiness depends only on required dependencies of modules. | Product architect |
| 2026-11-10 | Access log as JSON under the logger `civitas.access`, with the structured logging of Spring Boot; written synchronously; a write gets 503 when the appender does not run | No new dependency (principle 7). Implements the edge case "audit entry cannot be written". | Product architect |
| 2026-11-10 | The audit entry of a write is written before the module code (`result: started`), and the result entry after it; a write gets 503 when the `started` entry cannot be written, also when a running appender reports an error | Finding V-1 of the verification: a write without an audit entry must not happen (section 5). | Developer (linneweber) |
| 2026-11-10 | A write on a route with anonymous access (`publicAccess()`, `optionalAccess()` since 2026-11-11) is audited like every write, with the caller `anonymous`, and gets 503 when the audit entry cannot be written | An anonymous write needs the audit most. Section 3: "for each write, the entry in the access log is the audit entry". | Developer (linneweber) |
| 2026-11-10 | The core writes the access log entries to stdout itself, with the structured log encoder of Spring Boot (same JSON format), not through the Logback appenders, and checks each write with `PrintStream.checkError()` | Second verification (A-1): through Logback the core cannot see every error of the output (PrintStream hides stdout errors; Logback reports only the first errors of an appender; a bad event of another logger marked the appender as failed). Changes the decision "with the structured logging of Spring Boot" of 2026-11-10 in the way of writing, not in the format. Limit: when stdout blocks, the write waits (A-2). | Developer (linneweber) |
| 2026-11-10 | AC-6 split: SG-1 tests the gateway part (no or a malformed `X-Userinfo` gives 401, token in the URL gives 401); new AC-16 (SG-2): APISIX removes a forged `X-Userinfo`. The token check of APISIX is proven with the first module route that needs a caller | APISIX keeps the authentication. SG-1 and SG-2 have no route that needs a caller; the internal route of SG-2 uses the public plugin set and so can prove AC-16. | Product architect |
| 2026-11-10 | APISIX checks the call (route check with `opa`; facts from the body after documentation#199). The gateway asks OPA only for result lists and filters with them (documentation#203; replaced on 2026-11-11: the scopes come from APISIX in headers). This replaces the route check `civitas/gateway/<module>/allow` and the hook for facts from the body of the entries of 2026-11-09 and 2026-11-10. AC-7, AC-10, AC-11 and AC-12 changed; new AC-17 | #199 works on the way into the platform, #203 on the way out. One place for each check. ADR 023 stays true for the call. | Product architect |
| 2026-11-10 | Spec approved with the design (section 11) and the refinements of 2026-11-10 | The approval is given in the conversation, not in an MR: no MR exists yet. The review of the SG-1 MR stays the place for the review by the security team. | Product architect |
| 2026-11-10 | No new runtime library. The HTTP client of Spring for OPA (not needed since 2026-11-11); no Spring Security resource server, because APISIX checks the token | AR-12 and the Secure Development Guide, "Dependencies". | Product architect |
| 2026-11-10 | Third access mode `optional`: APISIX checks a token when one comes and lets a request without a token pass; it removes an `X-Userinfo` from outside in every mode; the core gives the module the caller or `anonymous`; a malformed `X-Userinfo` gives 401. New AC-18 (SG-1) and AC-19 (SG-2). The names `authenticated`, `optional` and `public` stay; `public` means "APISIX checks no token, the caller is always anonymous", not "reachable from outside" | Metadata D21: the CSW and the feeds serve callers with and without a token on the same route (metadata D2, D7). Fulfils "the metadata spec adds a mode if it needs one". Fail closed for a malformed header. | Developer (Andreas Linneweber) |
| 2026-11-10 | A module can declare a POST route as a read; `HEAD` is a read. Such a route has no audit of writes and no 503 when the audit fails; the body limit applies. New AC-20 | Metadata D24: CSW `POST GetRecords` is a search. | Developer (Andreas Linneweber) |
| 2026-11-10 | One configuration pattern for all modules: `gateway.modules.<name>.*` in SG-1, `modules.<name>.*` with one Secret and one network policy per module in SG-2; the module code declares which routes allow CORS, the origins come from the configuration per module (empty by default); a required dependency of a module makes the readiness "not ready". New AC-21 (SG-1), AC-22 (SG-2); AC-13 changed | Metadata D25: the module `metadata` needs a DataSource, a network policy to CNPG and the origins of the Masterportal. Origins are a property of the installation, not of the code. One list per module is enough and keeps the values short. | Developer (Andreas Linneweber) |
| 2026-11-10 | An optional error renderer per route, RFC 9457 by default; it applies also to the errors of the core and of the container; the core keeps status and generic content; a failing renderer gives RFC 9457. New AC-23 | Metadata D26: the CSW answers errors as `ows:ExceptionReport`. | Developer (Andreas Linneweber) |
| 2026-11-10 | The routes of the gateway on `api.<domain>/v1/<module>/` take priority over the FROST route `/v1/*`. New AC-24 (SG-2) | FROST has `/v1/*` on `api.<domain>` without a priority (`components/frost/apisix-routes.yaml`); without a higher priority a module route could reach FROST. | Developer (Andreas Linneweber) |
| 2026-11-10 | AC-3 moves to SG-2; AC-10 and AC-12 name the two audit entries, the anonymous write and the rejected requests | SG-1 has no APISIX route, so AC-15 proves AC-3. AC-10 and AC-12 follow the decisions after the verification of SG-1. | Developer (Andreas Linneweber) |
| 2026-11-10 | Q-12: the gateway exposes a Prometheus endpoint on the management port with the new dependency `micrometer-registry-prometheus` (version from the Spring Boot BOM) | Contract 5 of the design names `prometheus`; the Operator scrapes metrics in the Prometheus format. The same change for the portal backend is outside this feature. | Developer (Andreas Linneweber) |
| 2026-11-10 | ~~Replaced on 2026-11-11 (one plugin configuration).~~ Access mode `optional` in APISIX as a pair of routes on the same path: route 1 with the condition "bearer token in `Authorization`" and the set `authenticated`, route 2 without a condition and the set `public`. The configuration chart gets an optional route condition (`vars`) | Deterministic: an invalid token always reaches `openid-connect` and gives 401. It does not depend on how `unauth_action` of `openid-connect` behaves with `bearer_only` in APISIX 3.18. Same plugin sets as the other modes. | Developer (Andreas Linneweber) |
| 2026-11-10 | APISIX removes a foreign `X-Userinfo` with `serverless-pre-function` in the phase `rewrite` where `openid-connect` runs, and with `proxy-rewrite` only where no `openid-connect` runs | `serverless-pre-function` runs before `openid-connect`; `proxy-rewrite` runs after it and would remove the header that `openid-connect` sets. Same way as the route `portal-backend-api` today. | Developer (Andreas Linneweber) |
| 2026-11-10 | ~~Replaced on 2026-11-11.~~ A list query for an anonymous caller asks OPA with the caller id `anonymous` and no claims; the rule of the module returns the allowed list (for example the open scopes), and the module filters with it. AC-18 changed | One place decides access, also for anonymous callers (W-2, W-3). Keycloak gives users a UUID as `sub`, so `anonymous` is never a real user. Changes metadata O-01 ("without a caller there is no OPA call"). | Developer (Andreas Linneweber) |
| 2026-11-10 | The permission map entry of an `optional` route allows every authenticated caller | A caller with a token must not see less than an anonymous one; the result filter decides the content. | Developer (Andreas Linneweber) |
| 2026-11-10 | Settings of a module under `gateway.modules.<name>.*`, checked at start; `disabled` reserved; one Secret and one network policy (at the target) per module; separation of the settings by contract, not as a security boundary inside the JVM | One pattern for all modules (metadata D25). A hard boundary between modules would need one service per module, against the decision of 2026-11-09. | Developer (Andreas Linneweber) |
| 2026-11-10 | Error renderer per route gets only status, code of the core, generic text and correlation id; the Tomcat error valve gets the route table as a bean; RFC 9457 when the renderer fails or the path is unknown | Format per route (metadata D26) without a way to leak details. | Developer (Andreas Linneweber) |
| 2026-11-10 | The module routes of the gateway get a priority above the FROST route `/v1/*` from the route template of the chart | FROST has no priority (0) on `/v1/*` of `api.<domain>`. | Developer (Andreas Linneweber) |
| 2026-11-10 | Design of the refinement for metadata (contracts 1, 3 to 10, AC-18 to AC-24, AC-22 adjusted) approved | Approval given in the conversation. The new and changed acceptance criteria still need the approval of the Product Owner in the MR. | Developer (Andreas Linneweber) |
| 2026-11-10 | A budget in the core for all request bodies in memory at the same time (`gateway.limits.buffered-bodies`, default a quarter of the maximum heap); a body that does not fit gets 503 `busy` | Third verification (R-3): virtual threads do not limit parallel requests, and the core buffers each body. Requests without a body and `/health` stay free (W-13). | Developer (Andreas Linneweber) |
| 2026-11-10 | The gateway does not start without a structured log format for the access log | Third verification (R-4): fail fast at the deployment, not at the first write. | Developer (Andreas Linneweber) |
| 2026-11-10 | Liveness is down while stdout fails (health indicator `accessLog`) | Third verification (R-5): writes get 503 until a restart, so Kubernetes must restart the pod. | Developer (Andreas Linneweber) |
| 2026-11-10 | Default body limit 64 KB instead of 1 MB; a route that needs more sets its own limit | Fourth verification (X4-2): no module needs large bodies (the CSW search is a few KB), and with 1 MB many parallel bodies fill the heap in spite of the budget. A larger limit is visible in the review of the module. | Developer (Andreas Linneweber) |
| 2026-11-10 | An anonymous request gets an access log entry when its module asked OPA for a list (2026-11-11: when its module read the allowed scopes) | Fourth verification (C4-6): section 3 and L-1/L-2 ask for an entry for every list query with its result. Anonymous requests without a list query stay without an entry. Contract 6 changed. | Developer (Andreas Linneweber) |
| 2026-11-10 | The renderer of a route covers the errors on that route; a path without a route (404) gets RFC 9457 | Fourth verification (C4-4): an unknown path has no route and so no renderer. Text of section 3 and contracts 4 and 10 corrected. | Developer (Andreas Linneweber) |
| 2026-11-10 | **Accepted risk:** one pod can run out of heap with very many parallel connections (about 1,000 and more at `-Xmx256m`), also with the body budget and the 64 KB limit; the cost per connection (Tomcat buffers, threads) is not in the budget. The protection is scaling (more replicas, HPA) and a limit of parallel connections in APISIX (SG-2); the JVM stops on an `OutOfMemoryError` (`-XX:+ExitOnOutOfMemoryError` in the image), so that Kubernetes restarts the pod (changed after round 6: liveness alone did not see a hanging application port, C6-3) | Fifth verification (X5-1, C5-1). A limit of connections in the core would also block `/health`; APISIX buffers request bodies, so slow senders do not reach the gateway. | Developer (Andreas Linneweber) |
| 2026-11-10 | The core stops a request (404) when Spring MVC chose the handler of another route than the core (mapping conditions); new edge case in section 5 | Seventh verification (C7-1): the core matches by path pattern only, Spring MVC also by conditions and falls back to a less specific handler. Fail closed keeps the conditions usable for modules. | Developer (Andreas Linneweber) |
| 2026-11-10 | Module handlers must be synchronous; an async return type stops the start, and the module gets a request that refuses async processing (contract 1; the second part after round 9, C9-1) | Eighth verification (C8-3): with an async handler the audit entries said `ok` before the module code ended, the correlation id was missing, and the body budget was released too early. No planned module needs async handlers; support for them would be a larger change. | Developer (Andreas Linneweber) |
| 2026-11-11 | APISIX asks OPA, and OPA gives the allowed scopes to the gateway in the headers `X-Allowed-Scope-Ids` (`*` or scope ids) and `X-Allowed-Pool-Ids` (`send_headers_upstream`), as for the portal backend. The core reads the headers and gives the module a service with the allowed scopes; the module never reads the headers itself. The core has no connection to OPA: the list query, the OPA client, `gateway.opa.*` and OPA in health are removed. AC-5 removed; AC-7, AC-12, AC-16, AC-17, AC-18, AC-19 and AC-20 changed. Replaces the entries of 2026-11-10 about the direct OPA call | Review with the security team: one PEP (APISIX) and one way for scopes, as ADR 023 says; no second network path to OPA. Accepted limit: the header grows with the number of scopes (the metadata spec named about 700–800 scopes per user as the limit); the gateway accepts 32 KB of headers, as the portal backend | Security team, Developer (Andreas Linneweber) |
| 2026-11-11 | A missing scope header, or a value that is not a UUID (or `*` in `X-Allowed-Scope-Ids`), gives 403 and no data on a route whose module reads the scopes; an empty header means "no scopes" | Fail closed, as the portal backend for a missing header; stricter than the portal backend, which drops an invalid id: a bad value shows a fault in APISIX or OPA | Developer (Andreas Linneweber) |
| 2026-11-11 | APISIX runs `opa` on every route to the gateway, also on `optional` routes without a token (`public` removed later the same day); OPA sets the scope headers also for `anonymous`. The core treats `anonymous` like any caller. The Rego that sets the headers for the gateway routes comes with the first module (metadata); SG-1 changes no Rego ("OPA decides what is open" replaced the same day, see below) | OPA decides what is open, not the module (W-2, W-3). Today `main.rego` sets no scope header for an anonymous request (open data is a single-resource decision) | Developer (Andreas Linneweber) |
| 2026-11-11 | Access log: a request gets an entry also when its module read the allowed scopes (also `anonymous`); the field `scopes` gives `*` or the number of scope ids and pool ids, never the ids | Same rule as C4-6 with a new trigger (L-2) | Developer (Andreas Linneweber) |
| 2026-11-11 | Open data in lists: OPA decides per route whether `anonymous` may call it (permission map entry, as `_open_data` for the payload today); the module decides per entry with the fact `openDataAccess` which entries are open, and shows an anonymous caller only those (a caller with a token: its scopes and the open entries). No new header | Same split as the open-data payload today, as far as a list allows: OPA cannot check each entry of a list. The rule "open" belongs to the module spec (metadata O-04) | Developer (Andreas Linneweber) |
| 2026-11-11 | An anonymous request without `X-Allowed-Scope-Ids` gets empty allowed scopes, not 403; with a caller, a missing header stays 403; an invalid header is 403 for every caller | An OPA rule that allows a route for `anonymous` sets no scope header today (rule 0). Without a caller, empty scopes show only open data, so the risk is small | Developer (Andreas Linneweber) |
| 2026-11-11 | One APISIX plugin configuration for all module routes of the gateway, the same as for the platform today: remove `X-Userinfo` and the scope headers from outside, `openid-connect` with `unauth_action: pass` (a sent token is checked), `opa` with `send_headers_upstream`. No pair of routes for `optional`, no `vars` condition, no own sets `authenticated` and `public`; only the internal health check route stays without `opa`. AC-19 changed | One way for all routes of the platform; OPA decides per request, and the access mode of the core is the second line (401 without a caller on an `authenticated` route). Replaces the pair of routes of 2026-11-10 | Developer (Andreas Linneweber) |
| 2026-11-11 | Access mode `public` removed; `optional` is the only mode without a required caller. `/health` is `optional`. The test routes that were `public` are `optional`. AC-10, AC-11, AC-16 changed | Fifth verification round of this change (C11-1): with one plugin configuration, APISIX gives the scopes of the caller with its token; a mode that ignores `X-Userinfo` gave the module `anonymous` with the scopes of a user, and the access log did not name the user (L-1, L-2) | Developer (Andreas Linneweber) |
| 2026-11-11 | A request header above the limit gives 400 (as Tomcat answers), not 431; the limit is 256 KB instead of 32 KB | X11-1: Tomcat answers 400. 256 KB hold about 7,000 scope ids; Tomcat keeps a header buffer of this size per connection, so 4 MB would cost about 400 MB of heap with 100 connections (X5-1) | Developer (Andreas Linneweber) |
| 2026-11-11 | Q-8 closed: no ADR amendment needed; documentation#203 is to be closed. The work items still merge into `feat/service-gateway` until SG-2 is done | The deviation from ADR 023 no longer exists | Developer (Andreas Linneweber) |
| 2026-11-19 | The component is switched on by the list `components` of the deployment, not by a value `enabled`. Switching off: remove the releases, then the entry; the APISIX configuration Job deletes the entries of an optional component that is not in the list | Routes, plugin configurations, network policies and secrets come from static files per listed component (mechanism of the repository); a value would leave the APISIX route (AC-14) | Developer (Andreas Linneweber) |
| 2026-11-19 | The APISIX health check runs on the upstream object `service-gateway` (`upstreamId`), which the internal route creates and all module routes use. It shows the state of the gateway; it does not steer the traffic: Kubernetes readiness takes a pod that is not ready out of the Service, which is the one node of the upstream. The configuration Job repeats the first request until it reaches the gateway and warns when it does not | First verification of #413 (F-1) and the edge test: APISIX 3.19 runs an active check only on an upstream object, never on an upstream inside a route or service (the checker waits for a version that never comes); it creates the checker per APISIX pod with the first request on the object | Developer (Andreas Linneweber) |
| 2026-11-19 | Egress policy of the gateway: DNS, the targets of the modules that are on, the Linkerd control plane | Section 3 and AR-16: the gateway reaches only the services of its active modules (F-2). The policies at the targets stay | Developer (Andreas Linneweber) |
| 2026-11-19 | Module routes: `limit-conn` 200 parallel requests (plus 100 delayed) per APISIX pod, 503 above; only a bearer token authenticates (APISIX removes `Cookie` before `openid-connect`, so no session path); no `X-Access-Token` to the gateway | Protection of the accepted risk of 2026-11-10 in APISIX (F-3); the caller comes only from a checked bearer token and only through `X-Userinfo` (F-4) | Developer (Andreas Linneweber) |
| 2026-11-19 | AC-16, AC-19 and AC-24 (and AC-3, AC-15 in APISIX) are proven by an edge test in `service-gateway/edge-test`: APISIX 3.19 with the plugin set of the deployment, Keycloak, a stub of OPA and two echo services, CI job `edge-test-service-gateway`. It replaces the API test routes in the dev environment of the design | The API test stack starts the whole platform and has another APISIX set-up; the stub of OPA is enough, because the Rego of the gateway routes comes with the first module (F-5) | Developer (Andreas Linneweber) |
| 2026-11-19 | AC-22: the gateway gets the Secret of a module only when the module is on; a Secret that the secrets component generates exists while the component is in the list. AC-22 changed; approved by the Product Owner on 2026-11-20 | The secrets component reads static files per component; a condition per module would change a shared component for one case (F-6) | Developer (Andreas Linneweber) |
| 2026-11-19 | The chart knows the modules of the image (`images.yaml`, `modules`): another name under `modules` stops the rendering; the module `health` cannot be off | A typo in an entry without settings reached no start check (F-7); without `health` the APISIX check fails (F-8) | Developer (Andreas Linneweber) |
| 2026-11-19 | With Linkerd, the application port of the gateway gets a Linkerd `Server` with an `AuthorizationPolicy` for the mesh identity of APISIX only; `Authorization` is removed after the token check; the ports 8080 and 8081 are fixed | Second verification of #413 (C2-1, X2-2): every meshed connection arrives on the proxy port 4143, so a NetworkPolicy cannot separate 8080 from 8081, and the rule for a meshed Prometheus opened 8080 to it. The gateway needs only the claims, not the token (X2-4). The upstream and the policies use the ports (X2-6). Also closes F-13 of round 1 | Developer (Andreas Linneweber) |
| 2026-11-19 | Under Linkerd, the policy at a module target opens the proxy port 4143 of the target pods to the gateway; which port of the target the gateway reaches is limited by the mesh policy of the target component, not by the gateway chart. A module whose target has more than one listener brings a Linkerd `Server` in the target component | Third verification of #413 (X3-4): a `Server` of the gateway chart on the target would apply to all clients of the target | Developer (Andreas Linneweber) |
| 2026-11-19 | The checker of the APISIX health check starts per APISIX pod with the first request on the upstream object; the configuration Job reaches some pods (first request, then ten more through the Service), the others start it with the next request on a route of the gateway. Accepted, because the check does not steer the traffic (entry above) | Third verification of #413 (X3-1): a checker in every pod at once needs the APISIX pods as targets of the Job, which have no stable address for it | Developer (Andreas Linneweber) |
| 2026-11-19 | A hook Job of the gateway chart (`service-gateway-upstream-check`, post-install and post-upgrade) sends requests through APISIX and the internal route until the gateway answers, so that APISIX starts the health check also on the first sync, where the APISIX configuration Job runs before the gateway exists. A request counts only when the gateway itself answers (its 404 problem) | Fourth verification of #413 (C4-1, C4-2, X4-3): APISIX 3.19 queues a checker only with a request that reaches the upstream, and its timer can drop it | Developer (Andreas Linneweber) |
| 2026-11-19 | The APISIX configuration Job does not print the answers of the Admin API for global rules and plugin configurations | Fourth verification (X4-1): the answers hold the client and session secrets of the plugin configurations. Also true for the plugin sets of the portal before this change | Developer (Andreas Linneweber) |
| 2026-11-20 | The transition of a node to unhealthy is APISIX behaviour and not an acceptance criterion of SG-2; the edge test shows it as information. In some runs APISIX 3.19 listed a checker with its node but sent no probe (root cause unknown); a node in the control API does not prove probes. The proof that APISIX checks the gateway is the count of `/health` requests at the gateway | Sixth verification of #413 (C6-1, X6-1): the case was not repeatable with the same test code. The check does not steer the traffic (Decision log, 2026-11-19), so a missing probe has no effect on routing | Developer (Andreas Linneweber) |
| 2026-11-20 | The gateway runs only in the namespace that `apisix-routes.yaml` computes from the global values (`<instanceSlug>-service-gateway`, or `<instanceSlug>` with `singleNamespace`); the chart stops for another namespace | Ninth verification of #413 (X9-2): `apisix-routes.yaml` is rendered before the values of the component and cannot see an override of the namespace | Developer (Andreas Linneweber) |
| 2026-11-20 | The render checks of upstream ids in the APISIX configuration (declaration in `apisix-upstreams.yaml`, one owner, `createdBy`, `ownerComponent`, the removal lists) protect against mistakes in the files of components and Add-ons. The environment of the Operator (environment values, `rawValues`) is trusted: it can override these checks, as it can override `routes` completely. Overrides of `ownerComponent` or of a route through the environment are accepted. Only the optional components of the list in `values/configuration/base-values.yaml.gotmpl` (today `service-gateway`) get the removal lists; the APISIX entries of another component or Add-on that leaves the list stay until the Operator deletes them, as before | Verifications 13 to 19 of #413 (X13-1 to C19-1, X19-1, X19-3): each lock against an override of the environment brought new edge cases (round 18: a regression, X18-1); an environment that can replace `routes` cannot be stopped by a check of route fields | Developer (Andreas Linneweber) |
| 2026-11-23 | On a route with the access mode `optional`, a missing `X-Allowed-Scope-Ids` of a caller gives empty scopes; a present `X-Allowed-Pool-Ids` still gives the pools. On a route with the access mode `authenticated`, a missing scope header stays 403; an invalid value or a header sent twice stays 403 everywhere; an anonymous request with only a pool header stays 403. AC-7 and AC-18 changed | #2806: OPA returns an empty scope header for a caller without scopes, and APISIX (`opa` plugin, 3.19) does not forward an empty header, so signed-in callers got 403 on the metadata search. An `optional` route is open to `anonymous` with the same empty scopes, so the caller never sees more than OPA allowed and the result is never unfiltered. Not taken: APISIX forwards the empty value (unclear that nginx can, change also in the deployment), a marker value from OPA (new value in the contract; rule 4 also sets an empty header for routes of the portal backend). Open: a route with the access mode `authenticated` that filters with the scopes gets the same empty header from rule 4 for a caller with only pool grants; no such route exists today. Needs the approval of the product architect in the MR | Developer (Andreas Linneweber) |

---
<!-- The sections below are written by later phases. Leave the headings. -->

## 11. Design

> AI:AMBER. Written by `/design` on 2026-11-10 from the code of `develop` (245cf0d5c) and of `civitas-core-deployment`. Changed the same day: APISIX keeps the authentication; no access mode `optional`; merges only into `feat/service-gateway`. Depends on the ADR amendment in Q-8. Sections 1, 3, 4 and 7 follow the authentication change since `/refine-spec` of 2026-11-10 (Q-11). Changed again the same day: APISIX checks the call, and the gateway asks OPA only for result lists. **Extended on 2026-11-10 for the refinement for metadata (AC-18 to AC-24; changed AC-3, AC-10, AC-12, AC-13) and Q-12 (Prometheus): contracts 1, 4 to 8 changed, contracts 9 and 10 new.** **Changed on 2026-11-11 (security team): APISIX asks OPA and gives the allowed scopes in headers; the gateway has no connection to OPA. Contracts 1, 3 to 8, the flow, the architecture check, the threat check and the test approach changed; ADR 023 without deviation.**

### Affected components

| Area | Component | Kind of change | Work item |
|---|---|---|---|
| service-gateway | `service-gateway/` in `civitas-core-platform`, an own Maven build like `config-adapter` (no root pom) | New | SG-1 |
| service-gateway | `service-gateway-api`: the module contract | New | SG-1 |
| service-gateway | `service-gateway-core`: caller and allowed scopes from the headers of APISIX, route table, limits, CORS, errors, access log, correlation id, XML parser, health of the core | New | SG-1 |
| service-gateway | `service-gateway-module-health`: the module `health` | New | SG-1 |
| service-gateway | `service-gateway-module-test`: the test module, a test dependency only | New | SG-1 |
| service-gateway | `service-gateway-application`: main class, build profiles, Dockerfile | New | SG-1 |
| ci | `.gitlab/ci/service-gateway.yml`, an include in `.gitlab-ci.yml`, a `.maven-service-gateway` cache in `maven.yml`, an entry in the `setup-version` loop | New and changed | SG-1 |
| dev-environment | The service `service-gateway` in `dev-environment/apps/docker-compose.yml` (no OPA connection) | New | SG-1 |
| authz | No change in SG-1. The first module brings its permission map entries and the Rego that sets the scope headers of its routes, also for `anonymous` (contract 3) | — | — |
| helm | `components/service-gateway/` in `civitas-core-deployment`, made from `template-component/`: chart, values, `images.yaml`, `apisix-routes.yaml`, `networkpolicies.yaml` and `networkpolicies-linkerd.yaml` | New | SG-2 |
| helm | `defaults/environment/global.yaml`: list the component, off by default | Changed | SG-2 |
| helm | `components/apisix/charts/configuration`: optional health check of an upstream; one request through a route after its creation | Changed, backward compatible | SG-2 |
| helm | `components/service-gateway/apisix-plugins.yaml`: the plugin configuration of the module routes (as the platform routes today) and the set of the internal route | New | SG-2 |
| service-gateway | api: access mode `optional`; a POST route declared as a read; the CORS declaration of a route without origins; the error renderer of a route; the settings of a module | Changed (contract 1, 9, 10) | SG-1 |
| service-gateway | core: caller on `optional` routes, allowed scopes from headers (also for `anonymous`), access log rules, settings per module, error renderer for the errors of the core, of Spring MVC and of the container | Changed | SG-1 |
| service-gateway | test module: routes `optional`, POST as a read, a route with its own error renderer, a setting and the CORS origin from the configuration | Changed | SG-1 |
| service-gateway | application: the dependency `micrometer-registry-prometheus` (version from the Spring Boot BOM); `prometheus` on the management port (Q-12) | Changed | SG-1 |
| helm | `components/service-gateway/`: values `modules.<name>.*`, one Secret per module (`secrets.yaml`, `databases.yaml` with a read-only role where a module reads a database), one network policy per module at the target (for example CNPG), the route template per module with a priority above FROST | New | SG-2 |

### Contracts

**1. Module contract** (`service-gateway-api`, for the developers of modules). New. It is internal to the build, and all modules are released together with the core, so it needs no backward compatibility (AGENTS.md, one release).

- A module is one Maven module with one Spring Boot auto-configuration. It depends on `service-gateway-api` only, never on `service-gateway-core` or on another module. A Maven Enforcer rule in the build of each module stops a build that breaks this.
- A module gives the core one module descriptor:
  - the name (short, kebab-case, the same as in the switch and in the start log);
  - the path prefix `/v1/<name>/`; the core reserves `/health` and everything outside `/v1/`;
  - the routes: path pattern, HTTP methods, Operation (`GET` and `HEAD` are always `read`; `POST` is `write` unless the route is declared as a read, for example the CSW `GetRecords` search; `PUT`, `PATCH`, `DELETE` are `write`), access mode, body size limit (only when it differs from the default), whether the route allows CORS (the origins come from the settings of the module, contract 9), and optionally an error renderer (contract 10);
  - the dependencies of the module for health and readiness (for example its database).
- Access modes: `authenticated` (default: a caller from APISIX; APISIX has checked the route with OPA), `optional` (the caller from APISIX when the request had a token, else `anonymous`). APISIX and OPA treat the modes the same; the mode is the check of the core. There is no mode that ignores a sent caller: APISIX gives the scopes of the caller with its token, so the caller must stay known (C11-1). The gateway checks no token and no route; APISIX does both (see 4 and 8).
- The module code are normal Spring MVC controllers. At start, the core compares the controller mappings with the descriptors. The gateway does not start when a mapping is outside the prefix of its module, when two modules claim the same prefix, or when a module maps a reserved path. A mapping without a route declaration gets the default (`authenticated`, Operation from the method: `GET`/`HEAD` = `read`, all others = `write`), as AC-11 requires.
- Module handlers answer synchronously: a handler that returns an async type (`Callable`, `DeferredResult`, `WebAsyncTask`, `CompletionStage`, `Future`, `StreamingResponseBody`, `ResponseBodyEmitter`, also inside a `ResponseEntity`) stops the start; at run time the module gets a request on which async processing is not possible, so a handler that goes async in another way (return type `Object`, a generic type, `startAsync()`) ends with 500 and its later code does not run. The core writes the audit entries, the correlation id and the body budget around a request that ends in the filter.
- A module filters its result with the allowed scopes (see 3). They are applied outside the filters that a caller can set, so a user filter cannot widen them (AC-17).
- The core gives the module these services: the caller from APISIX (id and claims, or `anonymous` on an `optional` route without a token), the correlation id, the allowed scopes (see 3; also for an anonymous caller), the hardened XML parser, the maximum page size, and the settings of the module (contract 9).

**2. Module selection.** New.

- Build profile: a Maven profile in `service-gateway-application` per combination. `health` is the default profile. Later features add for example `metadata` and `all`. A Maven Enforcer rule stops a build without a module profile.
- Switch: the value `gateway.modules.disabled` (environment `GATEWAY_MODULES_DISABLED`), a list of names. Empty by default. An unknown name stops the start and names the value (same as `adapters` in the config adapter). There is no switch to add a module.

**3. Allowed scopes** (APISIX → gateway → module). Changed on 2026-11-11: the same mechanism as for the portal backend (ADR 023, M5.5). The gateway has no connection to OPA.

- APISIX asks OPA (`civitas/authz/decision`) on every route to the gateway, also on `optional` routes without a token. OPA sets the headers `X-Allowed-Scope-Ids` (`*` for the whole Tenant, or scope ids separated by commas, or empty) and `X-Allowed-Pool-Ids` (pool ids; only when the caller has pool grants), and APISIX gives them upstream (`send_headers_upstream`). APISIX removes both headers when they come from outside (see 8).
- The core reads the headers only when the module asks for the scopes, and gives the module a value with: `*` (all), the scope ids, the pool ids. The module never reads the headers itself.
- Fail closed: on a route with the access mode `authenticated`, a missing `X-Allowed-Scope-Ids` gives 403 and no data (AC-7). On a route with the access mode `optional`, it gives empty scopes, for `anonymous` and for a caller; a caller keeps the pools of `X-Allowed-Pool-Ids` (AC-18, #2806). A value that is not a UUID (and not `*` in `X-Allowed-Scope-Ids`) gives 403 for every caller. An empty header is valid: no scopes, an empty result. A missing `X-Allowed-Pool-Ids` means no pools.
- APISIX does not forward a header that OPA returns with an empty value (`opa` plugin, APISIX 3.19). So an empty header from OPA reaches the gateway as a missing header (#2806).
- Anonymous caller: OPA decides whether `anonymous` may call the route (permission map). It can set scopes for `anonymous`; usually it sets none, as for the open-data payload today. Which entries of a list are open is a fact of each entry; the module shows an anonymous caller only open entries, as its spec defines (for metadata: `openDataAccess`, O-04).
- OPA down or slow: APISIX denies the request; the gateway gets no request.
- Size: the header grows with the number of scopes. The gateway accepts 256 KB of headers (about 7,000 scope ids); above it the container answers 400, in the format of the route. Tomcat keeps a buffer of this size per connection, so the limit is not higher (accepted limit, Decision log 2026-11-11).
- SG-1 adds no Rego to `authz/`. The first module brings the permission map entries and the Rego for its routes (also the rule that allows a list route for `anonymous`) with their OPA tests. The tests of SG-1 send the headers directly.

**4. HTTP behaviour for callers** (APISIX → gateway). New.

- Errors in RFC 9457 (`application/problem+json`, type `urn:civitas:error:<CODE>`, as `SecurityExceptionHandler` of the portal backend), without stack trace, class names or versions. No `Server` header with a version.
- Correlation id: the core takes `X-Request-Id` from APISIX when it is a UUID; otherwise it makes a new one. It is in the response header, in each problem response and in each log entry.
- A query parameter `access_token` gives 401 on every route, also on `optional` routes (W-21).
- Undeclared method on a declared path: 405. `TRACE` is off. A body above the limit: 413 before the module code (default 64 KB; a route that needs more sets its own limit).
- Authentication: APISIX checks the token with the plugin `openid-connect`, as for the portal backend (ADR 023), and sets `X-Userinfo` (claims as Base64 JSON). The gateway checks no token and has no connection to Keycloak. It takes the caller only from `X-Userinfo`: id from `sub`, the claims for the module. On an `authenticated` route, a missing or malformed `X-Userinfo` gives 401 before the module code. On an `optional` route, a missing `X-Userinfo` gives `anonymous`, and a malformed one gives 401 (AC-18).
- The gateway trusts `X-Userinfo`, `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids` only because of two controls in SG-2: only APISIX can reach the gateway (network policy, Linkerd identity), and APISIX removes these headers from outside on every route to the gateway (see 8).
- Errors: the core sets the status and a generic content; the error renderer of the route gives the format (contract 10). This covers the errors of the core on the route (401, 405, 413, 503, a 404 that the module gives), of Spring MVC and of the container; a path without a route has no renderer and gets RFC 9457 (for example a header above the limit). A container error before the path is known uses RFC 9457.

**5. Health endpoint** (APISIX, kubelet → gateway). New.

- `GET /health` on the application port, served by the module `health`. Access mode `optional` (it reads no scopes; the kubelet sends no caller); it is protected by the network policy and by the missing APISIX route.
- Answer: overall status `UP`, `DEGRADED` or `DOWN`, and the status of each dependency (the dependencies of the active modules; the module `health` alone has none). HTTP 200 for `UP` and `DEGRADED`, 503 for `DOWN`. No versions, no addresses, no error texts.
- Rule: a dependency that a module declares as required gives `DOWN`; one that is not required gives `DEGRADED`.
- Liveness and readiness: Spring Boot Actuator on a separate management port, with only `health` (probes) and `prometheus` (dependency `micrometer-registry-prometheus`, Q-12). Readiness is "not ready" while a required dependency of a module does not answer.

**6. Access log** (gateway → log collection of the Operator). New.

- One JSON entry for each request on an `authenticated` route (also without a caller and when the core rejects it: method, origin), for each request with a caller on an `optional` route, for each anonymous request whose module read the allowed scopes (L-2), and for each write on any route (an anonymous write has the caller `anonymous`). Logger name `civitas.access`; fields: time, correlation id, caller id or `anonymous`, module, route pattern, method, Operation, scopes (`*` or the number of scope ids and pool ids, not the ids), result (`started`, `ok`, `unauthenticated`, `rejected`, `error`), HTTP status, duration. Never a token, an `Authorization` header, a query string or a body. Values are escaped (`Encode.forJava`, as the backend).
- All logs are JSON on stdout in the structured format of Spring Boot (ECS by default), with the fields of ADR 034. The core writes the access log entries itself with the encoder of Spring Boot and checks each write (`checkError`), not through the Logback appenders (Decision log, 2026-11-10).
- A write (Operation `write`) gets two entries: `started` before the module code and the result after it. When the `started` entry cannot be written, the write gets 503 and the module code does not run. A POST route declared as a read gets one entry like any read and no 503 (AC-20). Limit: when stdout blocks, the write waits.

**7. Helm values** (`civitas-core-deployment`, SG-2). New, backward compatible: the component is off.

- `service-gateway.service-gateway.enabled: false`.
- Values: disabled modules, body limit, maximum page size, resources, replicas.
- Per module: `modules.<name>.*`. The chart turns them into the settings of contract 9 (environment `GATEWAY_MODULES_<NAME>_…`). A module that needs a secret gets one Secret of its own (`secrets.yaml`; a database role from `databases.yaml`, read-only where the module only reads), mounted only as the environment of its own settings. One network policy per module at the target (for example CNPG accepts the gateway pod), rendered only when the module is in the image and not off. CORS origins: `modules.<name>.cors.allowedOrigins`, empty by default.
- Routes per module: `modules.<name>.routes` gives the APISIX routes of the module on `api.<domain>/v1/<name>/…` with its access mode; the chart gives them a priority above the FROST route `/v1/*` (FROST has no priority, so 0) (AC-24).
- Secure default for each value as in section 7.

**8. APISIX** (SG-2). Changed and backward compatible.

- The configuration chart gets an optional health check block per route entry: active check, path, interval, healthy and unhealthy thresholds. Entries without the block stay as today.
- The service gateway gets one internal route `service-gateway-upstream-check`: the host `service-gateway.internal` (no DNS entry, no certificate), the URI `/upstream-check`, and the plugin `request-id`. The gateway answers 404 on this path, because no module declares it. The route only gives APISIX an upstream on which it can run the health check on `/health`.
- After it creates this route, the configuration Job sends one request through the route, so that APISIX starts the check (APISIX starts a check only with the first request on the upstream).
- Plugin configuration for the routes of later modules, in `apisix-plugins.yaml`: the same plugins as the plugin configuration of the platform routes today (`dev-environment/apisix/apisix_conf/apisix.yaml`, `plugin_configs` id 1), for every access mode:
  - `serverless-pre-function` in the phase `rewrite`: removes `X-Userinfo`, `X-Access-Token`, `X-Id-Token`, `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids` that come from outside (it runs before `openid-connect`);
  - `openid-connect` with `unauth_action: pass`, `bearer_only: false`, the token from the `Authorization` header, `set_userinfo_header`: a sent token is checked (invalid gives 401), a request without a token passes as anonymous;
  - `opa` (policy `civitas/authz/decision`, a backend id per module, `send_headers_upstream` for `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids`): allow or deny for the caller or `anonymous` (401 without a caller, 403 with one), and the scope headers;
  - `request-id`; when documentation#199 is accepted, its plugin for facts from the body on the routes that need them.
  - The internal route `service-gateway-upstream-check` uses a set without `openid-connect` and `opa` (`proxy-rewrite` that removes the headers, `request-id`), because it reaches no module.
  - The permission map entry of an `optional` route must allow every authenticated caller and `anonymous`: the result filter decides what the caller sees, and a caller with a token must not see less than an anonymous one.
- Each module route needs an entry in the permission map `authz/rego/data/backends/<backend id>/data.json`. Without it, OPA denies the route (`unknown_endpoint`). The entries come with each module.

**9. Settings of a module** (configuration → module). New, internal to the build.
- The settings of a module are the values under `gateway.modules.<name>.*` (relaxed binding: environment `GATEWAY_MODULES_<NAME>_…`). The name `disabled` is reserved for the switch.
- The core checks at start that every `<name>` under `gateway.modules` is a module in the image; an unknown name stops the start and names it (AC-21), as for the switch.
- The core gives each module only its own settings (a settings object of the module), and reads `cors.allowed-origins` of the module for the routes that allow CORS. Empty: CORS stays off on these routes.
- Limit: all modules run in one JVM. The separation of the settings is a rule of the contract and of the review, not a security boundary: module code can technically read the whole Spring environment. A module that needs a hard boundary needs its own service.

**10. Error renderer** (module → core). New, internal to the build.
- A route can name an error renderer; without one the format is RFC 9457 (`application/problem+json`, contract 4).
- The core gives the renderer only the status, the error code of the core (for example `unauthenticated`, `content-too-large`), a generic text and the correlation id; never the message of an exception or input of the request. The renderer gives the content type and the body (for example `ows:ExceptionReport` with an OGC exception code that the module maps from the code of the core).
- The core uses the renderer for the errors of the core, of Spring MVC and of the container (the error valve of Tomcat finds the route from the path; it gets the route table as a bean, not by class name). When the renderer throws or gives nothing, the answer is RFC 9457 (AC-23).

### Data and migration

The gateway stores nothing. It has no database, no files and no state between requests. The upgrade adds a component that is off. No migration and no data to keep. The access log goes to stdout; the Operator keeps it (L-3, ADR 034).

### Flow

```mermaid
sequenceDiagram
    autonumber
    participant C as Caller
    participant A as APISIX
    participant G as Service gateway (core)
    participant K as Keycloak
    participant O as OPA
    participant M as Module

    C->>A: request on api.<domain>/v1/<module>/... (later modules)
    A->>A: remove X-Userinfo and scope headers from outside
    alt token sent
        A->>K: check token (openid-connect, 401 if invalid)
        A->>O: civitas/authz/decision (route, method, caller)
        O-->>A: allow + X-Allowed-Scope-Ids / -Pool-Ids, or deny (403)
        A->>G: forward with X-Request-Id, X-Userinfo and scope headers
    else no token
        A->>O: civitas/authz/decision (route, method, anonymous)
        O-->>A: allow (scope headers or none), or deny (401)
        A->>G: forward with X-Request-Id and the scope headers of OPA
    end
    G->>G: route table: 404 unknown, 405 method, 413 size, 401 token in URL
    alt route is authenticated
        G->>G: caller from X-Userinfo (401 if missing)
    else route is optional
        G->>G: caller from X-Userinfo, or anonymous
    end
    G->>M: call module code
    opt module filters its result
        M->>G: allowed scopes
        G-->>M: scopes from the headers (403 if missing or invalid)
    end
    M-->>G: filtered result
    G->>G: access log entry (ok / unauthenticated / error)
    G-->>A: answer or RFC 9457 problem
    A-->>C: answer

    Note over A,G: Internal only: APISIX health check and kubelet<br/>GET /health on the gateway, no public route
```

Request without a token (contract 8): one plugin configuration for every module route.

```mermaid
flowchart LR
    C[Caller] --> R[APISIX: remove X-Userinfo<br/>and scope headers]
    R --> T{token sent?}
    T -- yes --> V[openid-connect:<br/>check token]
    V -- invalid --> E[401]
    V -- valid --> O[opa: caller]
    T -- no --> O2[opa: anonymous]
    O -- allow + scopes --> G[Service gateway:<br/>caller from X-Userinfo]
    O2 -- allow, scopes or none --> G2[Service gateway:<br/>caller anonymous,<br/>access mode decides]
    O2 -- deny --> E2[401]
```

### Architecture check

| ADR or principle | How the design follows it |
|---|---|
| ADR 009 Spring Boot | Same framework and version as the portal backend (Spring Boot 4.1.2, Java 25). |
| ADR 014 APISIX | All external access goes through APISIX. The gateway has no Ingress. |
| ADR 023 OPA as PDP, APISIX as PEP | APISIX keeps the authentication (`openid-connect`), the check of the call (`opa`) and gives the allowed scopes in headers, as for the portal backend. No deviation (changed on 2026-11-11; the earlier direct list query and documentation#203 are gone). Limit: the size of the scope header with very many scopes, accepted (Decision log, 2026-11-11). |
| ADR 023, access mode `optional` | One plugin configuration as for the platform routes today: a request with a token is checked by APISIX as on every route; a request without a token is checked by `opa` as `anonymous`. OPA decides per route; which entries of a list are open is a fact of each entry that the module applies, as OPA cannot check each entry. |
| ADR 024 Linkerd | The gateway uses no mesh API. Traffic from APISIX is mTLS when the mesh is on. The Linkerd variant of the network policies opens the proxy ports, as for the portal backend. |
| ADR 034 Logging | JSON on stdout, correlation id, no secrets, consistent levels. |
| ADR 035 Interface standards | REST, JSON, RFC 9457 by default. Each module uses the standard of its domain (for example DCAT-AP, CSW); the error renderer per route (contract 10) lets the CSW answer errors in the OGC format without a second error path. |
| ADR 040 Data and management APIs | Later module routes on `api.<domain>`, data plane. The prefix `/v1/<module>/` is not the form `/v1/datasets/{uuid}/{api}` of ADR 040, because a module like a catalog feed is not about one Dataset. Recorded in the Decision log of 2026-11-09;  |
| ADR 044 Rules in the backend | Not affected. The gateway puts no business rules into Java; OPA decides. Facts from the body go to OPA through APISIX (documentation#199). |
| Principle 3, modular design | The core is minimal; each function is a module, it can be switched off, and a module cannot reach another module. |
| Principle 6, cloud native | Stateless, so it scales horizontally. Probes, a container image, Helm. |
| Principle 7, standard before custom | Authentication with the APISIX plugin `openid-connect`; Actuator and the structured logging of Spring Boot. Own code only for the route table, the caller from `X-Userinfo`, the scopes from the headers and the access log. No new library in the runtime. |
| Principle 9, consistency | Same stack, same image base and same CI chain as the portal backend. |
| Secure Development Guide, "Dependencies" | One new runtime dependency: `micrometer-registry-prometheus` (Q-12), maintained by the Micrometer project, version from the Spring Boot BOM, no own transitive dependencies of weight. The configuration chart gets an optional route condition instead of a new plugin. |
| Principle 11 and the Security Architecture Principles | See the threat check. |

### Threat check

| Entry point or data flow | Who can reach it | What an attacker gains | Control | TR-03187 |
|---|---|---|---|---|
| Module routes (from the first module on) | Anyone on the internet, through APISIX | Data of a module without permission | Token check and route check in APISIX (`openid-connect`, `opa`; no permission map entry is deny); in the gateway 401 without a caller, result filter with the scopes from OPA outside the user filter, 403 without a valid scope header | AR-8, AR-14, W-1, W-2, AUT-1 |
| `X-Userinfo`, `X-Allowed-Scope-Ids`, `X-Allowed-Pool-Ids` | Anyone who sends the headers to APISIX; any pod that reaches the gateway | The identity of another user; the scopes of another user (`*`) | APISIX sets the headers after the token check and the OPA decision, or removes them (`serverless-pre-function`, `proxy-rewrite`); only APISIX reaches the gateway (network policy, Linkerd identity); OPA reads Groups and Assignments from the authz repository, not from the header | AR-16, AR-8, DH-3 |
| Same | Same | Denial of service | Body limit, maximum page size, timeouts; rate limits stay in APISIX | W-13, W-20 |
| Same | Same | Token theft through logs or URL | Token in the URL is rejected; no token, header or body in the log | L-4, W-21 |
| Same | Same | Code execution through input | Only declared types, no polymorphic deserialization, hardened XML parser | W-10, W-12, W-15 |
| Same | Browser of a third party | Requests with the session of a user | CORS off; only per route with a list of origins. Bearer token, no cookie | W-4 |
| Routes with the access mode `optional` | Anyone on the internet, through APISIX | Access as another user with a forged `X-Userinfo`; anonymous access with an invalid token | APISIX removes `X-Userinfo` and the scope headers before `openid-connect`; a sent token is always checked, so an invalid token gives 401; a malformed `X-Userinfo` gives 401 in the core; OPA must allow the route for `anonymous`; an anonymous caller gets the scopes that OPA gives `anonymous` (usually none) and only the open entries of the module | AR-8, AR-14, W-1 |
| POST routes declared as a read | Anyone who may call the route | A write without an audit entry, when a module declares a write as a read | The declaration is part of the module code and of its review; the core gives such a route no audit of writes by design (AC-20). The body limit applies | L-1, L-2 |
| Error renderer of a route | Anyone who causes an error | Details of the error or reflected input in the error body | The core gives the renderer only status, code of the core, generic text and correlation id; a failing renderer falls back to RFC 9457 | W-18, W-19 |
| Settings and Secret of a module | Module code in the same JVM | Values or secrets of another module | One Secret per module, mounted only as the environment of its settings; the core gives a module only its own settings. Not a security boundary inside one JVM (contract 9); separation by review | CT-5, DH-2 |
| Route of a module and the FROST route `/v1/*` on `api.<domain>` | Anyone on the internet | A module request answered by FROST (other data, other access check) | The routes of the gateway have a higher priority than the FROST route (AC-24) | AR-16 |
| Internal route `service-gateway-upstream-check` | Anyone who sets the host header `service-gateway.internal` | Nothing: the gateway answers 404 | No module declares the path; the reserved paths are outside `/v1/` | AR-16 |
| `GET /health` | APISIX and the kubelet (network policy) | Status of dependencies | No public route; no versions, addresses or error texts in the answer | W-18, W-19, AR-16 |
| Management port (probes, metrics) | The kubelet; Prometheus only when the Operator opens it | Internal metrics | Separate port, not in the APISIX upstream, network policy | AR-16, DH-3 |
| Module contract (plugin mechanism) | Developers at build time | Code in the image | Modules only from the build profile, no load at runtime, test module in no image, normal code review | AR-3, CT-1 |

### Test approach

| AC | Level | How |
|---|---|---|
| AC-1 | Integration | Start test of the application with the profile `health`: the start log lists `health`; a path of a module that is not in the image gives 404. A build test without a module profile fails. |
| AC-2 | Integration | Start with `GATEWAY_MODULES_DISABLED=health`: `/health` gives 404, the start log says "off". An unknown name stops the start (edge case). |
| AC-3 | E2E (SG-2) | Proven with AC-15: a request on `api.<domain>/health` through APISIX gives 404, and the access log of the gateway has no entry. |
| AC-4 | Integration | Answer with the status of each dependency; 200 for `UP`. A required test dependency that is down gives 503. |
| ~~AC-5~~ | — | Removed on 2026-11-11. |
| AC-6 | Integration | `authenticated` route without or with a malformed `X-Userinfo` gives 401; `access_token` in the URL gives 401; the access log has no token. The token check of APISIX is out of scope (section 3). |
| AC-7 | Integration | Route of the test module that reads the scopes: no `X-Allowed-Scope-Ids` gives 403, no data, an entry `rejected` with correlation id; a value that is not a UUID in either header gives 403. |
| AC-8 | Integration | Body above the default limit: 413 as RFC 9457, no stack trace. |
| AC-9 | Integration | POST, PUT, PATCH, DELETE on `/health`: 405; a counter in the module shows that its code was not called. |
| AC-10 | Integration | POST route of the test module with a caller: two entries (`started`, result) with Operation `write` and without the body; stdout that fails gives 503 and no module call; an anonymous write on an `optional` write route has the two entries with `anonymous`; body above the route limit gives 413 and no module call. Allowed and blocked test. |
| AC-11 | Integration | Undeclared route: no `X-Userinfo` gives 401 and no module call; with `X-Userinfo` the module gets the caller. Optional route without `X-Userinfo` gives 200 with `anonymous`; with `X-Userinfo` the module gets the caller (C11-1). |
| AC-12 | Integration | Three requests (scopes read, scope header missing, missing caller) and a rejected method and origin: one entry each with the fields; a check that no entry contains a token, the `Authorization` header or a body. |
| AC-13 | Integration | The origin comes from the settings of the test module: preflight from the allowed origin, from another origin, and on another route. |
| AC-14 | E2E (deployment) | `helmfile template` without changed values: no gateway resources, no APISIX entry for the gateway. |
| AC-15 | E2E (deployment) | Deployment with the gateway on: the APISIX admin API shows the internal route with the active check on `/health`; the check runs (APISIX status of the upstream is healthy; it becomes unhealthy when the gateway answers 503). A request on `/health` through APISIX from outside gives 404. A pod outside the allowed ones cannot connect to the gateway. |
| AC-16 | E2E (deployment and dev environment) | The APISIX admin API shows the plugin configuration that removes `X-Userinfo` and the scope headers. In the API test stack of the dev environment, the same plugin configuration in front of an echo service returns a request with forged headers without them or with the values of OPA. |
| AC-17 | Integration | Requests with the scope headers as APISIX sets them: scopes of `A` and `C` give only `A` and `C`; an empty header gives an empty result and 200; `*` gives all; the pool of `B` gives `B`; a user filter for `B` does not show `B`. Allowed and blocked test of the result filter. The tests of the Rego that sets the headers come with the first module. |
| AC-18 | Integration | `optional` route of the test module: with `X-Userinfo` the module gets the caller; without it `anonymous`; a malformed one gives 401 and no module call. The anonymous caller gets only the entries of the scopes in the header (`A`, not `B`); without a scope header it gets empty scopes (200, no entry). Allowed and blocked test. |
| AC-19 | E2E (dev environment and deployment) | The API test stack of the dev environment (APISIX, Keycloak, OPA) puts the plugin configuration of the gateway in front of an echo service: valid token gives `X-Userinfo` of the caller and the scope headers of OPA; no token gives no `X-Userinfo` when OPA allows `anonymous`, and 401 when it does not; invalid or expired token gives 401 and the echo service gets no request; forged `X-Userinfo` and scope headers are removed. The deployment check shows the plugin configuration on the module routes in the APISIX admin API. |
| AC-20 | Integration | POST route of the test module declared as a read: Operation `read` in the access log, no `started` entry, no 503 when stdout fails; body above the limit gives 413. |
| AC-21 | Integration | Start test with settings of the test module (a value and a CORS origin): the module gets its value; the origin works on its CORS route; settings for a module that is not in the image stop the start; a required dependency of the test module that is down makes the readiness not ready. |
| AC-22 | E2E (deployment) and integration | `helmfile template` with values of two test modules, one of them off: the gateway gets the settings, the secret reference and the network policy at the target only for the module that is on (changed on 2026-11-19 with AC-22). Integration (SG-1, AC-21): the settings object of a module has only its own values. All modules run in one JVM, so this is a rule of the contract, not a security boundary (contract 9). |
| AC-23 | Integration | Route of the test module with its own renderer: 401, 403 (scope header missing), 405, 413 and a container error (header above the limit) come in the format of the renderer with the status of the core and without details; other routes stay RFC 9457; a renderer that throws gives RFC 9457. |
| AC-24 | E2E (dev environment and deployment) | API test stack: a route `/v1/*` without priority to an echo service "FROST" and a module route `/v1/<module>/*` with the priority of the chart to an echo service "gateway": the module path reaches "gateway", another `/v1/` path reaches "FROST". `helmfile template`: the module routes have a priority above the FROST route. |
| Edge cases | Unit and integration | Same prefix twice, reserved path, XML with an external entity or a DTD (400), scope header missing or invalid (403), write on a read-only route. |

The test module is the only place with allowed and blocked tests of the result filter in SG-1 (AC-17). The route check in APISIX gets its allowed and blocked tests with the first module route. The module `health` has no Permission; its protection is the network policy (AC-15).

### Merge plan

Both work items merge into the feature branch `feat/service-gateway` of their repository, also the code, not into `develop`. The merge of the feature branches into `develop` is a later, separate decision; it waits for SG-2.

| Order | Work item | Target branch | Changes | Contract for the next work items | State of the target branch after the merge |
|---|---|---|---|---|---|
| 1 | civitas-core-platform#2649 (SG-1) | `feat/service-gateway` in `civitas-core-platform` | `service-gateway/` (api, core, health, test module, application; with the access mode `optional`, POST as a read, settings per module, error renderer, Prometheus), CI jobs, dev environment (also the API test routes of AC-19 and AC-24), this spec | The module contract, the allowed scopes from the headers, `X-Userinfo` as the caller, the health endpoint, the image `service-gateway` | The CI builds, scans and publishes the image with the tag of the branch. The gateway runs in docker compose. |
| 2 | civitas-core-deployment#413 (SG-2) | `feat/service-gateway` in `civitas-core-deployment` | `components/service-gateway/` (with values, Secret and network policy per module, route template with priority), `global.yaml`, the APISIX configuration chart (health check block), the plugin configuration of the module routes (as the platform routes) | The Helm component, the plugin configuration and the upstream for the routes of later modules | The gateway is off. When it is switched on, it runs with `health`, and APISIX checks it. No public route. |

`develop` does not change through this feature. The metadata work gets the core by a merge of `feat/service-gateway` into `feat/metadata-integration` (Decision log, 2026-11-09).

## 12. Implementation notes

_Written by `/implement`, one sub-section for each work item:_ _`### <project>#<iid>`_

### civitas-core-platform#2649

> AI:AMBER. Implemented on 2026-11-10 on the branch `feat/2649-service-gateway-core` (from `feat/service-gateway`). The MR goes to `feat/service-gateway`. The refinement of 2026-11-10 (AC-18, AC-20, AC-21, AC-23, changed AC-13, Prometheus) is built; see "Refinement for metadata" below.

**What was built**

- `service-gateway/`: an own Maven build (Spring Boot 4.1.2, Java 25), version `0.1.0`, with the modules `service-gateway-api`, `-core`, `-module-health`, `-module-test` and `-application`. [service-gateway/README.md](../service-gateway/README.md) documents the module contract (user story 3).
- api: `ModuleDescriptor`, `RouteDescriptor` (secure defaults: caller required, core body limit, no CORS), `RequestContext`, `OpaListQuery`, `DependencyCheck`, `GatewayStatus`, `PageLimits`, `SecureXml`. Plain Java, no framework dependency.
- core: `ModuleRegistry` and `RouteTable` validate the modules and the controller mappings at start; `GatewayFilter` enforces in this order: correlation id, token in the URL (401), unknown path or switched-off module (404), CORS, method (405), caller from `X-Userinfo` (401), body size (413, also for a body without `Content-Length`), access log of a write (503); `OpaClient` is the list query (fail closed); `GatewayExceptionHandler` gives RFC 9457 problems; `AccessLog` writes the entries under `civitas.access`.
- module `health`: `GET /health`. module `test`: the routes of section 3; it is not an auto-configuration, so a test imports it.
- application: build profile `health` (default); the Maven Enforcer stops a build without a module profile, and the module poms ban a dependency on the core or another module. `application.yaml` with the secure defaults; probes and metrics on port 8081.
- `service-gateway/Dockerfile` (same pinned base as `config-adapter`, user 1001, no curl, no `HEALTHCHECK`); `.gitlab/ci/service-gateway.yml` (dependency graph, build with a check that the test module is not in the jar, `mvn verify` with Testcontainers in `.dind`, image, Trivy scan, deploy), registered in `.gitlab-ci.yml`, `maven.yml` and the `setup-version` loop; service `service-gateway` in `dev-environment/apps/docker-compose.yml`, always started by `start-portal-dev.sh` (host ports 8093 and 8096), rebuilt by `update-portal-dev.sh -g`.

**Tests** — 102 tests, all green on 2026-11-10 after the fixes, the refinement and the refactoring below: 97 without Docker (`mvn verify -DskipITs`), and `OpaContainerIT` (5) against a real OPA 1.22.0.

| AC | Test |
|---|---|
| AC-1 | `GatewayStartTest` (start log, 404 for the test module); the CI job `build-service-gateway` checks that the jar has no test module; a build with `-P!health` fails |
| AC-2 | `GatewayStartTest` |
| AC-3 | not tested in SG-1, see deviations |
| AC-4 | `OpaContainerIT`, `GatewayRoutesTest` |
| AC-5, AC-6, AC-7, AC-8, AC-9, AC-10, AC-11, AC-12, AC-13 | `GatewayRoutesTest` |
| AC-17 | `OpaContainerIT` (allowed and blocked, real Rego), `GatewayRoutesTest` (stub) |
| Edge cases | `ModuleRegistryTest`, `RouteTableTest`, `GatewayStartTest` (no module, same prefix, unknown name, reserved path, controller outside a module), `SecureXmlTest` and `GatewayRoutesTest` (XML with a DTD gives 400), `GatewayRoutesTest` (access log cannot be written gives 503, OPA slow, write on a read-only route) |

Smoke test of the jar: `/health` UP with OPA, `TRACE` 405, liveness and readiness UP, no `Server` header, no actuator on port 8080, `/actuator/env` 404. (State of the first build; since Q-12 `/actuator/prometheus` answers 200, and `/actuator/metrics` gives 404 since round 4.)

**Deviations from the design**

- **OPA in the tests.** The sandbox has no usable Docker daemon (no network namespaces), so `OpaContainerIT` ran locally against the OPA binary 1.22.0 (`IT_OPA_URL`); in CI it starts an OPA container. AC-5 and AC-7 use an OPA stub (`OpaStub`, JDK HTTP server) instead of a container, because they need a slow or failing OPA. No behaviour change.
- **AC-3 not tested in SG-1.** SG-1 has no APISIX route to the gateway, so the API test stack has nothing to call. AC-15 of SG-2 checks the same ("the health endpoint is not reachable through APISIX from outside"). Proposal: prove AC-3 with the E2E test of SG-2.
- ~~**Metrics endpoint `metrics`, not `prometheus`.**~~ Resolved with Q-12: `micrometer-registry-prometheus` is in the image, `prometheus` on the management port.
- **OPA path of a module with `-` in its name:** `civitas/gateway/<name with _>/<rule>`, because a Rego package segment cannot contain `-`.
- **Correlation id in the access log** only through the MDC. As a key-value pair as well, the structured writer of Logback dropped the whole entry without an error (duplicate key). Found by AC-10/AC-12.
- **Framework errors** (for example 404 of Spring) get the type `urn:civitas:error:http-<status>`; the core's own errors have named codes (`unauthenticated`, `token-in-url`, `not-found`, `method-not-allowed`, `content-too-large`, `audit-unavailable`, `opa-unavailable`, `xml-rejected`, `cors-not-allowed`, `internal-error`).
- **Defaults** that section 11 did not give a number: maximum page size 500; header size 32 KB, as the portal backend (room for `X-Userinfo`).

**Notes for SG-2**

- Resource footprint, measured locally (arm64, JDK 25, `-Xmx256m`, 200 requests): 286 MB RSS, start 1.1 s. Section 8 estimated 150–250 MB. Proposal: request 256Mi, limit 384Mi.
- The image needs a writable `/tmp` (Tomcat) when `readOnlyRootFilesystem` is on: an `emptyDir`.
- Ports: 8080 (APISIX, `/health`), 8081 (probes `/actuator/health/liveness` and `/readiness`, metrics). Environment: `GATEWAY_OPA_URL` (required), `GATEWAY_MODULES_DISABLED`, `GATEWAY_OPA_TIMEOUT`, `GATEWAY_LIMITS_BODY_SIZE`, `GATEWAY_LIMITS_MAX_PAGE_SIZE`.
- CI runs on merge requests and protected branches only, so a push to `feat/service-gateway` alone builds no image. SG-2 uses the image of the MR pipeline of SG-1 (tag `$REVISION`).

**Fixes after the first verification (2026-11-10)**

Two independent checks (section 13) found the gaps below. The developer chose variant (a) for the audit: the audit entry is written before the module code.

| Finding (section 13) | Fix | Test |
|---|---|---|
| V-1 audit entry lost when the log output fails | A write gets two entries: `result: started` before the module code, and the result after it; when the `started` entry cannot be written, the write gets 503 `audit-unavailable` without a module call. (The first fix listened to Logback status messages; round 2 showed gaps, see A-1 below.) | `GatewayRoutesTest#writeRoute_whenAppenderFailsOnTheAuditEntry_…`, `…_whenAccessLogCannotBeWritten_…`, `…_whenWithinLimit_shouldWriteOneAuditEntryWithoutBody` (2 entries) |
| V-2 OPA 3xx counted as an answer | `OpaClient` accepts only 2xx, for the list query and for `/health`. | `GatewayRoutesTest#listQuery_whenOpaAnswersWithRedirect_…` |
| V-3 XML parser message with body text in the log | The log names only line and column of the parse error. | `GatewayRoutesTest#xmlRoute_whenMalformed_shouldNotLogBodyText` |
| V-4 form body lost | The buffered request gives the parameters of a form POST (`application/x-www-form-urlencoded`). | `GatewayRoutesTest#writeRoute_whenFormBody_…`; new route `/v1/test/form` in the test module |
| V-5 GET body without limit | The body limit applies to every request with a body (`Content-Length` > 0 or `Transfer-Encoding`). | `GatewayRoutesTest#readRoute_whenBodyAboveDefaultLimit_shouldAnswer413` |
| V-6 encoded `access_token` name | The query parameter names are decoded before the check. | `GatewayRoutesTest#anyRoute_whenTokenInUrl_…` (`access%5Ftoken`, `%61ccess_token`) |
| V-7 errors not in RFC 9457 | `ProblemErrorReportValve` replaces the Tomcat error valve; the error page of Spring Boot is off (`ErrorMvcAutoConfiguration` excluded). A rejected CORS request gets the problem `cors-not-allowed`. Framework errors get a generic `detail`, so an input value is not repeated. A method in lower case gets 405 from the core. | `GatewayRoutesTest#anyRoute_whenContainerRejectsTheRequest_…`, `#cors_whenRequestFromOtherOrigin_…`; jar smoke test: TRACE, `%2F`, `%00`, 40 KB header, `get` |
| V-8 gaps in the access log | 405, CORS 403 and preflight requests on a route with a caller get an entry (`result: rejected` or `ok`), with the caller when the request has a valid one. A failed list query names its rule; the WARN entry names the kind of failure (exception class, HTTP status), not the answer. | `GatewayRoutesTest#accessLog_whenMethodOrOriginRejected_…`, `#listQuery_whenOpaAnswersWithRedirect_…` |
| V-9 no test for `DOWN` | Unit test of `DefaultGatewayStatus`: a required dependency down gives `DOWN` and not ready; a check that throws counts as down. | `DefaultGatewayStatusTest` |

Deviations and limits of these fixes:

- **The result entry after the module code** has no protection of its own: when the output fails after the `started` entry, the module code has already run. The `started` entry is the proof of the write; the result entry adds the status.
- **`TRACE` keeps the `Allow` header of Tomcat** (all methods but `TRACE`), because Tomcat rejects `TRACE` before the core. The body is an RFC 9457 problem.
- **`GATEWAY_OPA_URL` must point to OPA directly.** A proxy that redirects (for example from http to https) now gives 503, not an answer.
- A multipart body (`multipart/form-data`) still does not reach a module: the core reads the body before the container parses the parts. No module of SG-1 needs it. Proposal: a module that needs it brings the support.

- **Anonymous write** (decision of 2026-11-10): a write on a route with anonymous access gets the same two audit entries with the caller `anonymous`, and 503 when the `started` entry cannot be written. Tests: `GatewayRoutesTest#anonymousWrite_…` (two entries; 503 without module call); new route `POST /v1/test/public/new` in the test module.

**Fixes after the second verification (2026-11-10)**

| Finding (section 13) | Fix | Test |
|---|---|---|
| A-1 write without audit entry | `AccessLog` no longer writes through the Logback appenders. It encodes each entry with `StructuredLogEncoder` of Spring Boot (same ECS JSON, same `log.logger` `civitas.access`), writes it to `System.out` under a lock, flushes and checks `checkError()`. An error of stdout gives 503 for the write and stays until a restart (one line to stderr). Logback appenders have no effect on the audit. | `GatewayRoutesTest#writeRoute_whenAccessLogCannotBeWritten_…` and `#anonymousWrite_whenAccessLogCannotBeWritten_…` (stdout that fails), `#writeRoute_whenALogbackAppenderFails_shouldStillWriteAndAudit` |
| A-3 form parser without limit; bad escape gives 500 | The core parses a form POST in the filter: more than 1000 parameters (as `maxParameterCount` of Tomcat; counted before parsing) or a bad escape give 400 `invalid-form` without a module call. More query parameters than Tomcat allows give 400 `invalid-parameters`. | `#writeRoute_whenFormInvalid_shouldAnswer400WithoutModuleCall` (`%GG`, `%`, `%zz`, 1001 parameters) |
| A-4 result entry `ok 200` when an `Error` escapes the module | The result entry says `error` and 500 when the module code ends with an exception. | `#writeRoute_whenModuleCodeThrowsAnError_shouldAuditStatus500`; new route `POST /v1/test/fail` in the test module |
| A-5 framework errors without type and correlation id (missing parameter, 406, 415) | `GatewayExceptionHandler` also sets the type, the generic `detail` and the correlation id when the framework has not made the body yet. | `#writeRoute_whenParameterMissing_shouldAnswer400AsProblemOfTheCore` |
| A-6 "one entry" | Test renamed (`…_shouldWriteTheAuditEntriesWithoutBody`), README says two entries. The AC-10 text is open for `/refine-spec`. | — |

Limits that stay (documented, not fixed):

- **Blocked stdout (A-2):** the write of the entry waits, and so does the request (a write, and also a request with a caller that gets an entry); the module code runs when stdout runs again. A container runtime reads stdout continuously, so this needs a broken log pipeline.
- **The entries no longer pass the Logback configuration:** an Operator cannot route `civitas.access` to another appender or switch it off with a log level. The format follows `logging.structured.format.console` (default `ecs`).
- **TRACE** gets no access log entry: Tomcat rejects it before the core. The answer is an RFC 9457 problem.
- **Port 8081** (probes, metrics; internal) keeps the error pages of the management server, for example Tomcat HTML for a header above the limit. No version is shown.

**Fixes after the third verification (2026-11-10)**

| Finding (section 13) | Fix | Test |
|---|---|---|
| R-1 forms of PUT, PATCH, DELETE without a limit (Spring's `FormContentFilter` parses them after the core) | The core checks every form body (POST, PUT, PATCH, DELETE) before Spring: more than 1000 values, a bad escape or an unknown charset give 400 `invalid-form`. For PUT, PATCH and DELETE, Spring still parses the checked form | `GatewayRoutesTest#putForm_whenInvalid_shouldAnswer400AndWhenValidReachTheModule`; new undeclared route `PUT /v1/test/form-put` |
| R-2 the limit counted query names, not values | The limit counts all values of the query and of the form together | `#postForm_whenQueryAndFormTogetherAboveTheLimit_shouldAnswer400` |
| R-3 parallel bodies fill the heap | Decision: a budget in the core for all bodies in memory at the same time, `gateway.limits.buffered-bodies`, default a quarter of the maximum heap. A request whose body does not fit gets 503 `busy`; requests without a body are not affected | `BodyBudgetTest`, `GatewayStartTest#bodyBudget_whenFull_shouldAnswer503AndKeepRequestsWithoutBody` |
| R-4 plain-text log format breaks the access log | Decision: the gateway does not start without a structured log format (`logging.structured.format.console`) or when the encoder cannot start | `GatewayStartTest#start_whenNoStructuredLogFormat_shouldFail`; jar smoke test |
| R-5 no restart after a stdout error | Decision: health indicator `accessLog` in the liveness group; down while stdout fails, so Kubernetes restarts the pod | `#liveness_whenStdoutFails_shouldBeDown` |
| R-6 an MDC key of a module removed the entry; one warning for all causes | The entry takes only the correlation id from the MDC; stderr names each cause once | `#accessLog_whenModuleSetsMdcKeysWithFieldNames_shouldStillWriteTheEntry`; new route `GET /v1/test/mdc` |
| R-7 request path as `instance` in errors | `instance` is the correlation id as a URN (`urn:civitas:request:<id>`) | `#writeRoute_whenParameterMissing_shouldAnswer400AsProblemOfTheCore` |
| R-8 unknown charset dropped the form | See R-1: 400 `invalid-form` | see R-1 |

Note: earlier local runs of the ITs with `-pl service-gateway-application` used an older core from the local Maven repository. The runs of the reviewers and this run use the full reactor (`mvn verify`).

**Refinement for metadata (2026-11-10)**

| AC | What was built | Test |
|---|---|---|
| AC-18 | `AccessMode.OPTIONAL`, `RouteDescriptor.Builder#optionalAccess()`. The core reads `X-Userinfo` on an optional route when it is there: a valid one gives the caller, a malformed one 401, a missing one `anonymous`. The list query for `anonymous` asks OPA with the caller id `anonymous` and no claims (unchanged code, now tested). Access log: a request with a caller on an optional route gets an entry; an anonymous request gets an entry only when its module asked OPA for a list (C4-6) | `GatewayRoutesTest#optionalRoute_shouldTakeTheCallerOrAnonymousAndFilterWithTheListOfOpa`; route `GET /v1/test/optional/items` |
| AC-20 | `RouteDescriptor.Builder#read()`: a POST with the Operation `read` (list query, access log); no `started` entry, no 503 when the access log fails; the body limit applies | `#postRead_shouldBeAReadWithoutAuditButWithTheBodyLimit`; route `POST /v1/test/search` |
| AC-21, AC-13 | `ModuleSettings` (core): every name under `gateway.modules` must be a module in the image (compared without `-`, because environment variables lose it), `disabled` is reserved (also as a module name); the CORS origins per module from `gateway.modules.<name>.cors.allowed-origins`. `RouteDescriptor.Builder#cors()` replaces `corsOrigins(...)`. The test module binds its own settings with `@ConfigurationProperties("gateway.modules.test")`; its required dependency `test-db` controls the readiness | `#moduleSettings_shouldReachTheModuleAndItsDependencyTheReadiness`, `#cors_shouldAllowOnlyTheDeclaredOriginOnTheDeclaredRoute` (origin from the settings), `GatewayStartTest#start_whenSettingsNameNoModule_shouldFailAndNameTheValue` |
| AC-23 | `ErrorRenderer` (api) per route. The core gives it status, code, generic text and correlation id; used by the filter (`Problems.write`), by the exception handler (Spring MVC errors) and by `ProblemErrorReportValve` (Tomcat errors; it gets the route from the filter or matches the path, and the route table as a bean). A renderer that throws or gives nothing falls back to RFC 9457 | `#renderedRoute_shouldAnswerErrorsInTheFormatOfItsRenderer` (401, 405, 413, 503, 40 KB header), `#brokenRenderer_shouldFallBackToRfc9457`; routes `/v1/test/rendered`, `/v1/test/rendered-broken` |
| Q-12 | `micrometer-registry-prometheus` (runtime, version 1.17.2 from the Spring Boot BOM) in the application; `prometheus` exposed on the management port | `#prometheus_shouldAnswerOnTheManagementPort`; jar smoke test |

Deviations from the design:

- **Settings of a module** are bound by the module itself with `@ConfigurationProperties` of its own prefix, not given as an object by the core. Same effect (contract 9: "a settings object of the module"), standard Spring Boot (principle 7), no new API. The core reads only the names and the CORS origins.
- **A Tomcat error with a known path** (for example a header above the limit) uses the renderer of the route; only an error before the path is parsed uses RFC 9457.
- `RouteDescriptor.corsOrigins(...)` is removed. All modules are released together, so the contract needs no backward compatibility.

Not built in SG-1, although the merge plan names it: the API test routes in the dev environment for AC-19 and AC-24 (pair of routes `optional` and priority against FROST in front of echo services). They need the APISIX stack with Docker, which this sandbox cannot run. Proposal: build them with SG-2, where AC-19 and AC-24 belong.

Open for `/refine-spec`:

- ~~AC-3~~ Moved to SG-2 on 2026-11-10.
- ~~The name `public` of the access mode~~ Decided on 2026-11-10: the names stay; the spec defines `public`.

**Refactoring (2026-11-10)**, by a Codex agent, no change of behaviour: `GatewayFilter` keeps the order of the checks; the buffered body with the form check is in `BufferedBodyRequest`, the caller per access mode in `CallerResolver`; `AccessLog` decides which request gets an entry and builds it; `RouteTable` separates the check of the declarations from the build of the routes; `OpaClient` separates the input from the HTTP call. Two small fixes after it: the error valve of Tomcat also sets `instance` (the correlation id as a URN), and the form limit does not count empty segments (`&&`). Tests: 85 without Docker, 5 ITs.

**Fixes after the fourth verification (2026-11-10)**

| Finding (section 13) | Fix | Test |
|---|---|---|
| X4-2 parallel bodies still fill the heap | Default body limit 64 KB (decision); a body with a known length is read into one array of that length (after round 5 also without the internal copy of `readNBytes(int)`) | `#anyRoute_whenBodyAtAndAboveTheDefaultLimitOf64Kb_shouldAcceptAndThenAnswer413` |
| X4-1 HEAD from an allowed CORS origin gave 403 | The CORS configuration of a route allows HEAD where it allows GET | `#cors_whenHeadFromAllowedOrigin_shouldBeAllowed` |
| C4-1 a write without a body took the full limit from the budget | Only a request with a body (`Content-Length` > 0 or `Transfer-Encoding`) reserves budget | `GatewayStartTest#bodyBudget_whenFull_shouldAnswer503AndKeepRequestsWithoutBody` (POST without length over a socket) |
| C4-2 a claim with the value null gave 500 | `CallerParser` drops claims with the value null; any error while it makes the caller gives 401 | `CallerParserTest#parse_whenAClaimIsNull_shouldDropTheClaimAndKeepTheCaller`, `#caller_whenAClaimIsNull_shouldStillBeTheCaller` |
| C4-3 a renderer that throws an `Error` gave an empty answer | The fallback to RFC 9457 also covers an `Error` (not a `VirtualMachineError`) | `#brokenRenderer_shouldFallBackToRfc9457`; route `/v1/test/rendered-error` |
| C4-4 spec: 404 of a module path | Spec text corrected (decision) | — |
| C4-5 Actuator `metrics` still exposed | Only `health` and `prometheus` on the management port, as contract 5 says | `#prometheus_shouldAnswerOnTheManagementPort` (`/actuator/metrics` 404) |
| C4-6 anonymous list queries without an entry | Decision: an anonymous request gets an entry when OPA decided its list | `#optionalRoute_shouldTakeTheCallerOrAnonymousAndFilterWithTheListOfOpa` |

**Fixes after the fifth verification (2026-11-10)**

| Finding (section 13) | Fix | Test |
|---|---|---|
| X5-1, C5-1 heap with very many parallel connections | Accepted risk (Decision log); notes for SG-2 below. The internal copy of `readNBytes(int)` is removed | — |
| C5-2 a renderer with an invalid content type changed 503 to 500 | The core checks the content type of the renderer; an invalid one falls back to RFC 9457 with the status of the core | `#renderer_whenContentTypeInvalid_shouldKeepTheStatusInRfc9457`; route `/v1/test/rendered-badtype` |
| C5-3 route declarations not checked at start; budget counter overflow | At start: only GET, HEAD and POST can be a read; a body limit must be larger than 0 and not above `gateway.limits.buffered-bodies`. The budget compares without an addition | `ModuleRegistryTest#of_whenADeleteIsDeclaredAsARead_shouldFail`, `#of_whenABodyLimitIsNotPositive_shouldFail`, `GatewayStartTest#start_whenARouteLimitIsAboveTheBudget_shouldFail`, `BodyBudgetTest#reserve_whenValueIsHuge_shouldNotOverflow` |
| C5-4 spec text out of date | Corrected (smoke test, "without a second copy") | — |

The budget test now holds the budget with an open chunked request (64 KB budget), because a budget below a route limit stops the start.

Notes for SG-2 from the accepted risk: run at least two replicas (or an HPA) when the gateway is on; give the gateway routes a limit of parallel connections in APISIX (`limit-conn`); keep `-XX:+ExitOnOutOfMemoryError` in `JDK_JAVA_OPTIONS` (the image sets it), so that a pod whose heap is full stops and is restarted.

**Fixes after the sixth verification (2026-11-10)**

Only the findings above Low were fixed (decision of the developer: when a round brings only Low findings, the loop stops and they stay open).

| Finding (section 13) | Fix | Test |
|---|---|---|
| C6-2 a charset (for example IBM037) got around the form limit | The core counts the pairs in the text of the charset of the request, not the byte `0x26` | `#putForm_whenCharsetEncodesTheAmpersandOtherwise_shouldStillCountThePairs` |
| C6-3 liveness stayed UP after an `OutOfMemoryError` | `-XX:+ExitOnOutOfMemoryError` in the `JDK_JAVA_OPTIONS` of the image and of the dev environment: the process stops, Kubernetes restarts the pod. Decision log of X5-1 corrected | JVM flag checked; no automated test (an OOM in a test would stop the test JVM) |

Open Low findings (section 13): X6-1, C6-1, C6-4, C6-5, C6-6, C6-7 (and C7-2 from round 7). Proposal: one follow-up work item "service gateway: start checks and edge cases".

**Fixes after the seventh verification (2026-11-10)**

| Finding (section 13) | Fix | Test |
|---|---|---|
| C7-1 the core applied the rules of one route to the handler of another (mapping conditions) | `RouteMatchInterceptor` compares the pattern that Spring MVC chose with the route of the core before the handler runs; another pattern gives 404 `not-found`, no module call, a WARN entry | `#mappingCondition_whenSpringFallsBackToAnotherHandler_shouldAnswer404WithoutModuleCall`; routes `/v1/test/cond/open` (public, `params = "format"`) and `/v1/test/cond/{id}` (caller) |

Open Low findings after round 7 (section 13): X6-1, C6-1, C6-4, C6-5, C6-6, C6-7, C7-2 (see round 8 for the full list).

Note for SG-2 (from round 7): a Helm value that sets `JDK_JAVA_OPTIONS` replaces the flags of the image; keep `-XX:+ExitOnOutOfMemoryError` in it. The image does not read `JAVA_OPTS`.

**Fixes after the eighth verification (2026-11-10)**

| Finding (section 13) | Fix | Test |
|---|---|---|
| C8-3 async module handlers broke the audit, the correlation id and the budget | Contract rule "no async handlers"; `RouteTableHolder` stops the start for an async return type (also inside `ResponseEntity`) | `GatewayStartTest#start_whenAModuleHandlerIsAsync_shouldFail`; probe module `AsyncProbeConfiguration` in a package outside the component scan |

Open Low findings after round 8 (section 13): X6-1, C6-1, C6-4, C6-5, C6-6, C6-7, C7-2, C8-1, C8-2, C8-4 (after round 10 also C10-1, C10-2).

**Fixes after the ninth verification (2026-11-10)**

| Finding (section 13) | Fix | Test |
|---|---|---|
| X9-1 / C9-1 the start check missed async handlers whose declared type is not async | `SynchronousRequest`: the request that the module code gets refuses async processing (`isAsyncSupported` false, `startAsync` throws). Spring MVC answers synchronously with 500 (RFC 9457, correlation id), the audit is right, and the code that would run later does not run | `GatewayStartTest#asyncAtRunTime_shouldAnswer500WithoutRunningTheLateModuleCode`; probe module `AsyncRuntimeProbeConfiguration` (return type `Object`, `startAsync()`) |

**Follow-up**

- API test routes for AC-19 and AC-24 in the dev environment, with SG-2 (see above).
- The first MR pipeline checks the CI file with its includes; locally only the YAML syntax was checked.

#### Change of 2026-11-11: allowed scopes from headers (security team)

> AI:AMBER. The notes above describe the state before this change (direct list query to OPA). Where they name `OpaListQuery`, `OpaClient`, `gateway.opa.*`, the OPA health check, `OpaStub`, `OpaContainerIT` or the fields `listRule` and `listSize`, this section replaces them.

- **api:** `OpaListQuery` and `OpaUnavailableException` removed. New `AllowedScopes` (`get()` gives `Scopes(all, scopeIds, poolIds)` with `allows(scopeId, poolId)`; constants `SCOPE_HEADER`, `POOL_HEADER`) and `ScopesMissingException`.
- **core:** `OpaClient` removed; new `HeaderAllowedScopes`: reads `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids` of the current request, once per request (kept in `RequestState`). `*` gives all and ignores the pools (as the portal backend); an empty header gives no scopes; a missing scope header, a header sent twice, an empty element (`a,,b`), `*` in a list, or a value that is not a canonical UUID gives `ScopesMissingException`, which `GatewayExceptionHandler` answers with 403 `scopes-missing` (the log names the header, never its value). `GatewayProperties` has no `opa` any more; `DefaultGatewayStatus` has only the dependencies of the modules.
- **Access log:** `RequestState` records the scopes or the rejection. A request whose module read the scopes gets an entry also when it is anonymous (C4-6); the fields `scopes` (`*` or the number of scope ids) and `pools` (number of pool ids) replace `listRule` and `listSize`; a rejected scope header gives `result: rejected`.
- **Test module:** the entries `A`, `B`, `C` have their own scope (`TestItem`), `B` also a Data pool. All routes that filtered with the list now filter with `AllowedScopes`. The test module has no "open" entries; that rule belongs to each module.
- **Tests:** `OpaStub`, `OpaContainerIT` and the test policy removed, also Testcontainers and the failsafe plugin; the CI job `test-service-gateway` needs no Docker (`.dind`) any more. `GatewayClient` sends the scope header per caller (`scopes`, `scopesOf`). New `HeaderAllowedScopesTest`; `GatewayRoutesTest` covers AC-7 (missing and invalid header, entry `rejected`), AC-12, AC-17 (ids, empty, `*`, pool, user filter), AC-18 (anonymous with its scopes, entry with `scopes`), AC-20 and AC-23 (403 in the renderer format). 100 tests, all green (`mvn verify`, full reactor).
- **Configuration and dev environment:** `gateway.opa.*` and `GATEWAY_OPA_URL` removed from `application.yaml` and `dev-environment/apps/docker-compose.yml`.
- **Documentation:** `service-gateway/README.md` and `service-gateway/docs/adding-a-module.md` describe the scope headers.
- **Anonymous without scope header** (second refinement of 2026-11-11): `HeaderAllowedScopes` gives empty scopes when the request has no caller and neither scope header nor pool header; with a caller, or with only a pool header, it stays 403. Tests: `HeaderAllowedScopesTest#parse_whenAnonymous…`, `GatewayRoutesTest#optionalRoute_…` (anonymous without header 200 and no entry, caller without header 403). 102 tests, all green.
- **Verification round 11** (C11-1, X11-1, C11-2, X11-2): access mode `public` and `RouteDescriptor.Builder#publicAccess()` removed; `CallerResolver#forLog` no longer needs the mode; `/health`, the probe routes and the test routes `/v1/test/public`, `/v1/test/public/new` and `/v1/test/cond/open` are `optional` (the paths stay). `server.max-http-request-header-size` is 256 KB; a header above it gives 400 (test with 300,000 bytes); new test `GatewayRoutesTest#scopes_whenVeryManyScopes_shouldStillFilter` (5,000 scope ids). The AC-11 test now proves that an optional route keeps a sent caller. Texts of spec, README and guide corrected. 103 tests, all green.
- **Empty header from OPA** (#2806, 2026-11-23): `HeaderAllowedScopes.parse` takes the access mode of the route. On an `optional` route, a caller without scope header gets empty scopes with the pools of its pool header; on an `authenticated` route it stays 403. Tests: `HeaderAllowedScopesTest` (caller on an optional route: without header, with pool header only, invalid values), `GatewayRoutesTest#optionalRoute_…` (caller without header 200 and no entry, caller with pool header only sees `B`).
- **Not in SG-1:** the permission map entries and the Rego that allow the gateway routes (also for `anonymous`) and set the scope headers (first module); the one plugin configuration with `unauth_action: pass`, `opa` and `send_headers_upstream` on every module route and the removal of the headers from outside (SG-2, AC-16, AC-19).
- **Verification:** section 13 describes the state before this change. #2649 needs a new `/verify`.
- **Review of !1205** (2026-12-22, CodeRabbit and human review): `DefaultGatewayStatus` keeps `DOWN` when two dependency checks share a name; a `gateway.limits.max-page-size` below 1 stops the start; the start check for async handlers resolves the return type against the bean class (a handler that is async through the type variable of a generic base stops the start); the body budget test waits until the budget is full (`BodyBudgetProbe` reads `BodyBudget#used`) instead of a fixed time. `update-portal-dev.sh -g` waits for the readiness of the gateway. In the dev environment the management port of the gateway moves to host port 8096, because the Model Forge Admin UI from `develop` uses 8094. Texts: the guide shows the open entries together with the scope filter, edge case "blocked stdout" (no 503, A-2), test approach of AC-11, `JDK_JAVA_OPTIONS` instead of `JAVA_OPTS`, Javadoc of the module `health`. Tests: `DefaultGatewayStatusTest#check_whenTwoChecksShareANameAndOneIsDown_…`, `GatewayStartTest#start_whenAModuleHandlerIsAsyncThroughAGenericBase_…`, `#start_whenMaxPageSizeIsBelowOne_…`, `#start_whenMaxPageSizeIsPositive_…`.

### civitas-core-deployment#413

> AI:AMBER. Implemented on 2026-11-19 in `civitas-core-deployment` on the branch `feat/413-service-gateway-helm` (from `develop`; `feat/service-gateway` does not exist there yet). The MR goes to `feat/service-gateway` of `civitas-core-deployment`.

**What was built**

- **Component `components/service-gateway/`**, from `template-component/` (component `serviceGateway`, part `gateway`, release `service-gateway-gateway`, namespace suffix `service-gateway`): own chart `charts/service-gateway` (Deployment, Service with port `http` 8080, ServiceAccount without token, ConfigMap, PodDisruptionBudget from 2 replicas, network policies of the modules); values per profile; `images.yaml` with the image of `feat/service-gateway` (`v1.0.0-3227-g4af50a3e7`); README with the switch, the values and the rules for module routes.
- **Chart:** probes on the management port 8081 (startup, liveness, readiness), `preStop` sleep and grace period, read-only root file system with an `emptyDir` on `/tmp`, labels after the Kubernetes recommendation. The settings go into a ConfigMap `application.yaml` that the gateway reads with `SPRING_CONFIG_ADDITIONAL_LOCATION`: `gateway.limits.*` (only when set), `gateway.modules.disabled` (modules with `enabled: false`), and `gateway.modules.<name>.*` from `modules.<name>.settings` and `modules.<name>.cors.allowedOrigins`. `modules.<name>.secrets` gives one `secretKeyRef` per setting (`GATEWAY_MODULES_<NAME>_<PATH>`). `modules.<name>.networkPolicies` gives one network policy at each target (namespace and pods of the target, ingress only from the gateway pods; with Linkerd also port 4143). For a module that is off, the chart leaves out its settings, its secrets and its network policies (AC-22).
- **APISIX:** `apisix-routes.yaml` with the internal route `service-gateway-upstream-check` (URI `/upstream-check`) and the health check on `/health`; `apisix-plugins.yaml` with the plugin configuration `service-gateway` for the module routes (`openid-connect` with `unauth_action: pass`, `opa` with `send_headers_upstream` for both scope headers, `request-id`) and the set of the internal route (`request-id` only). The configuration chart (`components/apisix/charts/configuration`) has an optional block `healthCheck` per route entry (path, interval, thresholds; gives `checks.active` on the upstream of the service and of the route), and after a route with this block the Job sends one request through the data plane (`apisix-gateway:80`), so that APISIX starts the check. Entries without the block render as before (diff of the rendered Job against `develop`: none). This was the first build; the fixes after the verifications below changed it: the health check runs on an upstream object (`upstreamId`), the internal set has `limit-conn` too, and the Job changes for every installation (the PUTs of global rules and plugin configurations no longer print the answer, X4-1; with the gateway off it sends 5 DELETE calls, AC-14). The JSON of the existing routes and services is still unchanged.
- **Network policies:** the gateway accepts only APISIX on 8080 (`networkpolicies.yaml`), Prometheus on 8081 only with `global.metrics.enabled` (label `de.civitascore/feature: metrics`), and the Linkerd ports from APISIX (`networkpolicies-linkerd.yaml`). The namespace gets the default deny of the networkpolicies component.
- **`defaults/environment/global.yaml`:** a comment names `service-gateway` as an optional component; the component is not in the list.

**Tests** — `helmfile template` (helmfile 1.1.7, helm 3.19) on 2026-11-19; `pre-commit` (yamllint, prettier, names, helmlint) green on the changed files.

| AC | Test |
|---|---|
| AC-14 | Environment with the default list: no resource and no APISIX entry with `service-gateway` |
| AC-15 | Environment with `service-gateway` in the list (profile production, Linkerd, metrics): Deployment with 2 replicas, PDB, the network policies above; the Job puts the route `service-gateway-upstream-check` with `checks.active.http_path: /health` and sends the first request. The Job script ran with a fake `curl`: all JSON payloads are valid. In a cluster: not tested |
| AC-16 | Covered by the existing global rule `strip-forged-identity-headers` (see deviations). In a cluster: not tested |
| AC-19 | Plugin configuration `service-gateway` rendered as in contract 8. In a cluster: not tested; it needs the first module route |
| AC-22 | `helm template` with two test modules, one off: settings, CORS origins, secret and network policy (also the Linkerd port) only for the module that is on; the module that is off is in `gateway.modules.disabled`. The Secret itself: see deviations |
| AC-24 | No module route in SG-2. The rule (priority above 0) and an example are in `apisix-routes.yaml` and in the README |
| AC-3 | `/health` has no route (AC-15). In a cluster: not tested |

The Kyverno rules of `.ci/policies/base` and `production` were checked by hand against the rendered Deployment and PDB, not with the `kyverno` CLI.

**Deviations from the design**

- **Switch:** the component is off because it is not in the list `components` of `global.yaml`, not through a value `service-gateway.service-gateway.enabled: false`. Routes, plugin configurations, network policies and secrets come from static files per listed component; a value `enabled: false` would still create the APISIX route and upstream and break AC-14. The list is the switch of the repository for all components.
- **Removal of forged headers:** no `serverless-pre-function` for the identity and scope headers (changed later: the plugin set `service-gateway` has a `serverless-pre-function` for `Cookie` and a `proxy-rewrite` for `Authorization`, see the fixes after rounds 1 and 2). Since the design, `develop` has the global rule `strip-forged-identity-headers` (priority 10000, before `openid-connect` and `opa`), which removes `X-Userinfo`, `X-Access-Token`, `X-Id-Token`, both scope headers and the refresh tokens on every route.
- **Host of the internal route:** `service-gateway-upstream-check.<APISIX namespace>.svc.cluster.local` instead of `service-gateway.internal`. The configuration chart sets only `<subDomain>.<domain>` or `<host>.<namespace>.svc.cluster.local`; the name has no DNS entry and no certificate, as in the design.
- **Module routes:** they are not values `modules.<name>.routes`, but entries in `apisix-routes.yaml` that come with each module. `apisix-routes.yaml` is rendered with the environment values of `defaults/`, before the values of the Operator; a route from the values of the Operator is not possible with the mechanism of the repository.
- **Secret per module (AC-22; decided on 2026-11-19, AC-22 changed, approved by the Product Owner on 2026-11-20):** a generated Secret (`secrets.yaml`, `databases.yaml`) exists as soon as the component is listed, also when the module is off. The secrets component reads static files. The gateway gets the Secret only when the module is on. See the follow-up work.
- **Network policy per module:** rendered by the chart of the gateway in the namespace of the target, not through the networkpolicies component, because only the chart sees whether the module is on.
- **No OPA address and no OPA network policy:** the issue text of #413 still names them; since 2026-11-11 the gateway has no connection to OPA.
- **Added after the verification rounds** (details in the fixes below and in the Decision log of 2026-11-19 and 2026-11-20):
  - the health check runs on an APISIX upstream object (`upstreamId`), not on the upstream of a route; a hook Job of the chart starts it after install and upgrade;
  - the plugin set of the module routes has `limit-conn`, removes `Cookie` before `openid-connect` and `Authorization` after it;
  - the gateway has an egress policy and, with Linkerd, an `AuthorizationPolicy` for the identity of APISIX on port 8080;
  - namespace, ports and names of the gateway are fixed; the settings of the modules go into a ConfigMap, their secrets only as `secretKeyRef`;
  - a module route sets its priority above FROST itself (rule in the README and in `apisix-routes.yaml`).

**Follow-up work**

- Decide AC-22 for the Secret: (a) accept that the Secret exists while the component is on, or (b) extend the secrets component with a condition per module. Recommendation: (a), with a sentence in AC-22; the secret is useless without the module, and (b) changes a shared component for one case. Run `/refine-spec 413` for the decision.
- The CI scan of Kyverno (`verify-kyverno-policies.sh`) renders only the default list, so it never sees the gateway. Proposal: a CI environment with `service-gateway` in the list, or a scan per optional component.
- E2E in a cluster for AC-3, AC-15, AC-16 and AC-19 (`/verify 413` on a deployment with the gateway on).
- Measure the memory of the gateway and set the resources (section 8).
- The image tag is the one of `feat/service-gateway`; set the release tag at release.

#### Fixes after the first verification (2026-11-19)

> AI:AMBER. Findings F-1 to F-12 of section 13, round 1. Decisions in the Decision log of 2026-11-19.

- **F-1:** the edge test showed that APISIX 3.19 runs no active check on an upstream inside a route or service, so the check of the first build never ran. The configuration chart now creates an upstream object for an entry with `upstreamId` and `healthCheck` (before the services and routes) and lets routes and services use it by `upstream_id`; `healthCheck` without `upstreamId` stops the rendering. The internal route creates `service-gateway`; module routes use it. The rendered JSON of all other routes is unchanged. The Job repeats the first request (up to 30 times, 5 s timeout and 2 s pause each) until the answer is not the 404 of APISIX itself, and prints a `WARNING` when no request reaches the gateway; the README says what the check does and does not do; the wrong comment on `preStopSleepSeconds` is corrected.
- **F-2:** `templates/egress-networkpolicy.yaml`: egress only to DNS (`k8s-app: kube-dns`), to the targets of the modules that are on (with 4143 under Linkerd), to the Linkerd control plane (8080, 8086, 8090) and to `egress.extraRules`.
- **F-3, F-4:** plugin set `service-gateway`: `limit-conn` (key `server_addr`, 200 + 100, 503), `serverless-pre-function` that removes `Cookie`, `set_access_token_header: false`.
- **F-5:** `service-gateway/edge-test` in `civitas-core-platform` and the CI job `edge-test-service-gateway` (AC-3, AC-15, AC-16, AC-19, AC-24, F-4).
- **F-6:** AC-22 changed (Decision log); the text of the deviation above is not exact: this MR has no module Secret and no database role; they come with the first module that needs them.
- **F-7, F-8, F-12:** `imageModules` from `images.yaml`; `fail` for an unknown name and for `health` off; `image.tag` is required, `appVersion` is empty.
- **F-9:** the APISIX configuration Job deletes the routes, services, upstream objects and plugin configurations of `service-gateway` when it is not in the list (`removedRoutes`, `removedUpstreams`, `removedPlugins`; 404 counts as done, another error stops the Job); the README describes how to switch off.
- **F-10:** PodMonitor when `global.metrics.enabled`; Linkerd rule for meshed Prometheus on 4143. The policy for Prometheus stays open to all namespaces, as for the other components.
- **F-11:** the path of a health check is checked (letters, digits, `/ _ . -`); `type: https` for a route with `scheme: https`.
- **Low, not changed:** F-13 (no Linkerd `Server`/`AuthorizationPolicy`, as the portal backend), F-14 (correlation id from the caller, as on all platform routes), F-15 (rule for module names in the README and in `apisix-routes.yaml`).
- **Tests:** rendering of both environments, the Job script with a fake `curl` for: upstream reached, APISIX 404, APISIX not reachable, DELETE 200/404/500; `helm template` for the egress policy and the three `fail` cases; the OPA stub with `opa eval`; `pre-commit` green. Edge test in CI (job `edge-test-service-gateway`, pipelines 3091700212 and 3091711025, the second with the probe count): 14 of 14 passed — AC-3, AC-15 (and APISIX sent probes on `/health` every 2 s), AC-16 (two cases), AC-19 (valid, anonymous allowed and denied, invalid, expired token; scope headers of OPA), AC-24, no session cookie path, no `X-Access-Token`.

#### Fixes after the second verification (2026-11-19)

> AI:AMBER. Findings of round 2 in section 13.

- **R2-1 (C2-1, X2-2):** `templates/linkerd-policy.yaml`: Linkerd `Server` for the port `http` (`accessPolicy: deny`), `MeshTLSAuthentication` for the ServiceAccount `apisix` in the APISIX namespace, `AuthorizationPolicy` that binds them. F-13 of round 1 is closed with it.
- **R2-2 (X2-1):** the Job reports whether APISIX matched the internal route, with the HTTP status. APISIX creates the checker before it connects to the upstream (`set_by_route` in 3.19), so also a 502 while the gateway does not run starts it; only the 404 of APISIX itself and no answer are repeated and end with a `WARNING`.
- **R2-3 (C2-2):** the description of MR !444 describes the current change, with the DELETE path of the shared Job in the review focus.
- **R2-4 (X2-3, C2-4):** edge test: the echo must be the gateway in the forged-header cases; forged pool header with a token; the short-lived token is valid before it expires; no `Authorization` at the gateway; check intervals of the chart (10 s, 2 successes); the CI job counts the probes on `/health`. It stays a copy of the deployment configuration (see the Low findings).
- **R2-5 (X2-4):** `proxy-rewrite` removes `Authorization` after `openid-connect` and before `opa`; the OPA policy does not read it (it masks it in the decision log).
- **R2-6 (X2-5, C2-7):** the removal reads `apisix-routes.yaml` and `apisix-plugins.yaml` of the component with `fromYaml` (keys and `upstreamId`); quoted keys and values are found.
- **R2-7 (X2-6):** `service.port` and `managementPort` other than 8080 and 8081 stop the rendering.
- **Low, documented:** C2-5 (`limit-conn` is per APISIX pod; README), C2-6 (egress assumptions; README), C2-3 (texts of section 12 corrected below), C2-8 (CI scan of Kyverno; follow-up).
- **Tests:** rendering of both environments and the Job script (gateway 404, 502, APISIX 404, APISIX not reachable, DELETE 200/404/500); `helm template` of the Linkerd policy and the port check; removal with quoted keys; `pre-commit` green. Edge test pipeline 3091746334: 15 of 15 passed, 2 probes on `/health`.

#### Fixes after the third verification (2026-11-19)

> AI:AMBER. Findings of round 3 in section 13.

- **X3-1:** the Job repeats the first request also on 503 (APISIX has no upstream for the route yet), then sends ten more requests through the Service; the per-pod start is recorded in the Decision log.
- **X3-2:** edge test: the internal route alone starts the checker before any module request; a second upstream object whose probes get a 503 shows the transition to unhealthy (3 failures, 10 s).
- **X3-3 (C3-2):** the removal list takes template actions out of the files before it reads them as YAML; the README asks for literal route ids and `upstreamId`.
- **X3-4:** documented in the README and the Decision log.
- **X3-5:** fixed names (`service-gateway`), no name override.
- **X3-6:** the edge test prints only whether a token header is present, not its value.
- **Tests:** Job script with a fake `curl` (gateway 404 and 502: started; 503, APISIX 404, no answer: repeated, then `WARNING`); removal list with a `{{- if }}` block and a template at the start of a value; fixed names in `helm template`; `pre-commit` green. Edge test pipeline 3091820565: 16 of 16 passed (the internal route alone starts the check; a 503 on `/health` makes the node unhealthy), 8 probes on `/health`.
- **Low, open:** C3-1 (the forged-cookie case cannot fail; the removal case proves it), C3-4 (time margin of the Job: up to 30 s + 20 × 7 s + 10 × 5 s), C3-5 (the vcluster smoke test does not sync `meshtlsauthentications`; relevant for a CI environment with the gateway).

#### Fixes after the fourth verification (2026-11-19)

> AI:AMBER. Findings of round 4 in section 13.

- **X4-1:** `curl -sS --fail -o /dev/null` for the PUT of global rules and plugin configurations; the Job log shows no Admin API answer with secrets. This was also the case for the plugin sets of the portal before this change.
- **X4-2, C4-1:** the edge test repeats the request every 3 s until the checker has its node in the control API, for the healthy and for the 503 upstream object.
- **C4-2, X4-3:** a request counts only when the upstream answers itself (404 with `"not-found"`, configurable per route with `healthCheck.expectStatus`, `expectBody`); 502, 503, 403 and the APISIX 404 are repeated and end with a `WARNING`. New hook Job `service-gateway-upstream-check` in the gateway chart (post-install, post-upgrade, image `alpine/curl` of `components/apisix/images.yaml`, no token).
- **X4-4, C4-3:** the removal list reads the ids as text (top-level keys, quoted or not, and `upstreamId` lines), not as YAML.
- **X4-5, X4-6:** an empty `podSelector` or `ports` of a module target, and two modules with the same secret environment variable, stop the rendering.
- **X4-7:** not a finding of this work item: APISIX logs the full request line (with the query string) on all routes since before this change. Proposal for a work item: an access log format of APISIX without the query string, or with the query string masked.
- **C4-4:** README: a module that serves `/v1/<module>` without a slash needs a route for it. **C4-5:** texts of section 12 and of the MR corrected.
- **Tests:** the Job script and the hook script with a fake `curl` (gateway 404: started; 502, 503, 403, APISIX 404, no answer: `WARNING`); the removal list with an `if`/`else` block, a quoted key and a `}` inside an action; `helm template` of the new `fail` cases; `pre-commit` green. Edge test pipeline 3091872154: 16 of 16 passed, 7 probes on `/health`.

#### Fixes after the fifth verification (2026-11-20)

> AI:AMBER. Findings of round 5 in section 13.

- **C5-1, X5-1:** both start loops wait for the real answer of the gateway: 404 with the problem type `urn:civitas:error:not-found` (the gateway has no JSON value `"not-found"`). Tested with the body of the gateway jar (started locally) in the fake `curl`; the edge test now also starts the image of the deployment and checks that its answer on `/upstream-check` has this status and type.
- **C5-2, X5-2:** the hook Job tries 25 times; worst case 260 s, below `activeDeadlineSeconds` (280 s) and the Helm timeout (300 s).
- **C5-3, X5-4:** a port entry of a module target without a port stops the rendering.
- **X5-3:** the removal list allows spaces before the colon of an id and of `upstreamId`.
- **X5-5:** `healthCheck.expectBody` allows only letters, digits, space and `: . _ / -`.
- **X5-6:** the edge test checks the answer that both loops wait for, with the real gateway; the loops themselves are tested in the deployment repository with the real answer. The edge test does not render the charts of the deployment (another repository).
- **C5-4:** text corrected: the hook Job uses the image `alpine/curl` of `components/apisix/images.yaml` (the configuration Job uses the default of its chart, as before this change).
- **Low, open:** the hook Job runs with the default ServiceAccount of the namespace, without a token; the images are pinned by tag, not by digest (F-12).
- The 503 case of the edge test uses its own target (`frost-echo`), because two checkers on the same node shared the target in APISIX and the case was not repeatable.
- **Tests:** fake `curl` with the real body of the gateway: started; 502, 503, 403, APISIX 404, no answer: `WARNING`; the new `fail` cases with `helm template`; `pre-commit` green. Edge test pipeline 3091909579: 18 of 18 passed.

#### Fixes after the sixth verification (2026-11-20)

> AI:AMBER. Findings of round 6 in section 13.

- **C6-1, X6-1:** the unhealthy transition is information in the edge test (Decision log, 2026-11-20); the wait keeps sending requests. The README and the edge test say that a node in the control API does not prove probes.
- **X6-2:** the edge test runs a copy of the loop of the hook Job through APISIX to the real gateway image (route `service-gateway-real-check`, upstream object with the values of the chart) and counts the APISIX probes on `/health` at the gateway (Prometheus, `http_server_requests_seconds_count`).
- **X6-3:** both loops compare `"type":"urn:civitas:error:not-found"` literally (`grep -F`); the text in another field or a pattern character does not count. `expectBody` allows `"`.
- **C6-2:** the removal list takes ids of letters (also upper case), digits and `. _ -`; the README names them. **C6-3:** `expectStatus` must have three digits; `grep -e`. **C6-4:** MR description updated.
- **Low, open:** the meshed hook Job needs Linkerd with native sidecars (as the APISIX configuration Job) to end.
- **Tests:** fake `curl` with the real body: started; with the URN in another field, 502, 403: `WARNING`; `pre-commit` green. Edge test pipeline 3091941048: 19 of 19 passed (hook loop through APISIX to the real gateway; probes counted by the gateway), the unhealthy transition shown.

#### Fixes after the seventh verification (2026-11-20)

> AI:AMBER. Findings of round 7 in section 13.

- **X7-1:** the edge test counts the probes at the real gateway from a base taken before the loop of the hook Job and sends no other request on that route while it waits: the probes come from the checker that the loop started.
- **X7-2:** both start loops compare the problem type after removing white space (`tr -d`), so the JSON layout does not matter.
- **X7-3:** the removal list takes every APISIX id of letters, digits and `. _ -`, also with a leading `_` or `.`.
- **X7-4:** two network policies of module targets with the same name after the cut at 63 characters stop the rendering.
- **C7-1, X7-5:** README and MR: the probes show in `http_server_requests_seconds_count{uri="/health"}` of the gateway, not in its access log. **C7-2:** the message of the edge test counts only the probes of APISIX.
- **Tests:** fake `curl` with compact and with formatted JSON (started), with the URN in another field (`WARNING`); `helm template` of the name collision; removal list with `_gateway.test`; `pre-commit` green. Edge test pipeline 3091969739: 19 of 19 passed; after the hook loop alone the gateway counted an APISIX probe.

#### Fixes after the eighth verification (2026-11-20)

> AI:AMBER. Findings of round 8 in section 13.

- **X8-1, C8-2:** the edge test fails when the metrics of the gateway cannot be read, and checks first that the count stays the same for 12 s without a request on the route (control); then it counts the probes after the hook loop. The probe count on the gateway echo and the checker in the control API are information only: in one run APISIX listed a checker for the echo and sent no probe (Decision log, 2026-11-20).
- **X8-2, C8-1:** an `expectBody` that is empty without white space stops the rendering.
- **X8-3:** the removal list takes the `upstreamId` also from an inline YAML map.
- **X8-4:** network policies at module targets are named `service-gateway-module-<module>-<name>`; they cannot have the name of a policy of the component.
- **Tests:** `helm template` (empty `expectBody`, the new policy names), removal list with an inline map; `pre-commit` green. Edge test pipeline 3092006445: 19 of 19 passed (control without probes, then a probe at the real gateway after the hook loop alone).

#### Fixes after the ninth verification (2026-11-20)

> AI:AMBER. Findings of round 9 in section 13.

- **C9-1, X9-1:** the removal list takes an `upstreamId` only as a key (block or inline map, quoted or not), not in a comment or inside another key.
- **C9-2:** the edge test runs the DELETE calls of the Job against APISIX 3.19: absent ids give 404; the entries of the gateway are removed in the order of the Job (routes and services, upstream object, plugin configurations).
- **C9-3:** texts of the MR and the edge test; the README says that APISIX 3.19 sometimes lists a checker and sends no probe, and how to see the probes.
- **X9-2:** the chart stops when the release runs in another namespace than the one of the APISIX upstream (Decision log).
- **X9-3:** a missing `/health` series in the metrics of the gateway gives an empty count, so the probe check fails.
- **Tests:** removal list with a comment, a quoted key, an inline map and `myupstreamId`; the namespace check with an override; `pre-commit` green. Edge test pipeline 3092044897: 21 of 21 passed.

#### Fixes after the tenth verification (2026-11-20)

> AI:AMBER. Findings of round 10 in section 13.

- **X10-1, C10-1:** the removal list takes out comments and quoted texts with `upstreamId:` before it reads the keys, and needs a space or a quote after the colon.
- **X10-2:** the namespace check is in the helmfile of the component, so a raw value of the chart cannot switch it off.
- **X10-3:** the AC-3 case of the edge test needs the 404 of APISIX itself ("Route Not Found"), not the 404 of an upstream.
- **C10-2:** the deviation list above and section 8 name the limits of the build.
- **Tests:** removal list with comments, quoted texts, `upstreamId:nospace` and quoted keys; the namespace check with `rawValues`; `singleNamespace`; `pre-commit` green. Edge test pipeline 3092072256: 21 of 21 passed.

#### Fixes after the eleventh verification (2026-11-20)

> AI:AMBER. Findings of round 11 in section 13.

- **C11-1, X11-1:** the text search for `upstreamId` in the route file is gone. The component names its upstream objects in `apisix-upstreams.yaml`; switching off deletes the objects named there (top-level keys only). With the component on, every `upstreamId` of a route (read from the parsed values) must be named there, else the rendering stops.
- **X11-2:** `secretKeyRef.name` and `key` are rendered as strings (a key `12345` stays a string).
- **X11-3:** the edge test has an OPA outage: a module route whose plugin set points to an OPA address that does not answer gives 403, with and without a token, and the gateway gets no request.
- **C11-2:** MR description updated (fixed namespace, ports, names; number of rounds).
- Section 8 names that the routes of a switched-off module stay in APISIX; section 12 names the decision on the Secret.
- **Tests:** on and off render with an undeclared upstreamId (stops) and an example in a folded description (ignored); secret key `12345`; existing routes unchanged; `pre-commit` green. Edge test pipeline 3092102550: 23 of 23 passed (with the OPA outage).

#### Fixes after the twelfth verification (2026-11-20)

> AI:AMBER. Findings of round 12 in section 13 (Claude only).

- **C12-1:** a `secretName` or `key` that YAML reads as a number stops the rendering, with a hint to quote it.
- **C12-2:** the `upstreamId` check reads `apisix-upstreams.yaml` of every component in the list; its message names the file.
- **C12-3:** the internal route `service-gateway-upstream-check` has the same `limit-conn` as the module routes.
- **C12-4:** MR description updated.
- **Tests:** `helm template` with a key `0123` (stops) and `"0123"` (renders); on and off render of the APISIX configuration; `pre-commit` green. MR pipeline on `ba8e82f`: success. Edge test pipeline 3092123665: 23 of 23 passed.

Codex part of round 12 (after the Codex workspace had credits again):

- **X12-1:** an empty `secretName` or `key` of a module secret stops the rendering (the type check of C12-1 had replaced the check for an empty value).
- **X12-2:** a route with an `upstreamId` stops the rendering when no route with that id has a `healthCheck`; only such a route creates the upstream object, and APISIX rejects a service that refers to a missing one.
- **X12-3:** an id that the Job deletes for a switched-off optional component (route, plugin configuration, upstream) stops the rendering when a component in the list uses it.
- **X12-4:** `apisix-upstreams.yaml` of an Add-on is read from `deployment/addons/<name>/`, as the route and plugin files are; the same for the removal lists.
- **Tests:** a scratch Add-on with its own upstream (renders; undeclared: stops), a route without a creating route (stops), the Add-on declares `service-gateway` with the gateway off (stops), `helm template` with an empty key (stops) and `"pw"` (renders); on and off render of the APISIX configuration byte-identical to `ba8e82f`; `pre-commit` green except the Helmfile hooks, which need the chart repositories (CI).

#### Fixes after the thirteenth verification (2026-11-20)

> AI:AMBER. Findings of round 13 in section 13.

- **X13-1 (High):** the checks of route and plugin ids against `removedRoutes` and `removedPlugins` run in the APISIX configuration chart, not in its values file, so they also see `rawValues`; an id in a removal list that the Job also configures stops the rendering.
- **C13-1, X13-2:** an upstream id has one owner: two components that name it stop the rendering. Exactly one route creates the object (`healthCheck`), and it must be a route of the owner; a second creating route (also from `rawValues`) stops the rendering.
- **C13-2:** the checks work when no listed component has routes or plugins (`| default dict`).
- **X13-3:** `secretName` and `key` of a module secret must follow the Kubernetes rules (DNS subdomain; `[-._a-zA-Z0-9]+`, not `.` or `..`).
- **C13-3:** MR description updated (new `fail` cases, `pre-commit` statement).
- **Tests:** a list with APISIX and no route component (renders); `rawValues` route and plugin with a removed id (stop); a second creating route from `rawValues` (stops); an Add-on route that creates the upstream of the gateway (stops); two owners (stops); an Add-on with its own upstream (renders); `helm template` with name `" "`, `S`, key `" "`, `.` (stop) and `db-meta.ro` / `pass_word-1.txt` (renders); on and off render byte-identical to `c6a817f`.

#### Fixes after the fourteenth verification (2026-11-20)

> AI:AMBER. Findings of round 14 in section 13.

- **X14-1 (High), X14-2:** the owner of an upstream id and the route that creates the object come from `apisix-upstreams.yaml` (new field `createdBy`), not from the text of `apisix-routes.yaml`; an inactive template branch no longer matters. All route checks run in the APISIX configuration chart with the final values, also `rawValues`: every `upstreamId` is declared (value `upstreamOwners`), only the `createdBy` route has the `healthCheck` and it exists with it, nothing that the Job deletes is configured or used.
- **C14-1:** a route that uses the plugin configuration of a switched-off component (`pluginConfig`) stops the rendering.
- **X14-3:** a Secret key that starts with `..` stops the rendering (Kubernetes rule).
- **C14-2:** the red MR pipeline (`prettier` not found by npx in CI) is replaced by the pipeline of the new commit.
- **C14-3:** the sentence on the rendered Job in the first build account above is corrected.
- **Tests:** 19 render cases: valid (APISIX-only list, an Add-on with an inactive template branch that names the gateway route, an Add-on with its own upstream, an Add-on route on the gateway upstream) and stopping (no `createdBy`, creator without `healthCheck`, undeclared id, second creator from an Add-on and from `rawValues`, two owners, `rawValues` that renames the `upstreamId` or adds a new one, gateway off with an Add-on that owns its id, a `pluginConfig` reference, `rawValues` route and plugin ids); keys `..password` and `..` stop, `.password` renders; on and off render byte-identical to `c27ec00`; the environments `verify-c10-single`, `verify-dev`, `verify-prod`, `local` render.

#### Fixes after the fifteenth verification (2026-11-20)

> AI:AMBER. Findings of round 15 in section 13.

- **C15-1, X15-1:** the route named in `createdBy` must have the declared `upstreamId`; otherwise the rendering stops (also when two ids name the same route).
- **X15-2:** the Helmfile of the APISIX component stops when an environment sets `upstreamOwners`, `removedRoutes`, `removedPlugins` or `removedUpstreams` in `rawValues` of the configuration; these values come only from the files of the components. Operator values can still add routes in `rawValues.routes`; the chart checks them.
- **X15-3:** no own check for YAML errors: Helmfile stops on text that is not YAML, and the upstream id `Error` works.
- **Tests:** `createdBy` names a route of another component (stops); two ids with the same `createdBy` (stops); `rawValues` with `upstreamOwners` or `removedRoutes` (stops); a plain `rawValues` route (renders); an upstream with the id `Error` and an empty `apisix-upstreams.yaml` (render); invalid YAML (Helmfile stops); on and off render byte-identical to `c16ff2d`; the environments `verify-c10-single`, `verify-dev`, `verify-prod`, `local`, `production`, `try-it-out` render.

#### Fixes after the sixteenth verification (2026-11-20)

> AI:AMBER. Findings of round 16 in section 13.

- **X16-1:** the route named in `createdBy` must be a route in the rendered `apisix-routes.yaml` of the component that declares the upstream. The new environment file `defaults/environment/apisix-route-owners.yaml.gotmpl` gives `apisixRouteOwners` (route id → component), rendered with the same helper as the routes, so template branches count as rendered.
- **C16-1:** the `rawValues` guard checks only the part `configuration` of the APISIX component.
- **Tests:** a creator route from another Add-on (stops); an Add-on that creates its upstream and another that uses it (renders); an inactive template branch and a templated route id (render); `createdBy` that names a route only in `rawValues` (stops); `rawValues.removedRoutes` on the part `apisix` (no guard) and on `configuration` (stops); on and off render byte-identical to `a85b7a3`; the six environments render. An empty `apisix-routes.yaml` in an Add-on already stops the route aggregation before this change; not changed here.

#### Fixes after the seventeenth verification (2026-11-20)

> AI:AMBER. Findings of round 17 in section 13.

- **X17-1:** the APISIX configuration Job also runs when it has only entries to delete (no routes, plugin configurations or global rules to write).
- **X17-2, C17-1:** the routes of a component for the `createdBy` check are rendered in `components/apisix/values/configuration/base-values.yaml.gotmpl` (`tpl` with the helpers of `defaults/environment/_helpers.tpl`), not taken from an environment value; an environment cannot replace them. The environment file `apisix-route-owners.yaml.gotmpl` of round 16 is removed again.
- **X17-3:** the values of the APISIX configuration quote the route and plugin ids, so an id such as `'0123'` stays a text and matches `createdBy`.
- **Tests:** an APISIX-only list with `globalRules: null` renders the Job with the 5 DELETE calls; a creator route from another Add-on (stops); a valid Add-on pair, a stale `apisixRouteOwners` value, an inactive template branch, a templated route id with a helper and a quoted id `'0123'` (render); the id `'0123'` without `healthCheck` (stops); on and off render byte-identical to `810131c`; the six environments render.

#### Fixes after the eighteenth verification (2026-11-20)

> AI:AMBER. Findings of round 18 in section 13.

- **X18-1 (High), C18-1:** the second rendering of the route files in the APISIX configuration values (round 17) is removed: it resolved relative paths from another directory and used other values than the route collection. Instead, the route collection `defaults/environment/apisix-routes.yaml.gotmpl` renders each component on its own, with the same helper, values and paths as before, and adds `ownerComponent` to each route. The chart checks that the `createdBy` route has the `ownerComponent` of the upstream owner. Only the fields that the consumers read are used (Job, Ingress hosts, Keycloak and NiFi values), so the new field changes no output.
- **Tests:** an Add-on route that reads its URI with `readFile` (renders, also with its own upstream); a creator route from another Add-on (stops); a creator route only in an inactive branch (stops, as the route does not exist); a creator route only in `rawValues` (stops, no `ownerComponent`); a valid pair and the id `'0123'` (render); on and off render byte-identical to `810131c`; the six environments render.

#### Fixes after the nineteenth verification (2026-11-20)

> AI:AMBER. Findings of round 19 in section 13; decision of the developer after round 19 (Decision log, 2026-11-20).

- **X19-2 (High):** all start loops of health checks in the APISIX configuration Job share one deadline, 180 s after the start of the Job; then each loop stops with a `WARNING`. Several routes with `healthCheck` keep the Job below the Helm timeout of 300 s. This adds three lines to the Job of every installation.
- **X19-3:** documented as a limit (chart `values.yaml`, `base-values.yaml.gotmpl`): only the optional components of the list get the removal lists.
- **C19-1, X19-1:** accepted (Decision log, 2026-11-20): the environment of the Operator is trusted. Documented in `base-values.yaml.gotmpl`.
- **Tests:** a Job with two routes with `healthCheck` (the gateway and a scratch Add-on), run with a fake `curl` and a fake clock (7 s per call): gateway answers (both loops end with success), 502 and no answer (both loops end with `WARNING` at the deadline, then the delete steps run, exit 0); `sh -n`; the `sg-on` and `sg-off` renders differ from `12ee7b6` only in the deadline lines; the six environments render. The image `alpine/curl` has `date +%s` (busybox).

#### Fixes after the twentieth verification (2026-11-20)

> AI:AMBER. Findings of round 20 in section 13. Fixed and tested by the implementer after the last round; not checked again by the two agents (decision of the developer: round 20 is the last round).

- **X20-1:** each DELETE of the removal lists ends after 10 s (`--max-time 10`); no answer (`000`) stops the Job like any status other than 200 or 404. Before, a hanging Admin API answer could hold the Job past the Helm timeout.
- **X20-2:** the first request of each start loop always goes out; the shared deadline limits only the repeats. So every upstream object gets at least one request, also when the deadline already passed.
- **Tests:** the rendered Jobs with a fake `curl` and a fake clock: a DELETE that hangs stops the Job with `failed: 000` (exit 1); the normal `sg-off` run ends with exit 0; with the deadline passed at once (200 s per clock call), each of the two routes with `healthCheck` gets exactly one request, both warn, exit 0; with 7 s per call, 27 requests, both warn, exit 0; `sh -n`; the eight environments render.

## 13. Verification
### civitas-core-platform#2649

> AI:AMBER. Ten rounds, each with two independent agent checks (Claude and Codex), merged by the implementing agent; the developer decided on the findings in the conversation of 2026-11-10. Round 10 found no Critical, High or Medium finding; the Low findings stay open for a follow-up work item.

**Date:** 2026-11-10 · **Commit:** 53aa8e34 + working copy (fixes of round 1) · **Checked by:** Claude Opus 5.5 (sub-agent) and Codex gpt-6.1-sol, independently, for linneweber

**Round 1** (commit 53aa8e34) found V-1 to V-9: audit lost when the log output fails (High), OPA 3xx counted as an answer, body text of malformed XML in the log, form body lost, GET body without limit, encoded `access_token` name, errors not in RFC 9457, gaps in the access log, test gaps. Section 12 lists the fixes.

**Round 10** (full check of SG-1 after the fix of round 9): `mvn -B verify` 102 tests, 0 failures. Both checks: 16 passed, 1 failed (AC-23, only because of the open Low finding C6-1), 0 code read only. X9-1 / C9-1 fixed: all async forms that the start check cannot see (21 forms on all access modes, writes, POST reads and renderer routes) end synchronously; the late code does not run, the audit says `error 500`, the budget is released. No regression. Codex: no new findings. Claude, two Low findings:

- **C10-1 · Low · The async block does not cover an HTTP upgrade** (`request.upgrade(...)` gives 101; the module writes on the connection after the audit entry) **or a module that unwraps the request** before `startAsync()`. Both need a deliberate low-level call. Proposal: `upgrade()` in `SynchronousRequest` throws; contract 1 names both ways. **Open.**
- **C10-2 · Low · The ERROR log names the wrong remedy** (the text of Spring about `async-supported` in `web.xml`); the answer to the client is right. **Open.**

**End of the loop (decision of the developer):** round 10 brought only Low findings, so the loop stops here. Open Low findings: X6-1, C6-1, C6-4, C6-5, C6-6, C6-7, C7-2, C8-1, C8-2, C8-4, C10-1, C10-2. Accepted risk: X5-1. AC-23 stays failed only because of C6-1 (a renderer with a wildcard content type).

**Round 11** (2026-11-11, after the change "allowed scopes from headers", working copy on `c5c5ec1d5`): `mvn -B verify` 102 tests, 0 failures. Both checks: 15 passed, 1 failed (AC-23, only because of C6-1), 0 code read only. Scope parsing strict and as specified (missing, not a UUID, `*` in a list, short UUID form, empty element, header twice: 403); no OPA leftovers; no regression of earlier fixes. New findings:

| ID | Severity | Finding | Decision and fix |
|---|---|---|---|
| C11-1 | Medium | A `public` route gave the module `anonymous` with the scopes of a user (with one plugin configuration APISIX sends the scopes of a sent token); the access log did not name the user (L-1, L-2) | Access mode `public` removed; `optional` only (Decision log, 2026-11-11) |
| X11-1 | Medium | A header above 32 KB gave 400, the spec said 431 | Spec says 400; limit raised to 256 KB (Decision log, 2026-11-11) |
| C11-2 | Low | Texts out of date (431, empty-scopes rule in sections 3 and 7, OPA settings in section 14, guide, comments) | Corrected |
| X11-2 | Low | Flow diagram with the old public flow; operator notes with OPA settings | Corrected |
| C11-3 | Low | The AC-23 test lost its 503 case (live: 503 `busy` in the renderer format) | Open |

After the fixes: 103 tests, all green.

**Round 12** (re-check of the fixes of round 11): `mvn -B verify` 103 tests, 0 failures. Both checks: 15 passed, 1 failed (AC-23, only because of C6-1), 0 code read only. C11-1 and X11-1 fixed (only `authenticated` and `optional`; a request is anonymous only without `X-Userinfo`; 7,000 scope ids accepted, 300 KB gives 400). No regression, no OPA leftovers. New findings, all Low:

| ID | Finding |
|---|---|
| X12-1, C12-1 | Texts out of date: test approach of AC-11 (public route ignores `X-Userinfo`), the route condition in the architecture check, two Decision log rows not marked as replaced (names incl. `public`, 32 KB), section 12 ("no entry" for anonymous without scope header; live it gets one), section 14 ("AC-4 to AC-13" includes the removed AC-5), code comments (`HealthModuleAutoConfiguration`, `TestModuleController`), the 256 KB limit missing in the README table and section 8 |
| C12-2 | A token in the URL with a valid `X-Userinfo` gives 401 (correct), but the access log names `anonymous` instead of the caller (L-2). Since round 1 |
| C12-3 | `main.rego` rules 0, 1 and 5 allow a caller with a token without `X-Allowed-Scope-Ids`; on a list route of the gateway that caller gets 403, an anonymous one 200. Contract 8 says "allow every authenticated caller"; the first module must set the scope header for it. Input for the metadata spec and the first module |

**End of the loop (decision of the developer, 2026-11-10: stop when only Low findings come):** round 12 brought only Low findings. Open Low findings: X6-1, C6-1, C6-4, C6-5, C6-6, C6-7, C7-2, C8-1, C8-2, C8-4, C10-1, C10-2, C11-3, X12-1, C12-1, C12-2, C12-3. Accepted risk: X5-1.

**Round 9** (full check of SG-1 after the fix of round 8): `mvn -B verify` 101 tests, 0 failures. Claude: 16 passed, 1 failed (AC-23, C6-1). Codex: 14 passed, 3 failed. The start check rejected all declared async types (27 cases, also in `ResponseEntity` and `HttpEntity`). Both checks found the same new finding:

- **X9-1 / C9-1 · Medium · Async handlers that the start check cannot see**: a handler with the return type `Object` that returns a `Callable`, a generic base controller, `request.startAsync()`, `WebAsyncManager.startCallableProcessing`. The audit said `ok 200` before the module code ended, the budget was released early, and the correlation id was lost. Fixed after round 9 (`SynchronousRequest`), not verified again.

**Round 8** (full check of SG-1 after the fix of round 7): `mvn -B verify` 100 tests, 0 failures. Both checks: 16 passed, 1 failed (AC-23, only because of C6-1), 0 code read only. C7-1 is fixed for `params`, `consumes`, `headers`, `produces`, HEAD, path variables, writes, renderer routes and a forward; path tricks give no bypass. Codex: no new findings. Claude:

- **C8-3 · Medium · Async module handlers** (`Callable`, `DeferredResult`, `StreamingResponseBody`): the audit entries said `started` and `ok 200` before the module code ended, the 500 answer had the path as `instance` and no correlation id, and the body budget was released too early. Fixed after round 8 (async handlers stop the start), not verified again.
- **C8-1 · Low · An `@ExceptionHandler` of a module catches the 404 of `RouteMatchInterceptor`** and answers 200 with its own body; the wrong handler still does not run. **Open.**
- **C8-2 · Low · The 404 of the core after a route mismatch logs `result: ok`** (same cause as C7-2). **Open.**
- **C8-4 · Low · The core picks the route by path only, so a valid handler can get 405** (for example `POST /m/open` next to `POST /m/{id}`); fails closed, not caught by the start check. **Open.**

**Round 7** (full check of SG-1 after the fixes of round 6): `mvn -B verify` 99 tests, 0 failures. Both checks: 16 passed, 1 failed (AC-23, only because of the open Low finding C6-1), 0 code read only. C6-2 fixed (11 charsets, query and form together, 400 to 800 parallel 64 KB forms held, heap peak about 131 of 256 MB); C6-3 fixed (an OOM stops the JVM with exit code 3). Codex: no new findings. Claude:

- **C7-1 · High · The core applied the rules of one route to the handler of another** (Claude): with a mapping condition (`params`, `consumes`), Spring MVC fell back to a less specific handler; a public route ran the code of a route that needs a caller, and a public read ran a write handler without an audit entry. No route of SG-1 uses conditions. Fixed after round 7, not verified again.
- **C7-2 · Low · A 4xx answer of module code gets `result: ok` in the access log** (Claude). **Open.**

**Round 6** (full check of SG-1 after the fixes of round 5): `mvn -B verify` 98 tests, 0 failures. Codex: 17 passed, 0 failed; 200 parallel open bodies held. Claude: 16 passed, 1 failed (AC-23, see C6-1). Earlier fixes still work, except R-1/A-3 (C6-2) and C5-2 (C6-1) in part. New findings:

- **C6-2 · High · A charset gets around the form limit** (Claude): `charset=IBM037` with 5,001 values gave 200 (`&` is `0x50` there); 300 parallel 64 KB form POSTs at `-Xmx256m` gave `OutOfMemoryError`. Fixed.
- **C6-3 · Medium · Liveness stays UP after an `OutOfMemoryError`** (Claude): the application port hangs, port 8081 answers 200. Fixed with `-XX:+ExitOnOutOfMemoryError`.
- **X6-1 · Low · A GET or HEAD route can be declared as a write through the constructor** (Codex); contract 1 says GET and HEAD are reads. **Open.**
- **C6-1 · Low · A renderer with a wildcard content type (`application/*`) changes 503 to 500** (Claude). **Open.**
- **C6-4 · Low · No access log entry for a truncated body** (short `Content-Length`, incomplete chunked body) with a caller (Claude). **Open.**
- **C6-5 · Low · Module names that differ only by "-" share their environment settings** (Claude); the start error leaves one module out of the list. **Open.**
- **C6-6 · Low · `GATEWAY_MODULES_PRO_BE_…` (underscore for "-") stops the start**, although Spring binds it; the README does not say how to write the name (Claude). **Open.**
- **C6-7 · Low · A default body limit of 0 or less is accepted** (Claude); every request with a body then gets 413. **Open.**

**Round 5** (full check of SG-1 after the fixes of round 4): `mvn -B verify` 94 tests, 0 failures. Claude: 16 passed, 1 failed (AC-23), 0 code read only. Codex: 16 passed, 1 failed, 0 code read only. All earlier fixes still work, except X4-2 partly. New findings:

- **X5-1 / C5-1 · High (Codex) / Medium (Claude) · Very many parallel connections exhaust the heap**: 1,200 to 2,000 parallel requests at `-Xmx256m` gave `OutOfMemoryError` and a gateway that hangs; with 200 parallel requests it holds. **Accepted risk** (Decision log, 2026-11-10): protection by scaling and a connection limit in APISIX (SG-2).
- **C5-2 · Low · A renderer with an invalid content type changed 503 to 500** (Claude). Fixed.
- **C5-3 · Low · Route declarations not checked at start** (Claude): a DELETE declared as a read through the constructor ran without an access entry; a body limit of `Long.MAX_VALUE` let the budget counter overflow. Fixed.
- **C5-4 · Low · Spec text out of date** (Claude). Fixed.

**Round 4** (full check of SG-1 after the refinement and the refactoring): `mvn -B verify` 90 tests, 0 failures. Claude: 16 passed, 1 failed (AC-23), 0 code read only. Codex: 15 passed, 2 failed, 0 code read only. All earlier fixes still work; no regression from the refactoring. New findings, all fixed after round 4 (section 12), not verified again:

- **X4-2 · High · Parallel bodies still fill the heap** (Codex): 200 parallel 1 MiB requests at `-Xmx256m` with the default budget gave `OutOfMemoryError` and a health timeout.
- **X4-1 · Medium · HEAD from an allowed CORS origin gave 403** (Codex).
- **C4-1 · Medium · A write without a body took the full limit from the budget** (Claude): two bodiless DELETEs blocked other bodies with 503 `busy`.
- **C4-2 · Medium · A claim with the value null in `X-Userinfo` gave 500** (Claude); no access entry for a rejected request with such a caller.
- **C4-3 · Low · A renderer that throws an `Error` gave an empty answer** (Claude).
- **C4-4 · Low · Spec text: "404 of a module path"** (Claude): a path without a route has no renderer.
- **C4-5 · Low · Actuator `metrics` still exposed** (Claude): contract 5 names only `health` and `prometheus`.
- **C4-6 · Low · Anonymous list queries without an access entry** (Claude): section 3 and L-1/L-2 ask for one.

**Round 3** (fixes of round 2; partial check, because the refinement of 2026-11-10 is not built: AC-18, AC-20, AC-21, AC-23, the origin from the configuration in AC-13 and Prometheus are "not built"): `mvn -B verify` 73 tests, 0 failures. Claude: 13 passed, 0 failed, 0 code read only, 4 not built. Codex: 12 passed, 0 failed, 0 code read only, 5 not built. A-1, A-4, A-5, A-6 fixed (85,026 log lines under load, all valid JSON and in order); A-2 stays a documented limit (reads with a caller also wait). New findings, all fixed after round 3 (section 12), not verified again:

- **R-1 · High · Forms of PUT, PATCH, DELETE without a limit** (Codex High, Claude Medium): Spring's `FormContentFilter` parses them after the core; 32 parallel 1 MB forms at `-Xmx256m` gave `OutOfMemoryError`; `%GG` gave 500.
- **R-2 · Medium · The form limit counted query names, not values** (Codex): 1000 repeated query values plus 999 form values gave 200.
- **R-3 · Medium · Parallel bodies fill the heap** (Claude): 400 parallel 1 MB POSTs at `-Xmx256m`; `/health` did not answer in 5 s.
- **R-4 · Medium · A plain-text log format breaks the access log silently** (Claude): start UP, every write 503.
- **R-5 · Low · No restart after a stdout error** (Claude): liveness and readiness stayed UP.
- **R-6 · Low · An MDC key of a module removed the access entry** (Claude); the only stderr warning was used up and had the wrong text.
- **R-7 · Low · The request path as `instance` in some errors** (Claude).
- **R-8 · Low · An unknown charset dropped the form** (Claude).

**Round 2** (fixes of round 1 in the working copy): `mvn -B verify` 70 tests, 0 failures (`OpaContainerIT` against the OPA binary 1.22.0); each check ran a copy of the jar and its own harness (application classes plus test module) against real OPA and an OPA stub. Where the two checks differ, the table gives the worse result.

| AC | Result | Evidence |
|---|---|---|
| AC-1 | passed | `GatewayStartTest`; jar without test module; build without `health` fails in `module-profile` |
| AC-2 | passed | `GatewayStartTest`; jar with `GATEWAY_MODULES_DISABLED=health` gives 404; an unknown name stops the start |
| AC-3 | code read only | SG-1 has no APISIX route; proof planned in AC-15 of SG-2 (open for `/refine-spec`) |
| AC-4 | passed | `OpaContainerIT`, `DefaultGatewayStatusTest`; independent probe: required dependency down gives `/health` 503 `DOWN` and readiness 503, recovery 200 |
| AC-5 | passed | jar with OPA stopped: `DEGRADED`, 200, readiness `UP` |
| AC-6 | passed | missing and malformed caller 401; `access_token`, `access%5Ftoken`, `%61ccess_token`, `ACCESS_TOKEN` give 401; no token in the log |
| AC-7 | passed | timeout, 302, 304, 204, 500, undefined result give 503 and no data; WARN entry with cause; access entry with `listRule` |
| AC-8 | passed | 413 for POST, GET, chunked; container errors on port 8080 as RFC 9457; gaps in the format: A-5 |
| AC-9 | passed | `GatewayRoutesTest`; `TRACE` and `get` give 405 as a problem |
| AC-10 | failed | `started` and `ok` entries without body; limits hold; an appender that throws gives 503. A failed stdout, or appender errors before the first write, let a write run without an entry: A-1. Text "one entry": A-6 |
| AC-11 | passed | undeclared route needs a caller; a route with anonymous access ignores a sent `X-Userinfo` |
| AC-12 | failed | 405, CORS 403, preflight and failed list queries have entries. Wrong result after an escaped `Error` (A-4); `TRACE` has no entry (A-5) |
| AC-13 | passed | allowed origin 200; other origin and other route 403 as a problem |
| AC-17 | passed | real Rego: alice A and C, bob `[]` with 200, `?filter=B` cannot widen, carol (undefined) 503 |

Counts: 11 passed, 2 failed, 1 code read only.

Status of round 1: V-2, V-3, V-5, V-6, V-9 fixed (both checks); V-4, V-7, V-8 fixed with the new findings below; V-1 partly fixed (A-1).

#### Findings of round 2

Status: A-1, A-3, A-4, A-5 (partly) and A-6 fixed after round 2 (section 12), not verified again. A-2 and the rest of A-5 are documented limits.

**A-1 · High · A write can still run without its audit entry** (Claude N-1, N-6; Codex N-1)
(a) Steps: send stdout into a FIFO and stop its reader; POST as alice. · Actual: 200, module ran, entries lost. Cause: `PrintStream` hides the `IOException`, so Logback reports nothing. (b) Steps: a failing appender, ten reads, then a write. · Actual: 200 without an entry. Cause: Logback reports only the first 3 errors of an appender, and the listener of the core was registered at the first write. (c) Steps: one log event with a duplicate key from another logger. · Actual: every write 503 until restart, although the appender still wrote. · Expected for all: a write without an audit entry must not happen, and other loggers must not block writes.

**A-2 · Medium · Blocked stdout makes a write wait with no end** (Claude N-3)
Steps: stdout into a FIFO, reader paused. · Actual: writes wait; `/health` and the probes say UP; the writes run when the output runs again, after the callers gave up. · Expected: 503. Documented limit (decision of 2026-11-10).

**A-3 · Medium · Form parser without parameter limit; bad escape gives 500** (Claude N-2; Codex N-2)
Steps: 32 parallel form bodies of 1 MB with about 158,000 parameters at `-Xmx256m`. · Actual: `OutOfMemoryError`; the same body as `octet-stream` causes no problem. Cause: the core parsed the form itself and went around `maxParameterCount` of Tomcat (W-13). Steps: `name=%GG`, `name=%`, `name=ok&other=%zz`. · Actual: 500. · Expected: 400.

**A-4 · Medium · The audit entry says `ok` 200 when the client gets 500** (Claude N-4)
Steps: module code throws an `Error`. · Actual: 35 of 35 entries `ok` 200, client 500.

**A-5 · Low · Some errors are still not in the format of the core** (Claude N-5; Codex N-3)
A missing parameter (400), 406 and 415 had no `urn:civitas:error` type and no correlation id; Tomcat's parameter limit gave 500; `TRACE` on a route with a caller has no access entry; port 8081 shows Tomcat HTML for some errors (no version).

**A-6 · Low · AC-10 says "one entry"; a write has two** (Claude N-7)
Test name and README said "one entry" too.

#### Security check

- **Permissions:** result filter allowed and blocked with real Rego; anonymous request on a route with a caller 401; a route with anonymous access ignores a sent `X-Userinfo`. A forged `X-Userinfo` is trusted by design; protection by AC-16 and the network policy of SG-2.
- **Input:** path tricks give no bypass; encoded token names rejected; body limit for every request with a body, also chunked; XXE and DTD 400. Finding: A-3 (W-13).
- **Errors and logs:** no stack trace, class name or version in an answer; no `Server` header; no token, `Authorization`, `X-Userinfo` or body in the access log. Findings: A-1, A-2, A-4 (L-1/L-2), A-5 (W-18/W-19, Low).
- **Defaults:** start stops without OPA URL; CORS off; Actuator only `health` and `metrics` on port 8081, which works without the error page of Spring Boot. Note for SG-2: port 8081 binds to all interfaces and shows the JVM version in `jvm.info`; the network policy must keep it internal.
- **Secrets and URLs:** no secret in code or configuration; OPA address from configuration only.
- **TR-03187:** W-1/AR-14, W-2/W-3/AUT-5, W-4, W-12, W-20, W-21, AR-3/CT-1 passed; L-1/L-2 failed (A-1, A-4) and partly (A-2); W-13 partly (A-3); W-18/W-19 partly (A-5); CT-8, AR-4, AR-17 not checked (no image built, CI not run, Q-10 open).

#### Recommendation

Ready for review: yes — no Critical, High or Medium finding is open after round 10. X5-1 is an accepted risk (protection by scaling and APISIX in SG-2). Twelve Low findings stay open (list above); proposal: one follow-up work item "service gateway: start checks and edge cases". AC-23 is failed only by the Low finding C6-1. The security team reviews the core in the MR (authorization, the module mechanism with C7-1 and C9-1, the audit design with the accepted limits). Next step: `/deliver 2649`.

_Written by `/verify`, one sub-section for each work item._

### civitas-core-deployment#413

**Date:** 2026-11-19 · **Commit:** 1d3ba3b0 (civitas-core-deployment) · **Checked by:** two independent agents, Claude (C1-n) and Codex (X1-n), for Andreas Linneweber. Round 1. No Kubernetes cluster, no live APISIX and no `kyverno` CLI were available: rendering with `helmfile template` and `helm template`, the APISIX Job run in Bash with a stubbed `curl`, the gateway jar started locally with the rendered ConfigMap (Codex), the 106 gateway tests. MR !444 pipeline 3091313831: success.

| AC | Result | Evidence |
|---|---|---|
| AC-3 | not testable without a cluster | Rendering: no APISIX route maps `/health`; the internal route matches only `/upstream-check` on its own host |
| AC-14 | passed | `helmfile template` with the default list: no gateway resource, upstream or route; the selected manifests are identical to the base (both agents) |
| AC-15 | failed | Rendering is complete (check on `/health`, ingress from APISIX on 8080 only, probes on 8081), but the start of the check is not reliable: F-1 |
| AC-16 | code read only | Only the global rule `strip-forged-identity-headers` removes the headers; no echo test (F-5) |
| AC-19 | code read only | Plugin set rendered as in contract 8; the session path of `openid-connect` is open (F-4); no echo test (F-5) |
| AC-22 | failed | Settings, secret reference and target policy only for a module that is on (rendered and started); but the Secret itself (F-6) and an unknown enabled module (F-7) |
| AC-24 | not testable without a cluster | A scratch module route renders with priority 20 above FROST (0); no module route in SG-2; no echo test (F-5) |

Regression: with the gateway on, all existing APISIX payloads are identical to the base; a failed Admin API PUT still stops the Job. The 106 tests of the gateway pass.

#### Findings

**F-1 · High · The APISIX health check of the gateway does not start reliably** (X1-2 High, C1-3 Medium)
Steps: run the rendered Job with a transport failure on the first request; read the start of the checker. · Expected (AC-15): APISIX checks the gateway. · Actual: the Job sends one request without a deadline and ignores the result (`|| true`, status `000`, exit 0); a 404 from APISIX before the route is synced looks the same as the expected 404 of the gateway. The request starts a checker only in the APISIX pod that gets it (production: 2 to 10 pods); after a restart, rollout or scale-out of APISIX no pod checks until the next Helm upgrade. The upstream is one node (the Service), so the check cannot take out one bad pod. The comment on `preStopSleepSeconds` ("for APISIX to remove the pod from its upstream") is wrong for the same reason.

**F-2 · Medium · The egress of the gateway is not restricted** (X1-1 Critical)
Steps: render with the gateway on and a module target. · Expected: section 3 and AR-16: "the gateway reaches only the services of its active modules". · Actual: all policies are ingress-only; the targets accept only the gateway, but the gateway can open connections to any other destination that accepts them (also outside the cluster). Severity: Codex rated it Critical. Rated Medium here: no repository component has egress policies, and the design chose the policy at the target (Decision log, 2026-11-10); but the text of section 3 and of AR-16 promises more than the build gives. Needs a decision of the security team: egress policy for the gateway, or a corrected AR-16 text.

**F-3 · Medium · No connection limit in APISIX for the gateway routes** (C1-1)
Expected: the protection of the accepted risk "heap with very many parallel connections" (Decision log, 2026-11-10; handed over to SG-2): a connection limit in APISIX. · Actual: no `limit-conn` in the plugin set `service-gateway`, and not in the deviations.

**F-4 · Medium · The module plugin set accepts a session cookie, and gives the raw access token to the gateway** (X1-4, C1-7 Low)
Actual: `openid-connect` with `bearer_only: false` and a `session.secret` (copied from `api-template`) enables the session path, so APISIX can set `X-Userinfo` from a session cookie, not only from a bearer token; `set_access_token_header` is not set (default true), so every module gets `X-Access-Token`. Expected: bearer token or anonymous only; the gateway takes the caller only from `X-Userinfo`. Not shown in a cluster.

**F-5 · Medium · The API test routes of the dev environment for AC-16, AC-19 and AC-24 are missing** (C1-2)
Expected: section 11, test approach: the API test stack puts the plugin configuration of the gateway in front of echo services. · Actual: not built in SG-1 nor SG-2, and not in the follow-up list. The three security criteria stay "code read only".

**F-6 · Medium · AC-22: the module switch controls only the Secret reference** (X1-5 Medium, C1-5 Low)
Actual: the chart leaves out the `secretKeyRef` of a module that is off; a generated Secret (secrets component, static files) would stay. This release has no module Secret. The text in section 12 suggests a generated Secret exists in this MR; it does not, and the read-only database role per module (contract 7) is not built either. Open decision (section 12, follow-up).

**F-7 · Medium · An unknown module name with `enabled: true` and no settings is lost before the start check** (X1-6)
Steps: render a module name that is not in the image, without settings; start the jar with the rendered ConfigMap. · Expected (AC-21, AC-22): the gateway does not start and names the value. · Actual: the chart writes no key for it, `/health` answers 200; a target network policy of that entry is still rendered. The same name with `enabled: false` stops the start.

**F-8 · Medium · Switching off the module `health` makes the gateway unhealthy for APISIX** (X1-7)
Steps: `modules.health.enabled: false`, start with the rendered ConfigMap. · Actual: `/health` gives 404, the static APISIX check counts 404 as a failure. Expected: the chart rejects the combination or the check does not depend on the module.

**F-9 · Medium · Switching the gateway off again leaves its APISIX entries** (X1-9, C1-9 Low)
Actual: removing `service-gateway` from the list removes it from the Job, but the Job only sends PUTs, so route, service and plugin sets stay in APISIX; `serviceGateway.gateway.enabled: false` while the component is listed removes the pod and keeps the APISIX entries. Helmfile does not delete a release that left its state. The README describes only how to switch on. Missed edge case of section 5.

**F-10 · Medium · Metrics: no scrape set-up, no rule for meshed Prometheus, policy open to every namespace** (X1-8, C1-6 Low)
Actual: port 8081 is open to pods with the label `app.kubernetes.io/name: prometheus` in any namespace; no ServiceMonitor or PodMonitor; with Linkerd, Prometheus needs port 4143 (as in the NiFi policy), which only APISIX gets.

**F-11 · Low · The `healthCheck` block of the shared configuration chart has limits** (X1-3 Medium, C1-11)
An apostrophe in `healthCheck.path` breaks the shell quoting and stops the Job for all later routes; the block always sets `type: http` (wrong for `scheme: https`); on a closed module route the first request is denied by OPA and starts no check, so the README sentence "APISIX checks the gateway on this route too" holds only for open routes. Rated Low: the values come from files in the repository, not from callers.

**F-12 · Low · The chart alone renders the image tag `latest`** (X1-10, C1-10)
`appVersion: 'latest'` and `tag: ''`; helmfile always sets the tag. The tag is not pinned by digest, as in most components.

**F-13 · Low · The Linkerd identity control of contract 4 is not built** (C1-4)
Only network policies protect the trust in `X-Userinfo` (as for the portal backend); no Linkerd `Server` or `AuthorizationPolicy`. Not listed as a deviation.

**F-14 · Low · A caller can set the correlation id** (C1-8, plausible)
`request-id` keeps an `X-Request-Id` from the caller, and the core accepts a UUID; a caller can give audit entries the id of another request. Same on the other platform routes.

**F-15 · Low · No reserved module names against existing `/v1/` paths** (C1-12)
A module named `datasets` with priority 20 would shadow the payload API on `api.<domain>/v1/datasets/…`. Missed edge case.

#### Security check
- Permissions: own ServiceAccount without token, no RBAC; ingress only from APISIX (8080) and Prometheus (8081, metrics on); egress open (F-2); one control for the trust in the headers (F-13). Allowed and blocked tests in a cluster: open.
- Input: the forged headers are removed only by the global rule (code read); session path (F-4); correlation id (F-14).
- Errors and logs: the Job hides a failed first request (F-1); no secret in the rendered output.
- Defaults: off by default (AC-14 passed), CORS origins empty, limits from the image, 1 replica in development, 2 with PDB in production.
- Secrets and URLs: ConfigMap without credentials, module secrets only as `secretKeyRef`; `settings` would take a password without a warning; image tag not pinned by digest (F-12).
- TR-03187: AUT-3 and CT-8 met by the rendering; AR-16 and DH-3 open (F-2, F-13); W-13 and W-20 for the accepted risk open (F-3); CT-5 and DH-2 partly (F-6); AR-8, AR-12, AUT-1, AR-14, W-1 to W-4 and AUT-5 by configuration, not enforced in a test (F-4, F-5); AR-15 and CT-9 depend on Linkerd at runtime.
- Deployment requirements and Kyverno rules (by reading): met.

#### Recommendation
Ready for review: **no.** F-1 (High) makes AC-15 unreliable in production. F-2 needs a decision of the security team (Codex rated it Critical). F-3 to F-10 are Medium. AC-15, AC-16, AC-19 and AC-24 also need a deployment with the gateway on or the dev-environment test routes (F-5).

#### Round 2

**Date:** 2026-11-19 · **Commits:** 0d7bf54 (civitas-core-deployment), 27bc72d25 (civitas-core-platform) · **Checked by:** Claude (C2-n) and Codex (X2-n), independent, for Andreas Linneweber.

| AC | Result | Evidence |
|---|---|---|
| AC-3 | passed (edge test) | `/health` 404, the echo gets no request |
| AC-14 | passed (rendering) | no gateway resource; the Job adds only the DELETE calls |
| AC-15 | failed | probes on `/health` in the edge test; but X2-1 (Job reports success too early) and R2-1 (port boundary with Linkerd) |
| AC-16 | passed (edge test) | forged headers removed, with and without a token |
| AC-19 | passed (edge test, stub of OPA) | valid, anonymous allowed and denied, invalid, expired token |
| AC-22 | passed (rendering) | settings, secret reference, target policy and egress only for a module that is on |
| AC-24 | passed (edge test) | module route to the gateway, another `/v1/` path to FROST |

Round 1: F-2, F-3, F-6, F-7, F-8, F-11, F-12 fixed; F-1, F-4, F-5, F-9, F-10 partly fixed (see R2-1 to R2-6); F-13 to F-15 kept by decision.

Findings (merged):

- **R2-1 · High (C2-1 High, X2-2 Critical) · With Linkerd and metrics, the Prometheus rule on the proxy port 4143 opens the application port 8080** to labelled pods of any namespace. Rated High: no data route in SG-2; with the first data module it would be Critical.
- **R2-2 · High (X2-1) · The Job reports a reached gateway also for an answer that is not from the gateway**, and in SG-2 no module route starts the checker later.
- **R2-3 · Medium (C2-2) · The MR description describes round 1.**
- **R2-4 · Medium (X2-3) · Gaps in the assertions and the configuration of the edge test.**
- **R2-5 · Medium (X2-4) · The gateway gets the bearer token in `Authorization`.**
- **R2-6 · Medium (X2-5, C2-7) · The removal of APISIX entries misses quoted keys.**
- **R2-7 · Medium (X2-6) · Other ports break the APISIX upstream and the policies.**
- Low: C2-3 (texts of section 12), C2-4 (edge test is a copy of the deployment files), C2-5 (`limit-conn` per APISIX pod), C2-6 (egress assumptions), C2-8 (Kyverno scan in CI).

Recommendation: ready for review **no** (R2-1, R2-2).

#### Round 3

**Date:** 2026-11-19 · **Commits:** 0386ddb (civitas-core-deployment), e11fc28f3 (civitas-core-platform) · **Checked by:** Claude (C3-n) and Codex (X3-n), independent, for Andreas Linneweber. The first Codex run stopped on a content filter of the provider; the second run used a brief worded as a defensive review.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | passed (rendering, edge test) | failed (X3-1) |

Round 2: R2-1, R2-3, R2-5, R2-7 fixed; R2-2, R2-4, R2-6 partly fixed (X3-1 to X3-3).

Findings (merged):

- **X3-1 · High · The Job reports a started checker for a 503 of APISIX**, and reaches only one APISIX pod.
- **X3-2 · Medium · The edge test does not show that the internal route alone starts the check, nor the unhealthy transition.**
- **X3-3 · Medium (C3-2 Low) · A template expression in `apisix-routes.yaml` stops the APISIX rendering of installations without the gateway.**
- **X3-4 · Medium · Under Linkerd the target policy opens the proxy port 4143 of the target.**
- **X3-5 · Medium · Name overrides break the APISIX upstream or the ingress selector.**
- Low: X3-6 (token in the output of a failed test), C3-1, C3-3 (stray files in the worktree, removed), C3-4, C3-5.

Recommendation: Claude ready for review yes; Codex no (X3-1).

#### Round 4

**Date:** 2026-11-19 · **Commits:** 5a29b7f (civitas-core-deployment), 28be7c630 (civitas-core-platform) · **Checked by:** Claude (C4-n) and Codex (X4-n), independent, for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-24 | passed | passed |
| AC-15 | failed (C4-1, C4-2) | failed (X4-2, X4-3) |
| AC-22 | passed | failed (X4-5, X4-6) |

Round 3: X3-5, X3-6 fixed; X3-4 accepted; X3-1 to X3-3 partly fixed.

Findings (merged):

- **X4-1 · Critical · The APISIX configuration Job prints the Admin API answers with the client and session secrets.** Also before this change for the portal.
- **X4-2 · High, C4-1 · Medium · The checker does not start reliably; the edge test was red on the target branch.**
- **C4-2, X4-3 · Medium · The Job reports a started check for a 502 (gateway not deployed yet) or a 403.**
- **X4-4 · Medium, C4-3 · Low · Template actions in the files of the component break the removal list.**
- **X4-5 · Medium · An empty target selector or port list opens all pods or ports.**
- **X4-6 · Medium · Two module names can give the same secret environment variable.**
- **X4-7 · Medium · The APISIX access log has the query string** (pre-existing, all routes).
- Low: C4-4, C4-5.

Recommendation: ready for review **no** (both).

#### Round 5

**Date:** 2026-11-20 · **Commits:** ffd12db (civitas-core-deployment), 17c1ab35d (civitas-core-platform) · **Checked by:** Claude (C5-n) and Codex (X5-n), independent, for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-24 | passed | passed |
| AC-15 | passed, with C5-1 | failed (X5-1, X5-2) |
| AC-22 | passed | failed (X5-4) |

Round 4: X4-1, X4-6, C4-4, C4-5 fixed; X4-2 to X4-5 partly fixed; X4-7 pre-existing (section 12).

Findings (merged):

- **C5-1 Medium, X5-1 High · Both start loops reject the real 404 of the gateway** (they searched `"not-found"`, the gateway sends the type `urn:civitas:error:not-found`).
- **C5-2 Low, X5-2 High · The hook Job can pass its deadline and fail the Helm release.**
- **C5-3 Low, X5-4 Medium · A port entry without a port allows all ports.**
- **X5-3 · Medium · The removal list misses an id with a space before the colon.**
- **X5-5 · Medium · A quote in `expectBody` breaks the shared Job.**
- **X5-6 · Medium · The edge test does not run the start logic of the deployment.**
- Low: C5-4.

Recommendation: ready for review **no** (both).

#### Round 6

**Date:** 2026-11-20 · **Commits:** 97d41be (civitas-core-deployment), 43f1e40e7 (civitas-core-platform) · **Checked by:** Claude (C6-n) and Codex (X6-n), independent, for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | passed, with C6-1 | failed (X6-1 to X6-3) |

Round 5: fixed, except X5-6 and C5-1/X5-1 partly (X6-2, X6-3).

Findings (merged):

- **C6-1 Medium, X6-1 High · The unhealthy case of the edge test is not repeatable; a node in the control API does not prove probes.**
- **X6-2 · Medium · The edge test does not run the start path of the deployment through APISIX to the real gateway.**
- **X6-3 · Medium · The start loops accept the URN in another field, and `expectBody` as a pattern.**
- Low: C6-2 (ids with `_`, `.`, upper case), C6-3 (`expectStatus` not checked), C6-4 (MR text).

Recommendation: Claude ready for review yes, with C6-1 fixed; Codex no.

#### Round 7

**Date:** 2026-11-20 · **Commits:** c042beb (civitas-core-deployment), 9c6b40b8c (civitas-core-platform) · **Checked by:** Claude (C7-n) and Codex (X7-n), independent, for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | passed (network part needs a cluster) | not testable without a cluster |

Round 6: X6-1, C6-1 accepted by decision; X6-3, C6-2, C6-3 fixed or partly fixed (X7-2, X7-3); X6-2 partly fixed (X7-1); C6-4 fixed.

Findings (merged):

- **X7-1 · Medium · The probe count of the edge test included the test's own request and requests after the hook loop.**
- **X7-2 · Medium · The start loops depended on the compact JSON layout of the answer.**
- **X7-3 · Medium · The removal list missed APISIX ids with a leading `_` or `.`.**
- **X7-4 · Medium · Two target policies could get the same name after the cut at 63 characters.**
- Low: C7-1, X7-5 (README and MR named the access log for the probes), C7-2 (message of the edge test).

Recommendation: Claude ready for review yes; Codex no.

#### Round 8

**Date:** 2026-11-20 · **Commits:** 669d30a (civitas-core-deployment), b8a6ed2a2 (civitas-core-platform) · **Checked by:** Claude (C8-n) and Codex (X8-n), independent, for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 7: all fixed or partly fixed (X8-1 to X8-4).

Findings (merged):

- **X8-1 Medium, C8-2 Low · A failed scrape of the base count, or a missing control, could make the probe check of the edge test pass.**
- **X8-2 Medium, C8-1 Low · An `expectBody` of only spaces accepted any answer.**
- **X8-3 · Medium · The removal list missed the `upstreamId` of an inline YAML map.**
- **X8-4 · Medium · A module policy could get the name of a policy of the component.**

Recommendation: Claude ready for review yes; Codex no (and a cluster test of AC-15).

#### Round 9

**Date:** 2026-11-20 · **Commits:** 1561d0b (civitas-core-deployment), 7de8e91d7 (civitas-core-platform) · **Checked by:** Claude (C9-n) and Codex (X9-n), independent, for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 8: fixed or partly fixed (X9-1, X9-3).

Findings (merged):

- **X9-1 Medium, C9-1 Low · The removal list took an `upstreamId` from a comment and missed a quoted key.**
- **X9-2 · Medium · An override of the namespace of the gateway left the APISIX upstream on the default namespace.**
- **X9-3 · Medium · A missing metrics series could make the probe check pass.**
- Low: C9-2 (DELETE path not run against APISIX), C9-3 (texts).

Recommendation: Claude ready for review yes; Codex no (and a cluster test of AC-15).

#### Round 10

**Date:** 2026-11-20 · **Commits:** 182c110 (civitas-core-deployment), 2d60ea2b6 (civitas-core-platform) · **Checked by:** Claude (C10-n) and Codex (X10-n), independent, for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-3 | passed (edge test) | not testable without a cluster (X10-3) |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 9: X9-3, C9-2, C9-3 fixed; X9-1, X9-2 partly fixed (X10-1, X10-2).

Findings (merged):

- **X10-1 Medium, C10-1 Low · The removal list read `upstreamId` from inline examples in comments and from quoted texts.**
- **X10-2 · Medium · A raw value of the chart could switch off the namespace check.**
- **X10-3 · Medium · The AC-3 case did not tell the 404 of APISIX from the 404 of an upstream.**
- Low: C10-2 (limits not in one list in section 12 and section 8).

Recommendation: Claude ready for review yes; Codex no.

#### Round 11

**Date:** 2026-11-20 · **Commits:** 552c393 (civitas-core-deployment), 87b02a96d (civitas-core-platform) · **Checked by:** Claude (C11-n) and Codex (X11-n), independent, for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |
| AC-22 | passed | failed (X11-2) |

Round 10: X10-2, X10-3 fixed; X10-1, C10-1, C10-2 partly fixed (X11-1).

Findings (merged):

- **X11-1 Medium, C11-1 Low · The text search for `upstreamId` missed an inline map with quoted values and took an example in a multi-line description.**
- **X11-2 · Medium · A secret key of digits became a YAML number.**
- **X11-3 · Medium · The edge test did not show the OPA outage of section 5.**
- Low: C11-2 (MR text).

Recommendation: Claude ready for review yes; Codex no.

#### Round 12

**Date:** 2026-11-20 · **Commits:** 068f01d (civitas-core-deployment), 6f0bafa38 (civitas-core-platform) for Claude; ba8e82f and 5a999977f for Codex (run later, when the Codex workspace had credits again) · **Checked by:** Claude (C12-n) and Codex (X12-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-24 | passed | passed |
| AC-22 | passed | failed (X12-1) |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 11: X11-1, C11-1, X11-3 fixed; X11-2, C11-2 partly fixed (C12-1, C12-4).

Findings: only Low — C12-1 (number-like secret references), C12-2 (`upstreamId` only for the optional components), C12-3 (no `limit-conn` on the internal route), C12-4 (MR text). All four fixed (section 12).

Findings of Codex: X12-1 Medium (an empty secret key passes), X12-2 Medium (a declared upstream with no route that creates it), X12-3 Medium (the cleanup of a switched-off component can delete an id of a component in the list), X12-4 Medium (the `upstreamId` check skips Add-ons). Codex re-check: X11-1, C11-1, C11-2, C12-3, C12-4 fixed; X11-2 and C12-1 fixed for number-like values (X12-1); X11-3 partly fixed (no edge test for a slow OPA); C12-2 partly fixed (X12-2 to X12-4). All four X12 findings fixed (section 12).

Recommendation: Claude ready for review yes; Codex no. Open: the cluster test of the network part of AC-15.

#### Round 13

**Date:** 2026-11-20 · **Commits:** c6a817f (civitas-core-deployment), 40836cdb3 (civitas-core-platform) · **Checked by:** Claude (C13-n) and Codex (X13-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 12: all eight findings fixed (Codex: C12-2 and X12-3 partly, see X13-1 and X13-2).

Findings: X13-1 High (a route or plugin from `rawValues` with an id of the switched-off gateway is deleted by the Job; the check ran before `rawValues`), C13-1 and X13-2 Medium (a second route or another component can create the upstream object `service-gateway` and change its nodes), C13-2 Medium (regression of the X12-3 fix: no route component in the list stops the rendering), X13-3 Low (whitespace in secret references), C13-3 Low (MR text). All fixed (section 12).

Recommendation: both no (X13-1, C13-1, C13-2). Open: the cluster test of the network part of AC-15.

#### Round 14

**Date:** 2026-11-20 · **Commits:** c27ec00 (civitas-core-deployment), 30fc58bea (civitas-core-platform) · **Checked by:** Claude (C14-n) and Codex (X14-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 13: Claude all fixed; Codex X13-1, C13-2, C13-3 fixed, C13-1, X13-2, X13-3 partly (X14-1 to X14-3).

Findings: X14-1 High (the owner check read the text of `apisix-routes.yaml`, so an inactive template branch stopped a valid render), X14-2 Medium (`rawValues` could use an undeclared upstream id), X14-3 Medium (key `..password` passed), C14-1 Low (`pluginConfig` reference to a removed plugin configuration), C14-2 Low (MR pipeline red because of `prettier` in CI), C14-3 Low (stale sentence in section 12). All fixed (section 12).

Recommendation: Claude yes; Codex no (X14-1). Open: the cluster test of the network part of AC-15.

#### Round 15

**Date:** 2026-11-20 · **Commits:** c16ff2d (civitas-core-deployment), f4c94e9ce (civitas-core-platform) · **Checked by:** Claude (C15-n) and Codex (X15-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 14: all fixed (Codex: X14-2 partly, see X15-2). MR pipeline on `c16ff2d` green.

Findings: C15-1 and X15-1 Medium (the `createdBy` route was not checked for the declared `upstreamId`), X15-2 Medium (`rawValues` could set `upstreamOwners`), X15-3 Low (upstream id `Error` read as a YAML error). All fixed (section 12).

Recommendation: both no (C15-1/X15-1; Codex also X15-2). Open: the cluster test of the network part of AC-15.

#### Round 16

**Date:** 2026-11-20 · **Commits:** a85b7a3 (civitas-core-deployment), b5fc7972b (civitas-core-platform) · **Checked by:** Claude (C16-n) and Codex (X16-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 15: all fixed. MR pipeline on `a85b7a3` green; edge test 23 of 23.

Findings: X16-1 Medium (the `createdBy` route could come from another component), C16-1 Low (the `rawValues` guard also ran for the part `apisix`). Both fixed (section 12).

Recommendation: Claude yes; Codex no (X16-1). Open: the cluster test of the network part of AC-15.

#### Round 17

**Date:** 2026-11-20 · **Commits:** 810131c (civitas-core-deployment), 8b6cfd7bd (civitas-core-platform) · **Checked by:** Claude (C17-n) and Codex (X17-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 16: C16-1 fixed; X16-1 fixed (Codex: partly, see X17-2). MR pipeline on `810131c` green (`87b03f1` was red because of a yamllint line length, fixed in `810131c`).

Findings: X17-1 Medium (no Job, so no delete, when nothing else is to write), X17-2 Medium and C17-1 Low (the route owner map was an environment value that an environment can replace), X17-3 Medium (an unquoted route id `0123` became the number 83). All fixed (section 12).

Recommendation: Claude yes; Codex no. Open: the cluster test of the network part of AC-15.

#### Round 18

**Date:** 2026-11-20 · **Commits:** ee5da5b (civitas-core-deployment), 4c67bbe69 (civitas-core-platform) · **Checked by:** Claude (C18-n) and Codex (X18-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 17: X17-1, X17-3 fixed; X17-2 and C17-1 fixed, but the fix brought C18-1 and X18-1. MR pipeline on `ee5da5b` green.

Findings: X18-1 High (an Add-on route that reads a relative file stopped the APISIX render, also with the gateway off), C18-1 Medium (the `createdBy` check rendered the routes with other values than the route collection). Both fixed (section 12).

Recommendation: Claude yes with C18-1 open; Codex no (X18-1). Open: the cluster test of the network part of AC-15.

#### Round 19

**Date:** 2026-11-20 · **Commits:** 12ee7b6 (civitas-core-deployment), 9eaac0ca9 (civitas-core-platform) · **Checked by:** Claude (C19-n) and Codex (X19-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 18: X18-1 and C18-1 fixed. MR pipeline on `12ee7b6` green; edge test 23 of 23.

Findings: X19-2 High (two slow start loops can pass the Helm timeout), X19-3 Medium (the upstream of an Add-on that leaves the list stays), C19-1 and X19-1 Medium (an environment can override `ownerComponent`). X19-2 fixed; X19-3 documented as a limit; C19-1 and X19-1 accepted by the developer (Decision log, 2026-11-20).

Recommendation: both no. Decision of the developer: one last round with both agents; overrides by the environment count as accepted.

#### Round 20 (last round)

**Date:** 2026-11-20 · **Commits:** 7ea6090 (civitas-core-deployment), 81df0c8d3 (civitas-core-platform) · **Checked by:** Claude (C20-n) and Codex (X20-n) for Andreas Linneweber.

| AC | Claude | Codex |
|---|---|---|
| AC-3, AC-14, AC-16, AC-19, AC-22, AC-24 | passed | passed |
| AC-15 | partly passed (network part needs a cluster) | not testable without a cluster |

Round 19: X19-2 fixed; X19-3, C19-1, X19-1 closed by the Decision log of 2026-11-20. MR pipeline on `7ea6090` green; edge test 23 of 23.

Findings: Claude none. Codex: X20-1 High (a DELETE without a request time limit can hold the Job past the Helm timeout), X20-2 Medium (the shared deadline could leave a later route without any request). Both fixed after the round (section 12, commit `7a59183`), tested by the implementer, not checked again by the agents.

Recommendation: Claude ready for review yes; Codex no (X20-1, X20-2, both fixed since).

**End of the loop (decision of the developer, 2026-11-20, after round 19):** round 20 was the last round. Open Low findings and accepted points of #413: F-12 (tag, no digest), C2-4 (the edge test is a copy of the configuration), C2-8 (the CI Kyverno scan does not render the gateway), the hook Job with the default ServiceAccount, the Prometheus policy open to all namespaces, the correlation id, reserved module names, the APISIX checker without probes (Decision log, 2026-11-20), the trusted environment (Decision log, 2026-11-20), X19-3 (cleanup only for optional components), the deadline per container run, not per Job (C20, note), X4-7 (pre-existing, ticket proposed). Open before the merge: the cluster test of the network part of AC-15, the approval of the changed AC-22 by the Product Owner, and the review of !444.

## 14. Delivery

_Written by `/deliver`, one sub-section for each work item._

### civitas-core-platform#2649

> AI:AMBER. Written by `/deliver` on 2026-11-10.

- **MR:** https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/merge_requests/1111 (`feat/2649-service-gateway-core` → `feat/service-gateway`, reviewed and merged). The feature branch goes to `develop` with https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/merge_requests/1205, before SG-2 (no APISIX route, so no request from outside reaches the gateway). Labels `AI::AMBER`, `cop it-sec`, `cop backend`. The Product Owner approves the refined acceptance criteria (AC-18 to AC-24, the changes of 2026-11-10 and 2026-11-11) in !1205; the security team reviews the core.
- **Work item:** https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/issues/2649. It closes only when the feature branch reaches the default branch (after Q-8).
- **Follow-up work items (proposals, not filed):**
  - "Service gateway: start checks and edge cases" for the twelve open Low findings of section 13 (X6-1, C6-1, C6-4 to C6-7, C7-2, C8-1, C8-2, C8-4, C10-1, C10-2). C6-1 is the reason why AC-23 is not passed.
  - SG-2 (civitas-core-deployment#413) takes over: the API test routes for AC-19 and AC-24, at least two replicas or an HPA, `limit-conn` in APISIX, and `-XX:+ExitOnOutOfMemoryError` in `JDK_JAVA_OPTIONS` (accepted risk X5-1).

**Operator notes**

- New image `service-gateway`. The Helm component comes with SG-2 and is off by default; this MR changes nothing in a cluster.
- Configuration with secure defaults (changed on 2026-11-11: no OPA settings any more): `SERVER_MAX_HTTP_REQUEST_HEADER_SIZE` (256KB; above it 400), `GATEWAY_LIMITS_BODY_SIZE` (64KB), `GATEWAY_LIMITS_MAX_PAGE_SIZE` (500; below 1 the gateway does not start), `GATEWAY_LIMITS_BUFFERED_BODIES` (a quarter of the heap), `GATEWAY_MODULES_DISABLED` (empty), `gateway.modules.<name>.*` (settings and CORS origins per module; empty, so CORS off).
- The log format must stay structured (`LOGGING_STRUCTURED_FORMAT_CONSOLE`, default `ecs`), else the gateway does not start. Liveness is down while stdout fails. The image sets `-XX:+ExitOnOutOfMemoryError` in `JDK_JAVA_OPTIONS`; a Helm value that sets `JDK_JAVA_OPTIONS` must keep it. The image does not read `JAVA_OPTS`.
- Ports: 8080 (module routes, `/health`), 8081 (liveness, readiness, Prometheus; no APISIX route).
- Upgrade: the component is new. No migration, no data.
- Dev environment: `start-portal-dev.sh` always starts the gateway (ports 8093, 8096); `update-portal-dev.sh -g` rebuilds it.

**Documentation impact**

- Developers: `service-gateway/README.md` documents the module contract, the configuration and the access log.
- Operators: the configuration and the ports above need a page in the operator documentation when SG-2 makes the component available. Proposal: a work item in the documentation repository together with SG-2.
- Users: none. SG-1 has no route that a user can call.

**For the tester:** the scenarios marked SG-1 (`#2649`) in section 4 are the UAT test case: AC-1, AC-2, AC-4, AC-6 to AC-13, AC-17, AC-18, AC-20, AC-21, AC-23 (AC-5 was removed on 2026-11-11). AC-3 moved to SG-2.

### civitas-core-deployment#413

> AI:AMBER. Written by `/deliver` on 2026-11-20.

- **MR:** https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/merge_requests/444 (`feat/413-service-gateway-helm` → `feat/service-gateway`), labels `AI::AMBER`, `cop devops`, `cop it-sec`. The security team reviews it; the review focus is the shared APISIX configuration chart.
- **Work item:** https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/work_items/413. It closes only when the feature branch reaches the default branch.
- **AC-22:** the change of 2026-11-19 is approved by the Product Owner (2026-11-20).
- **Follow-up work items (proposals, not filed):**
  - "Service gateway: cluster test of the network boundary" — AC-15, network part: only APISIX and the kubelet reach port 8080 (NetworkPolicy and Linkerd), in a cluster with the component on.
  - "APISIX: no query string in the access log" — X4-7, pre-existing for all routes.
  - "Kyverno scan in CI with the optional components" — C2-8.
  - The open Low findings and accepted points of the end of the loop (section 13, round 20).

**Operator notes**

- New component `service-gateway`, off by default. To switch it on, add it to `components` in the environment (README of the component). Fixed namespace (`<instanceSlug>-service-gateway`, or `<instanceSlug>` with `singleNamespace`), fixed ports 8080 and 8081.
- Values of the gateway: `modules.<name>.*` (settings, CORS origins, secret references, network policies at the targets); secure defaults: CORS off, limits of the image, only the module `health`.
- Shared APISIX configuration (every installation): `apisix-upstreams.yaml` per component with `createdBy`; the route collection adds `ownerComponent`; the values `upstreamOwners`, `removedRoutes`, `removedPlugins`, `removedUpstreams` are computed and cannot be set in `rawValues`. The Job does not print Admin API answers of global rules and plugin configurations.
- Upgrade: an installation without the gateway gets 5 DELETE calls per run of the APISIX configuration Job (404, no effect). Switch off: see the README of the component (destroy the releases, then remove it from the list). No migration, no data.
- Linkerd: the hook Job needs native sidecars (section 8).

**Documentation impact**

- Operators: `components/service-gateway/README.md` in the deployment repository documents switch on and off, the health check, network, plugin set, values and module routes. The operator documentation needs a page for the service gateway (proposal from #2649: a work item in the documentation repository).
- Users: none. SG-2 has no public route; each module brings its routes.

**For the tester:** the scenarios marked SG-2 (`#413`) in section 4 are the UAT test case: AC-3, AC-14, AC-15, AC-16, AC-19, AC-22, AC-24. AC-15 (network part) needs a cluster.
