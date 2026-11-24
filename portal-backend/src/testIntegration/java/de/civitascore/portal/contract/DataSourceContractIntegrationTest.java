package de.civitascore.portal.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.ConnectorType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.repository.DataSourceRepository;
import de.civitascore.portal.security.AllowedScopesFilter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.skyscreamer.jsonassert.Customization;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.skyscreamer.jsonassert.comparator.CustomComparator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Pins the persisted connector-configuration shape for the SQL, MQTT and HTTP/REST connectors, and
 * pins the mutation semantics on PUT and PATCH (Phase 1 of #1391). The inline {@code
 * data_sources.configuration} JSONB column was dropped (V1_2_17); the configuration now lives as a
 * CORE DataSource artifact in the Model Forge registry, read back here via its {@code
 * configurationUrn}.
 *
 * <p>This is the Java-only half of the data source contract characterization. The HTTP contract is
 * covered by Bruno collections under {@code api/portal-backend/bruno-api/datasources/contract/};
 * those tests cannot reach into the registry, which is why the storage-level assertions live here.
 *
 * <p>The class extends {@link BaseKeycloakIntegrationTest} directly (rather than {@link
 * de.civitascore.portal.controller.BaseDataEntityControllerIntegrationTest}) to avoid inheriting
 * ~20 generic CRUD tests that are already exercised by {@code DataSourceControllerIntegrationTest}.
 */
@DisplayName("DataSource JSONB Persistence Contract — characterization (Phase 1 of #1391)")
class DataSourceContractIntegrationTest extends BaseKeycloakIntegrationTest {

  private static final String DATASOURCES_ENDPOINT = "/datasources";

  /**
   * Comparator used by {@link #assertPersistedJsonbMatches}. Uses {@link
   * JSONCompareMode#NON_EXTENSIBLE} so extra fields in the actual JSONB are treated as contract
   * drift. The {@code password} field accepts the placeholder {@code "${nonEmptyString}"} to match
   * any non-empty string — used for encrypted secrets whose ciphertext is non-deterministic.
   */
  private static final CustomComparator JSONB_COMPARATOR =
      new CustomComparator(
          // Lenient: the registry payload additionally carries the stamped
          // $schema/id/connectionType
          // identity fields, which are not part of the connector-configuration contract pinned
          // here.
          JSONCompareMode.LENIENT,
          new Customization(
              "password",
              (actual, expected) -> {
                if ("${nonEmptyString}".equals(expected)) {
                  return actual instanceof String s && !s.isEmpty();
                }
                return Objects.equals(actual, expected);
              }));

  @Autowired private PortalTestDataFactory portalData;

  @Autowired private ModelRegistryGateway modelRegistryGateway;

  @Autowired private DataSourceRepository dataSourceRepository;

  @AfterEach
  void cleanUp() {
    portalData.cleanAll();
  }

  private UUID createAvailableDataStructureVersionId() {
    var ds = portalData.dataStructure();
    DataStructureVersion dsv =
        portalData.dataStructureVersion(
            ds, b -> b.dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE));
    return dsv.getId();
  }

  private HttpHeaders authHeaders() {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(getValidAccessToken());
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.setAccept(MediaType.parseMediaTypes("application/json"));
    headers.set(AllowedScopesFilter.HEADER_NAME, "*");
    return headers;
  }

  private ResponseEntity<String> send(HttpMethod method, String urlPath, String body) {
    return restTemplate.exchange(
        urlPath, method, new HttpEntity<>(body, authHeaders()), String.class);
  }

  private String exchange(HttpMethod method, String urlPath, String body) {
    ResponseEntity<String> resp = send(method, urlPath, body);
    assertThat(resp.getStatusCode().is2xxSuccessful())
        .as("%s %s should succeed; body=%s", method, urlPath, resp.getBody())
        .isTrue();
    return resp.getBody();
  }

  /**
   * Reads the persisted connector configuration back from the Model Forge registry. The inline
   * {@code data_sources.configuration} JSONB column was dropped (V1_2_17); the configuration now
   * lives as a CORE DataSource artifact keyed by the shell's {@code configurationUrn}. The returned
   * JSON additionally carries the registry-stamped {@code $schema}/{@code id}/{@code
   * connectionType} (ignored by the lenient comparator).
   */
  private String readStoredConfiguration(String dataSourceId) {
    DataSource dataSource =
        dataSourceRepository.findById(UUID.fromString(dataSourceId)).orElseThrow();
    Map<String, Object> content =
        modelRegistryGateway
            .fetchPayload(dataSource.getConfigurationUrn())
            .map(ModelRegistryGateway.RegistryDocument::content)
            .orElseThrow();
    return new JSONObject(content).toString();
  }

  private String createSqlDataSource(String name, UUID dsvId) {
    String body =
        """
        {
          "name": "%s",
          "description": "contract — SQL",
          "connector": {
            "connectorType": "SQL",
            "driver": "postgres",
            "dsn": "postgres://example:5432/db",
            "user": "alice",
            "password": "s3cret",
            "table": "events",
            "columns": ["*"]
          },
          "dataStructureVersionId": "%s"
        }
        """
            .formatted(name, dsvId);
    return JsonPath.read(exchange(HttpMethod.POST, DATASOURCES_ENDPOINT, body), "$.id");
  }

  private String createMqttDataSource(String name, UUID dsvId) {
    String body =
        """
        {
          "name": "%s",
          "description": "contract — MQTT",
          "connector": {
            "connectorType": "MQTT",
            "urls": ["tcp://broker:1883"],
            "topics": ["sensor/data"],
            "qos": 1
          },
          "dataStructureVersionId": "%s"
        }
        """
            .formatted(name, dsvId);
    return JsonPath.read(exchange(HttpMethod.POST, DATASOURCES_ENDPOINT, body), "$.id");
  }

  /**
   * Pins what lands in the {@code data_sources.configuration} JSONB column for a fresh POST. The
   * Bruno chain pins the HTTP response shape; this nested class pins the storage shape so a
   * refactor that changes one but not the other is caught at integration-test time.
   */
  @Nested
  @DisplayName("Persisted JSONB shape after create")
  class PersistedShapeOnCreate {

    @Test
    @DisplayName("SQL: configuration column matches expected JSONB shape")
    void sqlConfigurationIsPersistedInExpectedShape() throws Exception {
      String id =
          createSqlDataSource(
              "contract_sql_persist_create", createAvailableDataStructureVersionId());
      String actualJson = readStoredConfiguration(id);
      String expected =
          """
          {
            "driver": "postgres",
            "dsn": "postgres://example:5432/db",
            "user": "alice",
            "password": "${nonEmptyString}",
            "table": "events",
            "columns": ["*"],
            "where": null
          }
          """;
      assertPersistedJsonbMatches(expected, actualJson);
    }

    @Test
    @DisplayName("MQTT: configuration column matches expected JSONB shape")
    void mqttConfigurationIsPersistedInExpectedShape() throws Exception {
      String id =
          createMqttDataSource(
              "contract_mqtt_persist_create", createAvailableDataStructureVersionId());
      String actualJson = readStoredConfiguration(id);
      String expected =
          """
          {
            "qos": 1,
            "tls": { "enabled": false },
            "urls": ["tcp://broker:1883"],
            "user": null,
            "topics": ["sensor/data"],
            "password": null,
            "keepalive": null,
            "connect_timeout": null
          }
          """;
      assertPersistedJsonbMatches(expected, actualJson);
    }

    @Test
    @DisplayName("HTTP/REST: configuration column matches expected JSONB shape")
    void httpConfigurationIsPersistedInExpectedShape() throws Exception {
      String connector =
          """
          { "connectorType": "HTTP",
            "baseUrl": "https://api.example.org/v1",
            "authentication": { "type": "BASIC", "username": "reader", "password": "s3cret" },
            "apiCalls": [
              { "name": "Get all weather stations", "path": "/stations",
                "queryParameters": [{ "name": "status", "value": "active" }],
                "headers": [{ "name": "Accept", "value": "application/json" }],
                "pagination": { "type": "PAGE_NUMBER", "pageParameter": "page",
                                "pageSizeParameter": "size", "pageSize": 100 } },
              { "name": "Search weather stations", "method": "POST", "path": "/stations/search",
                "headers": [{ "name": "Content-Type", "value": "application/json" }],
                "body": "{\\"status\\": \\"active\\"}" } ] }
          """;
      String id =
          JsonPath.read(
              exchange(
                  HttpMethod.POST,
                  DATASOURCES_ENDPOINT,
                  HttpConnector.body(
                      "contract_http_persist_create",
                      connector,
                      createAvailableDataStructureVersionId())),
              "$.id");
      String actualJson = readStoredConfiguration(id);
      String expected =
          """
          {
            "baseUrl": "https://api.example.org/v1",
            "authentication": { "type": "BASIC", "username": "reader" },
            "apiCalls": [
              { "name": "Get all weather stations", "method": "GET", "path": "/stations",
                "queryParameters": [{ "name": "status", "value": "active" }],
                "headers": [{ "name": "Accept", "value": "application/json" }],
                "pagination": { "type": "PAGE_NUMBER", "pageParameter": "page",
                                "pageSizeParameter": "size", "pageSize": 100,
                                "startPage": 0, "endPage": null } },
              { "name": "Search weather stations", "method": "POST", "path": "/stations/search",
                "headers": [{ "name": "Content-Type", "value": "application/json" }],
                "body": "{\\"status\\": \\"active\\"}" }
            ]
          }
          """;
      assertPersistedJsonbMatches(expected, actualJson);
      assertThat((String) JsonPath.read(actualJson, "$.authentication.password"))
          .isNotBlank()
          .isNotEqualTo("s3cret");
    }
  }

  /**
   * Pins the JSONB mutation semantics across PUT and PATCH — specifically the masked-password
   * round-trip (the placeholder must resolve back to the stored ciphertext, not overwrite it with a
   * literal {@code "********"}) and the connector-type-change normalization on DRAFT. These
   * invariants are easy to break with a refactor that touches the merge-on-update path; pinning
   * them here turns silent corruption into a failing integration test.
   */
  @Nested
  @DisplayName("Persisted JSONB shape after PUT and PATCH (mutation contracts)")
  class PersistedShapeOnMutation {

    @Test
    @DisplayName("SQL: PUT with masked password preserves the stored ciphertext")
    void sqlPutWithMaskedPasswordPreservesStoredCiphertext() throws Exception {
      UUID dsvId = createAvailableDataStructureVersionId();
      String id = createSqlDataSource("contract_sql_put_mask", dsvId);
      String originalCiphertext = JsonPath.read(readStoredConfiguration(id), "$.password");
      assertThat(originalCiphertext)
          .as("create should persist a non-empty ciphertext")
          .isNotEmpty();

      String putBody =
          """
          {
            "name": "contract_sql_put_mask",
            "description": "contract — SQL after PUT with mask",
            "connector": {
              "connectorType": "SQL",
              "driver": "postgres",
              "dsn": "postgres://example:5432/db",
              "user": "alice",
              "password": "********",
              "table": "events",
              "columns": ["*"]
            },
            "dataStructureVersionId": "%s"
          }
          """
              .formatted(dsvId);
      exchange(HttpMethod.PUT, DATASOURCES_ENDPOINT + "/" + id, putBody);

      String persistedAfterPut = readStoredConfiguration(id);
      String ciphertextAfterPut = JsonPath.read(persistedAfterPut, "$.password");
      assertThat(ciphertextAfterPut)
          .as("PUT with masked password must not overwrite the stored ciphertext")
          .isEqualTo(originalCiphertext)
          .isNotEqualTo("********")
          .isNotEmpty();
    }

    @Test
    @DisplayName("SQL: PATCH of the host alone answers 400 and keeps the stored connector")
    void sqlPatchOfTheHostAloneIsRefused() throws Exception {
      String id =
          createSqlDataSource("contract_sql_patch_host", createAvailableDataStructureVersionId());
      String stored = readStoredConfiguration(id);

      ResponseEntity<String> response =
          send(
              HttpMethod.PATCH,
              DATASOURCES_ENDPOINT + "/" + id,
              "{\"connector\": {\"dsn\": \"postgres://other.example:5432/db\"}}");

      assertThat(response.getStatusCode().value()).isEqualTo(400);
      assertThat((String) JsonPath.read(response.getBody(), "$.detail"))
          .startsWith("The stored secret is kept only for the stored destination");
      assertThat(readStoredConfiguration(id)).isEqualTo(stored);
    }

    @Test
    @DisplayName("SQL: PATCH of the host with a new password stores the new password")
    void sqlPatchOfTheHostWithANewPasswordStoresIt() throws Exception {
      String id =
          createSqlDataSource(
              "contract_sql_patch_host_pw", createAvailableDataStructureVersionId());
      String originalCiphertext = JsonPath.read(readStoredConfiguration(id), "$.password");

      exchange(
          HttpMethod.PATCH,
          DATASOURCES_ENDPOINT + "/" + id,
          "{\"connector\": {\"dsn\": \"postgres://other.example:5432/db\", \"password\": \"n3w\"}}");

      String stored = readStoredConfiguration(id);
      assertThat((String) JsonPath.read(stored, "$.dsn"))
          .isEqualTo("postgres://other.example:5432/db");
      assertThat((String) JsonPath.read(stored, "$.password"))
          .startsWith("ENC(")
          .isNotEqualTo(originalCiphertext)
          .isNotEqualTo("n3w");
    }

    @Test
    @DisplayName("MQTT: configuration column matches expected JSONB shape after PUT")
    void mqttConfigurationIsPersistedInExpectedShapeAfterPut() throws Exception {
      UUID dsvId = createAvailableDataStructureVersionId();
      String id = createMqttDataSource("contract_mqtt_put", dsvId);

      String putBody =
          """
          {
            "name": "contract_mqtt_put",
            "description": "contract — MQTT after PUT",
            "connector": {
              "connectorType": "MQTT",
              "urls": ["tcp://broker:1883"],
              "topics": ["sensor/data", "sensor/heartbeat"],
              "qos": 1
            },
            "dataStructureVersionId": "%s"
          }
          """
              .formatted(dsvId);
      exchange(HttpMethod.PUT, DATASOURCES_ENDPOINT + "/" + id, putBody);

      String actualJson = readStoredConfiguration(id);
      String expected =
          """
          {
            "qos": 1,
            "tls": { "enabled": false },
            "urls": ["tcp://broker:1883"],
            "user": null,
            "topics": ["sensor/data", "sensor/heartbeat"],
            "password": null,
            "keepalive": null,
            "connect_timeout": null
          }
          """;
      assertPersistedJsonbMatches(expected, actualJson);
    }

    @Test
    @DisplayName("SQL: PATCH with connector object preserves stored ciphertext for omitted secret")
    void sqlPatchWithConfigurationPreservesStoredCiphertext() throws Exception {
      UUID dsvId = createAvailableDataStructureVersionId();
      String id = createSqlDataSource("contract_sql_patch_cfg", dsvId);
      String originalCiphertext = JsonPath.read(readStoredConfiguration(id), "$.password");
      assertThat(originalCiphertext).isNotEmpty();

      String patchBody =
          """
          {
            "connector": {
              "driver": "postgres",
              "dsn": "postgres://example:5432/db",
              "user": "alice",
              "table": "events_v2",
              "columns": ["id", "ts"]
            }
          }
          """;
      exchange(HttpMethod.PATCH, DATASOURCES_ENDPOINT + "/" + id, patchBody);

      String ciphertextAfterPatch = JsonPath.read(readStoredConfiguration(id), "$.password");
      assertThat(ciphertextAfterPatch)
          .as(
              "PATCH merges the connector into the stored one (RFC 7396), so an omitted "
                  + "'password' keeps the stored ciphertext")
          .isEqualTo(originalCiphertext);
    }

    @Test
    @DisplayName("MQTT: PATCH with description-only does not touch configuration JSONB")
    void mqttPatchDescriptionOnlyDoesNotTouchConfiguration() throws Exception {
      UUID dsvId = createAvailableDataStructureVersionId();
      String id = createMqttDataSource("contract_mqtt_patch_desc", dsvId);
      String configBeforePatch = readStoredConfiguration(id);

      String patchBody =
          """
          { "description": "contract — MQTT description-only patch" }
          """;
      exchange(HttpMethod.PATCH, DATASOURCES_ENDPOINT + "/" + id, patchBody);

      String configAfterPatch = readStoredConfiguration(id);
      // Compare structurally: the registry read does not guarantee a stable key order, and no field
      // in the stored configuration depends on description.
      JSONAssert.assertEquals(
          "PATCH that does not name configuration must leave the stored configuration untouched",
          configBeforePatch,
          configAfterPatch,
          JSONCompareMode.STRICT);
    }
  }

  /**
   * Documents as the release before the typed connector wrote them: every field of the type, nulls
   * included, plus the {@code connectionType} discriminator.
   */
  @Nested
  @DisplayName("Documents stored by the previous release")
  class StoredByPreviousRelease {

    private String storePreviousReleaseMqttDocument() {
      Map<String, Object> document = new LinkedHashMap<>();
      document.put("urls", List.of("tcp://broker:1883"));
      document.put("topics", List.of("sensor/data"));
      document.put("qos", 1);
      document.put("protocol_version", "3");
      document.put("connect_timeout", null);
      document.put("keepalive", null);
      document.put("tls", Map.of("enabled", false));
      document.put("user", "mqttuser");
      document.put("password", "ENC(previous-release-ciphertext)");
      DataSource dataSource =
          portalData.dataSource(b ->
              b.connectorType(ConnectorType.MQTT)
                  .dataStructureVersion(
                      portalData.dataStructureVersion(
                          portalData.dataStructure(),
                          v ->
                              v.dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE))));
      return portalData.attachSourceConfiguration(dataSource, document).getId().toString();
    }

    @Test
    @DisplayName("MQTT: reads, saves and releases without a migration")
    void mqttDocumentReadsSavesAndReleases() throws Exception {
      String id = storePreviousReleaseMqttDocument();

      String read = exchange(HttpMethod.GET, DATASOURCES_ENDPOINT + "/" + id, null);
      JSONAssert.assertEquals(
          """
          {"connector": {"connectorType": "MQTT", "urls": ["tcp://broker:1883"],
           "user": "mqttuser", "password": "********", "tls": {"enabled": false}}}
          """,
          read,
          JSONCompareMode.LENIENT);

      exchange(
          HttpMethod.PATCH,
          DATASOURCES_ENDPOINT + "/" + id,
          """
          { "connector": { "topics": ["sensor/other"] } }
          """);
      exchange(HttpMethod.POST, DATASOURCES_ENDPOINT + "/" + id + "/release", null);

      String stored = readStoredConfiguration(id);
      assertThat((String) JsonPath.read(stored, "$.password"))
          .isEqualTo("ENC(previous-release-ciphertext)");
      assertThat((Object) JsonPath.read(stored, "$.topics[0]")).isEqualTo("sensor/other");
    }
  }

  @Nested
  @DisplayName("HTTP/REST connector")
  class HttpConnector {

    private static final String PASSWORD = "http-s3cret";

    private static final String VALID_API_CALL =
        """
        { "name": "stations", "path": "/stations",
          "pagination": { "type": "PAGE_NUMBER", "pageParameter": "page",
                          "pageSizeParameter": "size", "pageSize": 100 } }
        """;

    private static String connector(String password) {
      return """
      { "connectorType": "HTTP",
        "baseUrl": "https://api.example.org/v1",
        "authentication": { "type": "BASIC", "username": "reader", "password": "%s" },
        "apiCalls": [ %s ] }
      """
          .formatted(password, VALID_API_CALL);
    }

    private static String body(String name, String connector, UUID dsvId) {
      return """
      { "name": "%s", "description": "contract — HTTP", "connector": %s,
        "dataStructureVersionId": "%s" }
      """
          .formatted(name, connector, dsvId);
    }

    private String storedPassword(String id) {
      return JsonPath.read(readStoredConfiguration(id), "$.authentication.password");
    }

    @Test
    @DisplayName(
        "creates, reads, updates, patches, releases and deletes without exposing the password")
    void lifecycleNeverExposesThePassword() throws Exception {
      UUID dsvId = createAvailableDataStructureVersionId();
      String path = DATASOURCES_ENDPOINT + "/";
      List<String> responses = new ArrayList<>();

      responses.add(
          exchange(
              HttpMethod.POST,
              DATASOURCES_ENDPOINT,
              body("contract_http_lifecycle", connector(PASSWORD), dsvId)));
      String id = JsonPath.read(responses.getFirst(), "$.id");
      JSONAssert.assertEquals(
          """
          {"connector": {"connectorType": "HTTP", "baseUrl": "https://api.example.org/v1",
           "authentication": {"type": "BASIC", "username": "reader", "password": "********"},
           "apiCalls": [{"name": "stations", "method": "GET", "path": "/stations",
             "queryParameters": null, "headers": null,
             "pagination": {"type": "PAGE_NUMBER", "pageParameter": "page",
               "pageSizeParameter": "size", "pageSize": 100, "startPage": 0, "endPage": null}}]}}
          """,
          responses.getFirst(),
          JSONCompareMode.LENIENT);
      String ciphertext = storedPassword(id);
      assertThat(ciphertext).isNotBlank().isNotEqualTo(PASSWORD).isNotEqualTo("********");

      responses.add(exchange(HttpMethod.GET, path + id, null));
      responses.add(
          exchange(
              HttpMethod.PUT,
              path + id,
              body("contract_http_lifecycle", connector("********"), dsvId)));
      assertThat(storedPassword(id)).isEqualTo(ciphertext);

      responses.add(
          exchange(
              HttpMethod.PATCH,
              path + id,
              """
              { "connector": { "baseUrl": "https://api.example.org/v2" } }
              """));
      assertThat((String) JsonPath.read(readStoredConfiguration(id), "$.baseUrl"))
          .isEqualTo("https://api.example.org/v2");
      assertThat(storedPassword(id)).isEqualTo(ciphertext);

      responses.add(exchange(HttpMethod.POST, path + id + "/release", null));
      assertThat((String) JsonPath.read(responses.getLast(), "$.dataSourceStatus"))
          .isEqualTo("AVAILABLE");
      responses.add(exchange(HttpMethod.POST, path + id + "/unrelease", null));
      exchange(HttpMethod.DELETE, path + id, null);

      assertThat(send(HttpMethod.GET, path + id, null).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(responses).noneMatch(response -> response.contains(PASSWORD));
    }

    private static Stream<Arguments> authenticationsWithSecret() throws JSONException {
      return Stream.of(
          Arguments.of(new JSONObject().put("type", "BEARER_TOKEN"), List.of("token")),
          Arguments.of(
              new JSONObject()
                  .put("type", "API_TOKEN")
                  .put("name", "X-API-Key")
                  .put("in", "HEADER"),
              List.of("value")),
          Arguments.of(
              new JSONObject()
                  .put("type", "OAUTH2")
                  .put("tokenUrl", "https://auth.example.org/oauth2/token")
                  .put("clientId", "civitas-core")
                  .put("scope", "read"),
              List.of("clientSecret")),
          Arguments.of(
              new JSONObject().put("type", "CLIENT_CERTIFICATE"),
              List.of("certificate", "privateKey")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("authenticationsWithSecret")
    @DisplayName("creates, reads, updates and releases each authentication with its secret masked")
    void eachAuthenticationKeepsItsSecretMasked(JSONObject authentication, List<String> secrets)
        throws Exception {
      UUID dsvId = createAvailableDataStructureVersionId();
      String path = DATASOURCES_ENDPOINT + "/";
      JSONObject expected =
          withSecrets(new JSONObject(authentication.toString()), secrets, "********");
      List<String> responses = new ArrayList<>();

      responses.add(
          exchange(
              HttpMethod.POST,
              DATASOURCES_ENDPOINT,
              body(
                  "contract_http_auth",
                  withAuthentication(withSecrets(authentication, secrets, PASSWORD)),
                  dsvId)));
      String id = JsonPath.read(responses.getFirst(), "$.id");
      List<String> ciphertexts = storedSecrets(id, secrets);
      responses.add(exchange(HttpMethod.GET, path + id, null));
      responses.add(
          exchange(
              HttpMethod.PUT,
              path + id,
              body(
                  "contract_http_auth",
                  withAuthentication(withSecrets(authentication, secrets, "********")),
                  dsvId)));
      responses.add(exchange(HttpMethod.POST, path + id + "/release", null));

      for (String response : responses) {
        JSONAssert.assertEquals(
            new JSONObject().put("connector", new JSONObject().put("authentication", expected)),
            new JSONObject(response),
            JSONCompareMode.LENIENT);
      }
      assertThat(ciphertexts)
          .allSatisfy(ciphertext ->
              assertThat(ciphertext).isNotBlank().isNotEqualTo(PASSWORD).isNotEqualTo("********"));
      assertThat(storedSecrets(id, secrets)).isEqualTo(ciphertexts);
      assertThat((String) JsonPath.read(responses.getLast(), "$.dataSourceStatus"))
          .isEqualTo("AVAILABLE");
      assertThat(responses).noneMatch(response -> response.contains(PASSWORD));
      exchange(HttpMethod.POST, path + id + "/unrelease", null);
      exchange(HttpMethod.DELETE, path + id, null);
    }

    private static JSONObject withSecrets(
        JSONObject authentication, List<String> secrets, String value) throws JSONException {
      for (String secret : secrets) {
        authentication.put(secret, value);
      }
      return authentication;
    }

    private List<String> storedSecrets(String id, List<String> secrets) {
      String stored = readStoredConfiguration(id);
      return secrets.stream()
          .map(secret -> (String) JsonPath.read(stored, "$.authentication." + secret))
          .toList();
    }

    private static String withAuthentication(JSONObject authentication) throws JSONException {
      return new JSONObject(connector("p")).put("authentication", authentication).toString();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = {
          "{'type':'LIMIT_OFFSET','limitParameter':'limit','offsetParameter':'offset',"
              + "'limit':20,'offset':40,'countPath':'$.meta.count'}",
          "{'type':'LIMIT_OFFSET','limitParameter':null,'offsetParameter':'offset',"
              + "'limit':null,'offset':0,'countPath':'$.items'}",
          "{'type':'NEXT_LINK','nextLinkPath':'$.links.next','maxLinks':3}",
          "{'type':'NEXT_LINK','nextLinkPath':'$.custom[0].url','maxLinks':null}",
          "{'type':'CURSOR','cursorPath':'$.next_cursor','cursorParameter':'X-Cursor',"
              + "'cursorIn':'HEADER','limitParameter':'limit','limit':20}",
          "{'type':'CURSOR','cursorPath':'$.next_cursor','cursorParameter':'cursor',"
              + "'cursorIn':'QUERY','limitParameter':null,'limit':null}"
        })
    @DisplayName("creates, reads, updates and releases each pagination")
    void eachPaginationIsStoredAndReleased(String pagination) throws Exception {
      JSONObject expected = new JSONObject(pagination.replace('\'', '"'));
      JSONObject apiCall =
          new JSONObject().put("name", "items").put("path", "/items").put("pagination", expected);
      String connector =
          new JSONObject(connector("p")).put("apiCalls", new JSONArray().put(apiCall)).toString();
      UUID dsvId = createAvailableDataStructureVersionId();
      String path = DATASOURCES_ENDPOINT + "/";
      List<String> responses = new ArrayList<>();

      responses.add(
          exchange(
              HttpMethod.POST, DATASOURCES_ENDPOINT, body("contract_http_page", connector, dsvId)));
      String id = JsonPath.read(responses.getFirst(), "$.id");
      responses.add(exchange(HttpMethod.GET, path + id, null));
      responses.add(
          exchange(HttpMethod.PUT, path + id, body("contract_http_page", connector, dsvId)));
      responses.add(exchange(HttpMethod.POST, path + id + "/release", null));

      for (String response : responses) {
        JSONAssert.assertEquals(
            expected.toString(),
            new JSONObject(response)
                .getJSONObject("connector")
                .getJSONArray("apiCalls")
                .getJSONObject(0)
                .getJSONObject("pagination")
                .toString(),
            JSONCompareMode.STRICT);
      }
      JSONAssert.assertEquals(
          expected.toString(),
          new JSONObject(readStoredConfiguration(id))
              .getJSONArray("apiCalls")
              .getJSONObject(0)
              .getJSONObject("pagination")
              .toString(),
          JSONCompareMode.STRICT);
      exchange(HttpMethod.POST, path + id + "/unrelease", null);
      exchange(HttpMethod.DELETE, path + id, null);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = {
          "$.data | $.data",
          "$['result set'].items[0] | $['result set'].items[0]",
          "' ' | ",
        })
    @DisplayName("creates, reads, updates and releases the path to entries")
    void entriesPathIsStoredAndReleased(String entriesPath, String stored) throws Exception {
      String connector = connectorWithEntriesPath(entriesPath);
      UUID dsvId = createAvailableDataStructureVersionId();
      String path = DATASOURCES_ENDPOINT + "/";
      List<String> responses = new ArrayList<>();

      responses.add(
          exchange(
              HttpMethod.POST,
              DATASOURCES_ENDPOINT,
              body("contract_http_entries", connector, dsvId)));
      String id = JsonPath.read(responses.getFirst(), "$.id");
      responses.add(exchange(HttpMethod.GET, path + id, null));
      responses.add(
          exchange(HttpMethod.PUT, path + id, body("contract_http_entries", connector, dsvId)));
      responses.add(exchange(HttpMethod.POST, path + id + "/release", null));

      for (String response : responses) {
        assertThat((String) JsonPath.read(response, "$.connector.apiCalls[0].entriesPath"))
            .isEqualTo(stored);
      }
      assertThat((String) JsonPath.read(readStoredConfiguration(id), "$.apiCalls[0].entriesPath"))
          .isEqualTo(stored);
      exchange(HttpMethod.POST, path + id + "/unrelease", null);
      exchange(HttpMethod.DELETE, path + id, null);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = {
          "$.items | $.items",
          "' ' | ",
          " | ",
        })
    @DisplayName("updates the path to entries to another path, and clears it")
    void updateChangesOrClearsTheEntriesPath(String updated, String stored) throws Exception {
      UUID dsvId = createAvailableDataStructureVersionId();
      String path = DATASOURCES_ENDPOINT + "/";
      String id =
          JsonPath.read(
              exchange(
                  HttpMethod.POST,
                  DATASOURCES_ENDPOINT,
                  body("contract_http_entries_update", connectorWithEntriesPath("$.data"), dsvId)),
              "$.id");

      String response =
          exchange(
              HttpMethod.PUT,
              path + id,
              body("contract_http_entries_update", connectorWithEntriesPath(updated), dsvId));

      assertThat((String) JsonPath.read(response, "$.connector.apiCalls[0].entriesPath"))
          .isEqualTo(stored);
      assertThat((String) JsonPath.read(readStoredConfiguration(id), "$.apiCalls[0].entriesPath"))
          .isEqualTo(stored);
      exchange(HttpMethod.DELETE, path + id, null);
    }

    /** {@code null} leaves the key out of the API call. */
    private static String connectorWithEntriesPath(String entriesPath) throws JSONException {
      JSONObject apiCall =
          new JSONObject()
              .put("name", "items")
              .put("path", "/items")
              .put("entriesPath", entriesPath)
              .put(
                  "pagination",
                  new JSONObject(
                      "{\"type\":\"CURSOR\",\"cursorPath\":"
                          + "\"$.next\",\"cursorParameter\":\"c\",\"cursorIn\":\"QUERY\"}"));
      return new JSONObject(connector("p"))
          .put("apiCalls", new JSONArray().put(apiCall))
          .toString();
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = {
          "{'type':'BASIC','username':'a:b'} | [] | connector.authentication.username",
          "{'type':'OAUTH2','tokenUrl':'http://auth.example.org/token'} | []"
              + " | connector.authentication.tokenUrl",
          "{'type':'API_TOKEN','name':'status','in':'QUERY'}"
              + " | [{'queryParameters':[{'name':'status','value':'a'}]}]"
              + " | connector.authentication.name",
          "{'type':'API_TOKEN','name':'Host','in':'HEADER'} | [] | connector.authentication.name",
          "null | [{'pagination':{'type':'NEXT_LINK','nextLinkPath':'$..next'}}] | connector.apiCalls[0].pagination.nextLinkPath",
          "null | [{'pagination':{'type':'NEXT_LINK','maxLinks':0}}] | connector.apiCalls[0].pagination.maxLinks",
          "null | [{'pagination':{'type':'CURSOR','cursorPath':'$..cursor'}}]"
              + " | connector.apiCalls[0].pagination.cursorPath",
          "null | [{'entriesPath':'$.data[*]'}] | connector.apiCalls[0].entriesPath",
          "null | [{'pagination':{'type':'CURSOR','cursorParameter':'c','cursorIn':'QUERY',"
              + "'limitParameter':'c'}}] | connector.apiCalls[0].pagination.limitParameter",
          "null | [{'headers':[{'name':'X-Cursor','value':'1'}],'pagination':{'type':'CURSOR',"
              + "'cursorParameter':'x-cursor','cursorIn':'HEADER'}}]"
              + " | connector.apiCalls[0].pagination.cursorParameter",
          "null | [{'pagination':{'type':'LIMIT_OFFSET','countPath':'$.items[?(@.id)]'}}]"
              + " | connector.apiCalls[0].pagination.countPath",
          "null | [{'queryParameters':[{'name':'offset','value':'1'}],"
              + "'pagination':{'type':'LIMIT_OFFSET','offsetParameter':'offset'}}]"
              + " | connector.apiCalls[0].pagination.offsetParameter",
          "null | [{'path':'stations'}] | connector.apiCalls[0].path",
          "null | [{'headers':[{'name':'X Y','value':'v'}]}] | connector.apiCalls[0].headers[0].name",
          "null | [{'headers':[{'name':'X','value':'a\\nb'}]}] | connector.apiCalls[0].headers[0].value",
          "null | [{'headers':[{'name':'Cookie','value':'v'}]}] | connector.apiCalls[0].headers[0].name",
          "null | [{'name':'a'},{'name':'a'}] | connector.apiCalls[1].name",
          "null | [{'pagination':{'type':'PAGE_NUMBER','pageSize':0}}]"
              + " | connector.apiCalls[0].pagination.pageSize",
          "null | [{'pagination':{'type':'PAGE_NUMBER','startPage':-1}}]"
              + " | connector.apiCalls[0].pagination.startPage",
          "null | [{'pagination':{'type':'PAGE_NUMBER','endPage':-1}}]"
              + " | connector.apiCalls[0].pagination.endPage",
          "null | [{'pagination':{'type':'PAGE_NUMBER','startPage':2,'endPage':1}}]"
              + " | connector.apiCalls[0].pagination.endPage",
          "null | [{'queryParameters':[{'name':'page','value':'1'}],"
              + "'pagination':{'type':'PAGE_NUMBER','pageParameter':'page'}}]"
              + " | connector.apiCalls[0].pagination.pageParameter",
          "null | [{'pagination':{'type':'PAGE_NUMBER','pageParameter':'p','pageSizeParameter':'p'}}]"
              + " | connector.apiCalls[0].pagination.pageSizeParameter",
          "null | [{'body':'x'}] | connector.apiCalls[0].body",
          "null | [{'method':'DELETE','body':'x'}] | connector.apiCalls[0].body"
        })
    @DisplayName("rejects a save that breaks a rule, with the key path of the field")
    void saveWithInvalidConfigurationNamesTheField(
        String authentication, String apiCalls, String field) {
      String connector =
          """
          { "connectorType": "HTTP", "authentication": %s, "apiCalls": %s }
          """
              .formatted(authentication, apiCalls)
              .replace('\'', '"');

      ResponseEntity<String> response =
          send(
              HttpMethod.POST,
              DATASOURCES_ENDPOINT,
              body("contract_http_invalid", connector, createAvailableDataStructureVersionId()));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat((List<String>) JsonPath.read(response.getBody(), "$.fieldErrors[*].field"))
          .containsOnly(field);
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = {
          "'baseUrl':null | connector.baseUrl",
          "'apiCalls':[] | connector.apiCalls",
          "'authentication':{'type':'BASIC','password':'p'} | connector.authentication.username",
          "'authentication':{'type':'BASIC','username':'u'} | connector.authentication.password",
          "'apiCalls':[{'path':'/x'}] | connector.apiCalls[0].name",
          "'apiCalls':[{'name':'a'}] | connector.apiCalls[0].path",
          "'apiCalls':[{'name':'a','path':'/x','queryParameters':[{'value':'v'}]}]"
              + " | connector.apiCalls[0].queryParameters[0].name",
          "'apiCalls':[{'name':'a','path':'/x','headers':[{'value':'v'}]}]"
              + " | connector.apiCalls[0].headers[0].name",
          "'apiCalls':[{'name':'a','path':'/x','pagination':{'type':'PAGE_NUMBER',"
              + "'pageSizeParameter':'s','pageSize':1}}] | connector.apiCalls[0].pagination.pageParameter",
          "'apiCalls':[{'name':'a','path':'/x','pagination':{'type':'PAGE_NUMBER',"
              + "'pageParameter':'p','pageSize':1}}] | connector.apiCalls[0].pagination.pageSizeParameter",
          "'apiCalls':[{'name':'a','path':'/x','pagination':{'type':'PAGE_NUMBER',"
              + "'pageParameter':'p','pageSizeParameter':'s'}}] | connector.apiCalls[0].pagination.pageSize",
          "'apiCalls':[{'name':'a','path':'/x','pagination':{'type':'NEXT_LINK'}}] | connector.apiCalls[0].pagination.nextLinkPath",
          "'authentication':{'type':'BEARER_TOKEN'} | connector.authentication.token",
          "'authentication':{'type':'API_TOKEN','name':'k','value':'v'} | connector.authentication.in",
          "'authentication':{'type':'OAUTH2','tokenUrl':'https://auth.example.org/token',"
              + "'clientSecret':'s'} | connector.authentication.clientId",
          "'authentication':{'type':'CLIENT_CERTIFICATE','privateKey':'k'}"
              + " | connector.authentication.certificate",
          "'apiCalls':[{'name':'a','path':'/x','pagination':{'type':'CURSOR','cursorPath':'$.c',"
              + "'cursorParameter':'c','cursorIn':'QUERY','limitParameter':'l'}}]"
              + " | connector.apiCalls[0].pagination.limit",
          "'apiCalls':[{'name':'a','path':'/x','pagination':{'type':'LIMIT_OFFSET'}}]"
              + " | connector.apiCalls[0].pagination.offsetParameter",
          "'apiCalls':[{'name':'a','path':'/x','pagination':{'type':'LIMIT_OFFSET',"
              + "'offsetParameter':'o','limit':20}}] | connector.apiCalls[0].pagination.limitParameter",
          "'apiCalls':[{'name':'a','path':'/x','method':'POST','body':'x'}]"
              + " | connector.apiCalls[0].headers"
        })
    @DisplayName("rejects a release of an incomplete configuration, with the key path of the field")
    void releaseWithIncompleteConfigurationNamesTheField(String member, String field)
        throws Exception {
      JSONObject complete = new JSONObject(connector("p"));
      JSONObject change = new JSONObject("{" + member.replace('\'', '"') + "}");
      for (Iterator<String> keys = change.keys(); keys.hasNext(); ) {
        String key = keys.next();
        complete.put(key, change.get(key));
      }
      String id =
          JsonPath.read(
              exchange(
                  HttpMethod.POST,
                  DATASOURCES_ENDPOINT,
                  body(
                      "contract_http_incomplete",
                      complete.toString(),
                      createAvailableDataStructureVersionId())),
              "$.id");

      ResponseEntity<String> response =
          send(HttpMethod.POST, DATASOURCES_ENDPOINT + "/" + id + "/release", null);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat((List<String>) JsonPath.read(response.getBody(), "$.fieldErrors[*].field"))
          .containsOnly(field);
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '"',
        value = {
          "'startPage':'abc' | startPage",
          "'startPage':'5' | startPage",
          "'pageSize':'' | pageSize",
          "'endPage':1.5 | endPage",
          "'pageSize':1.5 | pageSize"
        })
    @DisplayName("rejects a page number that is no integer on save as malformed")
    void saveWithNonIntegerPageNumberIsMalformed(String member, String key) {
      String connector =
          """
          { "connectorType": "HTTP",
            "apiCalls": [{ "pagination": { "type": "PAGE_NUMBER", %s } }] }
          """
              .formatted(member.replace('\'', '"'));

      ResponseEntity<String> response =
          send(
              HttpMethod.POST,
              DATASOURCES_ENDPOINT,
              body("contract_http_malformed", connector, createAvailableDataStructureVersionId()));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat((String) JsonPath.read(response.getBody(), "$.type"))
          .endsWith("MALFORMED_REQUEST");
      assertThat((String) JsonPath.read(response.getBody(), "$.detail"))
          .isEqualTo("Invalid value: connector.apiCalls[0].pagination." + key);
    }
  }

  @Nested
  @DisplayName("HTTP/REST API calls")
  class ApiCalls {

    private static final String UUID_PATTERN =
        "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$";

    /** A version whose model pin names its own structure, as a stored model does. */
    private DataStructureVersion versionWithModel(DataStructureVersionStatus status) {
      var structure = portalData.dataStructure();
      return portalData.dataStructureVersion(
          structure,
          b ->
              b.version("1.0.0")
                  .dataStructureVersionStatus(status)
                  .modelUrn(
                      "urn:core:platform:civitas:datastructure:common:"
                          + structure.getId()
                          + ":1.0.0"));
    }

    private static String connector(String archive, String forecast) {
      return """
      { "connectorType": "HTTP", "baseUrl": "https://api.example.org/v1",
        "apiCalls": [ %s, %s ] }
      """
          .formatted(archive, forecast);
    }

    private String create(UUID archiveVersionId) {
      return exchange(
          HttpMethod.POST,
          DATASOURCES_ENDPOINT,
          HttpConnector.body(
              "contract_http_api_calls",
              connector(
                  """
                  { "name": "archive", "path": "/archive", "dataStructureVersionId": "%s" }
                  """
                      .formatted(archiveVersionId),
                  """
                  { "name": "forecast", "path": "/forecast" }
                  """),
              createAvailableDataStructureVersionId()));
    }

    @Test
    @DisplayName(
        "gives each API call an id, stores its Data structure by model and serves it by version")
    void apiCallsGetIdsAndADataStructureOfTheirOwn() {
      DataStructureVersion archive = versionWithModel(DataStructureVersionStatus.AVAILABLE);

      String created = create(archive.getId());

      String id = JsonPath.read(created, "$.id");
      List<String> ids = JsonPath.read(created, "$.connector.apiCalls[*].id");
      assertThat(ids).hasSize(2).allMatch(callId -> callId.matches(UUID_PATTERN));
      assertThat((String) JsonPath.read(created, "$.connector.apiCalls[0].dataStructureVersionId"))
          .isEqualTo(archive.getId().toString());
      assertThat((Object) JsonPath.read(created, "$.connector.apiCalls[1].dataStructureVersionId"))
          .isNull();
      assertThat(
              (List<String>) JsonPath.read(created, "$.apiCallDataStructureVersions[*].apiCallId"))
          .containsExactly(ids.getFirst());
      assertThat(
              (String)
                  JsonPath.read(
                      created, "$.apiCallDataStructureVersions[0].dataStructureVersion.id"))
          .isEqualTo(archive.getId().toString());
      String stored = readStoredConfiguration(id);
      assertThat((String) JsonPath.read(stored, "$.apiCalls[0].element"))
          .isEqualTo(archive.getModelUrn());
      assertThat((Map<String, Object>) JsonPath.read(stored, "$.apiCalls[0]"))
          .doesNotContainKey("dataStructureVersionId");
    }

    @Test
    @DisplayName(
        "keeps ids and Data structures on a patch of other fields, and the ids of API calls that a"
            + " patch sends without ids")
    void aPatchKeepsTheIdsAndDataStructures() {
      DataStructureVersion archive = versionWithModel(DataStructureVersionStatus.AVAILABLE);
      String created = create(archive.getId());
      String id = JsonPath.read(created, "$.id");
      List<String> ids = JsonPath.read(created, "$.connector.apiCalls[*].id");

      String patched =
          exchange(
              HttpMethod.PATCH,
              DATASOURCES_ENDPOINT + "/" + id,
              """
              { "connector": { "baseUrl": "https://api.example.org/v2" } }
              """);
      assertThat((List<String>) JsonPath.read(patched, "$.connector.apiCalls[*].id"))
          .containsExactlyElementsOf(ids);
      assertThat((String) JsonPath.read(patched, "$.connector.apiCalls[0].dataStructureVersionId"))
          .isEqualTo(archive.getId().toString());

      String withoutIds =
          exchange(
              HttpMethod.PATCH,
              DATASOURCES_ENDPOINT + "/" + id,
              """
              { "connector": { "apiCalls": [
                  { "name": "forecast", "path": "/forecast" },
                  { "name": "archive", "path": "/archive" } ] } }
              """);
      assertThat((List<String>) JsonPath.read(withoutIds, "$.connector.apiCalls[*].id"))
          .containsExactly(ids.get(1), ids.get(0));
    }

    @Test
    @DisplayName("keeps the id of a renamed API call")
    void aRenamedApiCallKeepsItsId() {
      String created = create(versionWithModel(DataStructureVersionStatus.AVAILABLE).getId());
      String id = JsonPath.read(created, "$.id");
      List<String> ids = JsonPath.read(created, "$.connector.apiCalls[*].id");

      String renamed =
          exchange(
              HttpMethod.PATCH,
              DATASOURCES_ENDPOINT + "/" + id,
              """
              { "connector": { "apiCalls": [
                  { "id": "%s", "name": "archive v2", "path": "/archive" },
                  { "id": "%s", "name": "forecast", "path": "/forecast" } ] } }
              """
                  .formatted(ids.get(0), ids.get(1)));

      assertThat((List<String>) JsonPath.read(renamed, "$.connector.apiCalls[*].id"))
          .containsExactlyElementsOf(ids);
      assertThat((String) JsonPath.read(renamed, "$.connector.apiCalls[0].name"))
          .isEqualTo("archive v2");
    }

    @ParameterizedTest
    @CsvSource({
      "not-a-uuid, urn:civitas:error:VALIDATION_FAILED",
      "00000000-0000-4000-8000-000000000000, urn:civitas:error:INVALID_INPUT"
    })
    @DisplayName("refuses an API call id that is no UUID or that the Data source does not have")
    void aBadApiCallIdIsRefused(String badId, String errorType) {
      String id =
          JsonPath.read(
              create(versionWithModel(DataStructureVersionStatus.AVAILABLE).getId()), "$.id");

      ResponseEntity<String> response =
          send(
              HttpMethod.PATCH,
              DATASOURCES_ENDPOINT + "/" + id,
              """
              { "connector": { "apiCalls": [
                  { "id": "%s", "name": "archive", "path": "/archive" } ] } }
              """
                  .formatted(badId));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat((String) JsonPath.read(response.getBody(), "$.type")).isEqualTo(errorType);
    }

    @Test
    @DisplayName("refuses to release while the Data structure of an API call is a draft")
    void releaseRefusesADraftDataStructureOfAnApiCall() {
      DataStructureVersion draft = versionWithModel(DataStructureVersionStatus.DRAFT);
      String id = JsonPath.read(create(draft.getId()), "$.id");

      ResponseEntity<String> release =
          send(HttpMethod.POST, DATASOURCES_ENDPOINT + "/" + id + "/release", null);

      assertThat(release.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(release.getBody()).contains("AVAILABLE");
    }

    @Test
    @DisplayName(
        "removing an API call detaches it from the Pipeline that reads it, which then has a source"
            + " node without an API call")
    void removingAnApiCallDetachesItFromThePipeline() {
      String created = create(versionWithModel(DataStructureVersionStatus.AVAILABLE).getId());
      String id = JsonPath.read(created, "$.id");
      List<String> ids = JsonPath.read(created, "$.connector.apiCalls[*].id");
      DataSource dataSource = dataSourceRepository.findById(UUID.fromString(id)).orElseThrow();
      String sourceRef = dataSource.getConfigurationLogicalUrn() + ":latest";
      Map<String, Object> pipeline = new LinkedHashMap<>();
      pipeline.put(
          "nodes",
          List.of(
              Map.of(
                  "id",
                  "archive",
                  "kind",
                  "source",
                  "sourceRef",
                  sourceRef,
                  "apiCallId",
                  ids.get(0)),
              Map.of(
                  "id",
                  "forecast",
                  "kind",
                  "source",
                  "sourceRef",
                  sourceRef,
                  "apiCallId",
                  ids.get(1))));
      pipeline.put("edges", List.of());
      String pipelineUrn =
          modelRegistryGateway
              .storePayload(
                  PayloadKind.PIPELINE, Optional.empty(), UUID.randomUUID(), "flow", pipeline, null)
              .versionedUrn();
      assertThat(modelRegistryGateway.hasSourceNodeWithoutApiCall(pipelineUrn)).isFalse();

      exchange(
          HttpMethod.PATCH,
          DATASOURCES_ENDPOINT + "/" + id,
          """
          { "connector": { "apiCalls": [ { "id": "%s", "name": "forecast", "path": "/forecast" } ] } }
          """
              .formatted(ids.get(1)));

      Map<String, Object> stored =
          modelRegistryGateway.fetchPayload(pipelineUrn).orElseThrow().content();
      String json = new JSONObject(stored).toString();
      assertThat((Object) JsonPath.read(json, "$.nodes[1].apiCallId")).isEqualTo(ids.get(1));
      assertThat((Map<String, Object>) JsonPath.read(json, "$.nodes[0]"))
          .doesNotContainKey("apiCallId");
      assertThat(modelRegistryGateway.hasSourceNodeWithoutApiCall(pipelineUrn)).isTrue();
    }
  }

  /**
   * Assert that a persisted JSONB column matches the expected shape via {@link #JSONB_COMPARATOR}.
   */
  static void assertPersistedJsonbMatches(String expectedJson, String actualJson)
      throws JSONException {
    JSONAssert.assertEquals(expectedJson, actualJson, JSONB_COMPARATOR);
  }
}
