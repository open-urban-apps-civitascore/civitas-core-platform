# Service gateway

An HTTP service between APISIX and the platform backends. It is built from modules. A build profile selects the modules of an image. The shared core gives every module the same rules: the caller from APISIX, result lists from OPA, limits, error format, access log, health and metrics.

Spec and design: [specs/2649-service-gateway.md](../specs/2649-service-gateway.md). Result lists from OPA: draft ADR documentation#203.

## Who checks what

| Check | Where |
|---|---|
| Token (signature, expiry, issuer) | APISIX, plugin `openid-connect`. The gateway checks no token. |
| May the caller call this route? | APISIX, plugin `opa` (ADR 023). Facts from the body: draft ADR documentation#199. |
| Is a caller present? | Gateway. APISIX sets `X-Userinfo` (claims as Base64 JSON) after its token check. |
| Which entries may the caller see? | Gateway: the module asks OPA for a list and filters its result with it. |
| Method, body size, CORS, token in the URL | Gateway |

The gateway trusts `X-Userinfo` only because only APISIX reaches it (network policy) and APISIX removes a `X-Userinfo` that a caller sends.

## Maven modules

| Module | Content |
|---|---|
| `service-gateway-api` | The module contract. Plain Java. |
| `service-gateway-core` | Route table, caller, OPA list query, limits, CORS, errors, access log, health of the core. |
| `service-gateway-module-health` | `GET /health`: status of the gateway and its own dependencies. Internal, no APISIX route. |
| `service-gateway-module-test` | Example of the module contract. Test classpath only, in no image. |
| `service-gateway-application` | Main class, build profiles, configuration. |

## Build and run

```bash
mvn verify                    # profile "health" is the default
mvn package -DskipTests -Phealth
```

A build without a module profile fails. A module depends on `service-gateway-api` only; the Maven Enforcer stops a build that breaks this.

In the dev environment, `dev-environment/start-portal-dev.sh` always starts the gateway (service `service-gateway` in [dev-environment/apps/docker-compose.yml](../dev-environment/apps/docker-compose.yml), ports 8093 and 8094). `dev-environment/update-portal-dev.sh -g` rebuilds it.

The tests named `*IT` start an OPA container (Testcontainers). Without Docker, start OPA 1.22.0 with `service-gateway-application/src/test/resources/opa/test-policy.rego` and set `IT_OPA_URL=http://127.0.0.1:8181`.

## Configuration

| Value | Environment | Default |
|---|---|---|
| `gateway.modules.disabled` | `GATEWAY_MODULES_DISABLED` | empty. A list of module names that are off. An unknown name stops the start. |
| `gateway.opa.url` | `GATEWAY_OPA_URL` | none, required |
| `gateway.opa.timeout` | `GATEWAY_OPA_TIMEOUT` | `2s`. After the timeout the caller gets 503, never an unfiltered result. |
| `gateway.limits.body-size` | `GATEWAY_LIMITS_BODY_SIZE` | `1MB`. A route can set its own limit. |
| `gateway.limits.max-page-size` | `GATEWAY_LIMITS_MAX_PAGE_SIZE` | `500` |

Ports: `8080` for the module routes and `/health`, `8081` for liveness, readiness and metrics (`/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/metrics`). Logs are JSON (ECS) on stdout.

## Add a module

1. Make a Maven module `service-gateway-module-<name>` with `service-gateway-api` as its only gateway dependency, and activate the enforcer execution `module-isolation` (see `service-gateway-module-health/pom.xml`).
2. Give a `ModuleDescriptor` bean from an auto-configuration (`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`):
   - the name, kebab-case; the routes are below `/v1/<name>/`;
   - the routes: `RouteDescriptor.get(...)` or `.post(...)`. A route needs a caller unless you call `publicAccess()`. Set `bodyLimitBytes(...)` and `corsOrigins(...)` only where needed;
   - the `DependencyCheck`s of the services that the module needs. A required one that is down makes the gateway `DOWN` and not ready.
3. Write the controllers with Spring MVC. At start, the core compares them with the declarations. The gateway does not start when a mapping is outside the prefix of the module, when a declared route has other methods than its controller, or when a module maps `/health`. A mapping without a declaration needs a caller.
4. Use the services of the core:
   - `RequestContext`: the caller and the correlation id;
   - `OpaListQuery`: asks the rule `civitas/gateway/<name>/<rule>` (a `-` in the name becomes `_`). Apply the list outside the filters that a caller can set. An `OpaUnavailableException` gives 503;
   - `PageLimits`, `SecureXml` (no DTD, no external entities).
5. Bring the Rego rules of the module (package `civitas.gateway.<name>`) with OPA tests, the permission map entries for the APISIX route check, and the APISIX routes under `api.<domain>/v1/<name>/`.
6. Add a build profile in `service-gateway-application/pom.xml`.

The OPA input of a list query: `caller` (`id`, `claims`), `module`, `route`, `operation` (`read` or `write`), `method`, `pathParameters`, `correlationId`. OPA reads Groups and Assignments through the authz repository, not from the claims.

Each request on a route with a caller gives one entry under the logger `civitas.access`: caller, module, route, method, Operation, list rule and size, result, status, duration, correlation id. For a write, this entry is the audit entry; when it cannot be written, the write gets 503.
