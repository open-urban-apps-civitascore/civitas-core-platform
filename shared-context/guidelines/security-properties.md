<!-- VENDORED from agent-context@49a41e8c — DO NOT EDIT HERE.
     Change it in civitas-connect/civitas-core/civitas-core-v2/agent-context, then run ./sync-to-targets.sh -->

<!-- COPY — DO NOT EDIT HERE. Refresh with ./sync-guidelines.sh
     Source: documentation@9dd9ddc6 · version next · Architecture/platform-architecture/security-properties.md
     Raw:    https://gitlab.com/civitas-connect/civitas-core/documentation/-/raw/9dd9ddc6ff9c382b889840e6aa3136de774dee03/docs_v2/Architecture/platform-architecture/security-properties.md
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

Properties that are still under discussion are kept, with their evidence, in the [security properties catalogue](https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-development/-/tree/feature/2380-security-properties/security/security-properties).

| Property | Area | Release 2.0.2 | Agreed |
|---|---|---|---|
| [SP-EDGE-1](#sp-edge-1) Single entry point | Edge and gateway | Holds | 2026-11-18 |
| [SP-EDGE-2](#sp-edge-2) Identity headers come only from the gateway | Edge and gateway | Holds | 2026-11-18 |
| [SP-AUTHZ-1](#sp-authz-1) Deny by default, fail closed | Authorization | Holds | 2026-11-18 |
| [SP-AUTHZ-6](#sp-authz-6) Open data is explicit, read-only and payload-only | Authorization | Holds | 2026-11-18 |
| [SP-NET-1](#sp-net-1) Default-deny ingress, peers pinned by namespace and label | Trust zones in the cluster | Partially | 2026-11-18 |
| [SP-NET-4](#sp-net-4) Add-ons use only the public interfaces | Trust zones in the cluster | Partially | 2026-11-18 |
| [SP-WL-3](#sp-wl-3) No shipped credential is a known default | Workloads and secrets | Not yet | 2026-11-18 |
| [SP-SC-3](#sp-sc-3) No executable code is fetched at runtime | Supply chain and delivery | Holds | 2026-11-18 |
| [SP-SC-5](#sp-sc-5) Rendered manifests pass the hardening policies before merge | Supply chain and delivery | Holds | 2026-11-18 |

## Edge and gateway

*Boundary: internet → ingress → APISIX → upstreams*

### SP-EDGE-1: Single entry point {#sp-edge-1}

All traffic from outside the cluster enters through the APISIX Ingress. The shipped charts render no other Ingress and no Service of type NodePort or LoadBalancer.

:::note

NiFi's pull connectors open outbound connections and bring external data into the platform. That data does not pass APISIX and is not covered by this property.

:::

- **Relies on:**
  - The operator provides and hardens the Kubernetes cluster and its nodes. Cluster administrators, node administrators and whoever holds the instance's kubeconfig are trusted. (ENV-1)
- **TR-03187:** AR-16 Abschirmung unterschiedlicher Vertrauenszonen (partially); W-3 Einheitlicher Zugriffskontrollmechanismus (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** review.
- **Agreed:** architecture board, 2026-11-18.

### SP-EDGE-2: Identity headers come only from the gateway {#sp-edge-2}

On every APISIX route — static, add-on and created at runtime by the config-adapter — the headers X-Userinfo, X-Access-Token, X-Id-Token, X-Allowed-Scope-Ids, X-Allowed-Pool-Ids, X-Refresh-Token and X-Raw-ID-Token that a client sends are removed before any plugin or upstream reads them. Only openid-connect and opa set them.

- **Relies on:**
  - The operator provides and hardens the Kubernetes cluster and its nodes. Cluster administrators, node administrators and whoever holds the instance's kubeconfig are trusted. (ENV-1)
  - The cluster's CNI enforces NetworkPolicy. (ENV-2)
- **TR-03187:** W-3 Einheitlicher Zugriffskontrollmechanismus (partially); AR-8 Replay-Schutz (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** automated tests in CI; runtime security test suite (run manually); review.
- **Agreed:** architecture board, 2026-11-18.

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

### SP-AUTHZ-6: Open data is explicit, read-only and payload-only {#sp-authz-6}

Anonymous access is limited to GET reads of the payload of datasets flagged openDataAccess, on the instance's API host; making a released dataset open needs the RELEASE permission.

- **Relies on:**
  - [SP-EDGE-2](#sp-edge-2) Identity headers come only from the gateway
- **TR-03187:** W-1 Deny All als Default (partially); DH-4 Data Governance-Vorgaben etablieren (partially)
- **Release 2.0.2:** Holds.
- **Checked by:** automated tests in CI.
- **Agreed:** architecture board, 2026-11-18.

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
