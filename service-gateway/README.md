# Service gateway

An HTTP service between APISIX and the platform backends. It is built from modules. A build profile selects the modules of an image. The shared core gives every module the same rules: the caller from APISIX, result lists from OPA, limits, error format, access log, health and metrics.

Spec and design: [specs/2649-service-gateway.md](../specs/2649-service-gateway.md). Result lists from OPA: draft ADR documentation#203.

## Who checks what

| Check | Where |
|---|---|
| Token (signature, expiry, issuer) | APISIX, plugin `openid-connect`. The gateway checks no token. |
| May the caller call this route? | APISIX, plugin `opa` (ADR 023). Facts from the body: draft ADR documentation#199. |
| Is a caller present? | Gateway, per access mode (`authenticated`, `optional`, `public`). APISIX sets `X-Userinfo` (claims as Base64 JSON) after its token check and removes one from outside. |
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
| `gateway.opa.url` | `GATEWAY_OPA_URL` | none, required. Point it to OPA directly: only a 2xx answer counts, a redirect gives 503. |
| `gateway.opa.timeout` | `GATEWAY_OPA_TIMEOUT` | `2s`. After the timeout the caller gets 503, never an unfiltered result. |
| `gateway.limits.body-size` | `GATEWAY_LIMITS_BODY_SIZE` | `64KB`. A route that needs more sets its own limit (`bodyLimitBytes`). |
| `gateway.limits.max-page-size` | `GATEWAY_LIMITS_MAX_PAGE_SIZE` | `500` |
| `gateway.limits.buffered-bodies` | `GATEWAY_LIMITS_BUFFERED_BODIES` | a quarter of the maximum heap. Memory for all request bodies at the same time; a request with a body above it gets 503 `busy`. |
| `logging.structured.format.console` | `LOGGING_STRUCTURED_FORMAT_CONSOLE` | `ecs`. Must be a structured format: without it the gateway does not start (the access log needs it). |

Liveness is down while stdout fails, so that Kubernetes restarts the pod. Ports: `8080` for the module routes and `/health`, `8081` for liveness, readiness and Prometheus (`/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/prometheus`). Logs are JSON (ECS) on stdout.

## Add a module

1. Make a Maven module `service-gateway-module-<name>` with `service-gateway-api` as its only gateway dependency, and activate the enforcer execution `module-isolation` (see `service-gateway-module-health/pom.xml`).
2. Give a `ModuleDescriptor` bean from an auto-configuration (`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`):
   - the name, kebab-case; the routes are below `/v1/<name>/`;
   - the routes: `RouteDescriptor.get(...)` or `.post(...)`. Access mode: a caller is required by default; `optionalAccess()` takes the caller when the request had a token, else `anonymous` (a malformed `X-Userinfo` gives 401); `publicAccess()` is always `anonymous` (it says nothing about the reach from outside). `read()` makes a POST a read (for example a search with a body): no audit of writes. Set `bodyLimitBytes(...)` only where needed. `cors()` allows CORS; the origins come from the settings. `errorRenderer(...)` gives the errors of the route another format than RFC 9457 (for example `ows:ExceptionReport`); it gets only status, code, a generic text and the correlation id, and the core falls back to RFC 9457 when it fails;
   - the `DependencyCheck`s of the services that the module needs. A required one that is down makes the gateway `DOWN` and not ready.
   - the settings: `gateway.modules.<name>.*` (environment `GATEWAY_MODULES_<NAME>_…`). Bind them with a `@ConfigurationProperties("gateway.modules.<name>")` record of the module; read only your own prefix. `gateway.modules.<name>.cors.allowed-origins` gives the CORS origins (empty: no CORS). A name under `gateway.modules` that is not a module in the image stops the start; `disabled` is reserved. All modules run in one JVM: the separation of the settings is a rule, not a security boundary.
3. Write the controllers with Spring MVC, synchronous only: an async return type (`Callable`, `DeferredResult`, `CompletionStage`, `StreamingResponseBody`, …) stops the start. At run time the request refuses async processing, so other ways (return type `Object`, `startAsync()`) end with 500. Mapping conditions (`params`, `consumes`, …) are allowed; when Spring MVC would fall back to the handler of another route, the core answers 404. At start, the core compares them with the declarations. The gateway does not start when a mapping is outside the prefix of the module, when a declared route has other methods than its controller, or when a module maps `/health`. A mapping without a declaration needs a caller.
4. Use the services of the core:
   - `RequestContext`: the caller and the correlation id;
   - `OpaListQuery`: asks the rule `civitas/gateway/<name>/<rule>` (a `-` in the name becomes `_`). Apply the list outside the filters that a caller can set. An `OpaUnavailableException` gives 503. For an anonymous caller the core asks with `caller.id` `anonymous` and no claims; the rule gives what is open (for example the open scopes) and must not look up Groups or Assignments for it;
   - `PageLimits`, `SecureXml` (no DTD, no external entities).
5. Bring the Rego rules of the module (package `civitas.gateway.<name>`) with OPA tests, the permission map entries for the APISIX route check, and the APISIX routes under `api.<domain>/v1/<name>/`.
6. Add a build profile in `service-gateway-application/pom.xml`.

The OPA input of a list query: `caller` (`id`, `claims`), `module`, `route`, `operation` (`read` or `write`), `method`, `pathParameters`, `correlationId`. OPA reads Groups and Assignments through the authz repository, not from the claims.

Each request on an `authenticated` route, each request with a caller on an `optional` route, each anonymous request with a list query, and each write give one entry under the logger name `civitas.access`: caller, module, route, method, Operation, list rule and size, result, status, duration, correlation id. Requests that the core rejects (405, CORS 403) also get an entry. Every write is audited, also on a route with anonymous access (caller `anonymous`). A write gets two entries: `result: started` before the module code, and the result after it. The core writes the entries to stdout itself, in the same JSON format as the other log entries, and not through the Logback appenders: so it sees every error of stdout. When the `started` entry cannot be written, the write gets 503 and the module code does not run; an error of stdout stays until a restart. When stdout blocks, the write waits.
