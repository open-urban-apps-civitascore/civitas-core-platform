# Add a module to the service gateway

This guide is for developers who add a new module to the service gateway, for example the metadata module. It shows the steps from an empty Maven module to a route that APISIX can call.

The contract is defined in [specs/2649-service-gateway.md](../../specs/2649-service-gateway.md) (section 11, contracts 1 to 10). The test module `service-gateway-module-test` is a working example of each feature. It is on the test classpath only and in no image.

## What the core does, and what your module does

The core does these things for each route. Do not do them again in your module:

- It reads the caller from `X-Userinfo` (APISIX sets it after the token check), or gives `anonymous`.
- It rejects methods that the route does not declare (405), bodies above the limit (413), forms with too many values, a token in the URL, and CORS from origins that are not configured.
- It writes the access log and the audit of each write (`started` before your code, the result after it).
- It answers errors in RFC 9457, or in the format of your error renderer.
- It reads the allowed scopes that OPA sets through APISIX (`X-Allowed-Scope-Ids`, `X-Allowed-Pool-Ids`) when your code calls `AllowedScopes`, and gives 403 when the header is invalid, or missing on an `authenticated` route. On an `optional` route a missing scope header gives empty scopes (a caller keeps the pools of its pool header), because APISIX does not forward the empty header that OPA returns for a caller without scopes. An anonymous request without a scope header gets empty scopes on every route; with only a pool header it gets 403. It never gives an unfiltered result. The gateway has no connection to OPA.
- It gives health, readiness and Prometheus metrics.

Your module does these things:

- It declares its routes, access modes, Operations and dependencies.
- It runs the business logic in synchronous Spring MVC controllers.
- It filters each result with the allowed scopes of the caller.
- It brings its Rego rules, its permission map entries and its APISIX routes.

APISIX checks the token, asks OPA if the caller may call the route, and gives the allowed scopes from OPA in headers. The gateway checks only that a caller is present. See "Who checks what" in the [README](../README.md).

## Before you start

Decide these points first. Write them into the spec of your feature:

| Question | Example |
|---|---|
| Module name: kebab-case, `[a-z][a-z0-9]*(-[a-z0-9]+)*`. The routes are below `/v1/<name>/`. | `metadata`, `csw-catalog` |
| Routes: path, HTTP method, Operation (read or write) | `GET /v1/metadata/records`, `POST /v1/metadata/csw` (a read) |
| Access mode of each route: `authenticated` (default) or `optional` | the CSW endpoint is `optional` |
| Which permission does each route need, and which scopes does OPA give for it (also for `anonymous`)? | read permission of the metadata; open scopes for `anonymous` |
| Does a route need a body above 64 KB? | an upload of 1 MB |
| Which services must the module reach? Is each one required? | CNPG database, required |
| Which settings does the module need? | data source URL, CORS origins |
| Does a route need an error format other than RFC 9457? | `ows:ExceptionReport` for OGC |

## Step 1: Maven module

Make the directory `service-gateway/service-gateway-module-<name>/` with this `pom.xml`. Copy it from `service-gateway-module-health/pom.xml` and change the names:

```xml
<parent>
    <groupId>de.civitas-core</groupId>
    <artifactId>service-gateway-parent</artifactId>
    <version>${revision}</version>
</parent>

<artifactId>service-gateway-module-example</artifactId>

<dependencies>
    <dependency>
        <groupId>de.civitas-core</groupId>
        <artifactId>service-gateway-api</artifactId>
    </dependency>
    <!-- Controller annotations and the auto-configuration. The core comes from the application. -->
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-webmvc</artifactId>
        <scope>provided</scope>
    </dependency>
</dependencies>

<build>
    <plugins>
        <plugin>
            <groupId>org.apache.maven.plugins</groupId>
            <artifactId>maven-enforcer-plugin</artifactId>
            <executions>
                <execution>
                    <id>module-isolation</id>
                    <phase>validate</phase>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>
```

The execution `module-isolation` stops the build when the module depends on the core, on another module or on the application. A module sees only `service-gateway-api`. Other libraries of your own (for example a JDBC driver) are allowed.

Then, in `service-gateway/pom.xml`:

- add `<module>service-gateway-module-example</module>` before `service-gateway-application`;
- add the module to `<dependencyManagement>` with `<version>${revision}</version>`, as `service-gateway-module-health`.

## Step 2: Auto-configuration and module declaration

The core finds a module through a `ModuleDescriptor` bean. Give it from an auto-configuration:

```java
@AutoConfiguration
@Import(ExampleController.class)
@EnableConfigurationProperties(ExampleSettings.class)
public class ExampleModuleAutoConfiguration {

  public static final String NAME = "example";

  @Bean
  ExampleDatabaseCheck exampleDatabaseCheck(ExampleSettings settings) {
    return new ExampleDatabaseCheck(settings);
  }

  @Bean
  ModuleDescriptor exampleModule(ExampleDatabaseCheck database) {
    return new ModuleDescriptor(
        NAME,
        List.of(
            RouteDescriptor.get("/v1/example/items").optionalAccess().cors().build(),
            RouteDescriptor.get("/v1/example/items/{id}").build(),
            RouteDescriptor.post("/v1/example/search").read().build(),
            RouteDescriptor.post("/v1/example/items").bodyLimitBytes(1024 * 1024).build()),
        List.of(database));
  }
}
```

Register the class in `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`:

```text
de.civitascore.servicegateway.module.example.ExampleModuleAutoConfiguration
```

Use the package `de.civitascore.servicegateway.module.<name>`.

## Step 3: Declare the routes

`RouteDescriptor.get(path)` makes a read route for `GET` (and `HEAD`). `RouteDescriptor.post(path)` makes a write route for `POST`. The builder starts with the secure defaults. Change only what your route needs:

| Builder method | Effect | Use it when |
|---|---|---|
| (none) | A caller is required; 401 without one. | Default. Most routes. |
| `optionalAccess()` | The caller when the request had a token, else `anonymous`. A malformed `X-Userinfo` gives 401. OPA decides whether `anonymous` may call the route. | The route serves callers without a token (for example CSW, feeds). There is no mode that ignores a sent caller. |
| `read()` | A `POST` route becomes a read: no audit entries for writes. The body limit still applies. | A search with a body, for example CSW `GetRecords`. Only `GET`, `HEAD` and `POST` can be reads. |
| `bodyLimitBytes(n)` | Own body limit instead of the default (64 KB). | The route must accept larger bodies. The limit must be above 0 and not above `gateway.limits.buffered-bodies`. |
| `cors()` | The route allows CORS. The origins come from `gateway.modules.<name>.cors.allowed-origins`. Empty means no CORS. | A browser on another origin calls the route. |
| `errorRenderer(r)` | Errors of the route use your format instead of RFC 9457. | The protocol of the route has its own error format. See step 7. |

For `PUT`, `PATCH` or `DELETE`, use the constructor of the record:

```java
new RouteDescriptor(
    "/v1/example/items/{id}", Set.of("DELETE"), Operation.WRITE,
    AccessMode.AUTHENTICATED, OptionalLong.empty(), false, null)
```

Rules:

- Declare every route. A controller mapping without a declaration gets the default: a caller is required, and the Operation follows from the method. Do not rely on this; declare the route.
- A write is audited also on an `optional` route. The caller is then `anonymous`. Think twice before you allow an anonymous write.
- `/health` is reserved for the module `health`.

## Step 4: Settings

Each module has its own settings under `gateway.modules.<name>.*`. The environment variable is `GATEWAY_MODULES_<NAME>_<KEY>`. Environment variables lose the `-` of a name: `csw-catalog` becomes `GATEWAY_MODULES_CSWCATALOG_…`. Bind them with a record:

```java
@ConfigurationProperties("gateway.modules.example")
public record ExampleSettings(String databaseUrl, Duration timeout) {}
```

Rules:

- Read only your own prefix. All modules run in one JVM; the separation is a rule, not a security boundary.
- `gateway.modules.<name>.cors.allowed-origins` is read by the core for the CORS routes.
- A name under `gateway.modules` that is not a module in the image stops the start. `disabled` is reserved (`gateway.modules.disabled` switches modules off).
- Give secure defaults. Secrets come from a Kubernetes Secret per module (SG-2), never from a value in the code.

## Step 5: Controller

Write the controller with Spring MVC. Inject the services of the core through the constructor:

```java
@RestController
class ExampleController {

  private final RequestContext context;
  private final AllowedScopes scopes;
  private final PageLimits pageLimits;
  private final ExampleRepository repository;

  ExampleController(
      RequestContext context, AllowedScopes scopes, PageLimits pageLimits,
      ExampleRepository repository) {
    this.context = context;
    this.scopes = scopes;
    this.pageLimits = pageLimits;
    this.repository = repository;
  }

  @GetMapping("/v1/example/items")
  Map<String, Object> items(
      @RequestParam(required = false) String filter,
      @RequestParam(required = false) Integer pageSize) {
    // The scopes from OPA and the open entries limit the result. The filter of the caller can
    // only make it smaller.
    AllowedScopes.Scopes allowed = scopes.get();
    List<Item> result =
        repository.find(allowed, filter, pageLimits.pageSize(pageSize));
    return Map.of("items", result);
  }
}
```

The services of the core:

| Service | What it gives |
|---|---|
| `RequestContext` | `caller()` (id and claims, or `anonymous`) and `correlationId()`. |
| `AllowedScopes` | `get()`: the scopes of the current caller from the headers of APISIX. `all()` for `*` (the whole Tenant), else `scopeIds()` and `poolIds()`; `allows(scopeId, poolId)` checks one entry. An empty value is valid: the caller sees no entry through a scope, but still sees the open entries (see the rules below). |
| `PageLimits` | `pageSize(requested)`: the page size, at most `gateway.limits.max-page-size`. |
| `SecureXml` | `parse(input)`: an XML parser without DTD and external entities. A rejected document gives 400. |

Rules for the controller:

- **Synchronous only.** An async return type (`Callable`, `DeferredResult`, `CompletionStage`, `StreamingResponseBody`, …) stops the start. Other ways (`startAsync()`, return type `Object` with an async value) give 500 at run time.
- **Filter with the allowed scopes, outside the filters of the caller.** Put them into the query as their own condition, together with the condition for open entries that your spec defines, for example `(scope_id IN (:scopes) OR pool_id IN (:pools) OR open_data_access) AND (<filter of the caller>)`. When `all()`, leave out the scope condition. Never put the scopes into a filter that comes from the request. Empty scopes are valid: the answer then has only the open entries, or nothing when the module has no open entries.
- **Do not catch `ScopesMissingException`.** The core answers 403. Never serve data without valid scopes. Never read the scope headers yourself.
- **An anonymous caller reads the scopes too.** OPA decides whether `anonymous` may call the route; it usually gives `anonymous` no scopes (empty scopes, also when the header is missing). An anonymous caller sees the entries of its scopes (usually none) and the entries that are open by a fact of the entry (for metadata: `openDataAccess`), as your spec defines. A caller with a token sees its scopes and the open entries.
- **Mapping conditions** (`params`, `consumes`, `headers`) are allowed. When Spring MVC would fall back to the handler of another declared route, the core answers 404.
- **Do not log** tokens, `X-Userinfo`, bodies or personal data. The access log already has the caller id and the correlation id.
- **Parse XML** only with `SecureXml`.
- **Follow** the [Backend Style Guide](https://docs.core.civitasconnect.digital/docs_v2/Development/Code_Style_Guides/Backend-Style-Guide). `mvn spotless:apply` formats the code.

## Step 6: Dependencies

Give a `DependencyCheck` for each service that the module needs:

```java
final class ExampleDatabaseCheck implements DependencyCheck {

  @Override
  public String name() {
    return "example-db";
  }

  @Override
  public boolean required() {
    return true;
  }

  @Override
  public boolean isUp() {
    // Short check with a timeout. Must not throw.
    return ...;
  }
}
```

A required dependency that is down makes the gateway `DOWN` and not ready: Kubernetes sends no traffic to the pod. A dependency that is not required makes it `DEGRADED`. The health answer shows only the name and the status.

## Step 7: Error renderer (optional)

Most routes use RFC 9457. A route with its own protocol error format declares a renderer:

```java
RouteDescriptor.get("/v1/example/csw")
    .optionalAccess()
    .errorRenderer(ExampleErrors::owsExceptionReport)
    .build()
```

```java
static ErrorRenderer.Rendered owsExceptionReport(ErrorRenderer.Error error) {
  String xml = "...";  // escape every value
  return new ErrorRenderer.Rendered("application/xml", xml.getBytes(StandardCharsets.UTF_8));
}
```

The renderer gets only the status, an error code of the core, a generic text and the correlation id. It never gets a message of an exception or input of the request. The core uses it for all errors of the route: the errors of the core, of Spring MVC and of Tomcat. When the renderer throws or gives an invalid content type, the core answers in RFC 9457.

## Step 8: Build profile

In `service-gateway-application/pom.xml`, add a profile:

```xml
<profile>
    <id>example</id>
    <dependencies>
        <dependency>
            <groupId>de.civitas-core</groupId>
            <artifactId>service-gateway-module-example</artifactId>
        </dependency>
    </dependencies>
</profile>
```

Add the profile name to the rule `requireActiveProfile` of the execution `module-profile` in the same file (`<profiles>health,example</profiles>`).

The profile `health` is active by default. When you give a profile with `-P`, Maven switches off the default. So build with all modules that the image must have:

```bash
mvn package -DskipTests -Phealth,example
```

Change the CI job in `.gitlab/ci/service-gateway.yml` and the comment in `service-gateway/Dockerfile` when the image must contain the new module.

## Step 9: Tests

- **Unit tests** in the module: the controller and the logic without Spring, as `HealthControllerTest`.
- **Tests with the core** in `service-gateway-application`: a module cannot depend on the core, so these tests run in the application. Use `GatewayRoutesTest` as the pattern: `@SpringBootTest` with `ServiceGatewayApplication` and your configuration, and `GatewayClient` for requests with and without a caller and with the scope headers (`scopes(...)`). Add your module as a test dependency there.
- **Tests of the Rego** that sets the scope headers: in `authz/rego/test/`, with `authz/rego/run-tests.sh`.

Test each route with an allowed and a blocked case: a caller who sees the entry, a caller who does not see it, `anonymous` on an `optional` route, and a missing scope header (for a caller: 403 on an `authenticated` route, empty scopes on an `optional` route; for `anonymous`: empty scopes, and 403 with only a pool header). For a write, test the two audit entries.

Run the full reactor, never `-pl`: with `-pl`, Maven takes an old core from `~/.m2`.

```bash
cd service-gateway && mvn verify
```

## Step 10: Outside the module code

A module is not complete without these parts:

| Part | Where | Content |
|---|---|---|
| Scope headers | `authz/rego/` (provider of the backend, `main.rego`), with tests in `authz/rego/test/` | OPA must allow each route and set `X-Allowed-Scope-Ids` (and `X-Allowed-Pool-Ids` where pools apply) for every caller with a token; without the header the gateway answers 403 on an `authenticated` route. An empty value from OPA reaches the gateway as a missing header. For an `optional` route, OPA must also allow `anonymous`, as `_open_data` for the payload today; a scope header for `anonymous` is not needed. |
| Permission map | `authz/rego/data/backends/<backend id>/data.json` | One entry per route with a caller. Without an entry, OPA denies the route in APISIX. An `optional` route must allow every authenticated caller and `anonymous`: the scopes decide what the caller sees. See "Adding a New Backend" in [authz/rego/README.md](../../authz/rego/README.md). |
| APISIX routes | `civitas-core-deployment`, component `service-gateway` | Routes on `api.<domain>/v1/<name>/` with one plugin configuration for all access modes, the same as for the platform routes (`openid-connect` with `unauth_action: pass`, `opa` with `send_headers_upstream`, the headers from outside removed). Their priority must be above the FROST route `/v1/*`. |
| Helm values | `civitas-core-deployment`, component `service-gateway` | `modules.<name>.*`, one Secret and one network policy per module (for example to the database). |
| Documentation | `service-gateway/README.md`, the user documentation | The settings of the module with their defaults, and the operator notes in the MR. |

OPA reads Groups and Assignments through the authz repository, not from the claims.

## What stops the start

The gateway does not start when one of these is true. The start log gives the reason:

- The module name is not kebab-case, or two modules have the same name.
- A controller mapping is outside `/v1/<name>/`, or a module other than `health` maps `/health`.
- A declared route has other methods than its controller.
- A route declares a read for a method other than `GET`, `HEAD` or `POST`.
- A body limit is 0 or less, or above `gateway.limits.buffered-bodies`.
- A handler has an async return type.
- A name under `gateway.modules` is not a module in the image.

## Checklist for the merge request

- [ ] Routes, access modes, Operations and the scopes per route are in the spec of the feature.
- [ ] Each route is declared; no route is `optional` without a reason in the spec.
- [ ] Each result is filtered with the allowed scopes, outside the filters of the caller.
- [ ] Rego that sets the scope headers, with tests for every caller type, also `anonymous`.
- [ ] Permission map entries for each route with a caller.
- [ ] Tests: allowed and blocked case for each route, scope header missing, audit of writes.
- [ ] Build profile, `requireActiveProfile` and CI updated.
- [ ] Settings documented with secure defaults; operator notes in the MR.
- [ ] Label `cop it-sec` when the module adds an `optional` route or a write.
