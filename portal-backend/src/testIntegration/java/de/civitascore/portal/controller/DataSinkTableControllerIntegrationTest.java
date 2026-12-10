package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.security.AllowedScopesFilter;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

@DisplayName("Tables of a Geospatial Data storage")
class DataSinkTableControllerIntegrationTest extends BaseKeycloakIntegrationTest {

  private static final String UNIQUE_CONSTRAINT = "urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION";
  private static final String RESOURCE_IN_USE = "urn:civitas:error:RESOURCE_IN_USE";
  private static final String INVALID_INPUT = "urn:civitas:error:INVALID_INPUT";

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataSinkRepository dataSinkRepository;
  @Autowired private DataSinkTableRepository dataSinkTableRepository;
  @Autowired private LayerRepository layerRepository;
  @Autowired private ModelRegistryGateway modelRegistryGateway;

  private DataSet dataSet;
  private UUID storageId;

  @BeforeEach
  void draftDataSetWithPostgisStorage() {
    dataSet = portalData.dataSet();
    ResponseEntity<JsonNode> created =
        exchange(
            HttpMethod.POST,
            "/datasets/" + dataSet.getId() + "/datasinks",
            Map.of("dataSinkType", "POSTGIS"));
    assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    storageId = UUID.fromString(created.getBody().get("id").asString());
  }

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  private HttpHeaders headers() {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(getValidAccessToken());
    headers.set(AllowedScopesFilter.HEADER_NAME, "*");
    headers.setContentType(MediaType.APPLICATION_JSON);
    return headers;
  }

  private ResponseEntity<JsonNode> exchange(HttpMethod method, String path, Object body) {
    return send(path, method, new HttpEntity<>(body, headers()), JsonNode.class);
  }

  private String tablesPath() {
    return "/datasets/" + dataSet.getId() + "/datasinks/" + storageId + "/tables";
  }

  private String tablePath(UUID tableId) {
    return tablesPath() + "/" + tableId;
  }

  private String element(String title) {
    return portalData
        .attachModel(
            portalData.dataStructureVersion(portalData.dataStructure()),
            portalData.dataStructureVersionModel(title))
        .getModelUrn();
  }

  private ResponseEntity<JsonNode> addTable(String name, String element) {
    return exchange(HttpMethod.POST, tablesPath(), Map.of("name", name, "element", element));
  }

  private UUID addedTable(String name, String element) {
    ResponseEntity<JsonNode> response = addTable(name, element);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    return UUID.fromString(response.getBody().get("id").asString());
  }

  private DataSinkTable row(UUID tableId) {
    return dataSinkTableRepository.findById(tableId).orElseThrow();
  }

  private void markProvisioned(UUID tableId) {
    DataSinkTable table = row(tableId);
    table.setProvisioned(true);
    dataSinkTableRepository.save(table);
  }

  /** The tables the storage definition in Model Forge names, as {@code name -> element}. */
  private Map<String, String> definedTables() {
    String urn = dataSinkRepository.findById(storageId).orElseThrow().getConfigurationUrn();
    Object tables =
        modelRegistryGateway
            .fetchPayload(urn)
            .map(ModelRegistryGateway.RegistryDocument::content)
            .map(content -> content.get("tables"))
            .orElseThrow();
    Map<String, String> byName = new TreeMap<>();
    ((List<?>) tables)
        .forEach(entry -> {
          Map<?, ?> table = (Map<?, ?>) entry;
          byName.put((String) table.get("name"), (String) table.get("element"));
        });
    return byName;
  }

  private static void assertProblem(
      ResponseEntity<JsonNode> response, HttpStatus status, String type) {
    assertThat(response.getStatusCode()).isEqualTo(status);
    assertThat(response.getBody().get("type").asString()).isEqualTo(type);
  }

  /** Saves the Pipeline through the API with one sink node that selects the table. */
  private Pipeline pipelineSelecting(String tableName) {
    Pipeline pipeline = portalData.pipeline(dataSet);
    String logicalUrn =
        dataSinkRepository.findById(storageId).orElseThrow().getConfigurationLogicalUrn();
    Map<String, Object> model =
        Map.of(
            "nodes",
            List.of(
                Map.of(
                    "id",
                    "sink-1",
                    "kind",
                    "sink",
                    "sinkRef",
                    logicalUrn + ":latest",
                    "table",
                    tableName)),
            "edges",
            List.of());
    ResponseEntity<JsonNode> saved =
        exchange(
            HttpMethod.PUT,
            "/datasets/" + dataSet.getId() + "/pipelines/" + pipeline.getId(),
            Map.of("name", pipeline.getName(), "dataSinkIds", List.of(storageId), "model", model));
    assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.OK);
    return pipeline;
  }

  @Nested
  @DisplayName("Create")
  class Create {

    @Test
    @DisplayName("adds a table with its Data structure version to row and definition")
    void addsTable() {
      String road = element("Road");

      ResponseEntity<JsonNode> response = addTable("roads", road);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      JsonNode body = response.getBody();
      UUID tableId = UUID.fromString(body.get("id").asString());
      assertThat(response.getHeaders().getLocation()).isNotNull();
      assertThat(response.getHeaders().getLocation().toString()).contains(tableId.toString());
      assertThat(body.get("name").asString()).isEqualTo("roads");
      assertThat(body.get("element").asString()).isEqualTo(road);
      assertThat(body.get("dataSinkId").asString()).isEqualTo(storageId.toString());
      assertThat(body.get("dataSetId").asString()).isEqualTo(dataSet.getId().toString());
      assertThat(body.get("status").asString()).isEqualTo("CONFIGURED");
      assertThat(body.get("dataStructureVersion").isNull()).isFalse();
      assertThat(body.get("inUseByLayer").asBoolean()).isFalse();
      assertThat(row(tableId).getState()).isEqualTo(DataSinkState.ACTIVE);
      assertThat(definedTables()).containsExactly(Map.entry("roads", road));
    }

    @Test
    @DisplayName("lists the tables of the storage by name")
    void listsTablesByName() {
      addedTable("roads", element("Road"));
      addedTable("bridges", element("Bridge"));

      ResponseEntity<JsonNode> response = exchange(HttpMethod.GET, tablesPath(), null);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(
              StreamSupport.stream(response.getBody().spliterator(), false)
                  .map(table -> table.get("name").asString()))
          .containsExactly("bridges", "roads");
    }

    @Test
    @DisplayName("a name that differs from another table only in case answers 409")
    void duplicateNameIgnoringCase_answers409() {
      addedTable("roads", element("Road"));

      ResponseEntity<JsonNode> response = addTable("Roads", element("Street"));

      assertProblem(response, HttpStatus.CONFLICT, UNIQUE_CONSTRAINT);
      assertThat(dataSinkTableRepository.findByDataSinkId(storageId)).hasSize(1);
      assertThat(definedTables()).containsOnlyKeys("roads");
    }

    @Test
    @DisplayName("a name of a table scheduled for deletion answers 409")
    void nameOfPendingTable_answers409() {
      UUID tableId = addedTable("roads", element("Road"));
      markProvisioned(tableId);
      assertThat(exchange(HttpMethod.DELETE, tablePath(tableId), null).getStatusCode())
          .isEqualTo(HttpStatus.NO_CONTENT);

      ResponseEntity<JsonNode> response = addTable("roads", element("Road"));

      assertProblem(response, HttpStatus.CONFLICT, UNIQUE_CONSTRAINT);
    }

    @Test
    @DisplayName("on a storage that is not POSTGIS answers 400")
    void nonPostgisStorage_answers400() {
      DataSink frost = portalData.dataSink(dataSet);
      String path = "/datasets/" + dataSet.getId() + "/datasinks/" + frost.getId() + "/tables";

      ResponseEntity<JsonNode> response =
          exchange(HttpMethod.POST, path, Map.of("name", "roads", "element", element("Road")));

      assertProblem(response, HttpStatus.BAD_REQUEST, INVALID_INPUT);
      assertThat(dataSinkTableRepository.findByDataSinkId(frost.getId())).isEmpty();
    }

    @Test
    @DisplayName("an element of an unknown Data structure answers 400")
    void unknownElement_answers400() {
      String unknown =
          "urn:core:platform:civitas:datastructure:common:" + UUID.randomUUID() + ":1.0.0";

      ResponseEntity<JsonNode> response = addTable("roads", unknown);

      assertProblem(response, HttpStatus.BAD_REQUEST, INVALID_INPUT);
      assertThat(dataSinkTableRepository.findByDataSinkId(storageId)).isEmpty();
    }
  }

  @Nested
  @DisplayName("Update")
  class Update {

    @Test
    @DisplayName("renames an unprovisioned table in row and definition")
    void renamesUnprovisionedTable() {
      String road = element("Road");
      UUID tableId = addedTable("roads", road);

      ResponseEntity<JsonNode> response =
          exchange(HttpMethod.PUT, tablePath(tableId), Map.of("name", "streets", "element", road));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().get("name").asString()).isEqualTo("streets");
      assertThat(row(tableId).getName()).isEqualTo("streets");
      assertThat(definedTables()).containsExactly(Map.entry("streets", road));
    }

    @Test
    @DisplayName("a change of a provisioned table answers 409 and changes nothing")
    void changeOfProvisionedTable_answers409() {
      String road = element("Road");
      UUID tableId = addedTable("roads", road);
      markProvisioned(tableId);

      ResponseEntity<JsonNode> rename =
          exchange(HttpMethod.PUT, tablePath(tableId), Map.of("name", "streets", "element", road));
      ResponseEntity<JsonNode> newVersion =
          exchange(
              HttpMethod.PUT,
              tablePath(tableId),
              Map.of("name", "roads", "element", element("Street")));

      assertProblem(rename, HttpStatus.CONFLICT, RESOURCE_IN_USE);
      assertProblem(newVersion, HttpStatus.CONFLICT, RESOURCE_IN_USE);
      assertThat(row(tableId).getName()).isEqualTo("roads");
      assertThat(definedTables()).containsExactly(Map.entry("roads", road));
    }

    @Test
    @DisplayName("a rename of a table a sink node selects answers 409")
    void renameOfSelectedTable_answers409() {
      String road = element("Road");
      UUID tableId = addedTable("roads", road);
      pipelineSelecting("roads");

      ResponseEntity<JsonNode> response =
          exchange(HttpMethod.PUT, tablePath(tableId), Map.of("name", "streets", "element", road));

      assertProblem(response, HttpStatus.CONFLICT, RESOURCE_IN_USE);
      assertThat(row(tableId).getName()).isEqualTo("roads");
    }
  }

  @Nested
  @DisplayName("Delete")
  class Delete {

    @Test
    @DisplayName("of a table a sink node selects answers 409 and keeps it")
    void selectedTable_answers409() {
      String road = element("Road");
      UUID tableId = addedTable("roads", road);
      Pipeline pipeline = pipelineSelecting("roads");

      ResponseEntity<JsonNode> response = exchange(HttpMethod.DELETE, tablePath(tableId), null);

      assertProblem(response, HttpStatus.CONFLICT, RESOURCE_IN_USE);
      assertThat(response.getBody().get("detail").asString())
          .doesNotContain(pipeline.getId().toString());
      assertThat(row(tableId).getState()).isEqualTo(DataSinkState.ACTIVE);
      assertThat(definedTables()).containsExactly(Map.entry("roads", road));
    }

    @Test
    @DisplayName("of an unprovisioned table removes it with its Layers")
    void unprovisionedTable_isGone() {
      String road = element("Road");
      UUID roadsId = addedTable("roads", road);
      String bridge = element("Bridge");
      addedTable("bridges", bridge);
      UUID layerId =
          portalData
              .layer(dataSet, row(roadsId), portalData.namedApi(dataSet, ApiStandard.OWS))
              .getId();

      ResponseEntity<JsonNode> response = exchange(HttpMethod.DELETE, tablePath(roadsId), null);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
      assertThat(dataSinkTableRepository.existsById(roadsId)).isFalse();
      assertThat(layerRepository.existsById(layerId)).isFalse();
      assertThat(definedTables()).containsExactly(Map.entry("bridges", bridge));
      assertThat(exchange(HttpMethod.GET, tablePath(roadsId), null).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("of a provisioned table schedules it for deletion")
    void provisionedTable_isScheduledForDeletion() {
      UUID tableId = addedTable("roads", element("Road"));
      markProvisioned(tableId);

      ResponseEntity<JsonNode> response = exchange(HttpMethod.DELETE, tablePath(tableId), null);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
      assertThat(row(tableId).getState()).isEqualTo(DataSinkState.PENDING_UNPROVISION);
      assertThat(definedTables()).isEmpty();
      JsonNode read = exchange(HttpMethod.GET, tablePath(tableId), null).getBody();
      assertThat(read.get("status").asString()).isEqualTo("SCHEDULED_FOR_DELETION");
      assertProblem(
          exchange(HttpMethod.DELETE, tablePath(tableId), null),
          HttpStatus.CONFLICT,
          RESOURCE_IN_USE);
    }
  }

  @Nested
  @DisplayName("Ownership")
  class Ownership {

    @Test
    @DisplayName("a table of another dataset answers 404 and stays")
    void tableOfAnotherDataSet_answers404() {
      DataSet other = portalData.dataSet();
      DataSink otherStorage =
          portalData.dataSink(other, null, s -> s.setDataSinkType(DataSinkType.POSTGIS));
      DataSinkTable foreign = portalData.table(otherStorage, "roads", element("Road"));

      assertThat(exchange(HttpMethod.GET, tablePath(foreign.getId()), null).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(exchange(HttpMethod.DELETE, tablePath(foreign.getId()), null).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      String foreignStoragePath =
          "/datasets/" + dataSet.getId() + "/datasinks/" + otherStorage.getId() + "/tables";
      assertThat(exchange(HttpMethod.GET, foreignStoragePath, null).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(row(foreign.getId()).getState()).isEqualTo(DataSinkState.ACTIVE);
    }

    @Test
    @DisplayName("A table read, changed or deleted through a FROST storage answers 404")
    void tableThroughAnotherStorageOfTheDataSet_answers404() {
      UUID tableId = addedTable("roads", element("Road"));
      DataSink frost =
          portalData.dataSink(dataSet, null, s -> s.setDataSinkType(DataSinkType.FROST));
      String path =
          "/datasets/" + dataSet.getId() + "/datasinks/" + frost.getId() + "/tables/" + tableId;
      Map<String, String> rename = Map.of("name", "streets", "element", element("Road"));

      assertThat(exchange(HttpMethod.GET, path, null).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(exchange(HttpMethod.PUT, path, rename).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(exchange(HttpMethod.DELETE, path, null).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(row(tableId).getName()).isEqualTo("roads");
    }
  }
}
