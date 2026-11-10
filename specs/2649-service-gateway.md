---
id: 2649
title: Service gateway with modules
summary: The Operator runs one HTTP service gateway between APISIX and the platform backends whose image contains only the modules that its build profile selects; APISIX authenticates and checks the call with OPA; the shared core gives every module the caller, result lists from OPA, limits, audit and health.
source: work-items
epic: none
areas: [service-gateway, helm, ci]
phase: designed
ai_label: AI::AMBER
created: 2026-11-09
updated: 2026-11-10
work_items:
  - work_item: civitas-core-platform#2649
    title: Service gateway core and the module health
    depends_on: []
    phase: implemented
  - work_item: civitas-core-deployment#413
    title: Helm component and APISIX upstream of the service gateway
    depends_on: [2649]
    phase: planned
---

# 2649 · Service gateway with modules

> AI:AMBER. Specified in the interview of 2026-11-09 and approved by the product architect on 2026-11-09. Design and the refinements of 2026-11-10 (AC-6, AC-7, AC-10, AC-11, AC-12, AC-16, AC-17) approved by the product architect on 2026-11-10. The spec lives on the branch `feat/service-gateway`. The MRs of SG-1 and SG-2 merge into `feat/service-gateway` (in each repository), not into `develop`. Work items: civitas-core-platform#2649 (SG-1) and civitas-core-deployment#413 (SG-2). The drafts they were filed from are in [2649-service-gateway.work-items.md](2649-service-gateway.work-items.md).

## 1. Problem and goal

Several features need an HTTP service between APISIX and a backend or a database that the portal backend must not serve: first the metadata interfaces (DCAT-AP, CSW, search; NGSI-Interfaces, ...), later other interfaces that read or write. Today each such feature would need its own service with its own security setup, image, chart and pipeline, or it would go into the portal backend and put external load on the management API.

After this feature, one service gateway exists. Authentication and the access check of the call stay in APISIX, as for the portal backend. The gateway holds the shared parts once: the caller that APISIX gives, the lists from OPA with which a module filters its result, limits, error format, logging, health and metrics. Each functional interface is a module. A build profile selects the modules of an image. The first module, `health`, proves the module contract and gives an internal status endpoint.

## 2. User stories

- As an **Operator**, I want one gateway image whose modules I can see and switch off, so that I run only the interfaces that my installation needs.
- As an **Operator**, I want an internal status endpoint of the gateway, so that Kubernetes and the APISIX health check see whether the gateway and the services it depends on answer, and I find the cause when the gateway is degraded. The endpoint is not reachable from outside. It reports only the gateway and its own dependencies, not the other platform components.
- As a **Developer of another service provider**, I want a documented module contract, so that I add an interface as a module without a change to the core or to other modules.

## 3. Scope

### In scope

- The service gateway as a new Spring Boot application in `civitas-core-platform`, with:
  - the core: module contract, the caller from the header `X-Userinfo` that APISIX sets after its token check (the gateway checks no token), a query for result lists from OPA (for example the readable scopes) with which a module filters its result, request limits, error format, logging, liveness and readiness, metrics;
  - secure defaults of the core: a route needs a caller unless its module declares it as public; every request on such a route, every list query with its result and every request without a caller goes into the access log; a list query that fails gives an error, never an unfiltered result; CORS is off unless a module switches it on for a route with a list of origins; a token in the URL is rejected; a hardened XML parser (no external entities, no DTD) for modules that read XML;
  - module selection: a build profile selects the modules in the image; a configuration switch can switch off a module in the image, but cannot add one;
  - read and write requests: the core accepts all HTTP methods; each module declares its routes and methods, and the Operation (read or write) of each route goes into the list query and the access log;
  - rules for writes in the core: a body size limit per route with a secure default; for each write, the entry in the access log is the audit entry (caller, route, Operation, result, correlation id, no body); the access log is a structured log with its own marker, not a separate store. Idempotency and transactions over more than one backend are the task of each module;
  - the module `health`: an internal status endpoint, not reachable through APISIX;
  - a test module, only on the test classpath and in no image: one route that needs a caller, one route that filters its result with a list from OPA, one POST route, one route declared as public, one route without a declaration, one route with CORS. It proves AC-6, AC-7, AC-10 to AC-13 and AC-17 and is the example of the module contract;
  - container image and CI jobs.
- The Helm component in `civitas-core-deployment`, with the APISIX upstream and its health check, and the APISIX plugin sets for routes to the gateway: with a caller (`openid-connect` checks the token and sets `X-Userinfo`; `opa` checks the route) and public (APISIX removes `X-Userinfo`).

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
| civitas-core-deployment#413 (SG-2) | Helm component, APISIX upstream with health check, APISIX plugin sets, network policies, values | #2649 | `feat/service-gateway` of `civitas-core-deployment` | The Operator can switch on the gateway. Off by default. No public route yet. |

`develop` does not change through this feature. The merge of the feature branches into `develop` is a separate decision later (Q-8).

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

  # AC-3 · SG-1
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

  # AC-5 · SG-1
  Scenario: OPA does not answer
    Given OPA does not answer
    When the internal caller requests the health endpoint
    Then the overall status is "DEGRADED"
    And the status of the dependency OPA is "DOWN"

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

  # AC-7 · SG-1
  Scenario: OPA does not answer during a list query
    Given the test module with a route that filters its result with a list from OPA
    And OPA does not answer within the timeout
    When the caller requests the route
    Then the caller gets 503 and no data
    And the gateway logs the failed list query with the correlation id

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
    Then the access log contains one entry with caller, route, Operation "write", result and correlation id
    And the entry does not contain the body
    When the caller sends a body larger than the limit of the route
    Then the caller gets 413 and the code of the module is not called

  # AC-11 · SG-1
  Scenario: Deny by default
    Given the test module has a route without a declaration of access
    When a request without a caller reaches the route
    Then the caller gets 401
    When a request with a caller from APISIX reaches the route
    Then the module code is called with that caller
    And a route that the test module declares as public answers without a caller

  # AC-12 · SG-1
  Scenario: Every request on a route with a caller is in the access log
    When a request with a caller gets a list from OPA
    And OPA does not answer to the list query of another request
    And a third request without a caller reaches a route that needs a caller
    Then the access log contains one entry for each of the three requests
    And each entry contains caller (or "anonymous"), route, Operation, result and correlation id
    And no entry contains a token, the Authorization header or a body

  # AC-13 · SG-1
  Scenario: CORS only where a module switches it on
    Given the test module switches on CORS for one route with the origin "https://allowed.example"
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

  # AC-16 · SG-2
  Scenario: APISIX removes a forged caller
    Given the Operator switched on the service gateway
    When a caller outside the cluster sends a request with the header "X-Userinfo" on a public route to the gateway
    Then the request reaches the gateway without the header "X-Userinfo"

  # AC-17 · SG-1
  Scenario: A module shows only what the list from OPA allows
    Given the test module with a route that returns the entries "A", "B" and "C" filtered with a list from OPA
    When OPA gives the caller the list "A" and "C"
    Then the caller gets the entries "A" and "C" and not "B"
    When OPA gives the caller an empty list
    Then the caller gets no entries and no error
    When the caller adds a filter for "B" to the request
    Then the caller still gets no entry "B"
```

## 5. Edge cases

- **No module in the profile:** the build fails. An image without a module has no purpose.
- **Two modules claim the same path prefix:** the gateway does not start and names both modules.
- **Unknown module name in the switch:** the gateway does not start and names the value. A typo must not run an unwanted module silently (same rule as `adapters` in the config adapter).
- **Dependency of a module is down at start** (for example the database of a later metadata module): the gateway starts; readiness is "not ready" until the dependency answers. The core itself has no dependency except OPA.
- **A module brings a public route with the same path as the health endpoint:** the gateway does not start. The health path is reserved.
- **OPA is slow:** the list query has a timeout. After the timeout the gateway answers 503, never with an unfiltered result.
- **Write request to a route that a module declares as read-only:** 405, and the module code is not called.
- **Write request with a decision that depends on the request content** (for example a move of a Dataset to another Data pool): APISIX gives the facts from the body to OPA (draft ADR civitas-connect/civitas-core/documentation#199). The module gives no facts to OPA.
- **A module reads XML with an external entity or a DTD:** the hardened parser of the core rejects it with 400. Unit test in SG-1, because SG-1 has no XML route.
- **Audit entry cannot be written** (for example the log output is blocked): the write request fails with 503 and the module code is not called. A write without an audit entry must not happen.
- **Upgrade:** the gateway is new. No data, no migration.

## 6. Permissions and Tenant boundary

| Operation | Resource | Scope | Allowed for | Blocked for |
|---|---|---|---|---|
| read status | service gateway health | platform | callers in the cluster network that the network policy allows (APISIX, kubelet) | every caller outside the cluster, other pods |

No change to Permissions and Roles. The health endpoint has no login and no OPA check; the network policy and the missing APISIX route protect it. The routes of later modules bring their own Permissions: an entry in the permission map for the route check in APISIX, and a list rule for the result filter. AC-17 is the allowed and blocked scenario of the result filter with the test module.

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
| AR-14, W-1 | All mechanisms on by default. A route that does not say otherwise needs a caller. A public route must be declared as public in the module. APISIX denies a route that has no entry in the permission map of OPA. | core, SG-2 | AC-11 |
| AR-15, CT-9, AR-13 | Traffic between pods is encrypted by the service mesh (ADR 024). The gateway has no connection to Keycloak. | SG-2 | AC-15 |
| AR-16, DH-3 | Only APISIX and the kubelet reach the gateway. The gateway trusts `X-Userinfo` only because of this. APISIX removes a `X-Userinfo` that a caller sends. The gateway reaches only OPA and the services of its active modules. | SG-2 | AC-15, AC-16 |
| AR-17 | Image built and signed by the existing CI pipeline. | core | CI |
| AUT-1 | APISIX checks tokens of the same Keycloak realm with the same trust level as for the portal backend. No other login method (no API keys, no basic auth). | SG-2, module | AC-6 |
| AUT-6, W-8 | The gateway keeps no sessions and cannot revoke a token. It relies on short-lived tokens from Keycloak. A revoked Assignment takes effect at once, because APISIX asks OPA on each request and the gateway asks for each list without a cache. | core, Operator | AC-7 |
| AR-5, AR-6, W-7 | Not applicable: the gateway creates no sessions. | — | — |
| CT-2, CT-3, CT-4, CT-8 | Image from the pinned Temurin Alpine base, as the other Java images; Trivy scan in CI; runs as a non-root user. | core | CI |
| CT-5, DH-2 | No secrets in the image. Secrets (for example database passwords of modules) come at runtime from Kubernetes Secrets. | SG-2 | AC-15 |
| L-1, L-2 | The core logs every request on a route with a caller, every list query with its result and every request without a caller, with caller, route, Operation and correlation id. APISIX logs the failed logins and the denied route checks. The audit entry of a write (AC-10) is one of these entries. | core, SG-2 | AC-12 |
| L-3 | Logs go to stdout. The Operator collects and protects them. | Operator | — |
| L-4, W-21 | No token, no `Authorization` header and no body in the logs. A token in the URL (query parameter) is rejected. | core | AC-6, AC-12 |
| W-2, W-3, AUT-5 | One access control mechanism: OPA. APISIX checks the call, as for the portal backend; the gateway filters the result with lists from OPA. The module does not decide itself. | core, SG-2 | AC-7, AC-17 |
| W-4 | CORS is off by default. A module switches it on per route with an explicit list of origins (later for example CSW for the Masterportal). | core | AC-13 |
| W-5, W-6 | The gateway serves no files and no directory listing. | core | review |
| W-9, W-13 | Modules with a database use prepared statements. The core gives a maximum page size that a module cannot exceed. | module, core | module |
| W-10, W-12, W-15 | Request bodies are read only into declared types; no polymorphic deserialization. the core gives a hardened XML parser (no external entities, no DTD) for modules that read XML. | core | unit test |
| W-16 | The gateway calls only configured addresses. No address comes from a request. | core | review |
| W-18, W-19 | Errors in RFC 9457 without stack traces, class names or versions. No `Server` header with version. The health endpoint with details is internal only. | core | AC-3, AC-8 |
| W-20 | Only the methods that a module declares are allowed; all others give 405. `TRACE` is off. | core | AC-9 |

### Triggers from the Secure Development Guide ("When to involve security")

- **Authentication and authorization:** APISIX checks the tokens and the routes; the core takes the caller from APISIX and asks OPA for the result lists of every module.
- **New external integration and plugin mechanism:** the gateway is a new entry point behind APISIX, and the module contract is a plugin mechanism.

The security team reviews the spec and the core in the MR of SG-1.

### Personal data

None in SG-1. The access log contains the user id of an authenticated caller (L-2). That is personal data; ADR 034 decides how long it stays and who reads it.

### Secure defaults

- The gateway is off in the Helm values.
- A route needs a caller, unless the module declares it as public. APISIX checks it with OPA.
- An invalid token gives 401 in APISIX; a missing caller gives 401 in the gateway; never anonymous access.
- APISIX removes a `X-Userinfo` that a caller sends.
- OPA timeout or error gives "deny" in APISIX and 503 for a list query in the gateway, never an unfiltered result.
- Request limits and the maximum page size are on.
- CORS is off.
- The health endpoint has no public route; the network policy allows only APISIX and the kubelet.

## 8. Operator impact

- New component `service-gateway` in `civitas-core-deployment`, off by default. Values: switch on/off, modules that are off, OPA address, limits, resources. Secure default for each, see section 7.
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
- [ ] Q-8: ADR amendment to ADR 023: the service gateway asks OPA directly for result lists (OPA stays the only PDP, APISIX stays the PEP for the call); its module routes use `/v1/<module>/` on `api.<domain>` (ADR 040). It complements the draft ADR documentation#199 (facts from the body in APISIX). Owner: architecture board. Filed as civitas-connect/civitas-core/documentation#203 on 2026-11-10. The merge of `feat/service-gateway` into `develop` waits for the decision.
- [x] Q-9: Audience of the gateway? — Not needed: APISIX checks the token (Decision log, 2026-11-10).
- [ ] Q-10: Section 7 does not match the CI of today: AR-17 says "image signed", but the CI has no image signing; AR-4/ORG-6 say "SBOM (CycloneDX)", and Syft writes it, but its upload is off (issue 728). Correct section 7 with `/refine-spec`, or the security team confirms that this is enough for level 1.
- [x] Q-11: APISIX keeps the authentication, and the work items merge into `feat/service-gateway` (Decision log, 2026-11-10). With `/refine-spec`: sections 1 and 3 (no login in the core; the caller comes from APISIX; the Work items table names the target branch), AC-6 (token check in APISIX, the gateway checks `X-Userinfo`), AC-11 ("no token" becomes "no caller"), AC-12 (the failed login is in the APISIX log), section 7 (AR-8, AR-12, AUT-1, AR-15 and L-2 move from "core" to APISIX and SG-2). → Done with `/refine-spec`: sections 1, 3, 4 (AC-6, AC-11, AC-12, new AC-16), 6 unchanged, 7 (2026-11-10).
- [ ] Q-12: Prometheus endpoint of the gateway. It needs the new dependency `micrometer-registry-prometheus`; SG-1 exposes the Actuator endpoint `metrics` instead (section 12). Decide: add the dependency (and the same for the portal backend?), or keep `metrics`.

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
| 2026-11-10 | The direct OPA call of the gateway is a deviation from ADR 023. A `type::adr` work item proposes an amendment; the merge of `feat/service-gateway` into `develop` waits for the decision of the architecture board | ADR 023 makes APISIX the only PEP. A second PEP and a new network path to OPA change the authorization architecture. | Product architect |
| 2026-11-10 | AC-15 through an internal APISIX route `service-gateway-upstream-check` (internal host, path without a handler, 404) and one request from the configuration Job after its creation | APISIX starts an active health check only with the first request on an upstream. Without a route, the check would be configured but not run. | Product architect |
| 2026-11-10 | Own Maven build `service-gateway/` with the modules api, core, module-health, module-test and application; modules depend only on the api (Maven Enforcer) | Same layout as `config-adapter`; no root pom in the repository. The rule makes "a module cannot reach another module" a build error. | Product architect |
| 2026-11-10 | APISIX keeps the authentication (`openid-connect`); the gateway checks no token and takes the caller from `X-Userinfo`. Only the authorization is new code in the gateway | Same split as for the portal backend and in ADR 023. No Keycloak connection and no token code in the gateway. Needs two controls in SG-2: only APISIX reaches the gateway, and APISIX removes a forged `X-Userinfo`. | Product architect |
| 2026-11-10 | Access modes only `authenticated` (default) and `public`; no mode `optional` | With the authentication in APISIX, the gateway sees only "caller or no caller". Whether the CSW serves callers with and without a token (metadata D7) is decided by its APISIX route. The metadata spec adds a mode if it needs one; the contract needs no backward compatibility. | Product architect |
| 2026-11-10 | SG-1 and SG-2 merge only into `feat/service-gateway` of their repository, also the code; `develop` does not change through this feature | The feature stays together until the ADR amendment and the corrected spec are ready. | Product architect |
| 2026-11-10 | OPA input with the caller from `X-Userinfo`, module, route, Operation and facts; policy `civitas/gateway/<module>/allow`; a query with a result for rules such as `readable_scopes`; timeout 2 s, no retry, no cache | Fits metadata O-01. Only `true` is allow (fail closed). No production Rego in SG-1: an undefined result is deny. | Product architect |
| 2026-11-10 | `/health` on the application port in the module `health`; probes and metrics with Actuator on a separate management port; OPA down gives `DEGRADED` and does not change readiness | The APISIX check needs the upstream port. Public routes still work without OPA. Readiness depends only on required dependencies of modules. | Product architect |
| 2026-11-10 | Access log as JSON under the logger `civitas.access`, with the structured logging of Spring Boot; written synchronously; a write gets 503 when the appender does not run | No new dependency (principle 7). Implements the edge case "audit entry cannot be written". | Product architect |
| 2026-11-10 | AC-6 split: SG-1 tests the gateway part (no or a malformed `X-Userinfo` gives 401, token in the URL gives 401); new AC-16 (SG-2): APISIX removes a forged `X-Userinfo`. The token check of APISIX is proven with the first module route that needs a caller | APISIX keeps the authentication. SG-1 and SG-2 have no route that needs a caller; the internal route of SG-2 uses the public plugin set and so can prove AC-16. | Product architect |
| 2026-11-10 | APISIX checks the call (route check with `opa`; facts from the body after documentation#199). The gateway asks OPA only for result lists and filters with them (documentation#203). This replaces the route check `civitas/gateway/<module>/allow` and the hook for facts from the body of the entries of 2026-11-09 and 2026-11-10. AC-7, AC-10, AC-11 and AC-12 changed; new AC-17 | #199 works on the way into the platform, #203 on the way out. One place for each check. ADR 023 stays true for the call. | Product architect |
| 2026-11-10 | Spec approved with the design (section 11) and the refinements of 2026-11-10 | The approval is given in the conversation, not in an MR: no MR exists yet. The review of the SG-1 MR stays the place for the review by the security team. | Product architect |
| 2026-11-10 | No new runtime library. The HTTP client of Spring for OPA; no Spring Security resource server, because APISIX checks the token | AR-12 and the Secure Development Guide, "Dependencies". | Product architect |

---
<!-- The sections below are written by later phases. Leave the headings. -->

## 11. Design

> AI:AMBER. Written by `/design` on 2026-11-10 from the code of `develop` (245cf0d5c) and of `civitas-core-deployment`. Changed the same day: APISIX keeps the authentication; no access mode `optional`; merges only into `feat/service-gateway`. Depends on the ADR amendment in Q-8. Sections 1, 3, 4 and 7 follow the authentication change since `/refine-spec` of 2026-11-10 (Q-11). Changed again the same day: APISIX checks the call, and the gateway asks OPA only for result lists.

### Affected components

| Area | Component | Kind of change | Work item |
|---|---|---|---|
| service-gateway | `service-gateway/` in `civitas-core-platform`, an own Maven build like `config-adapter` (no root pom) | New | SG-1 |
| service-gateway | `service-gateway-api`: the module contract | New | SG-1 |
| service-gateway | `service-gateway-core`: caller from APISIX, OPA client, route table, limits, CORS, errors, access log, correlation id, XML parser, health of the core | New | SG-1 |
| service-gateway | `service-gateway-module-health`: the module `health` | New | SG-1 |
| service-gateway | `service-gateway-module-test`: the test module, a test dependency only | New | SG-1 |
| service-gateway | `service-gateway-application`: main class, build profiles, Dockerfile | New | SG-1 |
| ci | `.gitlab/ci/service-gateway.yml`, an include in `.gitlab-ci.yml`, a `.maven-service-gateway` cache in `maven.yml`, an entry in the `setup-version` loop | New and changed | SG-1 |
| dev-environment | A compose file that starts the gateway with the OPA of `docker-compose.authz.yml` | New | SG-1 |
| authz | No change. No Rego and no permission map entries for the gateway in SG-1 (see Contracts, OPA) | — | — |
| helm | `components/service-gateway/` in `civitas-core-deployment`, made from `template-component/`: chart, values, `images.yaml`, `apisix-routes.yaml`, `networkpolicies.yaml` and `networkpolicies-linkerd.yaml` | New | SG-2 |
| helm | `defaults/environment/global.yaml`: list the component, off by default | Changed | SG-2 |
| helm | `components/apisix/charts/configuration`: optional health check of an upstream; one request through a route after its creation | Changed, backward compatible | SG-2 |
| helm | `components/service-gateway/apisix-plugins.yaml`: the plugin sets for routes to the gateway (with a caller and public) | New | SG-2 |
| helm | `components/authz/networkpolicies.yaml`: OPA accepts the service gateway as a second client | Changed | SG-2 |

### Contracts

**1. Module contract** (`service-gateway-api`, for the developers of modules). New. It is internal to the build, and all modules are released together with the core, so it needs no backward compatibility (AGENTS.md, one release).

- A module is one Maven module with one Spring Boot auto-configuration. It depends on `service-gateway-api` only, never on `service-gateway-core` or on another module. A Maven Enforcer rule in the build of each module stops a build that breaks this.
- A module gives the core one module descriptor:
  - the name (short, kebab-case, the same as in the switch and in the start log);
  - the path prefix `/v1/<name>/`; the core reserves `/health` and everything outside `/v1/`;
  - the routes: path pattern, HTTP methods, Operation (`read` or `write`), access mode (`authenticated` or `public`), body size limit (only when it differs from the default), allowed CORS origins (empty by default);
  - the dependencies of the module for health and readiness (for example its database).
- Access modes: `authenticated` (default: a caller from APISIX; APISIX has checked the route with OPA) and `public` (no caller). The gateway checks no token and no route; APISIX does both (see 4 and 8).
- The module code are normal Spring MVC controllers. At start, the core compares the controller mappings with the descriptors. The gateway does not start when a mapping is outside the prefix of its module, when two modules claim the same prefix, or when a module maps a reserved path. A mapping without a route declaration gets the default (`authenticated`, Operation from the method: `GET`/`HEAD` = `read`, all others = `write`), as AC-11 requires.
- A module filters its result with a list from OPA (see 3). The list is applied outside the filters that a caller can set, so a user filter cannot widen it (AC-17).
- The core gives the module these services: the caller from APISIX (id and claims, or anonymous on a public route), the correlation id, the list query to OPA (see 3), the hardened XML parser, and the maximum page size.

**2. Module selection.** New.

- Build profile: a Maven profile in `service-gateway-application` per combination. `health` is the default profile. Later features add for example `metadata` and `all`. A Maven Enforcer rule stops a build without a module profile.
- Switch: the value `gateway.modules.disabled` (environment `GATEWAY_MODULES_DISABLED`), a list of names. Empty by default. An unknown name stops the start and names the value (same as `adapters` in the config adapter). There is no switch to add a module.

**3. OPA** (gateway → OPA). New for the platform: today only APISIX calls OPA (ADR 023). This is the ADR amendment of Q-8 (documentation#203).

- The gateway asks OPA only for result lists. The check of the call stays in APISIX (see 8).
- The core calls the OPA data API at the configured address with a timeout (default 2 seconds, no retry, no cache, so a revoked Assignment takes effect at once).
- List query: a module asks a named rule `civitas/gateway/<module>/<rule>` (for example `readable_scopes` of the metadata, O-01). Input: the caller (id and claims from `X-Userinfo`), the module, the route pattern, the Operation, the path parameters and the correlation id. OPA reads Groups and Assignments through the existing `user_context_fetcher`, not from the token. The result is the list in the response body; an empty list is a valid result.
- Fail closed: no answer in time, an error or an undefined result gives 503 to the caller, never an unfiltered result (AC-7). The core gives the module no result in this case.
- SG-1 adds no Rego to `authz/`. The first productive module brings its list rules and their OPA tests. The tests of SG-1 use their own test policy.

**4. HTTP behaviour for callers** (APISIX → gateway). New.

- Errors in RFC 9457 (`application/problem+json`, type `urn:civitas:error:<CODE>`, as `SecurityExceptionHandler` of the portal backend), without stack trace, class names or versions. No `Server` header with a version.
- Correlation id: the core takes `X-Request-Id` from APISIX when it is a UUID; otherwise it makes a new one. It is in the response header, in each problem response and in each log entry.
- A query parameter `access_token` gives 401 on every route, also on public routes (W-21).
- Undeclared method on a declared path: 405. `TRACE` is off. A body above the limit: 413 before the module code (default 1 MB).
- Authentication: APISIX checks the token with the plugin `openid-connect`, as for the portal backend (ADR 023), and sets `X-Userinfo` (claims as Base64 JSON). The gateway checks no token and has no connection to Keycloak. It takes the caller only from `X-Userinfo`: id from `sub`, the claims for OPA. On an `authenticated` route, a missing or malformed `X-Userinfo` gives 401 before OPA. On a `public` route, the core ignores `X-Userinfo`.
- The gateway trusts `X-Userinfo` only because of two controls in SG-2: only APISIX can reach the gateway (network policy, Linkerd identity), and every APISIX route to the gateway that has no `openid-connect` removes `X-Userinfo` from the request (`proxy-rewrite`); on routes with `openid-connect` the plugin sets the header.

**5. Health endpoint** (APISIX, kubelet → gateway). New.

- `GET /health` on the application port, served by the module `health`. Access mode `public`; it is protected by the network policy and by the missing public route.
- Answer: overall status `UP`, `DEGRADED` or `DOWN`, and the status of each dependency (today OPA; later the dependencies of the active modules). HTTP 200 for `UP` and `DEGRADED`, 503 for `DOWN`. No versions, no addresses, no error texts.
- Rule: OPA down gives `DEGRADED`, because public routes and routes without a list query still work, and routes with a list query answer 503. A dependency that a module declares as required gives `DOWN`.
- Liveness and readiness: Spring Boot Actuator on a separate management port, with only `health` (probes) and `prometheus`. Readiness is "not ready" while a required dependency of a module does not answer. OPA does not change readiness.

**6. Access log** (gateway → log collection of the Operator). New.

- One JSON entry for each request on a route with a caller and for each request without a caller on such a route, under the logger `civitas.access`: time, correlation id, caller id or `anonymous`, module, route pattern, method, Operation, list query (rule and number of entries, not the entries), result (`ok`, `unauthenticated`, `error`), HTTP status, duration. Never a token, an `Authorization` header, a query string or a body. Values are escaped (`Encode.forJava`, as the backend).
- All logs are JSON on stdout, through the structured logging of Spring Boot (no new dependency), with the fields of ADR 034.
- For a write, this entry is the audit entry. The core writes it synchronously. When the access log appender does not run, a write request gets 503 before the module code.

**7. Helm values** (`civitas-core-deployment`, SG-2). New, backward compatible: the component is off.

- `service-gateway.service-gateway.enabled: false`.
- Values: disabled modules, OPA address, OPA timeout, body limit, maximum page size, resources, replicas.
- Secure default for each value as in section 7.

**8. APISIX** (SG-2). Changed and backward compatible.

- The configuration chart gets an optional health check block per route entry: active check, path, interval, healthy and unhealthy thresholds. Entries without the block stay as today.
- The service gateway gets one internal route `service-gateway-upstream-check`: the host `service-gateway.internal` (no DNS entry, no certificate), the URI `/upstream-check`, and the plugin `request-id`. The gateway answers 404 on this path, because no module declares it. The route only gives APISIX an upstream on which it can run the health check on `/health`.
- After it creates this route, the configuration Job sends one request through the route, so that APISIX starts the check (APISIX starts a check only with the first request on the upstream).
- Plugin sets for the routes of later modules, in `apisix-plugins.yaml`: `authenticated` = `openid-connect` (bearer only, sets `X-Userinfo`), `opa` (policy `civitas/authz/decision` as for the portal backend, a backend id per module, no scope headers upstream) and `request-id`; when documentation#199 is accepted, its plugin for facts from the body on the routes that need them. `public` = `proxy-rewrite` (removes `X-Userinfo`) and `request-id`. The internal route uses the set `public`.
- Each module route with a caller needs an entry in the permission map `authz/rego/data/backends/<backend id>/data.json`. Without it, OPA denies the route (`unknown_endpoint`). The entries come with each module.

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
    alt authenticated route
        A->>K: check token (openid-connect, 401 if invalid)
        A->>O: civitas/authz/decision (route, method, caller)
        O-->>A: allow / deny (403)
        A->>G: forward with X-Request-Id and X-Userinfo
    else public route
        A->>G: forward with X-Request-Id, X-Userinfo removed
    end
    G->>G: route table: 404 unknown, 405 method, 413 size, 401 token in URL
    alt route is not public
        G->>G: caller from X-Userinfo (401 if missing)
    end
    G->>M: call module code
    opt module filters its result
        M->>G: list query
        G->>O: civitas/gateway/<module>/<rule> (caller, route, Operation)
        O-->>G: list / no answer (503)
        G-->>M: list
    end
    M-->>G: filtered result
    G->>G: access log entry (ok / unauthenticated / error)
    G-->>A: answer or RFC 9457 problem
    A-->>C: answer

    Note over A,G: Internal only: APISIX health check and kubelet<br/>GET /health on the gateway, no public route
```

### Architecture check

| ADR or principle | How the design follows it |
|---|---|
| ADR 009 Spring Boot | Same framework and version as the portal backend (Spring Boot 4.1.2, Java 25). |
| ADR 014 APISIX | All external access goes through APISIX. The gateway has no Ingress. |
| ADR 023 OPA as PDP, APISIX as PEP | APISIX keeps the authentication (`openid-connect`) and the check of the call (`opa`), as the ADR says. **Deviation:** the gateway asks OPA directly for result lists instead of reading them from headers. OPA stays the only PDP, and the gateway has no authorization logic of its own. Reason: the decision of the metadata spec (07, O-01); scopes in headers fail at about 700–800 scopes per user. Decision: the architecture board, through documentation#203 (Q-8), together with documentation#199. |
| ADR 024 Linkerd | The gateway uses no mesh API. Traffic to OPA and from APISIX is mTLS when the mesh is on. The Linkerd variant of the network policies opens the proxy ports, as for the portal backend. |
| ADR 034 Logging | JSON on stdout, correlation id, no secrets, consistent levels. |
| ADR 035 Interface standards | REST, JSON, RFC 9457. Each module uses the standard of its domain (for example DCAT-AP, CSW). |
| ADR 040 Data and management APIs | Later module routes on `api.<domain>`, data plane. The prefix `/v1/<module>/` is not the form `/v1/datasets/{uuid}/{api}` of ADR 040, because a module like a catalog feed is not about one Dataset. Recorded in the Decision log of 2026-11-09; the ADR amendment (Q-8) names it too. |
| ADR 044 Rules in the backend | Not affected. The gateway puts no business rules into Java; OPA decides. Facts from the body go to OPA through APISIX (documentation#199). |
| Principle 3, modular design | The core is minimal; each function is a module, it can be switched off, and a module cannot reach another module. |
| Principle 6, cloud native | Stateless, so it scales horizontally. Probes, a container image, Helm. |
| Principle 7, standard before custom | Authentication with the APISIX plugin `openid-connect`; Actuator and the structured logging of Spring Boot. Own code only for the route table, the caller from `X-Userinfo`, the OPA client (a few calls with the HTTP client of Spring) and the access log. No new library in the runtime. |
| Principle 9, consistency | Same stack, same image base and same CI chain as the portal backend. |
| Principle 11 and the Security Architecture Principles | See the threat check. |

### Threat check

| Entry point or data flow | Who can reach it | What an attacker gains | Control | TR-03187 |
|---|---|---|---|---|
| Module routes (from the first module on) | Anyone on the internet, through APISIX | Data of a module without permission | Token check and route check in APISIX (`openid-connect`, `opa`; no permission map entry is deny); in the gateway 401 without a caller, result filter with the list from OPA outside the user filter, fail closed on timeout | AR-8, AR-14, W-1, W-2, AUT-1 |
| `X-Userinfo` | Anyone who sends the header to APISIX; any pod that reaches the gateway | The identity of another user | APISIX sets the header after the token check or removes it (`proxy-rewrite`); only APISIX reaches the gateway (network policy, Linkerd identity); OPA reads Groups and Assignments from the authz repository, not from the header | AR-16, AR-8, DH-3 |
| Same | Same | Denial of service | Body limit, maximum page size, timeouts; rate limits stay in APISIX | W-13, W-20 |
| Same | Same | Token theft through logs or URL | Token in the URL is rejected; no token, header or body in the log | L-4, W-21 |
| Same | Same | Code execution through input | Only declared types, no polymorphic deserialization, hardened XML parser | W-10, W-12, W-15 |
| Same | Browser of a third party | Requests with the session of a user | CORS off; only per route with a list of origins. Bearer token, no cookie | W-4 |
| Internal route `service-gateway-upstream-check` | Anyone who sets the host header `service-gateway.internal` | Nothing: the gateway answers 404 | No module declares the path; the reserved paths are outside `/v1/` | AR-16 |
| `GET /health` | APISIX and the kubelet (network policy) | Status of dependencies | No public route; no versions, addresses or error texts in the answer | W-18, W-19, AR-16 |
| Management port (probes, metrics) | The kubelet; Prometheus only when the Operator opens it | Internal metrics | Separate port, not in the APISIX upstream, network policy | AR-16, DH-3 |
| Gateway → OPA | The gateway pod only | A forged or missing list | Fixed address from configuration, mTLS through the mesh; no answer, an error or an undefined result is 503, never an unfiltered result | W-16, AR-15 |
| Module contract (plugin mechanism) | Developers at build time | Code in the image | Modules only from the build profile, no load at runtime, test module in no image, normal code review | AR-3, CT-1 |

### Test approach

| AC | Level | How |
|---|---|---|
| AC-1 | Integration | Start test of the application with the profile `health`: the start log lists `health`; a path of a module that is not in the image gives 404. A build test without a module profile fails. |
| AC-2 | Integration | Start with `GATEWAY_MODULES_DISABLED=health`: `/health` gives 404, the start log says "off". An unknown name stops the start (edge case). |
| AC-3 | E2E | API test stack of the dev environment (APISIX, gateway): request on `api.localhost/health` gives 404, the access log of the gateway has no entry. |
| AC-4 | Integration | OPA as a test container. Answer with the status of each dependency; 200 for `UP`. A required test dependency that is down gives 503. |
| AC-5 | Integration | OPA container stopped: `DEGRADED`, OPA `DOWN`, HTTP 200. |
| AC-6 | Integration | `authenticated` route without or with a malformed `X-Userinfo` gives 401; `access_token` in the URL gives 401; the access log has no token. The token check of APISIX is out of scope (section 3). |
| AC-7 | Integration | OPA test container with a delayed answer above the timeout on the list query: 503, no data, log entry with correlation id. Same for an undefined result. |
| AC-8 | Integration | Body above the default limit: 413 as RFC 9457, no stack trace. |
| AC-9 | Integration | POST, PUT, PATCH, DELETE on `/health`: 405; a counter in the module shows that its code was not called. |
| AC-10 | Integration | POST route of the test module with a caller: one access log entry with Operation `write` and without the body; body above the route limit gives 413 and no module call. Allowed and blocked test. Unit test: the access log appender is down, so 503. |
| AC-11 | Integration | Undeclared route: no `X-Userinfo` gives 401 and no module call; with `X-Userinfo` the module gets the caller. Public route without `X-Userinfo` gives 200; a sent `X-Userinfo` is ignored there. |
| AC-12 | Integration | Three requests (list received, OPA without answer, missing caller): three entries with the fields; a check that no entry contains a token, the `Authorization` header or a body. |
| AC-13 | Integration | Preflight from the allowed origin, from another origin, and on another route. |
| AC-14 | E2E (deployment) | `helmfile template` without changed values: no gateway resources, no APISIX entry for the gateway. |
| AC-15 | E2E (deployment) | Deployment with the gateway on: the APISIX admin API shows the internal route with the active check on `/health`; the check runs (APISIX status of the upstream is healthy; it becomes unhealthy when the gateway answers 503). A request on `/health` through APISIX from outside gives 404. A pod outside the allowed ones cannot connect to the gateway. |
| AC-16 | E2E (deployment and dev environment) | The APISIX admin API shows the public plugin set with `proxy-rewrite` that removes `X-Userinfo` on the internal route. In the API test stack of the dev environment, the same plugin set in front of an echo service returns a request with a forged `X-Userinfo` without the header. |
| AC-17 | Integration | OPA test container with a test policy that gives the list per caller: caller with `A` and `C` gets only `A` and `C`; caller with an empty list gets an empty result and 200; a user filter for `B` does not show `B`. Allowed and blocked test of the result filter. |
| Edge cases | Unit and integration | Same prefix twice, reserved path, XML with an external entity or a DTD (400), OPA slow, write on a read-only route. |

The test module is the only place with OPA allowed and blocked tests in SG-1 (AC-17). The route check in APISIX gets its allowed and blocked tests with the first module route. The module `health` has no Permission; its protection is the network policy (AC-15).

### Merge plan

Both work items merge into the feature branch `feat/service-gateway` of their repository, also the code, not into `develop`. The merge of the feature branches into `develop` is a later, separate decision; it needs the ADR amendment (Q-8).

| Order | Work item | Target branch | Changes | Contract for the next work items | State of the target branch after the merge |
|---|---|---|---|---|---|
| 1 | civitas-core-platform#2649 (SG-1) | `feat/service-gateway` in `civitas-core-platform` | `service-gateway/` (api, core, health, test module, application), CI jobs, dev environment, this spec | The module contract, the list query to OPA, `X-Userinfo` as the caller, the health endpoint, the image `service-gateway` | The CI builds, scans and publishes the image with the tag of the branch. The gateway runs in docker compose. |
| 2 | civitas-core-deployment#413 (SG-2) | `feat/service-gateway` in `civitas-core-deployment` | `components/service-gateway/`, `global.yaml`, the APISIX configuration chart, the OPA network policy | The Helm component, the plugin sets and the upstream for the routes of later modules | The gateway is off. When it is switched on, it runs with `health`, and APISIX checks it. No public route. |

`develop` does not change through this feature. The metadata work gets the core by a merge of `feat/service-gateway` into `feat/metadata-integration` (Decision log, 2026-11-09).

## 12. Implementation notes

_Written by `/implement`, one sub-section for each work item:_ _`### <project>#<iid>`_

### civitas-core-platform#2649

> AI:AMBER. Implemented on 2026-11-10 on the branch `feat/2649-service-gateway-core` (from `feat/service-gateway`). The MR goes to `feat/service-gateway`.

**What was built**

- `service-gateway/`: an own Maven build (Spring Boot 4.1.2, Java 25), version `0.1.0`, with the modules `service-gateway-api`, `-core`, `-module-health`, `-module-test` and `-application`. [service-gateway/README.md](../service-gateway/README.md) documents the module contract (user story 3).
- api: `ModuleDescriptor`, `RouteDescriptor` (secure defaults: caller required, core body limit, no CORS), `RequestContext`, `OpaListQuery`, `DependencyCheck`, `GatewayStatus`, `PageLimits`, `SecureXml`. Plain Java, no framework dependency.
- core: `ModuleRegistry` and `RouteTable` validate the modules and the controller mappings at start; `GatewayFilter` enforces in this order: correlation id, token in the URL (401), unknown path or switched-off module (404), CORS, method (405), caller from `X-Userinfo` (401), body size (413, also for a body without `Content-Length`), access log of a write (503); `OpaClient` is the list query (fail closed); `GatewayExceptionHandler` gives RFC 9457 problems; `AccessLog` writes the entries under `civitas.access`.
- module `health`: `GET /health`. module `test`: the routes of section 3; it is not an auto-configuration, so a test imports it.
- application: build profile `health` (default); the Maven Enforcer stops a build without a module profile, and the module poms ban a dependency on the core or another module. `application.yaml` with the secure defaults; probes and metrics on port 8081.
- `service-gateway/Dockerfile` (same pinned base as `config-adapter`, user 1001, no curl, no `HEALTHCHECK`); `.gitlab/ci/service-gateway.yml` (dependency graph, build with a check that the test module is not in the jar, `mvn verify` with Testcontainers in `.dind`, image, Trivy scan, deploy), registered in `.gitlab-ci.yml`, `maven.yml` and the `setup-version` loop; service `service-gateway` in `dev-environment/apps/docker-compose.yml`, always started by `start-portal-dev.sh` (host ports 8093 and 8094), rebuilt by `update-portal-dev.sh -g`.

**Tests** — 57 tests, all green on 2026-11-10: 52 without Docker (`mvn verify -DskipITs`), and `OpaContainerIT` (5) against a real OPA 1.22.0.

| AC | Test |
|---|---|
| AC-1 | `GatewayStartTest` (start log, 404 for the test module); the CI job `build-service-gateway` checks that the jar has no test module; a build with `-P!health` fails |
| AC-2 | `GatewayStartTest` |
| AC-3 | not tested in SG-1, see deviations |
| AC-4 | `OpaContainerIT`, `GatewayRoutesTest` |
| AC-5, AC-6, AC-7, AC-8, AC-9, AC-10, AC-11, AC-12, AC-13 | `GatewayRoutesTest` |
| AC-17 | `OpaContainerIT` (allowed and blocked, real Rego), `GatewayRoutesTest` (stub) |
| Edge cases | `ModuleRegistryTest`, `RouteTableTest`, `GatewayStartTest` (no module, same prefix, unknown name, reserved path, controller outside a module), `SecureXmlTest` and `GatewayRoutesTest` (XML with a DTD gives 400), `GatewayRoutesTest` (access log cannot be written gives 503, OPA slow, write on a read-only route) |

Smoke test of the jar: `/health` UP with OPA, `TRACE` 405, liveness and readiness UP, no `Server` header, no actuator on port 8080, `/actuator/env` and `/actuator/prometheus` 404.

**Deviations from the design**

- **OPA in the tests.** The sandbox has no usable Docker daemon (no network namespaces), so `OpaContainerIT` ran locally against the OPA binary 1.22.0 (`IT_OPA_URL`); in CI it starts an OPA container. AC-5 and AC-7 use an OPA stub (`OpaStub`, JDK HTTP server) instead of a container, because they need a slow or failing OPA. No behaviour change.
- **AC-3 not tested in SG-1.** SG-1 has no APISIX route to the gateway, so the API test stack has nothing to call. AC-15 of SG-2 checks the same ("the health endpoint is not reachable through APISIX from outside"). Proposal: prove AC-3 with the E2E test of SG-2.
- **Metrics endpoint `metrics`, not `prometheus`.** A Prometheus endpoint needs `micrometer-registry-prometheus`, a dependency that section 11 does not name (the portal backend exposes `prometheus` without it, so it has no Prometheus endpoint either). Open: Q-12.
- **OPA path of a module with `-` in its name:** `civitas/gateway/<name with _>/<rule>`, because a Rego package segment cannot contain `-`.
- **Correlation id in the access log** only through the MDC. As a key-value pair as well, the structured writer of Logback dropped the whole entry without an error (duplicate key). Found by AC-10/AC-12.
- **Framework errors** (for example 404 of Spring) get the type `urn:civitas:error:http-<status>`; the core's own errors have named codes (`unauthenticated`, `token-in-url`, `not-found`, `method-not-allowed`, `content-too-large`, `audit-unavailable`, `opa-unavailable`, `xml-rejected`, `cors-not-allowed`, `internal-error`).
- **Defaults** that section 11 did not give a number: maximum page size 500; header size 32 KB, as the portal backend (room for `X-Userinfo`).

**Notes for SG-2**

- Resource footprint, measured locally (arm64, JDK 25, `-Xmx256m`, 200 requests): 286 MB RSS, start 1.1 s. Section 8 estimated 150–250 MB. Proposal: request 256Mi, limit 384Mi.
- The image needs a writable `/tmp` (Tomcat) when `readOnlyRootFilesystem` is on: an `emptyDir`.
- Ports: 8080 (APISIX, `/health`), 8081 (probes `/actuator/health/liveness` and `/readiness`, metrics). Environment: `GATEWAY_OPA_URL` (required), `GATEWAY_MODULES_DISABLED`, `GATEWAY_OPA_TIMEOUT`, `GATEWAY_LIMITS_BODY_SIZE`, `GATEWAY_LIMITS_MAX_PAGE_SIZE`.
- CI runs on merge requests and protected branches only, so a push to `feat/service-gateway` alone builds no image. SG-2 uses the image of the MR pipeline of SG-1 (tag `$REVISION`).

**Follow-up**

- Q-12 (Prometheus endpoint).
- The first MR pipeline checks the CI file with its includes; locally only the YAML syntax was checked.

## 13. Verification

_Written by `/verify`, one sub-section for each work item._

## 14. Delivery

_Written by `/deliver`, one sub-section for each work item._
