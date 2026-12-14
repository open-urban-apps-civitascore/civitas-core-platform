<!-- VENDORED from agent-context@bc5989ac — DO NOT EDIT HERE.
     Change it in civitas-connect/civitas-core/civitas-core-v2/agent-context, then run ./sync-to-targets.sh -->

<!-- COPY — DO NOT EDIT HERE. Refresh with ./sync-guidelines.sh
     Source: documentation@0b9b7ae3 · version next · Architecture/platform-architecture/security-properties.md
     Raw:    https://gitlab.com/civitas-connect/civitas-core/documentation/-/raw/0b9b7ae3c095d1fa9e17c214b2fdef534ffeef71/docs_v2/Architecture/platform-architecture/security-properties.md
     Web:    https://docs.core.civitasconnect.digital/docs_v2/next/Architecture/platform-architecture/security-properties -->

---
sidebar_position: 6
sidebar_label: Security Properties
---

<!-- Generated from catalogue.yaml in civitas-core-development (security/security-properties) by render.py.
     Do not edit here: change the catalogue, re-render and copy this file. -->

# Security Properties

A security property is a guarantee of the platform that can be checked. This page lists the properties that the architecture board has agreed. Together with the [Security Architecture Principles](./security-architecture-principles.md) they are the reference for design and code reviews and for the threat model.

Each property states:

- **Relies on:** the conditions the property depends on, mostly provided by the operator. The property holds only where they hold.
- **TR-03187:** the requirements of BSI TR-03187 that the property serves, fully or partially (see the [TR 03187 Conformance Statement](https://docs.core.civitasconnect.digital/docs_v2/next/Architecture/platform-architecture/tr-conformance-statement)).
- **Release 2.0.2:** whether the latest release meets the property, and the issues that track the gaps.
- **Checked by:** how a violation is detected.

Properties that are still under discussion are kept, with their evidence, in the [security properties catalogue](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-development/-/tree/main/security/security-properties).

| Property | Area | Release 2.0.2 | Agreed |
|---|---|---|---|
| [SP-EDGE-1](#sp-edge-1) Single entry point | Edge and gateway | Holds | 2026-11-25 |
| [SP-EDGE-2](#sp-edge-2) Identity headers come only from the gateway | Edge and gateway | Holds | 2026-11-18 |
| [SP-EDGE-4](#sp-edge-4) Admin planes are not reachable from outside | Edge and gateway | Not yet | 2026-11-25 |
| [SP-EDGE-6](#sp-edge-6) Browser-facing hardening | Edge and gateway | Partially | 2026-11-25 |
| [SP-EDGE-7](#sp-edge-7) The BFF keeps tokens server-side and forwards only what it chose | Edge and gateway | Partially | 2026-11-25 |
| [SP-AUTHZ-1](#sp-authz-1) Deny by default, fail closed | Authorization | Holds | 2026-11-18 |
| [SP-AUTHZ-3](#sp-authz-3) Grants cover exactly their scope | Authorization | Holds | 2026-11-25 |
| [SP-AUTHZ-6](#sp-authz-6) Open data is explicit, read-only and payload-only | Authorization | Holds | 2026-11-18 |
| [SP-AUTHZ-7](#sp-authz-7) The policy decision point cannot be reprogrammed at runtime | Authorization | Not yet | 2026-11-25 |
| [SP-NET-1](#sp-net-1) Default-deny ingress, peers pinned by namespace and label | Trust zones in the cluster | Partially | 2026-11-18 |
| [SP-NET-4](#sp-net-4) Add-ons use only the public interfaces | Trust zones in the cluster | Partially | 2026-11-18 |
| [SP-WL-3](#sp-wl-3) No shipped credential is a known default | Workloads and secrets | Not yet | 2026-11-18 |
| [SP-WL-5](#sp-wl-5) No debugging interfaces in production | Workloads and secrets | Not yet | 2026-11-25 |
| [SP-DP-6](#sp-dp-6) Removal removes exposure | Model-centric data and configuration plane | Partially | 2026-11-25 |
| [SP-DP-7](#sp-dp-7) Propagation is idempotent and results are bound to their saga | Model-centric data and configuration plane | Partially | 2026-11-25 |
| [SP-SC-3](#sp-sc-3) No executable code is fetched at runtime | Supply chain and delivery | Holds | 2026-11-18 |
| [SP-SC-5](#sp-sc-5) Rendered manifests pass the hardening policies before merge | Supply chain and delivery | Holds | 2026-11-18 |

## Edge and gateway

*Boundary: internet → ingress → APISIX → upstreams*

### SP-EDGE-1: Single entry point {#sp-edge-1}

All traffic from outside the cluster enters through the APISIX Ingress. The shipped charts render no other Ingress and no Service of type NodePort or LoadBalancer. This property covers connections opened from outside the cluster. It does not cover data that components fetch over connections they open themselves, such as NiFi pull connectors.

- **Relies on:**
  - The operator provides and hardens the Kubernetes cluster and its nodes. Cluster administrators, node administrators and whoever holds the instance's kubeconfig are trusted. (ENV-1)
- **TR-03187:** AR-16 Abschirmung unterschiedlicher Vertrauenszonen (partially); W-3 Einheitlicher Zugriffskontrollmechanismus (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** review.
- **Agreed:** architecture board, 2026-11-25.

### SP-EDGE-2: Identity headers come only from the gateway {#sp-edge-2}

On every APISIX route — static, add-on and created at runtime by the config-adapter — the headers X-Userinfo, X-Access-Token, X-Id-Token, X-Allowed-Scope-Ids, X-Allowed-Pool-Ids, X-Refresh-Token and X-Raw-ID-Token that a client sends are removed before any plugin or upstream reads them. Only openid-connect and opa set them.

- **Relies on:**
  - The operator provides and hardens the Kubernetes cluster and its nodes. Cluster administrators, node administrators and whoever holds the instance's kubeconfig are trusted. (ENV-1)
  - The cluster's CNI enforces NetworkPolicy. (ENV-2)
- **TR-03187:** W-3 Einheitlicher Zugriffskontrollmechanismus (partially); AR-8 Replay-Schutz (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** automated tests in CI; runtime security test suite (run manually); review.
- **Agreed:** architecture board, 2026-11-18.

### SP-EDGE-4: Admin planes are not reachable from outside {#sp-edge-4}

From outside the cluster nobody reaches an administration interface: the Keycloak admin console, admin REST API and master realm; the APISIX Admin API; the OPA REST API; the NiFi UI and API; kafka-ui; the GeoServer admin UI and REST API; actuator endpoints other than health, info and prometheus. Access through kubectl port-forward from inside the cluster is technically possible, but it is not supported and not part of the security model. Add-ons bring their Keycloak clients and roles in their keycloak-clients.yaml, which the installation applies, so they need no administration access.

- **Relies on:**
  - The cluster's CNI enforces NetworkPolicy. (ENV-2)
- **TR-03187:** AR-16 Abschirmung unterschiedlicher Vertrauenszonen (partially); AUT-2 Multi-Faktor-Authentisierung (partially); AUT-4 Kryptografisch abgesicherter Zugriff auf Infrastruktur (partially); W-19 Minimale Auskunft über Komponenten (partially)
- **Release 2.0.2:** Not yet. The gateway still passes the Keycloak paths of the admin console, the admin REST API and the master realm to the internet. The fix blocks these paths at the gateway. Tracked in [deployment!324](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/merge_requests/324).
- **Checked by:** runtime security test suite (run manually).
- **Agreed:** architecture board, 2026-11-25.

### SP-EDGE-6: Browser-facing hardening {#sp-edge-6}

Every browser-facing response carries HSTS, X-Content-Type-Options, a frame policy, a Referrer-Policy and a Content-Security-Policy. APISIX sets them centrally on every browser-facing route. Where an upstream sets one of them itself (the portal frontend's CSP with a new nonce per response, Keycloak's frame policy for its login pages), APISIX keeps the upstream's value. Authenticated responses are not cacheable. Credentialed CORS trusts only the instance's own exact origins.

- **Relies on:**
  - The ingress terminates TLS with a certificate from a trusted CA (global.ingress.clusterIssuer is set to a real issuer). (ENV-4)
- **TR-03187:** W-4 Restriktive CORS-Policy (fully); W-22 Clientseitiges Caching und Autocomplete abschalten (partially); AR-14 Sicherheitsmechanismen defaultmäßig anschalten (partially)
- **Release 2.0.2:** Partially. The portal frontend sets these headers on its own pages only, and the gateway does not set them yet, so HSTS is missing. The CORS rule of the payload API matches more origins than the instance's own. Tracked in [deployment#242](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/issues/242), [platform#2341](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/2341), [platform#1666](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/1666), [platform#1668](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/1668).
- **Checked by:** runtime security test suite (run manually).
- **Agreed:** architecture board, 2026-11-25.

### SP-EDGE-7: The BFF keeps tokens server-side and forwards only what it chose {#sp-edge-7}

Keycloak access, refresh and ID tokens never reach browser JavaScript. The BFF proxy forwards only to its configured gateway, with headers it chose, and returns only headers it chose.

- **Relies on:** nothing beyond the platform itself.
- **TR-03187:** W-21 Keine sensiblen Daten in URLs (partially); AR-5 Sitzungs-IDs zufällig und eindeutig (partially)
- **Release 2.0.2:** Partially. Tokens stay on the server. The proxy still lets the client choose the target and relays almost all client headers. Tracked in [platform#2418](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/2418).
- **Checked by:** runtime security test suite (run manually).
- **Agreed:** architecture board, 2026-11-25.

## Authorization

*Boundary: APISIX (PEP) → OPA (PDP) → AuthZ repository (PIP) → portal-backend*

### SP-AUTHZ-1: Deny by default, fail closed {#sp-authz-1}

A request through the gateway is denied unless an explicit rule grants it — unknown backend, endpoint or method, missing or undecodable X-Userinfo and users unknown to the portal database included — and an outage of OPA or of the AuthZ repository never grants access. Anonymous callers get 401, authenticated ones 403.

- **Relies on:**
  - The cluster's CNI enforces NetworkPolicy. (ENV-2)
- **TR-03187:** W-1 Deny All als Default (partially); W-20 Nicht benötigte HTTP-Verben deaktivieren (partially); AR-14 Sicherheitsmechanismen defaultmäßig anschalten (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** automated tests in CI; runtime security test suite (run manually).
- **Agreed:** architecture board, 2026-11-18.

### SP-AUTHZ-3: Grants cover exactly their scope {#sp-authz-3}

A scoped grant covers only the object named in the path (a data-pool grant also covers that pool's datasets); TENANT grants cover the instance; creating through a collection endpoint needs a tenant-wide grant (for datasets also a pool grant, and the dataset then stays in that pool); child objects must belong to the parent in the path.

- **Relies on:** nothing beyond the platform itself.
- **TR-03187:** W-2 Zugriffskontrollmodell definieren (fully); AUT-5 Zugriffskontrollmodell definieren (partially); AR-1 Geringstmögliche Privilegien (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** automated tests in CI; runtime security test suite (run manually).
- **Agreed:** architecture board, 2026-11-25.

### SP-AUTHZ-6: Open data is explicit, read-only and payload-only {#sp-authz-6}

Anonymous access is limited to GET reads of the payload of datasets flagged openDataAccess, on the instance's API host; making a released dataset open needs the RELEASE permission.

- **Relies on:**
  - [SP-EDGE-2](#sp-edge-2) Identity headers come only from the gateway
- **TR-03187:** W-1 Deny All als Default (partially); DH-4 Data Governance-Vorgaben etablieren (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** automated tests in CI.
- **Agreed:** architecture board, 2026-11-18.

### SP-AUTHZ-7: The policy decision point cannot be reprogrammed at runtime {#sp-authz-7}

OPA's policies and data can be changed only by deploying a new image or bundle; its REST API answers only decision and health queries.

- **Relies on:**
  - The cluster's CNI enforces NetworkPolicy. (ENV-2)
- **TR-03187:** DH-3 IPC-Schnittstellen müssen geschützt sein (partially); AR-1 Geringstmögliche Privilegien (partially)
- **Release 2.0.2:** Not yet. OPA's REST API still accepts policy and data changes from the components that the network policy lets reach it. The fix makes OPA answer only decision and health queries. Tracked in [platform#2636](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/2636), [platform#2708](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/2708), [platform#2709](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/2709).
- **Checked by:** no check yet.
- **Agreed:** architecture board, 2026-11-25.

## Trust zones in the cluster

*Boundary: namespace ↔ namespace, pod ↔ pod, instance ↔ instance*

### SP-NET-1: Default-deny ingress, peers pinned by namespace and label {#sp-net-1}

Every namespace that holds a component or add-on has an ingress default-deny NetworkPolicy, and every allow rule that names a component pins it by namespace name AND pod labels, so copying labels into another namespace, instance or add-on gains nothing.

- **Relies on:**
  - The cluster's CNI enforces NetworkPolicy. (ENV-2)
- **TR-03187:** AR-16 Abschirmung unterschiedlicher Vertrauenszonen (partially); DH-3 IPC-Schnittstellen müssen geschützt sein (partially); W-1 Deny All als Default (partially)
- **Release 2.0.2:** Partially. Every rendered namespace has an ingress default-deny and every cross-namespace peer is pinned by namespace name. Gaps: the deployment silently drops a policy whose target namespace does not resolve instead of failing, and the mcp-server add-on is installed without a policy. Tracked in [deployment#255](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/issues/255).
- **Checked by:** runtime security test suite (run manually); review.
- **Agreed:** architecture board, 2026-11-18.

### SP-NET-4: Add-ons use only the public interfaces {#sp-net-4}

Add-on pods reach platform components only through the APISIX data plane, like an external client, and add-on deployment files cannot open platform namespaces.

- **Relies on:**
  - The cluster's CNI enforces NetworkPolicy. (ENV-2)
  - Add-ons are trusted co-tenants of the instance: they share the Keycloak realm and APISIX, and their admins are platform admins. (USE-2)
- **TR-03187:** AR-16 Abschirmung unterschiedlicher Vertrauenszonen (partially)
- **Release 2.0.2:** Partially. No platform policy admits an add-on namespace today, but nothing prevents an add-on's own policy files from opening a platform namespace.
- **Checked by:** no check yet.
- **Agreed:** architecture board, 2026-11-18.

## Workloads and secrets

*Boundary: container ↔ node ↔ Kubernetes API*

### SP-WL-3: No shipped credential is a known default {#sp-wl-3}

Every credential between components is generated per install by a CSPRNG, kept across upgrades, and injected by secretKeyRef or file — never a literal in values, a command line, SQL text, a ConfigMap or an image.

- **Relies on:**
  - Production installs run profile: production with the shipped security defaults unchanged, and the operator's deployment/ directory (values, environment overrides) is in a private repository. (ENV-6)
- **TR-03187:** W-14 Standardzugangsdaten ändern (fully); CT-5 Geheimnisse zur Laufzeit dynamisch bereitstellen (fully); AR-9 Geheimnisse müssen änderbar sein (partially); DH-2 Schutz geheimer Schlüssel (partially)
- **Release 2.0.2:** Not yet. Credentials are generated securely per install, but known defaults still ship (FROST admin:admin and write:write, the GeoServer factory admin password, the Keycloak master admin user name 'admin', a 'changeit' truststore password), and some secrets appear on command lines. Tracked in [deployment#246](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/issues/246), [deployment#362](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/issues/362), [deployment#381](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/issues/381), [deployment#382](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-deployment/-/issues/382).
- **Checked by:** runtime security test suite (run manually).
- **Agreed:** architecture board, 2026-11-18.

### SP-WL-5: No debugging interfaces in production {#sp-wl-5}

With profile production, no debugging or inspection tool runs at all: no shipped component runs a debugger, profiler or development mode, exposes actuator endpoints other than health, info and prometheus, or puts stack traces or debug detail into responses, and inspection tools such as kafka-ui are not deployed. The Swagger UI of portal-backend is not such a tool: it is a static artefact that Spring Boot serves, and it is not counted as attack surface.

:::note

The OpenAPI description of portal-backend (/api-docs) is treated like the Swagger UI: it describes the public API and is not counted as attack surface.

:::

- **Relies on:**
  - Production installs run profile: production with the shipped security defaults unchanged, and the operator's deployment/ directory (values, environment overrides) is in a private repository. (ENV-6)
- **TR-03187:** W-19 Minimale Auskunft über Komponenten (partially); AR-3 Nicht verwendete Abhängigkeiten entfernen (partially); AR-14 Sicherheitsmechanismen defaultmäßig anschalten (partially)
- **Release 2.0.2:** Not yet. kafka-ui, a data inspection tool, is deployed in every profile, also in production. The other parts of the property are not yet verified.
- **Checked by:** no check yet.
- **Agreed:** architecture board, 2026-11-25.

## Model-centric data and configuration plane

*Boundary: portal input → Kafka → config-adapter → third-party admin APIs → pipelines*

### SP-DP-6: Removal removes exposure {#sp-dp-6}

Unreleasing, deleting a dataset or removing a data storage removes every artefact that exposed its data (APISIX routes, GeoServer layers and workspace, PostGIS schema, NiFi process group, FROST project); a failed removal is visible to the user and retried. Removal is idempotent as defined in SP-DP-7: a retried or re-delivered removal has no second effect.

- **Relies on:**
  - [SP-DP-7](#sp-dp-7) Propagation is idempotent and results are bound to their saga
- **TR-03187:** DH-4 Data Governance-Vorgaben etablieren (partially); AR-3 Nicht verwendete Abhängigkeiten entfernen (partially)
- **Release 2.0.2:** Partially. Removal runs on a best-effort basis: a data storage removed before the dataset is deleted leaves its table, a failed delete is shown but not retried, and removal is not yet idempotent (SP-DP-7). Tracked in [platform#2450](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/2450), [platform#2506](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/2506).
- **Checked by:** no check yet.
- **Agreed:** architecture board, 2026-11-25.

### SP-DP-7: Propagation is idempotent and results are bound to their saga {#sp-dp-7}

Re-delivery of a configuration event or saga trigger does not create a second effect, and the portal accepts a saga result only for the saga it started.

- **Relies on:**
  - Accepted risk: Kafka has no client authentication, no authorisation and no TLS of its own; topics are created on first use. Producing to a topic needs a pod that the Kafka NetworkPolicy admits: portal-backend, kafka-ui, config-adapter, NiFi. (SCOPE-3)
- **TR-03187:** AR-8 Replay-Schutz (partially)
- **Release 2.0.2:** Partially. Repeated configuration calls are absorbed, but a re-sent saga trigger starts a second saga, and the portal matches a saga result by its saga type only. Tracked in [platform#1584](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/work_items/1584).
- **Checked by:** automated tests in CI.
- **Agreed:** architecture board, 2026-11-25.

## Supply chain and delivery

*Boundary: source → CI → registry → operator's cluster*

### SP-SC-3: No executable code is fetched at runtime {#sp-sc-3}

No default workload downloads executable code (jars, plugins, packages, scripts) at start; every component runs only what its image contains.

- **Relies on:** nothing beyond the platform itself.
- **TR-03187:** AR-17 Integritätsgeschützter Kanal für Deployment (partially); AR-4 Version Pinning (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** review.
- **Agreed:** architecture board, 2026-11-18.

### SP-SC-5: Rendered manifests pass the hardening policies before merge {#sp-sc-5}

A deployment change fails CI when its rendered manifests violate Pod Security Standards baseline/restricted or the CIVITAS hygiene policies, minus documented PolicyExceptions.

- **Relies on:** nothing beyond the platform itself.
- **TR-03187:** CT-8 Geringstmögliche Privilegien für Container-Images (partially); AR-14 Sicherheitsmechanismen defaultmäßig anschalten (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** CI policy on the rendered manifests.
- **Agreed:** architecture board, 2026-11-18.
