package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.repository.DataSinkRepository;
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

@DisplayName("Entity types of an NGSI-LD Data storage")
class DataSinkEntityTypeControllerIntegrationTest extends BaseKeycloakIntegrationTest {

  private static final String UNIQUE_CONSTRAINT = "urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION";
  private static final String INVALID_INPUT = "urn:civitas:error:INVALID_INPUT";

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataSinkRepository dataSinkRepository;
  @Autowired private DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
  @Autowired private ModelRegistryGateway modelRegistryGateway;

  private DataSet dataSet;
  private UUID storageId;

  /** NGSI-LD is off in the test configuration, so the storage is created without the API. */
  @BeforeEach
  void draftDataSetWithNgsiLdStorage() {
    dataSet = portalData.dataSet();
    storageId = ngsiLdStorage(dataSet).getId();
  }

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  private DataSink ngsiLdStorage(DataSet owner) {
    return portalData.attachSinkConfiguration(
        portalData.dataSink(owner, null, s -> s.setDataSinkType(DataSinkType.NGSI_LD)), Map.of());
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

  private String entityTypesPath(UUID sinkId) {
    return "/datasets/" + dataSet.getId() + "/datasinks/" + sinkId + "/entity-types";
  }

  private String entityTypesPath() {
    return entityTypesPath(storageId);
  }

  private String element(String title) {
    return portalData
        .attachModel(
            portalData.dataStructureVersion(portalData.dataStructure()),
            portalData.dataStructureVersionModel(title))
        .getModelUrn();
  }

  private ResponseEntity<JsonNode> addEntityType(String entityType, String element) {
    return exchange(
        HttpMethod.POST, entityTypesPath(), Map.of("entityType", entityType, "element", element));
  }

  private UUID addedEntityType(String entityType, String element) {
    ResponseEntity<JsonNode> response = addEntityType(entityType, element);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    return UUID.fromString(response.getBody().get("id").asString());
  }

  /** The entity types the storage definition in Model Forge names, as {@code type -> element}. */
  private Map<String, String> definedEntityTypes() {
    String urn = dataSinkRepository.findById(storageId).orElseThrow().getConfigurationUrn();
    Object entityTypes =
        modelRegistryGateway
            .fetchPayload(urn)
            .map(ModelRegistryGateway.RegistryDocument::content)
            .map(content -> content.get("entityTypes"))
            .orElse(List.of());
    Map<String, String> byType = new TreeMap<>();
    ((List<?>) entityTypes)
        .forEach(entry -> {
          Map<?, ?> type = (Map<?, ?>) entry;
          byType.put((String) type.get("entityType"), (String) type.get("element"));
        });
    return byType;
  }

  private List<String> storedEntityTypes() {
    return storedEntityTypes(storageId);
  }

  /** The entity type rows of the storage, sorted by name. */
  private List<String> storedEntityTypes(UUID sinkId) {
    return dataSinkEntityTypeRepository.findAll().stream()
        .filter(type -> type.getDataSink().getId().equals(sinkId))
        .map(DataSinkEntityType::getEntityType)
        .sorted()
        .toList();
  }

  private static void assertProblem(
      ResponseEntity<JsonNode> response, HttpStatus status, String type) {
    assertThat(response.getStatusCode()).isEqualTo(status);
    assertThat(response.getBody().get("type").asString()).isEqualTo(type);
  }

  @Nested
  @DisplayName("Create")
  class Create {

    @Test
    @DisplayName("adds an entity type with its Data structure version to row and definition")
    void addsEntityType() {
      String weather = element("WeatherObserved");

      ResponseEntity<JsonNode> response = addEntityType("WeatherObserved", weather);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      JsonNode body = response.getBody();
      UUID typeId = UUID.fromString(body.get("id").asString());
      assertThat(response.getHeaders().getLocation()).isNotNull();
      assertThat(response.getHeaders().getLocation().toString()).contains(typeId.toString());
      assertThat(body.get("entityType").asString()).isEqualTo("WeatherObserved");
      assertThat(body.get("element").asString()).isEqualTo(weather);
      assertThat(body.get("dataSinkId").asString()).isEqualTo(storageId.toString());
      assertThat(body.get("status").asString()).isEqualTo("CONFIGURED");
      assertThat(body.get("dataStructureVersion").isNull()).isFalse();
      assertThat(storedEntityTypes()).containsExactly("WeatherObserved");
      assertThat(definedEntityTypes()).containsExactly(Map.entry("WeatherObserved", weather));
    }

    @Test
    @DisplayName("an entity type the storage has answers 409 and changes nothing")
    void existingEntityType_answers409() {
      String weather = element("WeatherObserved");
      addedEntityType("WeatherObserved", weather);

      ResponseEntity<JsonNode> response =
          addEntityType("WeatherObserved", element("WeatherForecast"));

      assertProblem(response, HttpStatus.CONFLICT, UNIQUE_CONSTRAINT);
      assertThat(storedEntityTypes()).containsExactly("WeatherObserved");
      assertThat(definedEntityTypes()).containsExactly(Map.entry("WeatherObserved", weather));
    }

    @Test
    @DisplayName("on a storage that is not NGSI_LD answers 400")
    void frostStorage_answers400() {
      DataSink frost = portalData.dataSink(dataSet);

      ResponseEntity<JsonNode> response =
          exchange(
              HttpMethod.POST,
              entityTypesPath(frost.getId()),
              Map.of("entityType", "WeatherObserved", "element", element("WeatherObserved")));

      assertProblem(response, HttpStatus.BAD_REQUEST, INVALID_INPUT);
      assertThat(storedEntityTypes(frost.getId())).isEmpty();
    }

    @Test
    @DisplayName("a name that is no valid entity type answers 400")
    void invalidName_answers400() {
      String weather = element("WeatherObserved");

      ResponseEntity<JsonNode> pattern = addEntityType("weather-observed", weather);
      ResponseEntity<JsonNode> coreTerm = addEntityType("Property", weather);

      assertProblem(pattern, HttpStatus.BAD_REQUEST, INVALID_INPUT);
      assertProblem(coreTerm, HttpStatus.BAD_REQUEST, INVALID_INPUT);
      assertThat(storedEntityTypes()).isEmpty();
      assertThat(definedEntityTypes()).isEmpty();
    }
  }

  @Nested
  @DisplayName("Read")
  class Read {

    @Test
    @DisplayName("lists the entity types of the storage by name")
    void listsEntityTypesByName() {
      addedEntityType("WeatherObserved", element("WeatherObserved"));
      addedEntityType("ParkingSpot", element("ParkingSpot"));

      ResponseEntity<JsonNode> response = exchange(HttpMethod.GET, entityTypesPath(), null);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(
              StreamSupport.stream(response.getBody().spliterator(), false)
                  .map(type -> type.get("entityType").asString()))
          .containsExactly("ParkingSpot", "WeatherObserved");
    }

    @Test
    @DisplayName("lists no entity types of a storage without one")
    void listsNothingWithoutEntityTypes() {
      ResponseEntity<JsonNode> response = exchange(HttpMethod.GET, entityTypesPath(), null);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isEmpty();
    }

    @Test
    @DisplayName("gets an entity type with its Data structure version")
    void getsEntityType() {
      String parking = element("ParkingSpot");
      UUID typeId = addedEntityType("ParkingSpot", parking);

      ResponseEntity<JsonNode> response =
          exchange(HttpMethod.GET, entityTypesPath() + "/" + typeId, null);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().get("id").asString()).isEqualTo(typeId.toString());
      assertThat(response.getBody().get("entityType").asString()).isEqualTo("ParkingSpot");
      assertThat(response.getBody().get("element").asString()).isEqualTo(parking);
    }
  }

  @Nested
  @DisplayName("Ownership")
  class Ownership {

    @Test
    @DisplayName("a storage of another dataset answers 404 and stays unchanged")
    void storageOfAnotherDataSet_answers404() {
      DataSink otherStorage = ngsiLdStorage(portalData.dataSet());
      DataSinkEntityType foreign =
          portalData.entityType(otherStorage, "ParkingSpot", element("ParkingSpot"));

      assertThat(
              exchange(HttpMethod.GET, entityTypesPath(otherStorage.getId()), null).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(
              exchange(
                      HttpMethod.GET,
                      entityTypesPath(otherStorage.getId()) + "/" + foreign.getId(),
                      null)
                  .getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(
              exchange(
                      HttpMethod.POST,
                      entityTypesPath(otherStorage.getId()),
                      Map.of("entityType", "WeatherObserved", "element", element("Weather")))
                  .getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(
              exchange(HttpMethod.GET, entityTypesPath() + "/" + foreign.getId(), null)
                  .getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(storedEntityTypes(otherStorage.getId())).containsExactly("ParkingSpot");
    }
  }
}
