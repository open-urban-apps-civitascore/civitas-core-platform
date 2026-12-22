# Config Adapter – Deployment Configuration

The config adapter consumes CloudEvents from Kafka, applies configuration to backend services (Keycloak, APISIX, FROST, GeoServer, PostGIS, Apache NiFi), and orchestrates the dataset sagas. It is a plain Java application — not Spring Boot — so there are no Spring profiles and no `SPRING_*` variables.

## How configuration is resolved

Three layers: **environment variables**, then **`application.properties`** on the classpath baked into the JAR, then a **code default** where the reading code supplies one. **JVM system properties are not consulted** — `-Dkafka.bootstrap.servers=…` has no effect on any property in this document, and the only `-D` flags that work are those a library reads itself (see [Logging](#23-logging)).

Env-var names derive from the property key: **uppercase, then `.` → `_`, then `-` → `_`**. No other transformation applies, so camelCase collapses into a single run — `kafka.bootstrap.servers` → `KAFKA_BOOTSTRAP_SERVERS`, `pipeline.status-topic` → `PIPELINE_STATUS_TOPIC`, `postgis.jdbc.maxPoolSize` → `POSTGIS_JDBC_MAXPOOLSIZE`.

> **An empty env var is indistinguishable from unset.** `FOO=` falls through to `application.properties` and then to the code default, so a value that ships cannot be blanked out by setting its variable to the empty string. Never treat "leave it empty to disable" as an option — use an explicit sentinel value instead.

List-valued properties are comma-separated strings. `${...}` interpolation is applied to every resolved value whichever layer supplied it, so a secret containing `${` is rewritten. The `Default` columns below report what ships: the packaged value where `application.properties` carries one, otherwise the code default. *(none)* means no layer supplies a value, so the property resolves to unset; *(required)* means the same and startup throws; `""` means the empty string is what ships.

## 1. Required for Production

### 1.1 Build and Packaging

| Requirement | Value |
|---|---|
| Build command | `mvn package -Pdist -pl config-adapter-application` |
| Artifact | `config-adapter-application/target/config-adapter-application-<version>.jar` |
| Run command | `java $JAVA_OPTS -jar config-adapter.jar` |
| Java | 25 |

> **`-Pdist` is mandatory.** The APISIX, FROST, NiFi, GeoServer, PostGIS and examples modules are added as runtime dependencies only by that profile; without it the shaded JAR contains none of them and startup fails — first with `Adapter '<name>' not found via ServiceLoader`, or, if `adapters` avoids them, with `Required SagaCommandHandlers not registered: [frost, apisix]`. The shade plugin merges every module's `META-INF/services` registrations, so a packaging change that drops that merge breaks all `ServiceLoader` discovery at once.

### 1.2 Kafka

| Property | Env var | Default | Description |
|---|---|---|---|
| `kafka.bootstrap.servers` | `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Broker list. Used by both the adapter consumers and the saga orchestrator. |
| `kafka.group.id` | `KAFKA_GROUP_ID` | `config-adapter-group` | Consumer group for the adapter consumers. |
| `flowable.kafka.group.id` | `FLOWABLE_KAFKA_GROUP_ID` | `config-adapter-flowable-group` | Consumer group for the saga trigger consumer. |
| `<adapter>.topics` | `<ADAPTER>_TOPICS` | packaged for `keycloak`, `apisix`, `frost`, `postgis`, `dummylog` | Comma-separated topics for each enabled adapter. Validated against the topic registry — an unknown value fails startup. An adapter with no topics is **skipped with a warning**, or fails startup with `No valid consumers created` if it is the only enabled adapter. |
| `pipeline.status-topic` | `PIPELINE_STATUS_TOPIC` | `de.civitascore.pipeline.status` | Topic carrying pipeline state transitions. |

Fixed, non-configurable settings: `auto.offset.reset=earliest`, `enable.auto.commit=false`, `acks=all`, `retries=MAX_VALUE`, `enable.idempotence=true`. The saga trigger consumer also sets `max.poll.records=1` and `max.poll.interval.ms=600000` (10 minutes): the synchronous steps of a saga run in its poll thread, and one saga can take minutes. A saga that takes longer removes the consumer from its group; Kafka then gives the trigger to a consumer again. The Superset step limits its rate-limit pauses to 60 s for each step. Sends are synchronous. Hard-coded topics: the saga trigger topic `de.civitascore.dataset.saga.trigger` and the saga result topic `de.civitascore.saga.result`; result events for the event-driven adapters go to the `resultTopic` carried in each incoming event's metadata.

> **No transport security is implemented.** No `security.protocol`, `sasl.*` or `ssl.*` setting is read anywhere and there is no passthrough for arbitrary Kafka client properties, so the adapter can only reach a **PLAINTEXT, unauthenticated** broker; connecting it to a secured cluster is a code change, not a configuration change.

### 1.3 Flowable State Database

The saga orchestrator keeps its state in a dedicated PostgreSQL database. Only the password fails fast: url and username ship with packaged values, so an unset `FLOWABLE_JDBC_URL` connects to `localhost:5432` instead of failing.

| Property | Env var | Default | Description |
|---|---|---|---|
| `flowable.jdbc.url` | `FLOWABLE_JDBC_URL` | `jdbc:postgresql://localhost:5432/flowable` | JDBC URL of the Flowable database. |
| `flowable.jdbc.username` | `FLOWABLE_JDBC_USERNAME` | `flowable` | Database user. |
| `flowable.jdbc.password` | `FLOWABLE_JDBC_PASSWORD` | *(required)* | Database password. An empty string is accepted; null is not. |

> **The database and its user must already exist.** Flowable creates its own tables on first start but not the database, and pointing the adapter at an absent database produces a crash loop.

The connection pool is fixed at 5 connections and exposes no tuning knobs. Credentials here are passed through verbatim — `ENC(...)` is **not** supported.

### 1.4 Adapter Selection

| Property | Env var | Default | Description |
|---|---|---|---|
| `adapters` | `ADAPTERS` | `keycloak,apisix,frost` | Comma-separated adapter names to enable. Empty fails startup. |
| `eventhandler.name` | `EVENTHANDLER_NAME` | `kafka` | Event transport. `kafka` is the only implementation. |
| `eventconsumer.name` | `EVENTCONSUMER_NAME` | *(none)* | Alternative to `eventhandler.name`; **mutually exclusive** with it. |
| `eventpublisher.name` | `EVENTPUBLISHER_NAME` | *(none)* | Optional, and **mutually exclusive** with `eventhandler.name` — adding it to a deployment that sets `EVENTHANDLER_NAME` aborts startup. A name that resolves to no implementation logs a warning and continues. |
| `orchestrator.engine` | `ORCHESTRATOR_ENGINE` | `flowable` | Saga orchestrator. Any other value aborts startup. |

Selectable adapter names: `keycloak`, `apisix`, `frost`, `geoserver`, `postgis`, `dummylog`.

> **`nifi` is not a valid entry in `adapters`.** The NiFi module registers a saga handler and no event adapter; listing it fails startup with `Adapter 'nifi' not found via ServiceLoader`.
>
> **Saga handlers ignore `adapters` entirely.** Every saga handler on the classpath is loaded and initialised regardless of this list, and one that fails to initialise is dropped with a warning — except `frost` and `apisix`, which are required and abort startup when absent, so a misconfigured `apisix.*` or `frost.*` value kills startup even though the immediate log line reads as a mere dropped handler.

### 1.5 APISIX Gateway Provisioning

| Property | Env var | Default | Description |
|---|---|---|---|
| `apisix.admin.key` | `APISIX_ADMIN_KEY` | *(required)* | Admin API key, sent as `X-API-KEY`. |
| `apisix.api.host` | `APISIX_API_HOST` | *(required)* | Public data-plane hostname; becomes each dataset route's `hosts` filter. |
| `apisix.api.public.url` | `APISIX_API_PUBLIC_URL` | *(required)* | Public base URL reported back to portal-backend. Trailing slashes are stripped. |
| `apisix.plugin.config.id` | `APISIX_PLUGIN_CONFIG_ID` | *(required)* | Plugin config attached to **every** dataset route. |
| `apisix.service.id` | `APISIX_SERVICE_ID` | *(required)* | Stamped as `service_id` on every dataset route. |
| `apisix.admin.url` | `APISIX_ADMIN_URL` | `http://localhost:9180` | Admin API base URL. |
| `apisix.geoserver.url` | `APISIX_GEOSERVER_URL` | `http://civitas-geoserver:8080/geoserver` | Upstream for OWS named APIs. Validated only when an OWS route is provisioned. Must be reachable **from the gateway**. |
| `apisix.ngsild.broker.url` | `APISIX_NGSILD_BROKER_URL` | *(none)* | Upstream for `NGSI_LD` named APIs (Scorpio, root URL without path). Validated only when an `NGSI_LD` route is provisioned. Must be reachable **from the gateway**. Must be the same URL as `broker_url` of the `ngsi-ld-guard` plugin metadata: the plugin reads stored subscriptions from that URL and rewrites `Location` headers that start with it. A changed value reaches the routes of a Dataset at its next release, as with `apisix.geoserver.url` and the URLs of the Pipelines. |
| `apisix.ngsild.context.internal.base` | `APISIX_NGSILD_CONTEXT_INTERNAL_BASE` | *(none)* | Root URL of the read listener of the context backend (spec D11, C12). The documents are at `{base}/{datasetId}/{urn}:{entityType}`; the `ngsi-ld-guard` plugin of a route gets `{base}/{datasetId}` as `context_internal_base` and rewrites between it and the public form `apisix.api.public.url` + `/v1/datasets/{datasetId}/{slug}/ngsi-ld/v1/jsonldContexts/{urn}:{entityType}`. Must be reachable from the gateway, the broker and NiFi. Required for an `NGSI_LD` route. |
| `apisix.proxy.rewrite.headers.remove` | `APISIX_PROXY_REWRITE_HEADERS_REMOVE` | *(none)* | Additional request headers to strip on dataset routes. |

> **Two of these are security-critical.** `apisix.plugin.config.id` is what attaches OIDC and OPA to a dataset route — a route provisioned without it is reachable without authorization — and `apisix.service.id` is how OPA resolves which backend a request targets, without which OPA rejects every dataset route as an unknown backend. Neither has a default, precisely so that a deployment cannot come up half-secured.

> An `NGSI_LD` route carries only the facts of its Dataset, and its `proxy-rewrite` sets `NGSILD-Tenant` to the Dataset. The settings of the gateway (broker and OPA for the plugin's own calls, history switch, lifetime of anonymous subscriptions) are the APISIX plugin metadata of `ngsi-ld-guard`, which the deployment writes, not the config adapter (`apisix-plugins/ngsi-ld-guard/README.md`). Without it, every `NGSI_LD` route answers 503.

> `X-Allowed-Scope-Ids` and `X-Allowed-Pool-Ids` are **always** stripped and cannot be re-enabled; this property only adds further headers to that baseline. Those two headers carry OPA's authorization decision, so a client-supplied copy reaching the backend would be an authorization bypass — see `portal-backend/DEPLOYMENT.md` for the gateway side of the same contract.

The adapter must also be able to authenticate to FROST as an upstream credential provider: set either `apisix.frost.basic.auth.username` + `apisix.frost.basic.auth.password`, or `apisix.frost.api.key` (with optional `apisix.frost.api.key.header`, default `X-API-Key`). Configuring neither fails startup; configuring both makes basic auth win and logs a warning. The Admin API client is fixed at a 10 s connect and 30 s read timeout.

### 1.6 FROST

| Property | Env var | Default | Description |
|---|---|---|---|
| `frost.url` | `FROST_URL` | `http://localhost:8085/FROST-Server/v1.1` | FROST base URL as the adapter reaches it. Trailing `/` stripped. |
| `frost.public.url` | `FROST_PUBLIC_URL` | `http://civitas-frost:8080/FROST-Server/v1.1` | Externally visible base URL reported in saga results; falls back to `frost.url` only when no layer supplies it. Set it whenever the internal and external addresses differ. |
| `frost.api.key` | `FROST_API_KEY` | *(none)* | API key. |
| `frost.api.key.header` | `FROST_API_KEY_HEADER` | `X-API-Key` | Header carrying the API key. |
| `frost.basic.auth.username` | `FROST_BASIC_AUTH_USERNAME` | *(none)* | Basic auth user. |
| `frost.basic.auth.password` | `FROST_BASIC_AUTH_PASSWORD` | *(none)* | Basic auth password. |

At least one of basic auth or API key must be set, or startup fails. If both are set, basic auth wins and a warning is logged.

### 1.7 Credential Encryption

| Variable | Format | Description |
|---|---|---|
| `CIVITAS_MASTER_KEY` | 64 hex characters (256 bits) | Master key for decrypting `ENC(...)` values. Must match the key portal-backend encrypted with. |

This is read **directly from the environment** — it is not a configuration property and cannot be placed in `application.properties`. A value that does not decode to exactly 32 bytes fails with an explicit error. On the NiFi path only, the ordinary property `nifi.master-key` (`NIFI_MASTER_KEY`) overrides it, so key material can live in the properties file there; an invalid value drops the NiFi saga handler with a warning rather than failing startup.

Properties that accept an `ENC(...)` value: `geoserver.admin.password`, `geoserver.postgis.password`, `nifi.frost.basic.auth.username` / `.password` — which fall back to the unprefixed `frost.basic.auth.*` — PostGIS **role** passwords carried in event payloads, NiFi datasource credentials carried in saga payloads, and the datasource credentials of a connection test request.

Everything else takes its value verbatim — notably `postgis.jdbc.password`, `flowable.jdbc.password`, `keycloak.password`, `apisix.admin.key`, `frost.api.key` and `nifi.oidc.client-secret`. Two asymmetries follow from that: the same `frost.basic.auth.password` is decrypted on the NiFi sink path but consumed verbatim by the FROST adapter, and a datasource credential arriving in a saga payload is decrypted while the `nifi.postgis.password` **property** is forwarded to NiFi as-is.

| Situation | Outcome |
|---|---|
| No key, no `ENC(...)` values anywhere | Starts normally; logs a warning per component. |
| No key, an `ENC(...)` GeoServer password, `geoserver` listed in `adapters` | Fails at **startup**. |
| No key, an `ENC(...)` GeoServer password, `geoserver` not listed in `adapters` — the packaged default | Startup **succeeds** and `/health/ready` latches: the GeoServer saga handler is dropped with a warning and every GeoServer dataset step then fails at runtime. Alert on the dropped-handler warning. |
| No key, an `ENC(...)` value arriving in an event or saga payload | Fails **that event or step**, not startup. |
| Wrong key | Decryption fails at use time with an authentication-tag error — for `geoserver.admin.password` use time is startup. Never silent. |

> **Key stretching costs real startup time.** The key is stretched with PBKDF2 at 600 000 iterations, independently in each component that needs it — budget the readiness and liveness initial delays accordingly.

## 2. Optional / Tuning

### 2.1 Health Check and Probes

| Property | Env var | Default | Description |
|---|---|---|---|
| `healthcheck.port` | `HEALTHCHECK_PORT` | `8280` | Port for the health endpoints. Binds `0.0.0.0`. A non-integer value fails startup. |

| Path | Meaning | 200 when |
|---|---|---|
| `/health` | Detailed status, including the consumer count | Ready and at least one consumer is running |
| `/health/ready` | Readiness | Startup completed |
| `/health/live` | Liveness | **Always** |

> **Three different ports are in play and they do not agree**: the code default is `8080`, the packaged properties file sets `8280`, and the image's own `HEALTHCHECK` polls `8089`. Set `HEALTHCHECK_PORT` explicitly and make the container healthcheck, the Kubernetes probes and this value agree — otherwise the container reports unhealthy while the application is fine.
>
> **`/health/live` is a constant.** It answers 200 unconditionally, but only once the health server is bound — which happens after key stretching and the Flowable bootstrap, so liveness needs an initial delay as much as readiness does. A wedged consumer loop is never restarted by it, so treat liveness as a process-alive check only. Readiness is latched once at startup and is never withdrawn while running; it does not track Kafka partition assignment.

### 2.2 Retry and DLQ

| Property | Env var | Default | Description |
|---|---|---|---|
| `kafka.retry.max.attempts` | `KAFKA_RETRY_MAX_ATTEMPTS` | `3` | Retries for a retryable failure. |
| `kafka.retry.initial.backoff.ms` | `KAFKA_RETRY_INITIAL_BACKOFF_MS` | `1000` | First backoff. Doubles per attempt, capped at 30 s. |
| `kafka.dlq.topic` | `KAFKA_DLQ_TOPIC` | `de.civitascore.configadapter.dlq` | Dead-letter topic. |
| `kafka.publish.timeout.ms` | `KAFKA_PUBLISH_TIMEOUT_MS` | `5000` | Synchronous send timeout. |
| `kafka.max.poll.interval.ms` | `KAFKA_MAX_POLL_INTERVAL_MS` | `300000` | **Validation input only.** |

Classification: a retryable failure is retried with exponential backoff and then dead-lettered; a fatal failure is dead-lettered immediately; any other exception is treated as fatal. DLQ sends are synchronous; a failed DLQ send abandons the remainder of the polled batch and carries no redelivery guarantee. A startup gate rejects a retry configuration whose total backoff exceeds 80 % of `kafka.max.poll.interval.ms`, to stop a long backoff from triggering a consumer-group rebalance.

> **`kafka.max.poll.interval.ms` is never applied to the consumer.** It feeds that validation gate only, so raising it to permit a longer backoff passes the check while leaving the broker's actual limit at the Kafka default and a rebalance can still occur. Change the backoff, not this value.

### 2.3 Logging

Logging is SLF4J-simple, configured by `simplelogger.properties` in the JAR. There is no Logback or Log4j, no `logging.level.*` property, and no runtime log-level endpoint. Defaults: root `info`, `de.civitascore.configadapter` `debug`, `org.apache.kafka` `warn`, `org.keycloak` `info`.

Levels are overridden with JVM system properties, the one place `-D` flags do work — `JAVA_OPTS="$JAVA_OPTS -Dorg.slf4j.simpleLogger.log.de.civitascore.configadapter=debug"`.

### 2.4 Per-Adapter Connection Settings

Env-var names for the per-adapter connection settings. Each module's README owns the property contract and the adapter's behaviour.

> **Every setting in this section ships either with a local-development value or unset, and none of the shipped values is production-appropriate.** Set each one explicitly rather than relying on what ships — the development values point at `localhost` or at the local compose stack's hostnames, so an unset variable produces a connection failure against the wrong host rather than a configuration error. Where an absent value has some other consequence, it is called out below.

**Keycloak**

| Property | Env var |
|---|---|
| `keycloak.url` | `KEYCLOAK_URL` |
| `keycloak.realm` | `KEYCLOAK_REALM` |
| `keycloak.username` | `KEYCLOAK_USERNAME` |
| `keycloak.password` | `KEYCLOAK_PASSWORD` |
| `keycloak.client.id` | `KEYCLOAK_CLIENT_ID` |
| `keycloak.invitation.client.id` | `KEYCLOAK_INVITATION_CLIENT_ID` |
| `keycloak.invitation.redirect.uri` | `KEYCLOAK_INVITATION_REDIRECT_URI` |

> `keycloak.password` **has a hard-coded fallback of `admin`.** Nothing fails if it is unset — the adapter silently tries `admin` and the connection check then fails at startup with an authentication error rather than a missing-configuration one. Always set it explicitly.

The two `invitation` properties are **both-or-neither**: setting exactly one fails startup. The adapter also verifies the Keycloak connection during startup and aborts if it cannot reach the server.

**GeoServer**

| Property | Env var |
|---|---|
| `geoserver.url` | `GEOSERVER_URL` |
| `geoserver.public.url` | `GEOSERVER_PUBLIC_URL` |
| `geoserver.admin.user` | `GEOSERVER_ADMIN_USER` |
| `geoserver.admin.password` | `GEOSERVER_ADMIN_PASSWORD` |
| `geoserver.postgis.host` | `GEOSERVER_POSTGIS_HOST` |
| `geoserver.postgis.port` | `GEOSERVER_POSTGIS_PORT` |
| `geoserver.postgis.database` | `GEOSERVER_POSTGIS_DATABASE` |
| `geoserver.postgis.user` | `GEOSERVER_POSTGIS_USER` |
| `geoserver.postgis.password` | `GEOSERVER_POSTGIS_PASSWORD` |

The datastore schema is derived per dataset and is not configurable. Enabling the event-driven GeoServer adapter additionally requires `GEOSERVER_TOPICS`, which the packaged properties file does not set.

**PostGIS**

| Property | Env var |
|---|---|
| `postgis.jdbc.url` | `POSTGIS_JDBC_URL` |
| `postgis.jdbc.user` | `POSTGIS_JDBC_USER` |
| `postgis.trino.reader-role` | `POSTGIS_TRINO_READER_ROLE` |
| `postgis.jdbc.password` | `POSTGIS_JDBC_PASSWORD` |
| `postgis.jdbc.maxPoolSize` | `POSTGIS_JDBC_MAXPOOLSIZE` |
| `postgis.jdbc.connectionTimeoutMs` | `POSTGIS_JDBC_CONNECTIONTIMEOUTMS` |

`postgis.trino.reader-role` is optional. Set it to the existing role of Trino's PostgreSQL connector: `postgis_trino_reader` in the dev environment and in CI, `trino` in the deployment. Give that role no rights on the tables, so that Trino reads only the views. The adapter then grants that role access to the readable dataset views.

The PostGIS extension must already be installed in the target database; the adapter does not create it. The pool does not fail startup when the database is unreachable — failures surface per event as retryable.

> **Database identities:** The optional per-dataset `readRole` receives schema privileges and `SELECT` on the physical table. When `postgis.trino.reader-role` is set, that existing role receives `USAGE` and `SELECT` on the readable view schema. `postgis.jdbc.user`, `geoserver.postgis.user` and `nifi.postgis.user` must have the privileges required for their own operations.

**Superset**

| Property | Env var | Purpose |
|---|---|---|
| `superset.url` | `SUPERSET_URL` | Superset REST API base URL. Required, no default. Use `https`; with `http` the adapter logs a warning at startup, because it sends the service account password to this URL. |
| `superset.service.username` | `SUPERSET_SERVICE_USERNAME` | Local Superset service account for adapter API calls. Required. Use the same name as the OPA config key `trino_local_admin_user` (default `civitas-config-adapter`): through Superset, this account reads the metadata of all Dataset schemas in Trino, but no rows (see `authz/rego/README.md`). |
| `superset.service.password` | `SUPERSET_SERVICE_PASSWORD` | Password for that account; supply from a secret. Required. |
| `superset.trino.database-name` | `SUPERSET_TRINO_DATABASE_NAME` | Connection name managed by CORE, normally `CORE`. |
| `superset.trino.url` | `SUPERSET_TRINO_URL` | Internal Trino URL used to create or reconcile that connection. Required, no default. Its scheme must be the same as `superset.trino.http-scheme`; it has no path. |
| `superset.trino.username` | `SUPERSET_TRINO_USERNAME` | Trino service identity stored in the Superset connection. Required. |
| `superset.trino.password` | `SUPERSET_TRINO_PASSWORD` | Trino service password; supply from a secret. |
| `superset.trino.catalog` | `SUPERSET_TRINO_CATALOG` | Default catalog of the connection, normally `geodata`. The connection allows only this one catalog. PostGIS datasets use `geodata`. FROST datasets use the connection catalog; their SQL names the catalog `sensordata` in full. |
| `superset.trino.schema` | `SUPERSET_TRINO_SCHEMA` | Default schema, normally `information_schema`. |
| `superset.trino.http-scheme` | `SUPERSET_TRINO_HTTP_SCHEME` | HTTP scheme used by the Trino driver, `https` (default) or `http`. |
| `superset.trino.tls-verify` | `SUPERSET_TRINO_TLS_VERIFY` | Whether the driver verifies Trino's TLS certificate. |

If `superset.url`, the service account or the Trino settings are missing or contradict each other, the adapter still starts, but without the Superset handler. It logs the cause once at startup as an `ERROR`. The Superset steps then fail with `No SagaCommandHandler registered for adapter: superset`. Create and update report `dashboardSyncFailed`, and the portal shows the dashboards as not synchronized; delete and unrelease continue.

The Superset adapter creates or updates the `CORE` connection through Superset's REST API when it registers or deregisters a dataset. It resolves the connection ID by name. Do not configure a second `CORE` connection through Superset startup imports or a fixed numeric ID. The adapter also ensures the narrow dataset-creator role for dashboard editor groups. Trino and OPA remain responsible for data-plane access checks.

**NiFi**

| Property | Env var |
|---|---|
| `nifi.url` | `NIFI_URL` |
| `nifi.tls.insecure` | `NIFI_TLS_INSECURE` |
| `nifi.oidc.token-uri` | `NIFI_OIDC_TOKEN_URI` |
| `nifi.oidc.client-id` | `NIFI_OIDC_CLIENT_ID` |
| `nifi.oidc.client-secret` | `NIFI_OIDC_CLIENT_SECRET` |
| `nifi.oidc.scope` | `NIFI_OIDC_SCOPE` |
| `nifi.runtime-monitor.interval-ms` | `NIFI_RUNTIME_MONITOR_INTERVAL_MS` |
| `nifi.frost.url` | `NIFI_FROST_URL` |
| `nifi.frost.basic.auth.username` / `.password` | `NIFI_FROST_BASIC_AUTH_USERNAME` / `_PASSWORD` |
| `nifi.postgis.url` / `.user` / `.password` | `NIFI_POSTGIS_URL` / `_USER` / `_PASSWORD` |
| `nifi.ngsild.broker.url` | `NIFI_NGSILD_BROKER_URL` |
| `nifi.ngsild.context.internal.base` | `NIFI_NGSILD_CONTEXT_INTERNAL_BASE` (root URL of the read listener of the context backend; the sink uses `{base}/{datasetId}/{urn}:{entityType}`) |
| `nifi.master-key` | `NIFI_MASTER_KEY` |
| `nifi.mqtt.truststore.path` / `.type` | `NIFI_MQTT_TRUSTSTORE_PATH` / `_TYPE` |
| `nifi.mqtt.truststore.password` | `NIFI_MQTT_TRUSTSTORE_PASSWORD` |
| `nifi.mqtt.truststore.password-parameter` | `NIFI_MQTT_TRUSTSTORE_PASSWORD_PARAMETER` |
| `nifi.mqtt.truststore.parameter-context` | `NIFI_MQTT_TRUSTSTORE_PARAMETER_CONTEXT` |

Most NiFi misconfiguration fails the first affected pipeline deployment rather than startup. The `nifi.ngsild.*` keys ship unset: a pipeline with an `NGSI_LD` sink then fails its deployment and names the missing key. The adapter plans all pipelines of a deploy, update or restore command before the first NiFi call, so the whole command fails: the other pipelines of the same Dataset are also not deployed. Pipelines of Datasets without an `NGSI_LD` sink are not affected.

> **A TLS MQTT source validates the broker against `nifi.mqtt.truststore.*`.** When a datasource sets `tls.enabled`, the generated flow adds an SSL context service pointed at that store. The defaults describe the **JVM's own trust store** — `${JAVA_HOME}/lib/security/cacerts`, type `PKCS12`, opened with its conventional password `changeit` — so a broker with a publicly trusted certificate works with no configuration at all. They deliberately do **not** describe NiFi's node truststore: that one carries no public roots and also backs cluster-internal TLS and the OIDC back-channel.
>
> A broker behind a **private CA** needs a dedicated store the deployment provisions and mounts, named by `path` and `type`, plus one of three ways for it to open:
>
> | Configuration | Behaviour |
> |---|---|
> | `password-parameter` (+ `parameter-context`) | The flow carries only the parameter *name*; the deployment writes the value into that NiFi Parameter Context, because a sensitive value never travels in a flow. Use this for a real password. |
> | `password` | A literal, pushed onto the controller service over REST after upload — never written into the flow. Only for a well-known store password, as the JDK default is. |
> | `password-parameter=none` | The store opens without a password. NiFi's *validation* path reads a blank password as an empty `char[]`, which a MAC-protected PKCS12 rejects, so this suits only a store written without a MAC. |
>
> Setting a password parameter, `none` included, discards any configured literal — it is the complete answer to how the store opens. Whichever store is used must carry the broker's CA, otherwise the pipeline deploys clean and fails at runtime when the processor connects. TLS without a configured path and type fails the deployment; there is no fallback to plaintext.

**NGSI-LD**

| Property | Env var | Default |
|---|---|---|
| `ngsild.scorpio.url` | `NGSILD_SCORPIO_URL` | *(none — integration off)* |
| `ngsild.authz.user-context.url` | `NGSILD_AUTHZ_USER_CONTEXT_URL` | `http://civitas-authz-repository:8091/api/v1/user-context` |
| `ngsild.portal.dataset-state.url` | `NGSILD_PORTAL_DATASET_STATE_URL` | `http://civitas-authz-repository:8091/api/v1/dataset-pool` |
| `ngsild.reconcile.interval` | `NGSILD_RECONCILE_INTERVAL` | `PT5M` |
| `ngsild.history.enabled` | `NGSILD_HISTORY_ENABLED` | `true` |
| `ngsild.context.store.url` | `NGSILD_CONTEXT_STORE_URL` | *(none — required when the integration is on)* |
| `ngsild.context.store.username` | `NGSILD_CONTEXT_STORE_USERNAME` | *(none — required when the integration is on)* |
| `ngsild.context.store.password` | `NGSILD_CONTEXT_STORE_PASSWORD` | *(none — required when the integration is on; secret)* |
| `ngsild.context.reconcile.grace` | `NGSILD_CONTEXT_RECONCILE_GRACE` | `PT5M` |

> **`ngsild.scorpio.url` switches the NGSI-LD integration on.** It ships unset: the `ngsild` saga handler is then not registered (logged at INFO, no error), the create saga of a dataset with an `NGSI_LD` sink, or with a removed one whose data the release deletes, fails, unrelease and delete skip their NGSI-LD step with a warning (the entities, history and subscriptions stay in the broker database), and the `ngsild-reconcile` timer process is not deployed. A timer process deployed by an earlier start with NGSI-LD on stays in the Flowable database; it keeps running and skips its step without an error. When it is set, both authz-repository URLs are required. Each dataset is one Scorpio tenant: the adapter sends `NGSILD-Tenant: {datasetId}` with every request, and Scorpio creates the tenant (one schema) on its first use. Scorpio has no API to delete a tenant, so the removal of a dataset leaves an empty schema behind. `ngsild.reconcile.interval` is read by the orchestrator; a changed value deploys a new version of the timer process at the next start. `ngsild.history.enabled` is `true` by default (D-e) and must have the same value as `history_enabled` of the `ngsi-ld-guard` plugin metadata and the history switch of Scorpio: with `true`, the removal of a dataset or of the data of a removed entity type fails when the history query answers 400 or 404, or a history delete answers 400, instead of reading this as "history off" and leaving the history behind; a 404 on the history delete of one entity means that this entity has no history. Set both to `false` only when Scorpio keeps no history. The platform never pauses a subscription: unrelease keeps the data and the subscriptions (without the route and the pipelines nothing changes and no notification fires). The release (`PROVISION`) and `RECONCILE` delete the subscriptions of a dataset whose NGSI-LD API has "Enable subscriptions" off, whose notification target the allowlist of the API no longer allows, and those made through an API that the dataset no longer has (another slug in their `jsonldContext`). The release also deletes every subscription made through the platform when the slug of the NGSI-LD API differs from the slug of the last release, which the portal stores. `RECONCILE` also deletes the subscriptions of an owner who lost the read Permission, and the anonymous ones when the dataset is no longer open data or they expired. A fact that cannot be read deletes nothing.

> **Context backend (spec D11, D14, D17).** `ngsild.context.store.*` point to the write listener of the context backend (NGINX WebDAV, Basic Auth). The release (`PROVISION`) deletes the folder `{url}/{datasetId}/` and then writes one `@context` document for each entity type of the `NGSI_LD` Data storages (Data storages of one type share it) with `PUT` (`Content-Type: application/ld+json`); a failed write fails the release, and its compensation deletes the folder. Unrelease (`REMOVE_CONTEXTS`), delete (`UNPROVISION`) and the compensation delete the folder with `DELETE` and `Depth: infinity` (404 is no error). When an earlier unrelease step failed, the Dataset stays released, so the unrelease skips the step and keeps the folder. `RECONCILE` lists the folders with `GET {url}/` (NGINX `autoindex_format json`) and deletes the folder of each Dataset that the authz-repository does not know or whose status is not `AVAILABLE` while the authz-repository reports that no saga of the Dataset runs (an unrelease removes its folder itself, after the wait for running writes); a folder whose name is no UUID is not touched. `RECONCILE` keeps a folder that is younger than `ngsild.context.reconcile.grace` (ISO-8601 duration, default `PT5M`), counted from the `mtime` of the listing, and a folder without a readable `mtime`: the authz-repository can show a Dataset as not released for a short time after the release wrote its folder (restart, Kafka lag). A larger value covers a longer lag; the folder of a Dataset that is not released then stays longer. An invalid or negative value stops the `ngsild` handler at start (logged at ERROR). It cannot write missing documents: after a loss of the volume, unrelease and release the affected Datasets. The three values have no defaults; when the integration is on and one is blank, the `ngsild` handler does not start (logged at ERROR), so releases with an `NGSI_LD` sink fail, and so do the unrelease and delete of such a dataset: only a handler switched off on purpose lets their NGSI-LD step skip. Supply the password from a Secret; the adapter never logs it.

**Flowable** — see [§1.3](#13-flowable-state-database).

### 2.5 Connection Test

The connection test answers the portal's "test connection". It connects to the data source with its own SQL, MQTT and HTTP clients. [config-adapter-connection-test/README.md](config-adapter-connection-test/README.md) describes what it checks.

It runs as a **workload of its own**, never inside config-adapter. The workload uses the same image with another main class:

```
java $JAVA_OPTS -cp /civitas/config-adapter.jar de.civitascore.configadapter.application.ConnectionTestApplication
```

- **Requirements:** `kafka.bootstrap.servers` and `CIVITAS_MASTER_KEY`. The key decrypts the passwords in a request. The workload reads the same `application.properties` layering as config-adapter.
- **Without the workload**, the portal answers every test with 504.
- **Probes:** `/health/live` and `/health/ready` on `healthcheck.port` (packaged default `8280`). Set `HEALTHCHECK_PORT` to the port the probes use, as for config-adapter. `/health` reports `DOWN`, because the workload runs no adapter consumer.

| Property | Env var | Default | Description |
|---|---|---|---|
| `connectiontest.kafka.request-topic` | `CONNECTIONTEST_KAFKA_REQUEST_TOPIC` | `de.civitascore.connectiontest.request` | Must match portal-backend's `connection-test.request-topic`. |
| `connectiontest.kafka.result-topic` | `CONNECTIONTEST_KAFKA_RESULT_TOPIC` | `de.civitascore.connectiontest.result` | Must match portal-backend's `connection-test.result-topic`. |
| `connectiontest.kafka.group.id` | `CONNECTIONTEST_KAFKA_GROUP_ID` | `config-adapter-connection-test` | Consumer group on the request topic. |
| `connectiontest.timeout-seconds` | `CONNECTIONTEST_TIMEOUT_SECONDS` | `15` | Longest time one test may take. Then its connections are closed. Keep it below portal-backend's `connection-test.wait-seconds` (20). A request that expires sooner gets less time. |
| `connectiontest.max-concurrent` | `CONNECTIONTEST_MAX_CONCURRENT` | `4` | Tests that run at the same time. A request above this limit gets the answer `BUSY` at once. |
| `connectiontest.denied-networks` | `CONNECTIONTEST_DENIED_NETWORKS` | `none` | CIDR networks a test never connects to. Loopback, link-local, any-local and multicast addresses are always refused. |

**Kafka**

- The consumer starts at the latest offset and commits automatically. A request whose `expiresAt` has passed is dropped. After a crash, a request read shortly before can run again if time is left.
- On SIGTERM the consumer leaves its group at once. A new pod takes requests when it has joined the group, about 5–8 s after its start. After a crash, the group first waits for its 10 s session timeout.
- Readiness is reported when the consumer subscribes, not when it has joined the group.
- All replicas share one consumer group. A replica gets requests only from the partitions assigned to it. Give the request topic at least as many partitions as replicas. With one partition, all replicas together run at most `connectiontest.max-concurrent` tests at once.
- The workload creates no topics. Create both topics with `retention.ms=60000` **and** `segment.ms=60000`: a request carries the connector's secrets as `ENC(...)`, and a result can carry up to 8 KB of source data. Kafka deletes only closed segments. Without the short `segment.ms`, the open segment rolls after 7 days.

**Network requirements**

- The workload carries its own pod labels, never config-adapter's. Every platform service that admits config-adapter (PostgreSQL, FROST, GeoServer, Keycloak, the APISIX Admin API, NiFi) would otherwise admit the connection test too.
- It needs to reach DNS, Kafka and the data sources: the internet, and tenant sources in the cluster whose ingress rule admits it. It accepts no incoming connections.
- It must not reach platform services, the Kubernetes API, node addresses or other namespaces. Ingress rules alone do not ensure this: node addresses and namespaces without a default-deny policy answer every client. The workload therefore needs an egress rule.
- If the cluster cannot enforce egress rules, set `connectiontest.denied-networks` to the pod, service and node networks. This also refuses tenant sources in the cluster.

## 3. Security Hardening

Four settings ship with development-friendly defaults that are wrong for production.

| # | Setting | Ships as | Set to | Why |
|---|---|---|---|---|
| 1 | `NIFI_TLS_INSECURE` | `true` | **`false`** | `true` disables certificate validation **and** hostname verification for every NiFi call. Only the NiFi client is affected — the OIDC token endpoint always validates, so the client secret is never posted over an unverified connection. |
| 2 | `KEYCLOAK_PASSWORD` | falls back to `admin` | an injected secret | See [§2.4](#24-per-adapter-connection-settings). |
| 3 | Kafka transport | PLAINTEXT only | *(not configurable)* | No TLS or SASL support exists. Isolate the broker at the network level. |
| 4 | Every `localhost` default | `localhost` | real hostnames | `kafka.bootstrap.servers`, `keycloak.url`, `apisix.admin.url`, `frost.url`, `geoserver.url`, `nifi.url`, `nifi.oidc.token-uri`, `postgis.jdbc.url` and `flowable.jdbc.url` all default to a local address. |

Custom certificate authorities: only NiFi has a verification flag. The APISIX, FROST, GeoServer and Keycloak clients use the JVM default trust store, so a private CA needs either `-Djavax.net.ssl.trustStore…` in `JAVA_OPTS` or a trust store baked into the image. MQTT-over-TLS trust is evaluated inside NiFi, against a truststore the deployment provides and the adapter only names via `nifi.mqtt.truststore.*`. The default is the JVM trust store of the NiFi image, not NiFi's node truststore — see [§2.4](#24-per-adapter-connection-settings).

**Connection test destinations.** The connection test connects to hosts that the user enters. Give it its own pod labels and an egress rule, as [§2.5](#25-connection-test) describes.

Secrets to inject rather than bake in: `CIVITAS_MASTER_KEY`, `APISIX_ADMIN_KEY`, `KEYCLOAK_PASSWORD`, `FLOWABLE_JDBC_PASSWORD`, `POSTGIS_JDBC_PASSWORD`, `GEOSERVER_ADMIN_PASSWORD`, `GEOSERVER_POSTGIS_PASSWORD`, `NIFI_OIDC_CLIENT_SECRET`, `NIFI_POSTGIS_PASSWORD`, and the FROST credentials.

## 4. Container Image

| Property | Value |
|---|---|
| Base image | `eclipse-temurin:25-jre-alpine` |
| User | non-root, uid/gid `1001` |
| Timezone | `Europe/Berlin` |
| Exposed port | `8089` |
| Container healthcheck | `curl -f http://localhost:8089/health/ready`, every 30 s, 10 s timeout, 60 s start period, 3 retries |
| `JAVA_OPTS` | `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom` |

- **`gcompat` is a functional dependency, not convenience.** Snappy's native library is glibc-linked and inbound Kafka messages may be snappy-compressed, so removing the shim from an Alpine base breaks message consumption at runtime.
- **The `PORT` variable is read by nothing.** The listening port comes from `HEALTHCHECK_PORT`; `PORT` only documents the exposed port.

## 5. Operational Behaviour

- **Startup order.** Configuration is loaded, one Kafka consumer is created per enabled adapter, saga handlers are discovered and initialised, the health server binds, the consumers and the orchestrator start, and readiness is latched once everything is running.
- **Threading.** Consumer loops run on virtual threads and there are no concurrency knobs; the NiFi runtime monitor is the one platform thread. Event processing is strictly **sequential per adapter**: one record at a time, with offsets committed as the polled batch progresses rather than per record. Retry backoff blocks that adapter's consumer thread, so a slow external system delays every subsequent event for that adapter — the main reason to keep the backoff configuration modest.
- **Scaling.** Each replica runs its own Flowable async executor against the shared state database and joins the same consumer groups. Kafka partitioning divides the event load and hands each trigger to exactly one replica, while Flowable's job locking covers only the asynchronous result-publish jobs; nothing else in this application coordinates replicas. Validate a multi-replica configuration in a staging environment before relying on it.
- **Pipeline monitoring.** When the NiFi handler is active, a background thread polls NiFi and publishes pipeline state **transitions** to `pipeline.status-topic`. Recovery requires three consecutive healthy polls, so a flapping pipeline cannot flood the topic.
- **A saga result reporting `FAILED` with `compensated: false`.** Teardown itself failed, so side effects from the steps that had completed remain in place and nothing retries them. The failing teardowns are named only in the `Compensation failed` log lines carrying that `sagaId`; clearing them is a manual step.

> **Shutdown does not drain, so `terminationGracePeriodSeconds` has no effect.** `SIGTERM` writes a log line and the JVM then halts: no consumer or orchestrator cleanup runs and no in-flight work is completed, so raising the grace period changes nothing about shutdown duration or safety.
>
> **A saga killed mid-flight leaves no Flowable state.** The step chain is one transaction and rolls back, so there is nothing for the engine to resume. Recovery is by Kafka redelivery of the trigger, which **restarts that saga from its first step**; side effects already applied are re-attempted and absorbed by adapter idempotency. Plan rollout and node-drain windows around a restart from step 1 rather than a resume.

## 6. docker-compose Example

```yaml
environment:
  # Adapter selection
  ADAPTERS: keycloak,apisix,frost,postgis
  EVENTHANDLER_NAME: kafka
  # Kafka
  KAFKA_BOOTSTRAP_SERVERS: kafka:9092
  KAFKA_GROUP_ID: config-adapter
  HEALTHCHECK_PORT: "8089"
  # Flowable saga state (database and user must already exist)
  FLOWABLE_JDBC_URL: jdbc:postgresql://postgres:5432/flowable
  FLOWABLE_JDBC_USERNAME: flowable
  FLOWABLE_JDBC_PASSWORD: <secret>
  # Credential encryption (shared with portal-backend)
  CIVITAS_MASTER_KEY: <hex-encoded 256-bit key>
  # Keycloak
  KEYCLOAK_URL: https://keycloak.example.com
  KEYCLOAK_REALM: civitas-core
  KEYCLOAK_PASSWORD: <secret>
  # APISIX
  APISIX_ADMIN_URL: http://apisix:9180
  APISIX_ADMIN_KEY: <secret>
  APISIX_API_HOST: api.example.com
  APISIX_API_PUBLIC_URL: https://api.example.com
  APISIX_PLUGIN_CONFIG_ID: "1"
  APISIX_SERVICE_ID: <service id>
  APISIX_FROST_API_KEY: <secret>
  # FROST
  FROST_URL: http://frost:8080/FROST-Server/v1.1
  FROST_PUBLIC_URL: https://api.example.com/FROST-Server/v1.1
  FROST_API_KEY: <secret>
  # GeoServer (saga handler only; the event-driven adapter also needs GEOSERVER_TOPICS)
  GEOSERVER_URL: http://geoserver:8080/geoserver
  GEOSERVER_PUBLIC_URL: https://api.example.com/geoserver
  GEOSERVER_ADMIN_USER: admin
  GEOSERVER_ADMIN_PASSWORD: <secret>
  GEOSERVER_POSTGIS_HOST: postgres
  GEOSERVER_POSTGIS_USER: geo
  GEOSERVER_POSTGIS_PASSWORD: <secret>
  # PostGIS
  POSTGIS_JDBC_URL: jdbc:postgresql://postgres:5432/civitas
  POSTGIS_JDBC_USER: civitas
  POSTGIS_JDBC_PASSWORD: <secret>
  # NiFi
  NIFI_URL: https://nifi:8443
  NIFI_TLS_INSECURE: "false"
  NIFI_OIDC_TOKEN_URI: https://keycloak.example.com/realms/civitas-core/protocol/openid-connect/token
  NIFI_OIDC_CLIENT_SECRET: <secret>
  NIFI_FROST_URL: http://frost:8080/FROST-Server/v1.1
  NIFI_POSTGIS_URL: jdbc:postgresql://postgres:5432/civitas
  NIFI_POSTGIS_USER: civitas
  NIFI_POSTGIS_PASSWORD: <secret>
```

Each enabled adapter additionally needs its `<ADAPTER>_TOPICS` value unless the packaged `application.properties` already carries one.
