# Service gateway

An HTTP service between APISIX and the platform backends. It is built from modules. A build profile selects the modules of an image. The shared core gives every module the same rules: the caller and the allowed scopes from APISIX, limits, error format, access log, health and metrics.

Spec and design: [specs/2649-service-gateway.md](../specs/2649-service-gateway.md). The gateway has no connection to OPA: APISIX asks OPA, as for the portal backend (ADR 023).

## Who checks what

| Check | Where |
|---|---|
| Token (signature, expiry, issuer) | APISIX, plugin `openid-connect`. The gateway checks no token. |
| May the caller call this route? | APISIX, plugin `opa` (ADR 023). Facts from the body: draft ADR documentation#199. |
| Is a caller present? | Gateway, per access mode (`authenticated`, `optional`). APISIX sets `X-Userinfo` (claims as Base64 JSON) after its token check and removes one from outside. APISIX also removes the scope headers from outside. |
| Which entries may the caller see? | OPA decides through APISIX and sets `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids`, as for the portal backend. The core reads them (`AllowedScopes`), and the module filters its result with them. An invalid scope header gives 403. A missing one gives 403 on an `authenticated` route; on an `optional` route it gives empty scopes, for `anonymous` and for a caller (APISIX does not forward the empty header that OPA returns for a caller without scopes, #2806). Which entries of a list are open (for example `openDataAccess`) is a fact of each entry that the module applies for `anonymous`. |
| Method, body size, CORS, token in the URL | Gateway |

The gateway trusts `X-Userinfo` and the scope headers only because only APISIX reaches it (network policy) and APISIX removes these headers when a caller sends them. This guarantee applies to the deployment in the cluster only. In the dev environment, port 8093 reaches the gateway without APISIX, so a caller can set any identity and any scopes there. Do not make port 8093 available to an untrusted network.

## Maven modules

| Module | Content |
|---|---|
| `service-gateway-api` | The module contract. Plain Java. |
| `service-gateway-core` | Route table, caller, allowed scopes, limits, CORS, errors, access log, health of the core. |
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

The [Dockerfile](Dockerfile) has one stage only, as for `config-adapter`: the CI job `build-service-gateway` makes the jar, and the image copies it. This is an exception to the multi-stage rule of the container image guidelines; the runtime image has no build tools and no package manager. The JVM options come from `JDK_JAVA_OPTIONS`.

The tests need no container: they send the headers of APISIX (`X-Userinfo`, `X-Allowed-Scope-Ids`) directly.

## Configuration

| Value | Environment | Default |
|---|---|---|
| `gateway.modules.disabled` | `GATEWAY_MODULES_DISABLED` | empty. A list of module names that are off. An unknown name stops the start. |
| `gateway.limits.body-size` | `GATEWAY_LIMITS_BODY_SIZE` | `64KB`. A route that needs more sets its own limit (`bodyLimitBytes`). |
| `gateway.limits.max-page-size` | `GATEWAY_LIMITS_MAX_PAGE_SIZE` | `500` |
| `gateway.limits.buffered-bodies` | `GATEWAY_LIMITS_BUFFERED_BODIES` | a quarter of the maximum heap. Memory for all request bodies at the same time; a request with a body above it gets 503 `busy`. |
| `logging.structured.format.console` | `LOGGING_STRUCTURED_FORMAT_CONSOLE` | `ecs`. Must be a structured format: without it the gateway does not start (the access log needs it). |

Liveness is down while stdout fails, so that Kubernetes restarts the pod. Ports: `8080` for the module routes and `/health`, `8081` for liveness, readiness and Prometheus (`/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/prometheus`). Logs are JSON (ECS) on stdout.

## Add a module

The guide [docs/adding-a-module.md](docs/adding-a-module.md) shows each step: Maven module, routes and access modes, settings, controller with the allowed scopes, dependencies, error renderer, build profile, tests, Rego rules, permission map and APISIX routes. The test module `service-gateway-module-test` is a working example.

## Access log

Each request on an `authenticated` route, each request with a caller on an `optional` route, each anonymous request whose module read the allowed scopes, and each write give one entry under the logger name `civitas.access`: caller, module, route, method, Operation, `scopes` (`*` or the number of scope ids) and `pools` (number of pool ids) when the module read them, result, status, duration, correlation id. Requests that the core rejects (405, CORS 403, scope header missing) also get an entry. Every write is audited, also on a route with anonymous access (caller `anonymous`). A write gets two entries: `result: started` before the module code, and the result after it. The core writes the entries to stdout itself, in the same JSON format as the other log entries, and not through the Logback appenders: so it sees every error of stdout. When the `started` entry cannot be written, the write gets 503 and the module code does not run; an error of stdout stays until a restart. When stdout blocks, the write waits.
