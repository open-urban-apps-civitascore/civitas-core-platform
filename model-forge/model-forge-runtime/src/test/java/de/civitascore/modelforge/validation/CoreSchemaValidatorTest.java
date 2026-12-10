package de.civitascore.modelforge.validation;

import de.civitascore.modelforge.contract.ArtifactKind;
import de.civitascore.modelforge.contract.Diagnostic;
import de.civitascore.modelforge.testsupport.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A typed artifact is checked against the CORE contract published for its kind.
 *
 * <p>Validation by kind is the write-time gate: it applies the kind's contract whatever the document
 * declares in {@code $schema}, so a payload cannot skip the check by naming a different schema.
 * {@code ELEMENT} has no fixed contract — an Element is an arbitrary JSON Schema or XSD — and passes
 * through here by design.
 */
class CoreSchemaValidatorTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final CoreSchemaValidator validator = new CoreSchemaValidator(mapper);

    // ── Mapping ─────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("A conforming Mapping is accepted")
    void conformingMappingIsAccepted() {
        assertThat(validate(ArtifactKind.MAPPING, """
            {
              "$schema": "https://civitasconnect.digital/core/mapping/v1",
              "id": "urn:core:platform:civitas:mapping:common:29d58c4c-50a7-8477-b001-ba6abdcc0164:1.0.0",
              "fields": { "temperature": "temp" }
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A Mapping missing its field map is rejected")
    void mappingWithoutFieldsIsRejected() {
        assertThat(validate(ArtifactKind.MAPPING, """
            {
              "$schema": "https://civitasconnect.digital/core/mapping/v1",
              "id": "urn:core:platform:civitas:mapping:common:29d58c4c-50a7-8477-b001-ba6abdcc0164:1.0.0"
            }
            """)).isNotEmpty();
    }

    @Test
    @DisplayName("A Mapping whose identity is not a mapping URN is rejected")
    void mappingWithForeignIdentityIsRejected() {
        // An element URN in the identity of a mapping: the contract pins the artifact type.
        assertThat(validate(ArtifactKind.MAPPING, """
            {
              "$schema": "https://civitasconnect.digital/core/mapping/v1",
              "id": "urn:core:platform:civitas:element:common:b4b1eaaf-8766-827e-b89a-95bf592cc9b2:1.0.0",
              "fields": {}
            }
            """)).isNotEmpty();
    }

    @Test
    @DisplayName("A Mapping is checked against its own contract even when it declares another schema")
    void mappingIsCheckedByKindRegardlessOfDeclaredSchema() {
        // Declaring the plain JSON Schema meta-schema must not sidestep the mapping contract.
        List<Diagnostic> diagnostics = validate(ArtifactKind.MAPPING, """
            { "$schema": "https://json-schema.org/draft/2020-12/schema", "fields": {} }
            """);

        assertThat(diagnostics)
            .as("validation by kind must not depend on what the document declares")
            .isNotEmpty();
    }

    @Test
    @DisplayName("A Mapping with a toUuid field is accepted")
    void mappingWithToUuidIsAccepted() {
        assertThat(validate(ArtifactKind.MAPPING, """
            {
              "$schema": "https://civitasconnect.digital/core/mapping/v1",
              "id": "urn:core:platform:civitas:mapping:common:29d58c4c-50a7-8477-b001-ba6abdcc0164:1.0.0",
              "fields": { "$.id": { "op": "toUuid", "input": { "op": "copy", "sourcePath": "$.stationId" } } }
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A Mapping with a toDateTime nested in another operation is accepted")
    void mappingWithNestedToDateTimeIsAccepted() {
        assertThat(validate(ArtifactKind.MAPPING, """
            {
              "$schema": "https://civitasconnect.digital/core/mapping/v1",
              "id": "urn:core:platform:civitas:mapping:common:29d58c4c-50a7-8477-b001-ba6abdcc0164:1.0.0",
              "fields": {
                "$.observedAt": {
                  "op": "format",
                  "pattern": "yyyy-MM-dd",
                  "input": { "op": "toDateTime", "input": "$.timestamp", "pattern": "yyyy-MM-dd'T'HH:mm:ssXXX" }
                }
              }
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A Mapping with a toDateTime that has no pattern is rejected")
    void mappingWithToDateTimeWithoutPatternIsRejected() {
        assertThat(validate(ArtifactKind.MAPPING, """
            {
              "$schema": "https://civitasconnect.digital/core/mapping/v1",
              "id": "urn:core:platform:civitas:mapping:common:29d58c4c-50a7-8477-b001-ba6abdcc0164:1.0.0",
              "fields": { "$.observedAt": { "op": "toDateTime", "input": "$.timestamp" } }
            }
            """)).isNotEmpty();
    }

    @Test
    @DisplayName("An epoch Mapping requires a valid unit and no string pattern")
    void epochToDateTimeRequiresUnit() {
        String valid = """
            {
              "$schema": "https://civitasconnect.digital/core/mapping/v1",
              "id": "urn:core:platform:civitas:mapping:common:29d58c4c-50a7-8477-b001-ba6abdcc0164:1.0.0",
              "fields": { "$.observedAt": { "op": "toDateTime", "input": "$.timestamp", "inputType": "epoch", "unit": "milliseconds" } }
            }
            """;
        assertThat(validate(ArtifactKind.MAPPING, valid)).isEmpty();
        assertThat(validate(ArtifactKind.MAPPING, valid.replace("\"unit\": \"milliseconds\"", "\"unit\": \"minutes\""))).isNotEmpty();
        assertThat(validate(ArtifactKind.MAPPING, valid.replace(", \"unit\": \"milliseconds\"", ""))).isNotEmpty();
    }

    // ── Pipeline ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("A conforming Pipeline is accepted")
    void conformingPipelineIsAccepted() {
        assertThat(validate(ArtifactKind.PIPELINE, """
            {
              "$schema": "https://civitasconnect.digital/core/pipeline/v1",
              "id": "urn:core:platform:civitas:pipeline:common:8c521919-2300-846f-b710-bbbbb212b47a:1.0.0",
              "nodes": [],
              "edges": []
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A Pipeline without its node and edge lists is rejected")
    void pipelineWithoutGraphIsRejected() {
        assertThat(validate(ArtifactKind.PIPELINE, """
            {
              "$schema": "https://civitasconnect.digital/core/pipeline/v1",
              "id": "urn:core:platform:civitas:pipeline:common:8c521919-2300-846f-b710-bbbbb212b47a:1.0.0"
            }
            """)).isNotEmpty();
    }

    @Test
    @DisplayName("A Pipeline whose source node names an API call by its id is accepted")
    void pipelineWithApiCallIdOnSourceNodeIsAccepted() {
        JsonNode pipeline = Fixtures.json(mapper, "api/pipeline-air-quality.json");
        ((ObjectNode) pipeline.path("nodes").path(1)).put("apiCallId", "5b0f2a4e-6a1d-4c39-9a51-1d1c33a0b0aa");

        assertThat(validator.validate(ArtifactKind.PIPELINE, pipeline)).isEmpty();
    }

    @Test
    @DisplayName("A Pipeline whose source node names an API call by anything but an id is refused")
    void pipelineWithApiCallIdThatIsNoIdIsRefused() {
        JsonNode pipeline = Fixtures.json(mapper, "api/pipeline-air-quality.json");
        ((ObjectNode) pipeline.path("nodes").path(1)).put("apiCallId", "Get all weather stations");

        assertThat(validator.validate(ArtifactKind.PIPELINE, pipeline)).isNotEmpty();
    }

    // ── DataSource ──────────────────────────────────────────────────────────────

    @Test
    @DisplayName("A conforming MQTT DataSource is accepted")
    void conformingMqttDataSourceIsAccepted() {
        assertThat(validate(ArtifactKind.DATA_SOURCE, """
            {
              "$schema": "https://civitasconnect.digital/core/datasource/v1",
              "id": "urn:core:platform:civitas:datasource:common:a01d5b29-c93e-8dd4-a525-1cf551ce908a:1.0.0",
              "connectionType": "mqtt",
              "urls": ["mqtt://mosquitto:1883"],
              "topics": ["sensors/+/temp"]
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A conforming HTTP/REST DataSource is accepted")
    void conformingHttpDataSourceIsAccepted() {
        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, Fixtures.json(mapper, "api/datasource-http.json")))
            .isEmpty();
    }

    @Test
    @DisplayName("An HTTP/REST DataSource whose API call has an id and a Data structure of its own is accepted")
    void httpDataSourceWithApiCallIdAndElementIsAccepted() {
        JsonNode document = Fixtures.json(mapper, "api/datasource-http.json");
        ((ObjectNode) document.path("apiCalls").path(0))
            .put("id", "5b0f2a4e-6a1d-4c39-9a51-1d1c33a0b0aa")
            .put("element", document.path("element").asText());

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isEmpty();
    }

    @Test
    @DisplayName("An HTTP/REST DataSource whose API call id is no UUID is rejected")
    void httpDataSourceWithApiCallIdThatIsNoUuidIsRejected() {
        JsonNode document = Fixtures.json(mapper, "api/datasource-http.json");
        ((ObjectNode) document.path("apiCalls").path(0)).put("id", "first");

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isNotEmpty();
    }

    @Test
    @DisplayName("An HTTP/REST DataSource with an unknown key in an API call is rejected")
    void httpDataSourceWithUnknownNestedKeyIsRejected() {
        JsonNode document = Fixtures.json(mapper, "api/datasource-http.json");
        ((ObjectNode) document.path("apiCalls").path(0)).put("foo", "bar");

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        """
        {"type": "BEARER_TOKEN", "token": "ENC(ciphertext)"}""",
        """
        {"type": "API_TOKEN", "name": "X-API-Key", "value": "ENC(ciphertext)", "in": "HEADER"}""",
        """
        {"type": "OAUTH2", "tokenUrl": "https://auth.example.org/token", "clientId": "core",
         "clientSecret": "ENC(ciphertext)", "scope": null}""",
        """
        {"type": "CLIENT_CERTIFICATE", "certificate": "ENC(ciphertext)",
         "privateKey": "ENC(ciphertext)"}"""
    })
    @DisplayName("An HTTP/REST DataSource with each authentication the host stores is accepted")
    void httpDataSourceWithEachAuthenticationIsAccepted(String authentication) {
        ObjectNode document = (ObjectNode) Fixtures.json(mapper, "api/datasource-http.json");
        document.set("authentication", mapper.readTree(authentication));

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        """
        {"type": "LIMIT_OFFSET", "limitParameter": "limit", "offsetParameter": "offset",
         "limit": 100, "offset": null, "countPath": "$.meta.count"}""",
        """
        {"type": "NEXT_LINK", "nextLinkPath": "$.links.next", "maxLinks": 2}""",
        """
        {"type": "NEXT_LINK", "nextLinkPath": null, "maxLinks": null}""",
        """
        {"type": "CURSOR", "cursorPath": "$.next_cursor", "cursorParameter": "cursor",
         "cursorIn": "QUERY", "limitParameter": "limit", "limit": 20}"""
    })
    @DisplayName("An HTTP/REST DataSource with each pagination the host stores is accepted")
    void httpDataSourceWithEachPaginationIsAccepted(String pagination) {
        ObjectNode document = (ObjectNode) Fixtures.json(mapper, "api/datasource-http.json");
        ((ObjectNode) document.path("apiCalls").path(0)).set("pagination", mapper.readTree(pagination));

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"$.data\"", "null"})
    @DisplayName("An HTTP/REST DataSource with a path to entries the host stores is accepted")
    void httpDataSourceWithAnEntriesPathIsAccepted(String entriesPath) {
        ObjectNode document = (ObjectNode) Fixtures.json(mapper, "api/datasource-http.json");
        ((ObjectNode) document.path("apiCalls").path(0)).set("entriesPath", mapper.readTree(entriesPath));

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PATCH", "PUT", "DELETE"})
    @DisplayName("An HTTP/REST API call with each method and no body is accepted")
    void httpApiCallWithEachMethodIsAccepted(String method) {
        ObjectNode document = (ObjectNode) Fixtures.json(mapper, "api/datasource-http.json");
        ObjectNode apiCall = (ObjectNode) document.path("apiCalls").path(0);
        apiCall.put("method", method);
        apiCall.putNull("body");

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PATCH", "PUT"})
    @DisplayName("An HTTP/REST API call with a body is accepted with POST, PATCH and PUT")
    void httpApiCallWithBodyIsAcceptedForMethodsThatSendOne(String method) {
        ObjectNode document = (ObjectNode) Fixtures.json(mapper, "api/datasource-http.json");
        ObjectNode apiCall = (ObjectNode) document.path("apiCalls").path(0);
        apiCall.put("method", method);
        apiCall.put("body", "{\"status\":\"active\"}");

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"GET", "DELETE"})
    @DisplayName("An HTTP/REST API call with a body is rejected with GET, DELETE or no method")
    void httpApiCallWithBodyIsRejectedForMethodsThatSendNone(String method) {
        ObjectNode document = (ObjectNode) Fixtures.json(mapper, "api/datasource-http.json");
        ObjectNode apiCall = (ObjectNode) document.path("apiCalls").path(0);
        apiCall.remove("method");
        if (method != null) {
            apiCall.put("method", method);
        }
        apiCall.put("body", "{\"status\":\"active\"}");

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document))
            .extracting(Diagnostic::path)
            .anyMatch(path -> path != null && path.endsWith("body"));
    }

    @ParameterizedTest
    @CsvSource({"65536, true", "65537, false"})
    @DisplayName("An HTTP/REST API call with a body of at most 65536 characters is accepted")
    void httpApiCallBodyIsLimitedTo65536Characters(int length, boolean accepted) {
        ObjectNode document = (ObjectNode) Fixtures.json(mapper, "api/datasource-http.json");
        ObjectNode apiCall = (ObjectNode) document.path("apiCalls").path(0);
        apiCall.put("method", "POST");
        apiCall.put("body", "x".repeat(length));

        List<Diagnostic> diagnostics = validator.validate(ArtifactKind.DATA_SOURCE, document);

        if (accepted) {
            assertThat(diagnostics).isEmpty();
        } else {
            assertThat(diagnostics).extracting(Diagnostic::path).anyMatch(path -> path != null && path.endsWith("body"));
        }
    }

    @Test
    @DisplayName("An HTTP/REST API call with an unsupported method is rejected")
    void httpApiCallWithUnsupportedMethodIsRejected() {
        ObjectNode document = (ObjectNode) Fixtures.json(mapper, "api/datasource-http.json");
        ((ObjectNode) document.path("apiCalls").path(0)).put("method", "HEAD");

        assertThat(validator.validate(ArtifactKind.DATA_SOURCE, document)).isNotEmpty();
    }

    // ── DataSet ─────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("A conforming DataSet manifest is accepted")
    void conformingDataSetIsAccepted() {
        assertThat(validate(ArtifactKind.DATA_SET, """
            {
              "$schema": "https://civitasconnect.digital/core-dataset/v1",
              "id": "urn:core:platform:civitas:dataset:common:b365d0f3-0500-89b2-959e-4446fe69850f:1.0.0"
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A DataSet manifest without an identity is rejected")
    void dataSetWithoutIdentityIsRejected() {
        assertThat(validate(ArtifactKind.DATA_SET, """
            { "$schema": "https://civitasconnect.digital/core-dataset/v1" }
            """)).isNotEmpty();
    }

    @Test
    @DisplayName("A DataSet manifest with a static name is accepted")
    void dataSetWithStaticNameIsAccepted() {
        assertThat(validate(ArtifactKind.DATA_SET, """
            {
              "$schema": "https://civitasconnect.digital/core-dataset/v1",
              "id": "urn:core:platform:civitas:dataset:common:b365d0f3-0500-89b2-959e-4446fe69850f:1.0.0",
              "staticName": "temperature_readings_4446fe69"
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A DataSet manifest with a static name that is not a SQL schema name is rejected")
    void dataSetWithInvalidStaticNameIsRejected() {
        assertThat(validate(ArtifactKind.DATA_SET, """
            {
              "$schema": "https://civitasconnect.digital/core-dataset/v1",
              "id": "urn:core:platform:civitas:dataset:common:b365d0f3-0500-89b2-959e-4446fe69850f:1.0.0",
              "staticName": "Temperature Readings"
            }
            """)).isNotEmpty();
    }

    // ── DataStructure ───────────────────────────────────────────────────────────

    @Test
    @DisplayName("A conforming DataStructure is accepted")
    void conformingDataStructureIsAccepted() {
        assertThat(validate(ArtifactKind.DATA_STRUCTURE, """
            {
              "$schema": "https://json-schema.org/draft/2020-12/schema",
              "$id": "urn:core:platform:civitas:datastructure:common:7de7b7a9-189c-80bd-8994-ccdf52b34d72:1.0.0",
              "type": "object"
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A DataStructure without an identity is rejected")
    void dataStructureWithoutIdentityIsRejected() {
        assertThat(validate(ArtifactKind.DATA_STRUCTURE, """
            { "$schema": "https://json-schema.org/draft/2020-12/schema", "type": "object" }
            """)).isNotEmpty();
    }

    // ── Element ─────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("An Element has no fixed contract and passes through")
    void elementHasNoFixedContract() {
        // An Element is an arbitrary JSON Schema; ModelValidator checks that it is a schema at all.
        assertThat(validate(ArtifactKind.ELEMENT, """
            {
              "$schema": "https://json-schema.org/draft/2020-12/schema",
              "type": "object",
              "properties": { "temperature": { "type": "number" } }
            }
            """)).isEmpty();
    }

    // ── The declared-schema entry point ─────────────────────────────────────────

    @Test
    @DisplayName("A document declaring a CORE schema is checked against exactly that schema")
    void declaredCoreSchemaIsEnforced() {
        List<Diagnostic> diagnostics = validator.validate(json("""
            {
              "$schema": "https://civitasconnect.digital/core/mapping/v1",
              "id": "urn:core:platform:civitas:mapping:common:29d58c4c-50a7-8477-b001-ba6abdcc0164:1.0.0"
            }
            """));

        assertThat(diagnostics).as("the declared mapping contract requires a field map").isNotEmpty();
    }

    // ── DataSink ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("A FROST DataSink carrying a port is accepted")
    void frostDataSinkWithAPortIsAccepted() {
        // The port is the write logic of the sink. The branch closes over its properties, so a
        // sink could not carry one before the field was published here.
        assertThat(validate(ArtifactKind.DATA_SINK, """
            {
              "$schema": "https://civitasconnect.digital/core/datasink/v1",
              "id": "urn:core:platform:civitas:datasink:common:dcb6179e-f5c7-87f6-8fd4-3590dd906e8c:1.0.0",
              "connectionType": "frost",
              "port": "ThingTree"
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("A FROST DataSink with a port outside the closed set is rejected")
    void frostDataSinkWithAnUnknownPortIsRejected() {
        // The value reaches a NiFi processor property. Only the published set may be stored.
        assertThat(validate(ArtifactKind.DATA_SINK, """
            {
              "$schema": "https://civitasconnect.digital/core/datasink/v1",
              "id": "urn:core:platform:civitas:datasink:common:dcb6179e-f5c7-87f6-8fd4-3590dd906e8c:1.0.0",
              "connectionType": "frost",
              "port": "Everything"
            }
            """)).isNotEmpty();
    }

    @Test
    @DisplayName("A FROST DataSink without a port is accepted")
    void frostDataSinkWithoutAPortIsAccepted() {
        // The editor stores a FROST sink before the modeller picks a port; rejecting it here would
        // break that save.
        assertThat(validate(ArtifactKind.DATA_SINK, """
            {
              "$schema": "https://civitasconnect.digital/core/datasink/v1",
              "id": "urn:core:platform:civitas:datasink:common:dcb6179e-f5c7-87f6-8fd4-3590dd906e8c:1.0.0",
              "connectionType": "frost"
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("An NGSI-LD DataSink with element and entity type is accepted")
    void ngsiLdDataSinkIsAccepted() {
        assertThat(validate(ArtifactKind.DATA_SINK, """
            {
              "$schema": "https://civitasconnect.digital/core/datasink/v1",
              "id": "urn:core:platform:civitas:datasink:common:dcb6179e-f5c7-87f6-8fd4-3590dd906e8c:1.0.0",
              "connectionType": "ngsi_ld",
              "element": "urn:core:platform:civitas:element:common:4efe004c-2dcb-8c11-b006-ca19ac540baf:1.0.0",
              "entityType": "WeatherObserved"
            }
            """)).isEmpty();
    }

    @Test
    @DisplayName("An NGSI-LD DataSink with a notification allowlist is rejected (R-49: the named API has it)")
    void ngsiLdDataSinkWithANotificationAllowlistIsRejected() {
        assertThat(validate(ArtifactKind.DATA_SINK, """
            {
              "$schema": "https://civitasconnect.digital/core/datasink/v1",
              "id": "urn:core:platform:civitas:datasink:common:dcb6179e-f5c7-87f6-8fd4-3590dd906e8c:1.0.0",
              "connectionType": "ngsi_ld",
              "element": "urn:core:platform:civitas:element:common:4efe004c-2dcb-8c11-b006-ca19ac540baf:1.0.0",
              "entityType": "WeatherObserved",
              "notificationAllowlist": ["https://*.stadt-x.de/"]
            }
            """)).isNotEmpty();
    }

    @Test
    @DisplayName("An NGSI-LD DataSink with an invalid entity type is rejected")
    void ngsiLdDataSinkWithAnInvalidEntityTypeIsRejected() {
        assertThat(validate(ArtifactKind.DATA_SINK, """
            {
              "$schema": "https://civitasconnect.digital/core/datasink/v1",
              "id": "urn:core:platform:civitas:datasink:common:dcb6179e-f5c7-87f6-8fd4-3590dd906e8c:1.0.0",
              "connectionType": "ngsi_ld",
              "element": "urn:core:platform:civitas:element:common:4efe004c-2dcb-8c11-b006-ca19ac540baf:1.0.0",
              "entityType": "1-invalid"
            }
            """)).isNotEmpty();
    }

    // ── Dashboard ───────────────────────────────────────────────────────────────

    private static final String DASHBOARD_ID =
        "urn:core:platform:civitas:dashboard:common:29d58c4c-50a7-8477-b001-ba6abdcc0164:1.0.0";

    @Test
    @DisplayName("A current Dashboard without the release flag is accepted")
    void dashboardWithoutReleaseFlagIsAccepted() {
        assertThat(validate(ArtifactKind.DASHBOARD, """
            {
              "$schema": "https://civitasconnect.digital/core/dashboard/v1",
              "id": "%s",
              "title": "Traffic",
              "standaloneMode": 1,
              "showFilters": true,
              "filterExpansion": "DEFAULT"
            }
            """.formatted(DASHBOARD_ID))).isEmpty();
    }

    @Test
    @DisplayName("A Dashboard without display options is accepted")
    void dashboardWithoutDisplayOptionsIsAccepted() {
        assertThat(validate(ArtifactKind.DASHBOARD, """
            {
              "$schema": "https://civitasconnect.digital/core/dashboard/v1",
              "id": "%s",
              "title": "Traffic"
            }
            """.formatted(DASHBOARD_ID))).isEmpty();
    }

    @Test
    @DisplayName("A Dashboard with an invalid display option is rejected")
    void dashboardWithInvalidDisplayOptionIsRejected() {
        assertThat(validate(ArtifactKind.DASHBOARD, """
            {
              "$schema": "https://civitasconnect.digital/core/dashboard/v1",
              "id": "%s",
              "title": "Traffic",
              "standaloneMode": 4
            }
            """.formatted(DASHBOARD_ID))).isNotEmpty();
    }

    @Test
    @DisplayName("A Dashboard version stored with the deprecated release flag stays valid")
    void legacyDashboardWithReleaseFlagIsAccepted() {
        assertThat(validate(ArtifactKind.DASHBOARD, """
            {
              "$schema": "https://civitasconnect.digital/core/dashboard/v1",
              "id": "%s",
              "title": "Traffic",
              "released": true,
              "standaloneMode": 1,
              "showFilters": true,
              "filterExpansion": "DEFAULT"
            }
            """.formatted(DASHBOARD_ID))).isEmpty();
    }

    private List<Diagnostic> validate(ArtifactKind kind, String document) {
        return validator.validate(kind, json(document));
    }

    private JsonNode json(String raw) {
        return mapper.readTree(raw);
    }
}
