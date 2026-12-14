package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.security.AllowedScopesFilter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

@DisplayName("Configuration of a Data storage: tables and entity types")
class DataSinkConfigurationIntegrationTest extends BaseKeycloakIntegrationTest {

  private static final String UNIQUE_CONSTRAINT = "urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION";
  private static final String RESOURCE_IN_USE = "urn:civitas:error:RESOURCE_IN_USE";
  private static final String INVALID_INPUT = "urn:civitas:error:INVALID_INPUT";

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataSinkRepository dataSinkRepository;
  @Autowired private DataSinkTableRepository dataSinkTableRepository;
  @Autowired private DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
  @Autowired private LayerRepository layerRepository;
  @Autowired private ModelRegistryGateway modelRegistryGateway;

  private DataSet dataSet;

  @BeforeEach
  void draftDataSet() {
    dataSet = portalData.dataSet();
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

  private static Map<String, Object> storageBody(String type, Object configuration) {
    return Map.of("name", "Speicher", "dataSinkType", type, "configuration", configuration);
  }

  private String storagesPath() {
    return "/datasets/" + dataSet.getId() + "/datasinks";
  }

  private String element(String title) {
    return portalData
        .attachModel(
            portalData.dataStructureVersion(portalData.dataStructure()),
            portalData.dataStructureVersionModel(title))
        .getModelUrn();
  }

  private static Map<String, Object> table(UUID id, String name, String element) {
    Map<String, Object> table = new LinkedHashMap<>();
    if (id != null) {
      table.put("id", id.toString());
    }
    table.put("name", name);
    table.put("element", element);
    return table;
  }

  private static Map<String, Object> entityType(UUID id, String entityType, String element) {
    Map<String, Object> type = new LinkedHashMap<>();
    if (id != null) {
      type.put("id", id.toString());
    }
    type.put("entityType", entityType);
    type.put("element", element);
    return type;
  }

  private ResponseEntity<JsonNode> createPostgis(List<Map<String, Object>> tables) {
    return exchange(
        HttpMethod.POST, storagesPath(), storageBody("POSTGIS", Map.of("tables", tables)));
  }

  private UUID createdPostgis(List<Map<String, Object>> tables) {
    ResponseEntity<JsonNode> created = createPostgis(tables);
    assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
    return UUID.fromString(created.getBody().get("id").asString());
  }

  private ResponseEntity<JsonNode> replace(UUID storageId, String type, String list, Object parts) {
    return exchange(
        HttpMethod.PUT, storagesPath() + "/" + storageId, storageBody(type, Map.of(list, parts)));
  }

  private ResponseEntity<JsonNode> replaceTables(UUID storageId, List<Map<String, Object>> tables) {
    return replace(storageId, "POSTGIS", "tables", tables);
  }

  /** Removes every table, accepting that provisioned ones lose their data. */
  private ResponseEntity<JsonNode> removeAllTablesConfirmed(UUID storageId) {
    return exchange(
        HttpMethod.PUT,
        storagesPath() + "/" + storageId + "?confirmDataLoss=true",
        storageBody("POSTGIS", Map.of("tables", List.of())));
  }

  private UUID tableId(UUID storageId, String name) {
    return dataSinkTableRepository.findByDataSinkId(storageId).stream()
        .filter(table -> table.getName().equals(name))
        .map(DataSinkTable::getId)
        .findFirst()
        .orElseThrow();
  }

  private DataSinkTable row(UUID tableId) {
    return dataSinkTableRepository.findById(tableId).orElseThrow();
  }

  private void markProvisioned(UUID tableId) {
    DataSinkTable table = row(tableId);
    table.setProvisioned(true);
    dataSinkTableRepository.save(table);
  }

  /** The parts the storage definition in Model Forge lists, each as {@code id -> name}. */
  private Map<String, String> definedParts(UUID storageId, String list, String nameKey) {
    String urn = dataSinkRepository.findById(storageId).orElseThrow().getConfigurationUrn();
    Object parts =
        modelRegistryGateway
            .fetchPayload(urn)
            .map(ModelRegistryGateway.RegistryDocument::content)
            .map(content -> content.get(list))
            .orElse(List.of());
    Map<String, String> byId = new LinkedHashMap<>();
    ((List<?>) parts)
        .forEach(entry -> {
          Map<?, ?> part = (Map<?, ?>) entry;
          byId.put((String) part.get("id"), (String) part.get(nameKey));
        });
    return byId;
  }

  private static void assertProblem(
      ResponseEntity<JsonNode> response, HttpStatus status, String type) {
    assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(status);
    assertThat(response.getBody().get("type").asString()).isEqualTo(type);
  }

  /** Saves a Pipeline through the API with one sink node that selects the table. */
  private void pipelineSelecting(UUID storageId, UUID tableId) {
    var pipeline = portalData.pipeline(dataSet);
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
                    "tableId",
                    tableId.toString())),
            "edges",
            List.of());
    ResponseEntity<JsonNode> saved =
        exchange(
            HttpMethod.PUT,
            "/datasets/" + dataSet.getId() + "/pipelines/" + pipeline.getId(),
            Map.of("name", pipeline.getName(), "dataSinkIds", List.of(storageId), "model", model));
    assertThat(saved.getStatusCode()).as("%s", saved.getBody()).isEqualTo(HttpStatus.OK);
  }

  @Nested
  @DisplayName("Tables")
  class Tables {

    @Test
    @DisplayName("a create with tables gives each a row and names its id in the definition")
    void createsTheTables() {
      String road = element("Road");

      ResponseEntity<JsonNode> created =
          createPostgis(List.of(table(null, "roads", road), table(null, "bridges", road)));

      assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      UUID storageId = UUID.fromString(created.getBody().get("id").asString());
      JsonNode tables = created.getBody().get("configuration").get("tables");
      assertThat(tables)
          .extracting(table -> table.get("name").asString())
          .containsExactly("bridges", "roads");
      assertThat(tables.get(1).get("element").asString()).isEqualTo(road);
      assertThat(tables.get(1).get("status").asString()).isEqualTo("CONFIGURED");
      assertThat(definedParts(storageId, "tables", "name"))
          .containsExactly(
              Map.entry(tableId(storageId, "roads").toString(), "roads"),
              Map.entry(tableId(storageId, "bridges").toString(), "bridges"));
    }

    @Test
    @DisplayName("a replace renames an unprovisioned table and keeps its id")
    void renamesATable() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      UUID roads = tableId(storageId, "roads");
      var layer =
          portalData.layer(dataSet, row(roads), portalData.namedApi(dataSet, ApiStandard.OWS));

      ResponseEntity<JsonNode> replaced =
          replaceTables(storageId, List.of(table(roads, "streets", road)));

      assertThat(replaced.getStatusCode()).as("%s", replaced.getBody()).isEqualTo(HttpStatus.OK);
      assertThat(row(roads).getName()).isEqualTo("streets");
      assertThat(definedParts(storageId, "tables", "name"))
          .containsExactly(Map.entry(roads.toString(), "streets"));
      assertThat(layerRepository.findById(layer.getId()).orElseThrow().getTable().getId())
          .isEqualTo(roads);
    }

    @Test
    @DisplayName("one replace can remove a table and add a new one with its name")
    void replacesARemovedTableByANewOneOfTheSameName() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "parks", road)));
      UUID parks = tableId(storageId, "parks");

      ResponseEntity<JsonNode> replaced =
          replaceTables(storageId, List.of(table(null, "parks", road)));

      assertThat(replaced.getStatusCode()).as("%s", replaced.getBody()).isEqualTo(HttpStatus.OK);
      assertThat(dataSinkTableRepository.findById(parks)).isEmpty();
      assertThat(tableId(storageId, "parks")).isNotEqualTo(parks);
    }

    @Test
    @DisplayName("one replace can add a table with the old name of a renamed one, in any order")
    void addsATableWithTheOldNameOfARenamedOne() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      UUID roads = tableId(storageId, "roads");

      ResponseEntity<JsonNode> replaced =
          replaceTables(
              storageId, List.of(table(null, "roads", road), table(roads, "streets", road)));

      assertThat(replaced.getStatusCode()).as("%s", replaced.getBody()).isEqualTo(HttpStatus.OK);
      assertThat(row(roads).getName()).isEqualTo("streets");
      assertThat(tableId(storageId, "roads")).isNotEqualTo(roads);
    }

    @Test
    @DisplayName("a change of a provisioned table answers 409 and changes nothing")
    void rejectsAChangeOfAProvisionedTable() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      UUID roads = tableId(storageId, "roads");
      markProvisioned(roads);

      ResponseEntity<JsonNode> renamed =
          replaceTables(storageId, List.of(table(roads, "streets", road)));
      ResponseEntity<JsonNode> changed =
          replaceTables(storageId, List.of(table(roads, "roads", element("Street"))));

      assertProblem(renamed, HttpStatus.CONFLICT, RESOURCE_IN_USE);
      assertProblem(changed, HttpStatus.CONFLICT, RESOURCE_IN_USE);
      assertThat(row(roads).getName()).isEqualTo("roads");
      assertThat(definedParts(storageId, "tables", "name"))
          .containsExactly(Map.entry(roads.toString(), "roads"));
    }

    @Test
    @DisplayName("two tables with one name, ignoring case, answer 400")
    void rejectsTwoTablesWithOneName() {
      String road = element("Road");

      ResponseEntity<JsonNode> created =
          createPostgis(List.of(table(null, "roads", road), table(null, "ROADS", road)));

      assertProblem(created, HttpStatus.BAD_REQUEST, INVALID_INPUT);
      assertThat(dataSinkRepository.findByDataSetId(dataSet.getId())).isEmpty();
    }

    @Test
    @DisplayName("the name of a table scheduled for deletion answers 409")
    void rejectsTheNameOfAPendingTable() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      UUID roads = tableId(storageId, "roads");
      markProvisioned(roads);
      assertThat(removeAllTablesConfirmed(storageId).getStatusCode()).isEqualTo(HttpStatus.OK);

      ResponseEntity<JsonNode> again =
          replaceTables(storageId, List.of(table(null, "Roads", road)));

      assertProblem(again, HttpStatus.CONFLICT, UNIQUE_CONSTRAINT);
    }

    @Test
    @DisplayName("an element of an unknown Data structure answers 400")
    void rejectsAnUnknownElement() {
      ResponseEntity<JsonNode> created =
          createPostgis(
              List.of(
                  table(
                      null,
                      "roads",
                      "urn:core:platform:civitas:element:common:" + UUID.randomUUID() + ":1.0.0")));

      assertProblem(created, HttpStatus.BAD_REQUEST, INVALID_INPUT);
    }

    @Test
    @DisplayName("a null list or a null entry answers 400")
    void rejectsNullListsAndEntries() {
      Map<String, Object> nullList = new LinkedHashMap<>();
      nullList.put("tables", null);
      List<Object> nullEntry = new ArrayList<>();
      nullEntry.add(null);

      ResponseEntity<JsonNode> withNullList =
          exchange(HttpMethod.POST, storagesPath(), storageBody("POSTGIS", nullList));
      ResponseEntity<JsonNode> withNullEntry =
          exchange(
              HttpMethod.POST, storagesPath(), storageBody("POSTGIS", Map.of("tables", nullEntry)));

      assertThat(withNullList.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(withNullEntry.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(dataSinkRepository.findByDataSetId(dataSet.getId())).isEmpty();
    }

    @Test
    @DisplayName("tables on a storage that is not POSTGIS answer 400")
    void rejectsTablesOnAFrostStorage() {
      ResponseEntity<JsonNode> created =
          exchange(
              HttpMethod.POST,
              storagesPath(),
              storageBody(
                  "FROST", Map.of("tables", List.of(table(null, "roads", element("Road"))))));

      assertProblem(created, HttpStatus.BAD_REQUEST, INVALID_INPUT);
    }

    @Test
    @DisplayName("removing a table a sink node selects answers 409 and keeps it")
    void rejectsTheRemovalOfASelectedTable() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      UUID roads = tableId(storageId, "roads");
      pipelineSelecting(storageId, roads);

      ResponseEntity<JsonNode> removed = replaceTables(storageId, List.of());

      assertProblem(removed, HttpStatus.CONFLICT, RESOURCE_IN_USE);
      assertThat(row(roads).getState()).isEqualTo(DataSinkState.ACTIVE);
    }

    @Test
    @DisplayName("renaming a table a sink node selects keeps the node on the table")
    void renamesASelectedTable() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      UUID roads = tableId(storageId, "roads");
      pipelineSelecting(storageId, roads);

      ResponseEntity<JsonNode> renamed =
          replaceTables(storageId, List.of(table(roads, "streets", road)));

      assertThat(renamed.getStatusCode()).as("%s", renamed.getBody()).isEqualTo(HttpStatus.OK);
      assertThat(row(roads).getName()).isEqualTo("streets");
    }

    @Test
    @DisplayName("removing an unprovisioned table deletes it with its Layers")
    void removesAnUnprovisionedTable() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      UUID roads = tableId(storageId, "roads");
      var api = portalData.namedApi(dataSet, ApiStandard.OWS);
      var layer = portalData.layer(dataSet, row(roads), api);

      ResponseEntity<JsonNode> removed = replaceTables(storageId, List.of());

      assertThat(removed.getStatusCode()).as("%s", removed.getBody()).isEqualTo(HttpStatus.OK);
      assertThat(dataSinkTableRepository.findById(roads)).isEmpty();
      assertThat(layerRepository.findById(layer.getId())).isEmpty();
      assertThat(definedParts(storageId, "tables", "name")).isEmpty();
    }

    @Test
    @DisplayName(
        "removing a provisioned table schedules it for deletion and keeps its version in use")
    void schedulesAProvisionedTable() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      UUID roads = tableId(storageId, "roads");
      markProvisioned(roads);
      var layer =
          portalData.layer(dataSet, row(roads), portalData.namedApi(dataSet, ApiStandard.OWS));

      ResponseEntity<JsonNode> removed = removeAllTablesConfirmed(storageId);

      assertThat(removed.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(row(roads).getState()).isEqualTo(DataSinkState.PENDING_UNPROVISION);
      assertThat(layerRepository.findById(layer.getId())).isEmpty();
      assertThat(
              removed.getBody().get("configuration").get("tables").get(0).get("status").asString())
          .isEqualTo("SCHEDULED_FOR_DELETION");
      assertThat(
              removed.getBody().get("configuration").get("tables").get(0).get("element").asString())
          .isEqualTo(road);
      assertThat(definedParts(storageId, "tables", "name"))
          .containsEntry(roads.toString(), "roads");
    }

    @Test
    @DisplayName("a storage of another dataset answers 404 and stays unchanged")
    void rejectsAStorageOfAnotherDataset() {
      String road = element("Road");
      UUID storageId = createdPostgis(List.of(table(null, "roads", road)));
      DataSet other = portalData.dataSet();

      ResponseEntity<JsonNode> replaced =
          exchange(
              HttpMethod.PUT,
              "/datasets/" + other.getId() + "/datasinks/" + storageId,
              storageBody("POSTGIS", Map.of("tables", List.of())));

      assertThat(replaced.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(row(tableId(storageId, "roads")).getState()).isEqualTo(DataSinkState.ACTIVE);
    }
  }

  @Nested
  @DisplayName("Entity types")
  class EntityTypes {

    /** NGSI-LD is off in the test configuration, so the test creates the storage directly. */
    private UUID ngsiLdStorage() {
      DataSink sink =
          portalData.attachSinkConfiguration(
              portalData.dataSink(dataSet, null, s -> s.setDataSinkType(DataSinkType.NGSI_LD)),
              Map.of());
      return sink.getId();
    }

    private List<String> storedEntityTypes(UUID storageId) {
      return dataSinkEntityTypeRepository.findAll().stream()
          .filter(type -> type.getDataSink().getId().equals(storageId))
          .map(DataSinkEntityType::getEntityType)
          .sorted()
          .toList();
    }

    private UUID entityTypeId(UUID storageId, String name) {
      return dataSinkEntityTypeRepository.findAll().stream()
          .filter(type -> type.getDataSink().getId().equals(storageId))
          .filter(type -> type.getEntityType().equals(name))
          .map(DataSinkEntityType::getId)
          .findFirst()
          .orElseThrow();
    }

    @Test
    @DisplayName("a replace adds an entity type to row and definition")
    void addsAnEntityType() {
      UUID storageId = ngsiLdStorage();
      String weather = element("WeatherObserved");

      ResponseEntity<JsonNode> replaced =
          replace(
              storageId,
              "NGSI_LD",
              "entityTypes",
              List.of(entityType(null, "WeatherObserved", weather)));

      assertThat(replaced.getStatusCode()).as("%s", replaced.getBody()).isEqualTo(HttpStatus.OK);
      assertThat(storedEntityTypes(storageId)).containsExactly("WeatherObserved");
      assertThat(definedParts(storageId, "entityTypes", "entityType"))
          .containsExactly(
              Map.entry(entityTypeId(storageId, "WeatherObserved").toString(), "WeatherObserved"));
      JsonNode output = replaced.getBody().get("configuration").get("entityTypes").get(0);
      assertThat(output.get("element").asString()).isEqualTo(weather);
    }

    @Test
    @DisplayName("an entity type the storage has answers 409 and changes nothing")
    void rejectsADuplicate() {
      UUID storageId = ngsiLdStorage();
      String weather = element("WeatherObserved");
      replace(
          storageId,
          "NGSI_LD",
          "entityTypes",
          List.of(entityType(null, "WeatherObserved", weather)));
      UUID id = entityTypeId(storageId, "WeatherObserved");

      List<Map<String, Object>> parts = new ArrayList<>();
      parts.add(entityType(id, "WeatherObserved", weather));
      parts.add(entityType(null, "WeatherObserved", weather));
      ResponseEntity<JsonNode> again = replace(storageId, "NGSI_LD", "entityTypes", parts);

      assertProblem(again, HttpStatus.CONFLICT, UNIQUE_CONSTRAINT);
      assertThat(storedEntityTypes(storageId)).containsExactly("WeatherObserved");
    }

    @Test
    @DisplayName("removing or changing an entity type answers 400, not supported")
    void rejectsARemovalOrChange() {
      UUID storageId = ngsiLdStorage();
      String weather = element("WeatherObserved");
      replace(
          storageId,
          "NGSI_LD",
          "entityTypes",
          List.of(entityType(null, "WeatherObserved", weather)));
      UUID id = entityTypeId(storageId, "WeatherObserved");

      assertProblem(
          replace(storageId, "NGSI_LD", "entityTypes", List.of()),
          HttpStatus.BAD_REQUEST,
          INVALID_INPUT);
      assertProblem(
          replace(storageId, "NGSI_LD", "entityTypes", List.of(entityType(id, "Weather", weather))),
          HttpStatus.BAD_REQUEST,
          INVALID_INPUT);
      assertThat(storedEntityTypes(storageId)).containsExactly("WeatherObserved");
    }

    @Test
    @DisplayName("a name that is no valid entity type answers 400")
    void rejectsAnInvalidName() {
      UUID storageId = ngsiLdStorage();

      ResponseEntity<JsonNode> replaced =
          replace(
              storageId,
              "NGSI_LD",
              "entityTypes",
              List.of(entityType(null, "Weather-Observed", element("WeatherObserved"))));

      assertProblem(replaced, HttpStatus.BAD_REQUEST, INVALID_INPUT);
      assertThat(storedEntityTypes(storageId)).isEmpty();
    }
  }
}
