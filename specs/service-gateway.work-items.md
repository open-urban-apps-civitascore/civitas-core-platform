# Local work items of the spec service-gateway

> AI:AMBER. Approved by the product architect on 2026-11-09. Not filed in GitLab. File them with the `work-items` skill when the product architect says so, then replace `local:SG-n` in [service-gateway.md](service-gateway.md) with the iid.

## SG-1 · Service gateway core and the module health

Project: `civitas-core-platform` · Labels (proposal): `cop backend`, `cop it-sec`, `AI::AMBER`

### Summary

Some interfaces (first the metadata interfaces DCAT-AP and CSW, later for example NGSI) need a service between APISIX and a backend or a database. They read, and some also write. The portal backend should not serve them. This work item builds the shared core of such a service once, as a Spring Boot application with modules. The first module, `health`, reports the status of the gateway.

### Details

- Core: module contract, optional login with a token, access check through OPA (answer in the body), request limits, error format RFC 9457, logging (ADR 034), liveness, readiness, metrics.
- A build profile selects the modules in the image. A configuration switch can switch off a module, but cannot add one. Unknown module names stop the start.
- Read and write requests: each module declares its routes and methods; the access check gets the Operation for each route. For writes: body size limit per route, audit entry without the body, hook for facts from the body to OPA.
- Module `health`: internal status endpoint with the overall status and the status of each dependency. Not reachable through APISIX.
- Secure defaults of the core (TR-03187): deny by default, public routes only when declared; access log of every decision and every failed login; CORS off unless switched on per route; no token in the URL; hardened XML parser.
- Test module on the test classpath only (in no image): routes with login, with OPA check, POST, public, without declaration, with CORS; integration tests for AC-6, AC-7 and AC-10 to AC-13.
- Container image after the container image guidelines; CI jobs for build, test and image.
- Runs in docker compose of the dev environment.

Spec: `specs/service-gateway.md`, acceptance criteria AC-1 to AC-13.

### Not part of this work item

Helm component and APISIX route (SG-2). Metadata modules (`feat/metadata-integration`).

## SG-2 · Helm component and APISIX upstream of the service gateway

Project: `civitas-core-deployment` · Labels (proposal): `cop devops`, `AI::AMBER` · Depends on SG-1

### Summary

The Operator can switch on the service gateway in a cluster. It is off by default.

### Details

- New component with Helm chart and values: switch, modules that are off, OPA address, limits, resources.
- APISIX upstream of the gateway with an active health check on the internal health endpoint. No public route; modules bring their routes under `api.<domain>/v1/<module>/…`.
- Network policies: only APISIX and the kubelet reach the gateway; the gateway reaches only OPA and, later, the services of its modules.

Spec: `specs/service-gateway.md`, acceptance criteria AC-14 and AC-15.
