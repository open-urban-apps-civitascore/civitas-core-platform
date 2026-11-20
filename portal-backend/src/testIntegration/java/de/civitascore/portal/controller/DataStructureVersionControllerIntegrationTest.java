package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import de.civitascore.modelforge.urn.UrnParser;
import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.embedded.DataStructureVersionSource;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionMetaInputDTO;
import de.civitascore.portal.model.output.DataStructureOutputDTO;
import de.civitascore.portal.model.output.DataStructureVersionOutputDTO;
import de.civitascore.portal.model.output.summary.DataStructureSummaryDTO;
import de.civitascore.portal.model.output.summary.DataStructureVersionUsageSummaryDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSourceRepository;
import de.civitascore.portal.repository.DataStructureRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.security.AllowedScopesFilter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

@DisplayName("DataStructureVersion Controller Integration Tests")
class DataStructureVersionControllerIntegrationTest extends BaseKeycloakIntegrationTest {

  @Autowired protected PortalTestDataFactory portalData;

  @Autowired private DataStructureRepository dataStructureRepository;

  @Autowired private ModelRegistryGateway modelRegistryGateway;

  @Autowired private DataStructureVersionRepository dataStructureVersionRepository;

  @Autowired private DataSetRepository dataSetRepository;

  @Autowired private DataSourceRepository dataSourceRepository;
  @Autowired private javax.sql.DataSource dataSource;

  @Autowired private JdbcClient jdbcClient;

  private UUID dataStructureId;
  private UUID versionId1;
  private UUID versionId2;

  @BeforeEach
  void initTestData() {
    // Create parent data structure
    DataStructure dataStructure =
        portalData.dataStructure(
            b -> b.name("Test Data Structure").description("Data structure for version testing"));
    dataStructureId = dataStructure.getId();

    // Create test versions (models/styles live in the Model Forge registry, attached after save)
    DataStructureVersion version1 =
        portalData.dataStructureVersion(
            dataStructure,
            b ->
                b.description("First version of the test data structure")
                    .dataStructureVersionStatus(DataStructureVersionStatus.DRAFT)
                    .modelName("TestModel1"));
    version1 =
        portalData.attachModel(
            version1,
            portalData.dataStructureVersionModel("Model1"),
            Map.of("color", "blue", "size", 10));
    versionId1 = version1.getId();

    DataStructureVersion version2 =
        portalData.dataStructureVersion(
            dataStructure,
            b ->
                b.description("Second version with updated fields")
                    .dataStructureVersionStatus(DataStructureVersionStatus.DRAFT)
                    .modelName("TestModel2"));
    version2 =
        portalData.attachModel(
            version2,
            portalData.dataStructureVersionModel("Model2"),
            Map.of("color", "red", "size", 20));
    versionId2 = version2.getId();
  }

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  private HttpHeaders createAuthHeaders() {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(getValidAccessToken());
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.setAccept(MediaType.parseMediaTypes("application/json"));
    return headers;
  }

  private String getEndpoint() {
    return "/datastructures/" + dataStructureId + "/versions";
  }

  protected ParameterizedTypeReference<DataStructureVersionOutputDTO> getOutputTypeReference() {
    return new ParameterizedTypeReference<>() {};
  }

  @Nested
  @DisplayName("Create DataStructureVersion Tests")
  class CreateDataStructureVersionTests {

    @Test
    @DisplayName("A version whose content already exists is refused")
    void shouldRefuseAVersionWithContentThatAlreadyExists() {
      // The registry returns the version already stored for a byte-identical write, so a second
      // version cannot be given a number of its own. Refusing says so instead of yielding a
      // version that shares another's number while claiming to be a new one.
      DataStructureVersionInputDTO first = new DataStructureVersionInputDTO();
      first.setDescription("first");
      first.setModelName("SharedShape");
      first.setModel(portalData.dataStructureVersionModel("SharedShape"));

      ResponseEntity<DataStructureVersionOutputDTO> firstResponse =
          restTemplate.exchange(
              getEndpoint(),
              HttpMethod.POST,
              new HttpEntity<>(first, createAuthHeaders()),
              getOutputTypeReference());
      assertThat(firstResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

      DataStructureVersionInputDTO second = new DataStructureVersionInputDTO();
      second.setDescription("second, same content");
      second.setModelName("SharedShape");
      second.setModel(portalData.dataStructureVersionModel("SharedShape"));

      ResponseEntity<ProblemDetail> secondResponse =
          restTemplate.exchange(
              getEndpoint(),
              HttpMethod.POST,
              new HttpEntity<>(second, createAuthHeaders()),
              new ParameterizedTypeReference<ProblemDetail>() {});

      assertThat(secondResponse.getStatusCode())
          .as("The number is already taken by the version holding this content")
          .isEqualTo(HttpStatus.CONFLICT);
      assertThat(secondResponse.getBody().getDetail())
          .startsWith("The model is unchanged from version ")
          .doesNotContain("data_structure_id");
    }

    @Test
    void create_withMalformedDataStructureId_answers400InvalidInput() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDescription("version under a malformed parent id");

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              "/datastructures/not-a-uuid/versions",
              HttpMethod.POST,
              new HttpEntity<>(input, createAuthHeaders()),
              ProblemDetail.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(response.getBody().getType()).hasToString("urn:civitas:error:INVALID_INPUT");
    }

    @Test
    @DisplayName("A UML model is stored under the data structure's id")
    void umlModelIsStoredUnderTheDataStructureId() {
      DataStructure structure = portalData.dataStructure(b -> b.name("OriginalName"));
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDescription("UML model");
      input.setModelName("Uml");
      input.setModel(
          Map.of(
              "$schema", "https://json-schema.org/draft/2020-12/schema",
              "title", "OriginalName",
              "$defs",
                  Map.of(
                      "Sensor",
                      Map.of(
                          "type", "object", "properties", Map.of("id", Map.of("type", "string")))),
              "$ref", "#/$defs/Sensor"));

      ResponseEntity<DataStructureVersionOutputDTO> created =
          restTemplate.exchange(
              "/datastructures/" + structure.getId() + "/versions",
              HttpMethod.POST,
              new HttpEntity<>(input, createAuthHeaders()),
              getOutputTypeReference());
      assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      String modelUrn = created.getBody().getModelUrn();
      assertThat(modelUrn)
          .isEqualTo(
              "urn:core:platform:civitas:datastructure:common:" + structure.getId() + ":1.0.0");
    }

    @Test
    @DisplayName("Should create data structure version successfully with valid data")
    void shouldCreateDataStructureVersionSuccessfully() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDescription("Third version with new features");
      input.setModel(portalData.dataStructureVersionModel("Model3"));
      input.setModelName("TestModel3");

      Map<String, Object> styles = new HashMap<>();
      styles.put("color", "green");
      styles.put("size", 15);
      input.setStyles(styles);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint(),
              HttpMethod.POST,
              new HttpEntity<>(input, createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode())
          .as("Should return CREATED status")
          .isEqualTo(HttpStatus.CREATED);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output.getId()).as("ID should be generated").isNotNull();
      assertThat(output.getVersion())
          .as("A new version is a new contract, so its model starts the next major line")
          .isEqualTo("3.0.0");
      assertThat(output.getDescription())
          .as("Description should match input")
          .isEqualTo("Third version with new features");
      assertThat(output.getDataStructureVersionStatus())
          .as("Status should be set to DRAFT by preProcessCreateInput hook")
          .isEqualTo(DataStructureVersionStatus.DRAFT);
      assertThat(output.getDataStructureVersionSource())
          .as("Source is set by the backend, the input does not carry it")
          .isEqualTo(DataStructureVersionSource.OWN);
      assertThat(output.getModel())
          .as("Model (JSON Schema) should be persisted and returned")
          .containsEntry("title", "Model3");
      assertThat(output.getModelName()).as("Model name should match input").isEqualTo("TestModel3");
      assertThat(output.getStyles().get("color"))
          .as("Styles color should match input")
          .isEqualTo("green");
      assertThat(output.getDataStructure().getId())
          .as("DataStructure ID should be set from path variable")
          .isEqualTo(dataStructureId);
      assertThat(output.getCreatedAt()).as("Created timestamp should be set").isNotNull();

      assertThat(response.getHeaders().getLocation())
          .as("Location header should be present")
          .isNotNull();
    }

    @Test
    @DisplayName("Should create a DRAFT version without a model")
    void shouldCreateVersionWithoutModel() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModelName("NoModelYet");

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint(),
              HttpMethod.POST,
              new HttpEntity<>(input, createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().getModel())
          .as("Model is optional in DRAFT and may be null")
          .isNull();
    }

    @Test
    @DisplayName("Should reject a model that is not a conforming JSON Schema")
    void shouldRejectNonConformingModel() {
      // portal-backend does not validate the model itself; the registry refuses it on the way in.
      // Without this, a break anywhere in that chain would persist an invalid model behind a 2xx.
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModelName("NonConforming");
      input.setModel(Map.of("type", "object", "properties", Map.of("t", Map.of("type", "nubmer"))));

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint(),
              HttpMethod.POST,
              new HttpEntity<>(input, createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(response.getBody())
          .as("the rejection names the position the author has to fix")
          .contains("/properties/t/type");
    }

    @Test
    @DisplayName("Should fail to create version without authentication")
    void shouldFailToCreateVersionWithoutAuth() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint(), HttpMethod.POST, new HttpEntity<>(input), String.class);

      assertThat(response.getStatusCode())
          .as("Should return UNAUTHORIZED status")
          .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Should set dataStructureId from path variable, not from payload")
    void shouldSetDataStructureIdFromPathVariable() {
      // Create another data structure
      DataStructure otherDataStructure = new DataStructure();
      otherDataStructure.setName("Other Data Structure");
      otherDataStructure.setDescription("Should not be used");
      otherDataStructure = dataStructureRepository.save(otherDataStructure);
      UUID otherDataStructureId = otherDataStructure.getId();

      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(portalData.dataStructureVersionModel("Model5"));
      // Try to set a different dataStructureId - should be ignored due to @JsonIgnore
      input.setDataStructureId(otherDataStructureId);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint(),
              HttpMethod.POST,
              new HttpEntity<>(input, createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);

      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output).isNotNull();
      assertThat(output.getDataStructure()).isNotNull();
      assertThat(output.getDataStructure().getId())
          .as("DataStructure ID should be from path variable, not payload")
          .isEqualTo(dataStructureId)
          .isNotEqualTo(otherDataStructureId);
    }

    // Duplicate-version conflicts no longer exist: the version string is not a client input —
    // Model Forge is the sole version authority and always assigns the next free version.
  }

  @Nested
  @DisplayName("Read DataStructureVersion Tests")
  class ReadDataStructureVersionTests {

    @Test
    @DisplayName("Should retrieve data structure version by ID successfully")
    void shouldRetrieveDataStructureVersionById() {
      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output.getId()).isEqualTo(versionId1);
      assertThat(output.getVersion()).isEqualTo("1.0.0");
      assertThat(output.getDescription()).isEqualTo("First version of the test data structure");
      assertThat(output.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
      assertThat(output.getDataStructureVersionSource()).isEqualTo(DataStructureVersionSource.OWN);
      assertThat(output.getModelName()).isEqualTo("TestModel1");
      assertThat(output.getStyles().get("color")).isEqualTo("blue");
      assertThat(output.getModel())
          .as("Persisted model (JSON Schema) should round-trip from the DB")
          .containsEntry("title", "Model1");

      DataStructureSummaryDTO dataStructureSummary = output.getDataStructure();
      assertThat(dataStructureSummary).isNotNull();
      assertThat(dataStructureSummary.getId()).isEqualTo(dataStructureId);
      assertThat(dataStructureSummary.getName()).isEqualTo("Test Data Structure");
    }

    @Test
    @DisplayName("Should return model as null when none was persisted")
    void shouldReturnNullModelWhenNoneSet() {
      DataStructureVersion versionWithoutModel = new DataStructureVersion();
      versionWithoutModel.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      versionWithoutModel.setVersion("3.0.0");
      versionWithoutModel.setDataStructure(
          dataStructureRepository.findById(dataStructureId).orElseThrow());
      versionWithoutModel = dataStructureVersionRepository.save(versionWithoutModel);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionWithoutModel.getId(),
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().getModel())
          .as("Model should be null when none was persisted")
          .isNull();
    }

    @Test
    @DisplayName("Should return 404 for non-existent version")
    void shouldReturn404ForNonExistentVersion() {
      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + UUID.randomUUID(),
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should return 405 for getAll (endpoint disabled)")
    void shouldRejectGetAll() {
      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              getEndpoint(),
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              ProblemDetail.class);

      BaseControllerIntegrationTest.assertMethodNotAllowed(response, HttpMethod.GET);
    }
  }

  @Nested
  @DisplayName("Update DataStructureVersion Tests")
  class UpdateDataStructureVersionTests {

    @Test
    @DisplayName("Should update data structure version successfully")
    void shouldUpdateDataStructureVersionSuccessfully() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDescription("Updated description with a replaced model");
      input.setModel(portalData.dataStructureVersionModel("Model1Updated"));
      input.setModelName("TestModel1-Updated");

      Map<String, Object> styles = new HashMap<>();
      styles.put("color", "purple");
      styles.put("size", 25);
      input.setStyles(styles);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PUT,
              new HttpEntity<>(input, createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output.getId()).isEqualTo(versionId1);
      assertThat(output.getVersion()).as("Saving a version keeps its name").isEqualTo("1.0.0");
      assertThat(output.getDescription()).isEqualTo("Updated description with a replaced model");
      assertThat(output.getDataStructureVersionStatus())
          .as("Status should remain DRAFT (not changed by update)")
          .isEqualTo(DataStructureVersionStatus.DRAFT);
      assertThat(output.getModel())
          .as("Model should be replaced by the update")
          .containsEntry("title", "Model1Updated");
      assertThat(output.getModelName()).isEqualTo("TestModel1-Updated");
      assertThat(output.getStyles().get("color")).isEqualTo("purple");
      assertThat(output.getStyles().get("size")).isEqualTo(25);
    }

    @Test
    @DisplayName("Should return 404 when updating non-existent version")
    void shouldReturn404WhenUpdatingNonExistent() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + UUID.randomUUID(),
              HttpMethod.PUT,
              new HttpEntity<>(input, createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should maintain dataStructureId on update")
    void shouldMaintainDataStructureIdOnUpdate() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PUT,
              new HttpEntity<>(input, createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output).isNotNull();
      assertThat(output.getDataStructure()).isNotNull();
      assertThat(output.getDataStructure().getId())
          .as("DataStructure ID should remain unchanged")
          .isEqualTo(dataStructureId);
    }

    @Test
    @DisplayName("Update without a model keeps the version's stored pin unchanged")
    void shouldKeepPinOnUpdateWithoutModel() {
      // The version string is assigned by Model Forge; an update that carries no model stores
      // nothing in the registry, so the existing pin (version + URN) must survive the update.
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDescription("Metadata-only update");

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PUT,
              new HttpEntity<>(input, createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);

      DataStructureVersion unchanged =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      assertThat(unchanged.getVersion())
          .as("Version string of versionId1 must not have changed")
          .isEqualTo("1.0.0");
      assertThat(unchanged.getModelUrn())
          .as("The registry pin must survive a model-less update")
          .isNotNull();
    }
  }

  @Nested
  @DisplayName("Patch DataStructureVersion Tests")
  class PatchDataStructureVersionTests {

    /** Catches a PATCH that stores the bundled read-back of a UML model again as a new version. */
    @Test
    @DisplayName("Patching the description of a UML model leaves its version and pin alone")
    void patchingTheDescriptionOfAUmlModelKeepsItsVersion() {
      DataStructure structure = portalData.dataStructure(b -> b.name("Uml"));
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDescription("UML model");
      input.setModelName("Uml");
      input.setModel(
          Map.of(
              "$schema", "https://json-schema.org/draft/2020-12/schema",
              "title", "Uml",
              "$defs",
                  Map.of(
                      "Sensor",
                      Map.of(
                          "type", "object", "properties", Map.of("id", Map.of("type", "string")))),
              "$ref", "#/$defs/Sensor"));
      String endpoint = "/datastructures/" + structure.getId() + "/versions";
      DataStructureVersionOutputDTO created =
          restTemplate
              .exchange(
                  endpoint,
                  HttpMethod.POST,
                  new HttpEntity<>(input, createAuthHeaders()),
                  getOutputTypeReference())
              .getBody();

      ResponseEntity<DataStructureVersionOutputDTO> patched =
          restTemplate.exchange(
              endpoint + "/" + created.getId(),
              HttpMethod.PATCH,
              new HttpEntity<>(Map.of("description", "Patched"), createAuthHeaders()),
              getOutputTypeReference());

      assertThat(patched.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(patched.getBody().getVersion()).isEqualTo(created.getVersion());
      assertThat(patched.getBody().getModelUrn()).isEqualTo(created.getModelUrn());
    }

    @Test
    @DisplayName("Should patch description without affecting the model")
    void shouldPatchDescriptionOnly() {
      Map<String, Object> patchMap =
          Collections.singletonMap("description", "Patched version description");

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PATCH,
              new HttpEntity<>(patchMap, createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode())
          .as("PATCH with only description should return OK")
          .isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isNotNull();

      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output.getDescription()).isEqualTo("Patched version description");
      assertThat(output.getVersion()).as("Version should remain unchanged").isEqualTo("1.0.0");
      assertThat(output.getModel())
          .as("Model should remain unchanged by a description-only patch")
          .containsEntry("title", "Model1");
    }

    @Test
    @DisplayName("Should patch the model")
    void shouldPatchModel() {
      Map<String, Object> patchMap =
          Collections.singletonMap("model", portalData.dataStructureVersionModel("Model1Patched"));

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PATCH,
              new HttpEntity<>(patchMap, createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode())
          .as("PATCH with model should return OK")
          .isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().getModel()).containsEntry("title", "Model1Patched");
    }

    @Test
    @DisplayName("Should return 404 when patching non-existent version")
    void shouldReturn404WhenPatchingNonExistent() {
      Map<String, Object> patchMap = Collections.singletonMap("description", "Patched description");

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + UUID.randomUUID(),
              HttpMethod.PATCH,
              new HttpEntity<>(patchMap, createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("PATCH with an unknown field answers 400 and applies no field")
    void patchWithUnknownField_answers400AndAppliesNoField() {
      Map<String, Object> patchMap = Map.of("description", "Patched", "noSuchField", "value");

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PATCH,
              new HttpEntity<>(patchMap, createAuthHeaders()),
              ProblemDetail.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(response.getBody().getType()).hasToString("urn:civitas:error:INVALID_INPUT");
      assertThat(
              restTemplate
                  .exchange(
                      getEndpoint() + "/" + versionId1,
                      HttpMethod.GET,
                      new HttpEntity<>(createAuthHeaders()),
                      getOutputTypeReference())
                  .getBody()
                  .getDescription())
          .isNotEqualTo("Patched");
    }
  }

  @Nested
  @DisplayName("Delete DataStructureVersion Tests")
  class DeleteDataStructureVersionTests {

    private ResponseEntity<String> delete(UUID id) {
      return restTemplate.exchange(
          getEndpoint() + "/" + id,
          HttpMethod.DELETE,
          new HttpEntity<>(createAuthHeaders()),
          String.class);
    }

    private ResponseEntity<DataStructureVersionOutputDTO> duplicate(UUID id) {
      return restTemplate.exchange(
          getEndpoint() + "/" + id + "/duplicate",
          HttpMethod.POST,
          new HttpEntity<>(createAuthHeaders()),
          getOutputTypeReference());
    }

    private ResponseEntity<DataStructureVersionOutputDTO> createWithModel(String title) {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModelName(title);
      input.setModel(portalData.dataStructureVersionModel(title));
      return restTemplate.exchange(
          getEndpoint(),
          HttpMethod.POST,
          new HttpEntity<>(input, createAuthHeaders()),
          getOutputTypeReference());
    }

    @Test
    @DisplayName("Should delete the version and its model, and keep the other version")
    void shouldDeleteTheVersionAndItsModel() {
      String deletedModel =
          dataStructureVersionRepository.findById(versionId2).orElseThrow().getModelUrn();
      String keptModel =
          dataStructureVersionRepository.findById(versionId1).orElseThrow().getModelUrn();

      assertThat(delete(versionId2).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

      assertThat(dataStructureVersionRepository.existsById(versionId2)).isFalse();
      assertThat(modelRegistryGateway.fetchStoredModel(deletedModel)).isEmpty();
      assertThat(modelRegistryGateway.fetchStoredModel(keptModel)).isPresent();
      assertThat(dataStructureVersionRepository.existsById(versionId1)).isTrue();
    }

    @Test
    @DisplayName("Should delete a released version and its model")
    void shouldDeleteAReleasedVersionAndItsModel() {
      String model =
          dataStructureVersionRepository.findById(versionId2).orElseThrow().getModelUrn();
      assertThat(
              restTemplate
                  .exchange(
                      getEndpoint() + "/" + versionId2 + "/release",
                      HttpMethod.POST,
                      new HttpEntity<>(createAuthHeaders()),
                      getOutputTypeReference())
                  .getStatusCode())
          .isEqualTo(HttpStatus.OK);

      assertThat(delete(versionId2).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

      assertThat(dataStructureVersionRepository.existsById(versionId2)).isFalse();
      assertThat(modelRegistryGateway.fetchStoredModel(model)).isEmpty();
    }

    @Test
    @DisplayName("A row delete that fails at commit keeps the version's model in the registry")
    void aFailingRowDeleteKeepsTheModel() {
      String model =
          dataStructureVersionRepository.findById(versionId2).orElseThrow().getModelUrn();
      jdbcClient
          .sql(
              "CREATE TABLE version_delete_blocker"
                  + " (version_id uuid REFERENCES data_structure_versions (id))")
          .update();
      try {
        jdbcClient.sql("INSERT INTO version_delete_blocker VALUES (?)").param(versionId2).update();

        ResponseEntity<String> response = delete(versionId2);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).contains("FOREIGN_KEY_VIOLATION");
      } finally {
        jdbcClient.sql("DROP TABLE version_delete_blocker").update();
      }

      assertThat(dataStructureVersionRepository.existsById(versionId2)).isTrue();
      assertThat(modelRegistryGateway.fetchStoredModel(model)).isPresent();
    }

    @Test
    @DisplayName("Should return 409 RESOURCE_IN_USE and keep the version a Data source pins")
    void shouldRefuseAVersionADataSourcePins() {
      DataSource dataSource = new DataSource();
      dataSource.setName("ds_pinning_" + UUID.randomUUID().toString().substring(0, 8));
      dataSource.setDataSourceStatus(DataSourceStatus.DRAFT);
      dataSource.setDataStructureVersion(
          dataStructureVersionRepository.findById(versionId1).orElseThrow());
      dataSourceRepository.save(dataSource);

      ResponseEntity<String> response = delete(versionId1);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(response.getBody()).contains("RESOURCE_IN_USE");
      assertThat(dataStructureVersionRepository.existsById(versionId1)).isTrue();
    }

    private DataStructureVersion versionInTheModelLineOf(UUID versionId) {
      DataStructureVersion owner = dataStructureVersionRepository.findById(versionId).orElseThrow();
      DataStructure structure = dataStructureRepository.findById(dataStructureId).orElseThrow();
      String pin =
          portalData.storeMinorModel(
              owner.getModelUrn(), portalData.dataStructureVersionModel("Sharing"));
      String version = UrnParser.versionFromUrn(pin);
      assertThat(version).startsWith("1.").isNotEqualTo(owner.getVersion());
      return portalData.dataStructureVersion(structure, b -> b.modelUrn(pin).version(version));
    }

    private boolean inUse(UUID versionId) {
      return restTemplate
          .exchange(
              getEndpoint() + "/" + versionId,
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference())
          .getBody()
          .isInUse();
    }

    @Test
    @DisplayName(
        "Two versions whose models share a major refuse their deletes and keep both models")
    void versionsSharingAModelLineRefuseTheirDeletes() {
      String ownerModel =
          dataStructureVersionRepository.findById(versionId1).orElseThrow().getModelUrn();
      DataStructureVersion sharing = versionInTheModelLineOf(versionId1);

      ResponseEntity<String> response = delete(versionId1);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(response.getBody())
          .contains("RESOURCE_IN_USE")
          .contains("only deleting the whole data structure");
      assertThat(delete(sharing.getId()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(modelRegistryGateway.fetchStoredModel(ownerModel)).isPresent();
      assertThat(modelRegistryGateway.fetchStoredModel(sharing.getModelUrn())).isPresent();
      assertThat(inUse(versionId1)).isTrue();
      assertThat(inUse(sharing.getId())).isTrue();
      assertThat(inUse(versionId2)).isFalse();

      DataStructureOutputDTO structure =
          restTemplate
              .exchange(
                  "/datastructures/" + dataStructureId,
                  HttpMethod.GET,
                  new HttpEntity<>(createAuthHeaders()),
                  DataStructureOutputDTO.class)
              .getBody();
      assertThat(structure.getDataStructureVersions())
          .extracting(
              DataStructureVersionUsageSummaryDTO::getId,
              DataStructureVersionUsageSummaryDTO::isInUse)
          .containsExactlyInAnyOrder(
              tuple(versionId1, true), tuple(sharing.getId(), true), tuple(versionId2, false));
      assertThat(structure.isInUse()).isFalse();
    }

    @Test
    @DisplayName("A data structure whose versions share a model line can be deleted")
    void aDataStructureWhoseVersionsShareAModelLineCanBeDeleted() {
      versionInTheModelLineOf(versionId1);

      ResponseEntity<String> response =
          restTemplate.exchange(
              "/datastructures/" + dataStructureId,
              HttpMethod.DELETE,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
      assertThat(dataStructureRepository.existsById(dataStructureId)).isFalse();
    }

    @Test
    @DisplayName("Deleting the last version leaves the data structure without versions or model")
    void deletingTheLastVersionLeavesTheDataStructureEmpty() {
      assertThat(delete(versionId1).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
      assertThat(delete(versionId2).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

      DataStructure structure = dataStructureRepository.findById(dataStructureId).orElseThrow();
      assertThat(dataStructureVersionRepository.findAll())
          .noneMatch(version -> version.getDataStructure().getId().equals(dataStructureId));
      assertThat(structure.getModelLogicalUrn()).isNull();

      ResponseEntity<DataStructureVersionOutputDTO> next = createWithModel("Fresh");
      assertThat(next.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      assertThat(next.getBody().getVersion()).isEqualTo("1.0.0");
    }

    @Test
    @DisplayName("After the highest version is deleted, a new version and a copy take its number")
    void aDeletedHighestVersionNumberIsGivenOutAgain() {
      DataStructureVersionOutputDTO third = duplicate(versionId1).getBody();
      assertThat(third.getVersion()).isEqualTo("3.0.0");
      assertThat(delete(third.getId()).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

      DataStructureVersionOutputDTO created = createWithModel("Fourth").getBody();
      assertThat(created.getVersion()).isEqualTo("3.0.0");
      assertThat(delete(created.getId()).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

      assertThat(duplicate(versionId1).getBody().getVersion()).isEqualTo("3.0.0");
    }

    @Test
    @DisplayName("Should return 404 for an unknown version")
    void shouldReturn404ForAnUnknownVersion() {
      assertThat(delete(UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
  }

  @Nested
  @DisplayName("Release DataStructureVersion Tests")
  class ReleaseDataStructureVersionTests {

    @Test
    @DisplayName("Should release version with a model successfully")
    void shouldReleaseVersionWithModel() {
      DataStructureVersion version =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      assertThat(version.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
      // The model lives in the registry; the shell mirrors its pin.
      assertThat(version.getModelUrn()).isNotNull();

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1 + "/release",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output.getId()).isEqualTo(versionId1);
      assertThat(output.getDataStructureVersionStatus())
          .as("Status should be AVAILABLE after releasing")
          .isEqualTo(DataStructureVersionStatus.AVAILABLE);
      assertThat(output.getVersion()).isEqualTo("1.0.0");

      DataStructureVersion reloadedVersion =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      assertThat(reloadedVersion.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.AVAILABLE);
    }

    @Test
    @DisplayName("Should fail to release version without a model")
    void shouldFailToReleaseVersionWithoutModel() {
      DataStructureVersion versionWithoutModel = new DataStructureVersion();
      versionWithoutModel.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      versionWithoutModel.setVersion("3.0.0");
      versionWithoutModel.setModelName("TestModel3");
      versionWithoutModel.setDataStructure(
          dataStructureRepository.findById(dataStructureId).orElseThrow());
      versionWithoutModel = dataStructureVersionRepository.save(versionWithoutModel);
      UUID versionWithoutModelId = versionWithoutModel.getId();

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionWithoutModelId + "/release",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);

      DataStructureVersion reloadedVersion =
          dataStructureVersionRepository.findById(versionWithoutModelId).orElseThrow();
      assertThat(reloadedVersion.getDataStructureVersionStatus())
          .as("Status should remain DRAFT")
          .isEqualTo(DataStructureVersionStatus.DRAFT);
    }

    @Test
    @DisplayName("Should fail to release already released version")
    void shouldFailToReleaseAlreadyReleasedVersion() {
      DataStructureVersion version1 =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      version1.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(version1);

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1 + "/release",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("Should return 404 when releasing non-existent version")
    void shouldReturn404WhenReleasingNonExistentVersion() {
      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + UUID.randomUUID() + "/release",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should fail to release without authentication")
    void shouldFailToReleaseWithoutAuth() {
      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1 + "/release",
              HttpMethod.POST,
              new HttpEntity<>((HttpHeaders) null),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return UNAUTHORIZED status")
          .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Should release a Data structure model whose root names its one Element")
    void shouldReleaseDataStructureModelWithRootElement() {
      DataStructureVersion version = draftWithDataStructureModel(true);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              releasePath(version),
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.AVAILABLE);
    }

    @Test
    @DisplayName("Should fail to release a Data structure model without a root Element")
    void shouldFailToReleaseDataStructureModelWithoutRootElement() {
      DataStructureVersion version = draftWithDataStructureModel(false);

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              releasePath(version),
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<ProblemDetail>() {});

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(response.getBody().getType()).hasToString("urn:civitas:error:MODEL_ROOT_MISSING");
      assertThat(
              dataStructureVersionRepository
                  .findById(version.getId())
                  .orElseThrow()
                  .getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
    }

    @Test
    @DisplayName("Should release a Data structure model whose root reaches every member")
    void shouldReleaseDataStructureModelWhoseRootReachesEveryMember() {
      DataStructureVersion version =
          draftWithDataStructureModel(
              true, List.of("Person", "Address"), Map.of("Person", "Address"));

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              releasePath(version),
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName(
        "Should fail to release a Data structure model with a member its root does not reach")
    void shouldFailToReleaseDataStructureModelWithUnreachableMember() {
      DataStructureVersion version =
          draftWithDataStructureModel(true, List.of("Person", "Orphan"), Map.of());

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              releasePath(version),
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<ProblemDetail>() {});

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(response.getBody().getType())
          .hasToString("urn:civitas:error:MODEL_MEMBER_UNREACHABLE");
      assertThat(response.getBody().getProperties())
          .containsEntry("memberNames", List.of("Orphan"));
      assertThat(
              dataStructureVersionRepository
                  .findById(version.getId())
                  .orElseThrow()
                  .getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
    }

    @Test
    @DisplayName("Should fail to release a version whose model is missing from the registry")
    void shouldFailToReleaseVersionWhoseModelIsMissing() {
      DataStructureVersion version = draftWithDataStructureModel(true);
      version.setModelUrn(
          "urn:core:platform:civitas:datastructure:common:Gone:"
              + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
              + ":1.0.0");
      dataStructureVersionRepository.save(version);

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              releasePath(version),
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<ProblemDetail>() {});

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(response.getBody().getType()).hasToString("urn:civitas:error:MODEL_MISSING");
    }

    private String releasePath(DataStructureVersion version) {
      return "/datastructures/"
          + version.getDataStructure().getId()
          + "/versions/"
          + version.getId()
          + "/release";
    }

    private DataStructureVersion draftWithDataStructureModel(boolean designateRoot) {
      return draftWithDataStructureModel(designateRoot, List.of("Person"), Map.of());
    }

    /**
     * A draft version whose model is a Data structure document with Person as its root candidate,
     * as the UML editor stores it: each member embeds the member {@code embeds} maps it to.
     */
    private DataStructureVersion draftWithDataStructureModel(
        boolean designateRoot, List<String> members, Map<String, String> embeds) {
      String disambiguator = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
      Map<String, Object> defs = new HashMap<>();
      for (String member : members) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("name", Map.of("type", "string"));
        if (embeds.containsKey(member)) {
          properties.put("part", Map.of("$ref", "#/$defs/" + embeds.get(member)));
        }
        defs.put(member, Map.of("type", "object", "properties", properties));
      }
      Map<String, Object> model = new HashMap<>();
      model.put("$schema", "https://json-schema.org/draft/2020-12/schema");
      model.put("title", "People");
      model.put("$defs", defs);
      if (designateRoot) {
        model.put("$ref", "#/$defs/Person");
      }
      DataStructure dataStructure =
          portalData.dataStructure(b -> b.name("People " + disambiguator));
      DataStructureVersion version =
          portalData.dataStructureVersion(
              dataStructure,
              b ->
                  b.dataStructureVersionStatus(DataStructureVersionStatus.DRAFT)
                      .modelName("People"));
      return portalData.attachModel(version, model);
    }
  }

  @Nested
  @DisplayName("Unrelease DataStructureVersion Tests")
  class UnreleaseDataStructureVersionTests {

    @Test
    @DisplayName("Should unrelease released version successfully")
    void shouldUnreleaseReleasedVersionSuccessfully() {
      DataStructureVersion version1 =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      version1.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(version1);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1 + "/unrelease",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output.getId()).isEqualTo(versionId1);
      assertThat(output.getDataStructureVersionStatus())
          .as("Status should be DRAFT after unreleasing")
          .isEqualTo(DataStructureVersionStatus.DRAFT);

      DataStructureVersion reloadedVersion =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      assertThat(reloadedVersion.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
    }

    @Test
    @DisplayName("Should fail to unrelease already draft version")
    void shouldFailToUnreleaseDraftVersion() {
      DataStructureVersion version =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      assertThat(version.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1 + "/unrelease",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("Should return 404 when unreleasing non-existent version")
    void shouldReturn404WhenUnreleasingNonExistentVersion() {
      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + UUID.randomUUID() + "/unrelease",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should fail to unrelease without authentication")
    void shouldFailToUnreleaseWithoutAuth() {
      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1 + "/unrelease",
              HttpMethod.POST,
              new HttpEntity<>((HttpHeaders) null),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return UNAUTHORIZED status")
          .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Should unrelease the only released version of a data structure")
    void shouldUnreleaseOnlyReleasedVersion() {
      DataStructureVersion version1 =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      version1.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(version1);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1 + "/unrelease",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);
      assertThat(
              dataStructureVersionRepository
                  .findById(versionId1)
                  .orElseThrow()
                  .getDataStructureVersionStatus())
          .as("Version should be unreleased")
          .isEqualTo(DataStructureVersionStatus.DRAFT);
    }

    @Test
    @DisplayName("Should unrelease one of several released versions and keep the others released")
    void shouldAllowUnreleasingWhenMultipleReleasedVersionsExist() {
      DataStructureVersion version3 = new DataStructureVersion();
      version3.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      version3.setModelName("TestModel3");
      version3.setDataStructure(dataStructureRepository.findById(dataStructureId).orElseThrow());
      version3 = dataStructureVersionRepository.save(version3);
      version3 = portalData.attachModel(version3, portalData.dataStructureVersionModel("Model3"));
      UUID version3Id = version3.getId();

      DataStructureVersion version1 =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      version1.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(version1);

      version3.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(version3);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1 + "/unrelease",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);

      DataStructureVersion reloadedVersion1 =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      assertThat(reloadedVersion1.getDataStructureVersionStatus())
          .as("Version 1 should be unreleased")
          .isEqualTo(DataStructureVersionStatus.DRAFT);

      DataStructureVersion reloadedVersion3 =
          dataStructureVersionRepository.findById(version3Id).orElseThrow();
      assertThat(reloadedVersion3.getDataStructureVersionStatus())
          .as("Version 3 should still be released")
          .isEqualTo(DataStructureVersionStatus.AVAILABLE);
    }
  }

  @Nested
  @DisplayName("Update Released Meta Tests")
  class UpdateReleasedMetaTests {

    private UUID releasedVersionId;

    @BeforeEach
    void releaseVersion() {
      DataStructureVersion version1 =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      version1.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(version1);

      releasedVersionId = versionId1;
    }

    @Test
    @DisplayName("Should change description via released/meta")
    void shouldChangeDescription() {
      String path = getEndpoint() + "/" + releasedVersionId;
      DataStructureVersionOutputDTO before = getVersion(path);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              path + "/released/meta",
              HttpMethod.PATCH,
              new HttpEntity<>(Map.of("description", "Updated description"), createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      DataStructureVersionOutputDTO output = response.getBody();
      assertThat(output).isNotNull();
      assertThat(output.getDescription()).isEqualTo("Updated description");
      assertThat(output.getModelName()).isEqualTo(before.getModelName());
      assertThat(output.getModel()).isEqualTo(before.getModel());
      assertThat(output.getVersion()).isEqualTo(before.getVersion());
      assertThat(output.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.AVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"model", "styles", "modelName", "importedStructureUrns"})
    @DisplayName("Should reject a field other than description via released/meta when not in use")
    void shouldRejectFieldFixedAfterReleaseWhenNotInUse(String field) {
      String path = getEndpoint() + "/" + releasedVersionId;
      DataStructureVersionOutputDTO before = getVersion(path);

      Map<String, Object> patch = new HashMap<>();
      patch.put("description", "Updated description");
      patch.put(
          field,
          switch (field) {
            case "model" -> portalData.dataStructureVersionModel("ReleasedModel");
            case "styles" -> Map.of("color", "red");
            case "importedStructureUrns" -> List.of("urn:example:imported:1.0.0");
            default -> "UpdatedReleasedModel";
          });

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              path + "/released/meta",
              HttpMethod.PATCH,
              new HttpEntity<>(patch, createAuthHeaders()),
              new ParameterizedTypeReference<ProblemDetail>() {});

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().getDetail()).contains(field);
      DataStructureVersionOutputDTO after = getVersion(path);
      assertThat(after.getDescription()).isEqualTo(before.getDescription());
      assertThat(after.getModelName()).isEqualTo(before.getModelName());
      assertThat(after.getModel()).isEqualTo(before.getModel());
      assertThat(after.getStyles()).isEqualTo(before.getStyles());
      assertThat(after.getVersion()).isEqualTo(before.getVersion());
    }

    private DataStructureVersionOutputDTO getVersion(String path) {
      DataStructureVersionOutputDTO version =
          restTemplate
              .exchange(
                  path,
                  HttpMethod.GET,
                  new HttpEntity<>(createAuthHeaders()),
                  getOutputTypeReference())
              .getBody();
      assertThat(version).isNotNull();
      return version;
    }

    @Test
    @DisplayName("Should fail to update released meta for DRAFT version")
    void shouldFailToUpdateReleasedMetaForDraftVersion() {
      DataStructureVersion draftVersion = new DataStructureVersion();
      draftVersion.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      draftVersion.setModelName("TestModel4");
      draftVersion.setDataStructure(
          dataStructureRepository.findById(dataStructureId).orElseThrow());
      draftVersion = dataStructureVersionRepository.save(draftVersion);
      draftVersion =
          portalData.attachModel(draftVersion, portalData.dataStructureVersionModel("Model4"));
      UUID draftVersionId = draftVersion.getId();

      DataStructureVersionMetaInputDTO input = new DataStructureVersionMetaInputDTO();

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + draftVersionId + "/released/meta",
              HttpMethod.PATCH,
              new HttpEntity<>(input, createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("Should return 404 when updating released meta for non-existent version")
    void shouldReturn404WhenUpdatingReleasedMetaForNonExistentVersion() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + UUID.randomUUID() + "/released/meta",
              HttpMethod.PATCH,
              new HttpEntity<>(input, createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should fail to update released meta without authentication")
    void shouldFailToUpdateReleasedMetaWithoutAuth() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + releasedVersionId + "/released/meta",
              HttpMethod.PATCH,
              new HttpEntity<>(input),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return UNAUTHORIZED status")
          .isEqualTo(HttpStatus.UNAUTHORIZED);
    }
  }

  @Nested
  @DisplayName("Regular Update Restrictions Tests")
  class RegularUpdateRestrictionsTests {

    @Test
    @DisplayName("Should fail to update released version with regular PUT endpoint")
    void shouldFailToUpdateReleasedVersionWithRegularPut() {
      DataStructureVersion version1 =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      version1.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(version1);

      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PUT,
              new HttpEntity<>(input, createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);
    }
  }

  @Nested
  @DisplayName("InUse Guard Tests")
  class InUseGuardTests {

    private UUID inUseDataStructureId;
    private UUID inUseVersionId;

    @BeforeEach
    void setupInUseVersion() {
      cleanup();

      DataStructure ds = new DataStructure();
      ds.setName("InUse Data Structure");
      ds.setDescription("Data structure with in-use version");
      ds = dataStructureRepository.save(ds);
      inUseDataStructureId = ds.getId();

      DataStructureVersion version = new DataStructureVersion();
      version.setDataStructure(ds);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      version.setModelName("InUse Model");
      version = dataStructureVersionRepository.save(version);
      version = portalData.attachModel(version, portalData.dataStructureVersionModel("InUse"));
      inUseVersionId = version.getId();

      pinDataSource(version, DataSourceStatus.AVAILABLE);
    }

    private void pinDataSource(DataStructureVersion version, DataSourceStatus status) {
      DataSource dataSource = new DataSource();
      dataSource.setName("ds_referencing_" + UUID.randomUUID().toString().substring(0, 8));
      dataSource.setDataSourceStatus(status);
      dataSource.setDataStructureVersion(version);
      dataSourceRepository.save(dataSource);
    }

    @Test
    @DisplayName("Should report inUseByReleased=false when only a draft pins")
    void shouldReportNotInUseByReleasedWhenOnlyADraftPins() {
      DataStructureVersion draftPinned = new DataStructureVersion();
      draftPinned.setDataStructure(
          dataStructureRepository.findById(inUseDataStructureId).orElseThrow());
      draftPinned.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      draftPinned.setModelName("Draft pinned");
      draftPinned = dataStructureVersionRepository.save(draftPinned);
      draftPinned =
          portalData.attachModel(draftPinned, portalData.dataStructureVersionModel("Before"));
      pinDataSource(draftPinned, DataSourceStatus.DRAFT);
      String path = "/datastructures/" + inUseDataStructureId + "/versions/" + draftPinned.getId();

      ResponseEntity<DataStructureVersionOutputDTO> read =
          restTemplate.exchange(
              path,
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());
      assertThat(read.getBody()).isNotNull();
      assertThat(read.getBody().isInUse()).isTrue();
      assertThat(read.getBody().isInUseByReleased()).isFalse();
    }

    @Test
    @DisplayName("Should return 409 when unreleasing in-use version")
    void shouldReturn409WhenUnreleasingInUseVersion() {
      ResponseEntity<String> response =
          restTemplate.exchange(
              "/datastructures/"
                  + inUseDataStructureId
                  + "/versions"
                  + "/"
                  + inUseVersionId
                  + "/unrelease",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode())
          .as("Should return CONFLICT status")
          .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("Should return inUse=true in version output DTO")
    void shouldReturnInUseTrueInVersionOutputDTO() {
      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              "/datastructures/" + inUseDataStructureId + "/versions" + "/" + inUseVersionId,
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().isInUse())
          .as("inUse should be true when a DataSource references this version")
          .isTrue();
      assertThat(response.getBody().isInUseByReleased())
          .as("inUseByReleased should be true when an AVAILABLE DataSource pins this version")
          .isTrue();
    }

    @Test
    @DisplayName("Should reject model and styles via released/meta when version is in use")
    void shouldRejectModelAndStylesWhenInUse() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(portalData.dataStructureVersionModel("SHOULD_NOT_CHANGE"));
      input.setModelName("UpdatedModelName");

      input.setStyles(Collections.singletonMap("color", "green"));

      String path = "/datastructures/" + inUseDataStructureId + "/versions/" + inUseVersionId;
      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              path + "/released/meta",
              HttpMethod.PATCH,
              new HttpEntity<>(input, createAuthHeaders()),
              new ParameterizedTypeReference<ProblemDetail>() {});

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().getDetail()).contains("model", "styles");
      DataStructureVersionOutputDTO output =
          restTemplate
              .exchange(
                  path,
                  HttpMethod.GET,
                  new HttpEntity<>(createAuthHeaders()),
                  getOutputTypeReference())
              .getBody();
      assertThat(output).isNotNull();
      assertThat(output.getModel()).containsEntry("title", "InUse");
      assertThat(output.getVersion()).isEqualTo("1.0.0");
      assertThat(output.getStyles()).isNull();
      assertThat(output.getModelName()).isNotEqualTo("UpdatedModelName");
    }

    @Test
    @DisplayName("Should return inUse=false when no DataSource references version")
    void shouldReturnInUseFalseWhenNoDataSourceReferences() {
      DataStructureVersion notInUseVersion = new DataStructureVersion();
      notInUseVersion.setDataStructure(
          dataStructureRepository.findById(inUseDataStructureId).orElseThrow());
      notInUseVersion.setVersion("2.0.0");
      notInUseVersion.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      notInUseVersion = dataStructureVersionRepository.save(notInUseVersion);

      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              "/datastructures/"
                  + inUseDataStructureId
                  + "/versions"
                  + "/"
                  + notInUseVersion.getId(),
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().isInUse())
          .as("inUse should be false when no DataSource references this version")
          .isFalse();
    }
  }

  @Nested
  @DisplayName("Model identity")
  class ModelIdentityTests {

    private String foreignDataStructureUrn;
    private Optional<ModelRegistryGateway.RegistryDocument> foreignModelBefore;
    private String foreignMemberUrn;
    private Optional<ModelRegistryGateway.RegistryDocument> foreignMemberBefore;

    @BeforeEach
    void storeForeignDataStructure() {
      assertThat(
              modelRegistryGateway.artifactType(
                  dataStructureRepository
                      .findById(dataStructureId)
                      .orElseThrow()
                      .getModelLogicalUrn()))
          .as("the host is stored as an Element, so the host-id import path is not taken")
          .isEqualTo("element");

      DataStructure foreign = portalData.dataStructure(b -> b.name("Foreign"));
      portalData.attachModel(portalData.dataStructureVersion(foreign), modelWithAnAddressMember());
      foreignDataStructureUrn = "urn:core:platform:civitas:datastructure:common:" + foreign.getId();
      foreignModelBefore = modelRegistryGateway.fetchStoredModel(foreignDataStructureUrn);
      assertThat(foreignModelBefore).isPresent();

      foreignMemberUrn =
          modelRegistryGateway.logicalUrn(
              addressReferenceOf(
                  modelRegistryGateway
                      .fetchStoredModel(
                          dataStructureRepository
                              .findById(foreign.getId())
                              .orElseThrow()
                              .getModelLogicalUrn())
                      .orElseThrow()
                      .content()));
      foreignMemberBefore = modelRegistryGateway.fetchStoredModel(foreignMemberUrn);
      assertThat(foreignMemberBefore).isPresent();
    }

    private Map<String, Object> modelWithAnAddressMember() {
      Map<String, Object> model = portalData.dataStructureVersionModel("Foreign");
      model.put("$defs", Map.of("Address", Map.of("type", "object")));
      model.put("properties", Map.of("address", Map.of("$ref", "#/$defs/Address")));
      return model;
    }

    @SuppressWarnings("unchecked")
    private static String addressReferenceOf(Map<String, Object> rootElement) {
      Map<String, Object> properties = (Map<String, Object>) rootElement.get("properties");
      return (String) ((Map<String, Object>) properties.get("address")).get("$ref");
    }

    private Map<String, Object> modelWithAMemberClaimingTheForeignMember() {
      Map<String, Object> model = portalData.dataStructureVersionModel("Hijack");
      model.put(
          "$defs",
          Map.of(
              "Address",
              Map.of(
                  "$id",
                  foreignMemberUrn,
                  "type",
                  "object",
                  "properties",
                  Map.of("injected", Map.of("type", "string")))));
      model.put("properties", Map.of("address", Map.of("$ref", "#/$defs/Address")));
      return model;
    }

    private Map<String, Object> modelClaimingTheForeignDataStructure() {
      Map<String, Object> model = portalData.dataStructureVersionModel("Hijack");
      model.put("$id", foreignDataStructureUrn);
      return model;
    }

    @Test
    @DisplayName("POST refuses a model whose $id names another data structure")
    void postRefusesAModelNamingAnotherDataStructure() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModelName("Hijack");
      input.setModel(modelClaimingTheForeignDataStructure());

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              getEndpoint(),
              HttpMethod.POST,
              new HttpEntity<>(input, createAuthHeaders()),
              ProblemDetail.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(modelRegistryGateway.fetchStoredModel(foreignDataStructureUrn))
          .isEqualTo(foreignModelBefore);
    }

    @Test
    @DisplayName("PATCH refuses a model whose $id names another data structure")
    void patchRefusesAModelNamingAnotherDataStructure() {
      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PATCH,
              new HttpEntity<>(
                  Map.of("model", modelClaimingTheForeignDataStructure()), createAuthHeaders()),
              ProblemDetail.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(modelRegistryGateway.fetchStoredModel(foreignDataStructureUrn))
          .isEqualTo(foreignModelBefore);
    }

    @Test
    @DisplayName("PATCH keeps a member $id off another data structure's Element")
    void patchKeepsAMemberOffAnotherDataStructuresElement() {
      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PATCH,
              new HttpEntity<>(
                  Map.of("model", modelWithAMemberClaimingTheForeignMember()), createAuthHeaders()),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(modelRegistryGateway.fetchStoredModel(foreignMemberUrn))
          .isEqualTo(foreignMemberBefore);
    }

    @Test
    @DisplayName("PATCH refuses a model naming its own data structure while stored as one Element")
    void patchRefusesADataStructureIdOnAModelStoredAsOneElement() {
      Map<String, Object> model = portalData.dataStructureVersionModel("Library");
      model.put("$id", "urn:core:platform:civitas:datastructure:common:" + dataStructureId);

      ResponseEntity<String> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.PATCH,
              new HttpEntity<>(Map.of("model", model), createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
  }

  @Nested
  @DisplayName("Duplicate DataStructureVersion Tests")
  class DuplicateDataStructureVersionTests {

    private ResponseEntity<DataStructureVersionOutputDTO> duplicate(UUID structureId, UUID id) {
      return restTemplate.exchange(
          "/datastructures/" + structureId + "/versions/" + id + "/duplicate",
          HttpMethod.POST,
          new HttpEntity<>(createAuthHeaders()),
          getOutputTypeReference());
    }

    private DataStructureVersionOutputDTO duplicateCreated(UUID structureId, UUID id) {
      ResponseEntity<DataStructureVersionOutputDTO> response = duplicate(structureId, id);
      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      return response.getBody();
    }

    private DataStructureVersionOutputDTO get(UUID structureId, UUID id) {
      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              "/datastructures/" + structureId + "/versions/" + id,
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());
      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      return response.getBody();
    }

    @Test
    @DisplayName(
        "Duplicating an older version copies its content to the next major after the highest")
    void duplicatingAnOlderVersionCopiesItsOwnContent() {
      ResponseEntity<DataStructureVersionOutputDTO> response =
          duplicate(dataStructureId, versionId1);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      DataStructureVersionOutputDTO copy = response.getBody();
      assertThat(copy.getVersion()).isEqualTo("3.0.0");
      assertThat(response.getHeaders().getLocation().getPath())
          .endsWith("/datastructures/" + dataStructureId + "/versions/" + copy.getId());

      DataStructureVersionOutputDTO stored = get(dataStructureId, copy.getId());
      assertThat(stored.getModel()).containsEntry("title", "Model1");
      assertThat(stored.getStyles()).containsEntry("color", "blue");
      assertThat(stored.getDescription()).isEqualTo("First version of the test data structure");
      assertThat(stored.getModelName()).isEqualTo("TestModel1");
      assertThat(stored.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
      assertThat(get(dataStructureId, versionId1).getVersion()).isEqualTo("1.0.0");
    }

    @Test
    @DisplayName("Duplicating the latest version gives a new version rather than a conflict")
    void duplicatingTheLatestVersionGivesANewVersion() {
      DataStructureVersionOutputDTO copy = duplicateCreated(dataStructureId, versionId2);

      assertThat(copy.getVersion()).isEqualTo("3.0.0");
      assertThat(get(dataStructureId, copy.getId()).getModel()).containsEntry("title", "Model2");
    }

    @Test
    @DisplayName("Duplicating the same version twice gives two versions")
    void duplicatingTwiceGivesTwoVersions() {
      DataStructureVersionOutputDTO first = duplicateCreated(dataStructureId, versionId1);
      DataStructureVersionOutputDTO second = duplicateCreated(dataStructureId, versionId1);

      assertThat(first.getVersion()).isEqualTo("3.0.0");
      assertThat(second.getVersion()).isEqualTo("4.0.0");
    }

    @Test
    @DisplayName("Duplicating an AVAILABLE version gives a DRAFT copy")
    void duplicatingAnAvailableVersionGivesADraft() {
      DataStructureVersion source =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      source.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(source);

      DataStructureVersionOutputDTO copy = duplicateCreated(dataStructureId, versionId1);

      assertThat(copy.getDataStructureVersionStatus()).isEqualTo(DataStructureVersionStatus.DRAFT);
    }

    @Test
    @DisplayName("Duplicating a version without a model gives a copy without a model")
    void duplicatingAVersionWithoutAModelGivesACopyWithoutAModel() {
      DataStructureVersion source =
          portalData.dataStructureVersion(
              dataStructureRepository.findById(dataStructureId).orElseThrow(),
              b -> b.version(null).description("No model yet").modelName("Pending"));

      DataStructureVersionOutputDTO copy = duplicateCreated(dataStructureId, source.getId());

      assertThat(copy.getVersion()).isNull();
      assertThat(copy.getModelUrn()).isNull();
      assertThat(copy.getModel()).isNull();
      assertThat(copy.getDescription()).isEqualTo("No model yet");
      assertThat(copy.getModelName()).isEqualTo("Pending");
    }

    @Test
    @DisplayName("Editing the copy of a single-root model keeps the copy's version")
    void editingTheCopyOfASingleRootModelKeepsItsVersion() {
      DataStructureVersionOutputDTO copy = duplicateCreated(dataStructureId, versionId1);

      ResponseEntity<DataStructureVersionOutputDTO> edited =
          restTemplate.exchange(
              getEndpoint() + "/" + copy.getId(),
              HttpMethod.PATCH,
              new HttpEntity<>(
                  Map.of("model", portalData.dataStructureVersionModel("Model1Edited")),
                  createAuthHeaders()),
              getOutputTypeReference());

      assertThat(edited.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(edited.getBody().getVersion()).isEqualTo(copy.getVersion());
      assertThat(edited.getBody().getModelUrn()).isEqualTo(copy.getModelUrn());
      assertThat(edited.getBody().getModel()).containsEntry("title", "Model1Edited");
      assertThat(get(dataStructureId, versionId1).getModel()).containsEntry("title", "Model1");
    }

    @Test
    @DisplayName(
        "Duplicating an older version of a $defs library copies that version's members, and an"
            + " edit of the copy keeps its version")
    void duplicatingAnOlderLibraryVersionCopiesItsMembers() {
      DataStructure structure = portalData.dataStructure(b -> b.name("Library"));
      DataStructureVersion first =
          portalData.attachModel(
              portalData.dataStructureVersion(structure, b -> b.modelName("People")),
              library(List.of("Person")));
      portalData.attachModel(
          portalData.dataStructureVersion(
              dataStructureRepository.findById(structure.getId()).orElseThrow(),
              b -> b.modelName("People")),
          library(List.of("Person", "Address")));

      DataStructureVersionOutputDTO copy = duplicateCreated(structure.getId(), first.getId());

      assertThat(copy.getVersion()).isEqualTo("3.0.0");
      assertThat(copy.getModelUrn()).contains(":datastructure:");
      assertThat(membersOf(get(structure.getId(), copy.getId()))).containsOnlyKeys("Person");

      ResponseEntity<DataStructureVersionOutputDTO> edited =
          restTemplate.exchange(
              "/datastructures/" + structure.getId() + "/versions/" + copy.getId(),
              HttpMethod.PATCH,
              new HttpEntity<>(
                  Map.of("model", library(List.of("Person", "Phone"))), createAuthHeaders()),
              getOutputTypeReference());
      assertThat(edited.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(edited.getBody().getVersion()).isEqualTo("3.0.0");
      assertThat(membersOf(edited.getBody())).containsOnlyKeys("Person", "Phone");
      assertThat(membersOf(get(structure.getId(), first.getId()))).containsOnlyKeys("Person");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> membersOf(DataStructureVersionOutputDTO version) {
      return (Map<String, Object>) version.getModel().get("$defs");
    }

    private static Map<String, Object> library(List<String> members) {
      Map<String, Object> defs = new HashMap<>();
      for (String member : members) {
        defs.put(
            member,
            Map.of("type", "object", "properties", Map.of("name", Map.of("type", "string"))));
      }
      return Map.of(
          "$schema", "https://json-schema.org/draft/2020-12/schema",
          "title", "People",
          "$defs", defs,
          "$ref", "#/$defs/Person");
    }

    @Test
    @DisplayName("A sink using a copied root marks the copy in use and blocks its unrelease")
    void sinkUsingACopiedRootMarksUsageAndBlocksUnrelease() {
      DataStructureVersionOutputDTO copy = duplicateCreated(dataStructureId, versionId1);
      String grouping = UrnParser.withArtifactType(copy.getModelUrn(), "datastructure");
      assertThat(modelRegistryGateway.dependencyUrns(grouping)).contains(copy.getModelUrn());
      DataSet dataSet = portalData.dataSet();
      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSinkType(DataSinkType.POSTGIS);
      input.setConfiguration(Map.of("tableName", "copied_readings", "element", copy.getModelUrn()));
      HttpHeaders sinkHeaders = createAuthHeaders();
      sinkHeaders.set(AllowedScopesFilter.HEADER_NAME, "*");
      ResponseEntity<String> created =
          restTemplate.exchange(
              "/datasets/" + dataSet.getId() + "/datasinks",
              HttpMethod.POST,
              new HttpEntity<>(input, sinkHeaders),
              String.class);
      assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);

      DataStructureVersionOutputDTO used = get(dataStructureId, copy.getId());
      assertThat(used.isInUse()).isTrue();
      assertThat(used.isInUseByReleased()).isFalse();
      assertThat(get(dataStructureId, versionId1).isInUse()).isFalse();

      ResponseEntity<String> released =
          restTemplate.exchange(
              getEndpoint() + "/" + copy.getId() + "/release",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              String.class);
      assertThat(released.getStatusCode()).as("%s", released.getBody()).isEqualTo(HttpStatus.OK);
      // The Dataset release saga is outside this regression. Set its completed state.
      dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
      dataSetRepository.save(dataSet);

      assertThat(get(dataStructureId, copy.getId()).isInUseByReleased()).isTrue();
      ResponseEntity<String> refused =
          restTemplate.exchange(
              getEndpoint() + "/" + copy.getId() + "/unrelease",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              String.class);
      assertThat(refused.getStatusCode())
          .as("%s", refused.getBody())
          .isEqualTo(HttpStatus.CONFLICT);
      assertThat(get(dataStructureId, copy.getId()).getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.AVAILABLE);
    }

    @Test
    @DisplayName(
        "Duplicating a single-root version after a later version stored the model under the data"
            + " structure's own id numbers the copy above both")
    void duplicatingASingleRootVersionCountsAboveALaterGrouping() {
      DataStructure structure = portalData.dataStructure(b -> b.name("OwnId"));
      DataStructureVersion first =
          portalData.attachModel(
              portalData.dataStructureVersion(structure, b -> b.modelName("Person")),
              portalData.dataStructureVersionModel("Person"));
      Map<String, Object> ownId = new HashMap<>(library(List.of("Person", "Address")));
      ownId.put("$id", "urn:core:platform:civitas:datastructure:common:" + structure.getId());
      portalData.attachModel(
          portalData.dataStructureVersion(
              dataStructureRepository.findById(structure.getId()).orElseThrow(),
              b -> b.modelName("People")),
          ownId);

      DataStructureVersionOutputDTO copy = duplicateCreated(structure.getId(), first.getId());

      assertThat(copy.getVersion()).isEqualTo("3.0.0");
      assertThat(get(structure.getId(), copy.getId()).getModel()).containsEntry("title", "Person");
    }

    @Test
    @DisplayName("Duplicating a version whose model is gone answers 409 and adds no version")
    void duplicatingAVersionWhoseModelIsGoneAnswers409() {
      DataStructureVersion source =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      source.setModelUrn(
          "urn:core:platform:civitas:element:common:"
              + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
              + ":1.0.0");
      dataStructureVersionRepository.save(source);

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              "/datastructures/" + dataStructureId + "/versions/" + versionId1 + "/duplicate",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<ProblemDetail>() {});

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(response.getBody().getType()).hasToString("urn:civitas:error:MODEL_MISSING");
      assertThat(
              dataStructureVersionRepository.findAllByDataStructure_IdIn(List.of(dataStructureId)))
          .hasSize(2);
    }

    @Test
    @DisplayName("Duplicating into a version number the registry holds already answers 409")
    void duplicatingIntoATakenRegistryVersionAnswers409() {
      String sourceModel =
          dataStructureVersionRepository.findById(versionId1).orElseThrow().getModelUrn();
      String grouping =
          UrnParser.withArtifactType(UrnParser.logicalUrn(sourceModel), "datastructure");
      // No write path leaves a version above current_version, so the conflict is planted directly.
      JdbcClient.create(dataSource)
          .sql(
              """
              INSERT INTO model_forge.artifact_version
                  (id, artifact_id, version, primary_format, created_at)
              SELECT gen_random_uuid(), id, '3.0.0', 'core-json', now()
              FROM model_forge.artifact WHERE logical_urn = :urn
              """)
          .param("urn", grouping)
          .update();

      ResponseEntity<ProblemDetail> response =
          restTemplate.exchange(
              "/datastructures/" + dataStructureId + "/versions/" + versionId1 + "/duplicate",
              HttpMethod.POST,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<ProblemDetail>() {});

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(
              dataStructureVersionRepository.findAllByDataStructure_IdIn(List.of(dataStructureId)))
          .hasSize(2);
    }

    @Test
    @DisplayName("Duplicating an unknown version answers 404")
    void duplicatingAnUnknownVersionAnswers404() {
      assertThat(duplicate(dataStructureId, UUID.randomUUID()).getStatusCode())
          .isEqualTo(HttpStatus.NOT_FOUND);
    }
  }

  @Nested
  @DisplayName("Parent ownership")
  class ParentOwnershipTests {

    private String pathUnderForeignDataStructure(String suffix) {
      UUID foreignDataStructureId = portalData.dataStructure().getId();
      return "/datastructures/" + foreignDataStructureId + "/versions/" + versionId1 + suffix;
    }

    private HttpStatus statusOf(String path, HttpMethod method, Object body) {
      return HttpStatus.valueOf(
          restTemplate
              .exchange(path, method, new HttpEntity<>(body, createAuthHeaders()), String.class)
              .getStatusCode()
              .value());
    }

    private void markVersionReleased() {
      DataStructureVersion version =
          dataStructureVersionRepository.findById(versionId1).orElseThrow();
      version.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      dataStructureVersionRepository.save(version);
    }

    private DataStructureVersionOutputDTO getUnderOwnDataStructure() {
      ResponseEntity<DataStructureVersionOutputDTO> response =
          restTemplate.exchange(
              getEndpoint() + "/" + versionId1,
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              getOutputTypeReference());
      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      return response.getBody();
    }

    @Test
    @DisplayName("GET answers 404 for a version of another data structure")
    void getAnswers404ForForeignVersion() {
      assertThat(statusOf(pathUnderForeignDataStructure(""), HttpMethod.GET, null))
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("PUT answers 404 and leaves the version under its data structure")
    void putAnswers404AndKeepsParentForForeignVersion() {
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDescription("moved");

      assertThat(statusOf(pathUnderForeignDataStructure(""), HttpMethod.PUT, input))
          .isEqualTo(HttpStatus.NOT_FOUND);

      DataStructureVersionOutputDTO output = getUnderOwnDataStructure();
      assertThat(output.getDataStructure().getId()).isEqualTo(dataStructureId);
      assertThat(output.getDescription()).isEqualTo("First version of the test data structure");
    }

    @Test
    @DisplayName("PATCH answers 404 and leaves the version under its data structure")
    void patchAnswers404AndKeepsParentForForeignVersion() {
      assertThat(
              statusOf(
                  pathUnderForeignDataStructure(""),
                  HttpMethod.PATCH,
                  Map.of("description", "moved")))
          .isEqualTo(HttpStatus.NOT_FOUND);

      DataStructureVersionOutputDTO output = getUnderOwnDataStructure();
      assertThat(output.getDataStructure().getId()).isEqualTo(dataStructureId);
      assertThat(output.getDescription()).isEqualTo("First version of the test data structure");
    }

    @Test
    @DisplayName("Release answers 404 and leaves the version in DRAFT")
    void releaseAnswers404ForForeignVersion() {
      assertThat(statusOf(pathUnderForeignDataStructure("/release"), HttpMethod.POST, null))
          .isEqualTo(HttpStatus.NOT_FOUND);

      assertThat(getUnderOwnDataStructure().getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
    }

    @Test
    @DisplayName("Unrelease answers 404 and leaves the version released")
    void unreleaseAnswers404ForForeignVersion() {
      markVersionReleased();

      assertThat(statusOf(pathUnderForeignDataStructure("/unrelease"), HttpMethod.POST, null))
          .isEqualTo(HttpStatus.NOT_FOUND);

      assertThat(getUnderOwnDataStructure().getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.AVAILABLE);
    }

    @Test
    @DisplayName("Duplicate answers 404 and creates no version")
    void duplicateAnswers404ForForeignVersion() {
      long versionsBefore = dataStructureVersionRepository.count();

      assertThat(statusOf(pathUnderForeignDataStructure("/duplicate"), HttpMethod.POST, null))
          .isEqualTo(HttpStatus.NOT_FOUND);

      assertThat(dataStructureVersionRepository.count()).isEqualTo(versionsBefore);
    }

    @Test
    @DisplayName("DELETE answers 404 and keeps the version")
    void deleteAnswers404AndKeepsTheVersion() {
      assertThat(statusOf(pathUnderForeignDataStructure(""), HttpMethod.DELETE, null))
          .isEqualTo(HttpStatus.NOT_FOUND);

      assertThat(dataStructureVersionRepository.existsById(versionId1)).isTrue();
    }

    @Test
    @DisplayName("Released meta PATCH answers 404 and leaves the metadata unchanged")
    void releasedMetaAnswers404ForForeignVersion() {
      markVersionReleased();

      assertThat(
              statusOf(
                  pathUnderForeignDataStructure("/released/meta"),
                  HttpMethod.PATCH,
                  Map.of("description", "Changed")))
          .isEqualTo(HttpStatus.NOT_FOUND);

      assertThat(getUnderOwnDataStructure().getDescription())
          .isEqualTo("First version of the test data structure");
    }
  }
}
