package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.nimbusds.jwt.JWTParser;
import de.civitascore.modelforge.urn.UrnParser;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.embedded.DataStructureType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.embedded.RoleDefault;
import de.civitascore.portal.model.embedded.RoleType;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Group;
import de.civitascore.portal.model.entity.Role;
import de.civitascore.portal.model.input.DataStructureInputDTO;
import de.civitascore.portal.model.input.assignment.AssignmentScopedInputDTO;
import de.civitascore.portal.model.output.AssignmentOutputDTO;
import de.civitascore.portal.model.output.DataStructureOutputDTO;
import de.civitascore.portal.model.output.summary.DataStructureVersionSummaryDTO;
import de.civitascore.portal.model.output.summary.DataStructureVersionUsageSummaryDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataStructureRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.util.RestPage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
@DisplayName("DataStructure Controller Integration Tests")
class DataStructureControllerIntegrationTest
    extends BaseDataEntityControllerIntegrationTest<DataStructureInputDTO, DataStructureOutputDTO> {

  @Autowired protected PortalTestDataFactory portalData;

  @Autowired private DataStructureRepository dataStructureRepository;

  @Autowired private DataStructureVersionRepository dataStructureVersionRepository;

  @Autowired private ModelRegistryGateway gateway;

  @Autowired private ObjectMapper mapper;

  @Autowired private javax.sql.DataSource dataSource;

  private static final String ENDPOINT = "/datastructures";

  @Override
  protected String getEndpointPath() {
    return ENDPOINT;
  }

  @Override
  protected void performAdditionalCleanup() {
    portalData.cleanAll();
  }

  @Override
  protected DataStructureInputDTO createValidInput() {
    DataStructureInputDTO input = new DataStructureInputDTO();
    input.setName("test_datastructure_" + System.currentTimeMillis());
    input.setDescription("A test data structure for integration testing");
    return input;
  }

  @Override
  protected DataStructureInputDTO createInvalidInput() {
    DataStructureInputDTO input = new DataStructureInputDTO();
    input.setDescription("Invalid data structure without required fields");
    return input;
  }

  @Override
  protected DataStructureInputDTO createUpdateInput() {
    DataStructureInputDTO input = new DataStructureInputDTO();
    input.setName("Updated Data Structure");
    input.setDescription("Updated description");
    return input;
  }

  @Override
  protected ParameterizedTypeReference<DataStructureOutputDTO> getOutputTypeReference() {
    return new ParameterizedTypeReference<>() {};
  }

  @Override
  protected ParameterizedTypeReference<RestPage<DataStructureOutputDTO>> getPageTypeReference() {
    return new ParameterizedTypeReference<>() {};
  }

  @Override
  protected UUID getIdFromOutput(DataStructureOutputDTO output) {
    return output.getId();
  }

  @Nested
  @DisplayName("Create DataStructure Tests")
  class CreateDataStructureTests {

    @Test
    @DisplayName("Should create data structure successfully with valid data")
    void shouldCreateDataStructureSuccessfully() {
      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("New Data Structure");
      input.setDescription("A new test data structure");

      ResponseEntity<DataStructureOutputDTO> response = performCreate(input);

      assertThat(response.getStatusCode())
          .as("Should return CREATED status")
          .isEqualTo(HttpStatus.CREATED);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      DataStructureOutputDTO output = response.getBody();
      assertThat(output.getId()).as("ID should be generated").isNotNull();
      assertThat(output.getName()).as("Name should match input").isEqualTo("New Data Structure");
      assertThat(output.getDescription())
          .as("Description should match input")
          .isEqualTo("A new test data structure");
      assertThat(output.getType()).isEqualTo(DataStructureType.CUSTOM);
      assertThat(output.getCreatedAt()).as("Created timestamp should be set").isNotNull();

      assertThat(response.getHeaders().getLocation())
          .as("Location header should be present")
          .isNotNull();
    }

    @Test
    void create_withType_createsACustomDataStructure() {
      ResponseEntity<DataStructureOutputDTO> response =
          exchange(
              getEndpointPath(),
              HttpMethod.POST,
              createAuthHeaders(),
              Map.of(
                  "name", "Created with a type", "description", "Has a type", "type", "STANDARD"),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      assertThat(response.getBody().getType()).isEqualTo(DataStructureType.CUSTOM);
    }

    @Test
    @DisplayName("A new data structure has a DRAFT version 1.0.0 with a model")
    void aNewDataStructureHasADraftVersion1_0_0WithAModel() {
      ResponseEntity<DataStructureOutputDTO> response = performCreate(createValidInput());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      assertThat(response.getBody().getDataStructureVersions())
          .singleElement()
          .satisfies(version -> {
            assertThat(version.getVersion()).isEqualTo("1.0.0");
            assertThat(version.getDataStructureVersionStatus())
                .isEqualTo(DataStructureVersionStatus.DRAFT);
            assertThat(version.getModelUrn()).endsWith(":1.0.0");
          });
    }

    @Test
    @DisplayName("Should fail to create data structure with missing required field")
    void shouldFailToCreateDataStructureWithMissingName() {
      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setDescription("Missing name");

      ResponseEntity<DataStructureOutputDTO> response = performCreate(input);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("Should fail to create data structure with blank description")
    void shouldFailToCreateDataStructureWithBlankDescription() {
      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("Missing description");
      input.setDescription("  ");

      ResponseEntity<DataStructureOutputDTO> response = performCreate(input);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("Should fail to create data structure without authentication")
    void shouldFailToCreateDataStructureWithoutAuth() {
      ResponseEntity<String> response = performRequestWithoutAuth("", HttpMethod.POST);

      assertThat(response.getStatusCode())
          .as("Should return UNAUTHORIZED status")
          .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Should allow creating data structures with the same name")
    void shouldAllowDuplicateDataStructureName() {
      // Name uniqueness was removed (#1453) to close a create-oracle: read access on
      // DataStructures is scope-restricted but create access is global, so a uniqueness
      // violation leaked the existence of records the caller had no permission to read.
      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("Shared Data Structure Name");
      input.setDescription("First one");

      ResponseEntity<DataStructureOutputDTO> firstResponse = performCreate(input);
      assertThat(firstResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

      ResponseEntity<DataStructureOutputDTO> secondResponse = performCreate(input);

      assertThat(secondResponse.getStatusCode())
          .as("Duplicate name must be accepted to avoid create-oracle leak")
          .isEqualTo(HttpStatus.CREATED);
      assertThat(secondResponse.getBody().getId()).isNotEqualTo(firstResponse.getBody().getId());
    }
  }

  @Nested
  @DisplayName("Read DataStructure Tests")
  class ReadDataStructureTests {

    @Test
    @DisplayName("Should retrieve data structure by ID successfully")
    void shouldRetrieveDataStructureById() {
      // Create data structure with relationships
      DataStructure dataStructure =
          portalData.dataStructure(
              b -> b.name("Test Data Structure 1").description("First test data structure"));

      DataStructureVersion modelledVersion =
          portalData.attachModel(
              portalData.dataStructureVersion(
                  dataStructure,
                  b ->
                      b.version("1.0.0")
                          .description("Version 1 Description")
                          .dataStructureVersionStatus(DataStructureVersionStatus.DRAFT)
                          .modelName("Test Model v1")),
              portalData.dataStructureVersionModel("Test Model v1"));

      portalData.dataStructureVersion(
          dataStructure,
          b ->
              b.version("2.0.0")
                  .description("Version 2 Description")
                  .dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE)
                  .modelName("Test Model v2"));

      ResponseEntity<DataStructureOutputDTO> response = performGetById(dataStructure.getId());

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      DataStructureOutputDTO output = response.getBody();
      assertThat(output.getId()).isEqualTo(dataStructure.getId());
      assertThat(output.getName()).isEqualTo("Test Data Structure 1");
      assertThat(output.getDescription()).isEqualTo("First test data structure");
      assertThat(output.getDataStructureVersions())
          .as("Should have dataStructureVersions field")
          .isNotNull();
      assertThat(output.getDataStructureVersions())
          .as("Should have 2 data structure versions")
          .hasSize(2);

      DataStructureVersionSummaryDTO version1 = output.getDataStructureVersions().getFirst();
      assertThat(version1.getId()).as("Version should have an ID").isNotNull();
      assertThat(version1.getVersion()).as("Version should have a version string").isNotNull();
      assertThat(version1.getDescription())
          .as("Version should have a description string")
          .isNotNull();
      assertThat(version1.getDataStructureVersionStatus())
          .as("Version should have a status")
          .isNotNull();
      assertThat(output.getDataStructureVersions())
          .filteredOn(version -> version.getId().equals(modelledVersion.getId()))
          .singleElement()
          .extracting(DataStructureVersionSummaryDTO::getModelUrn)
          .isNotNull()
          .isEqualTo(modelledVersion.getModelUrn());
    }

    @Test
    @DisplayName("Should return 404 for non-existent data structure")
    void shouldReturn404ForNonExistentDataStructure() {
      ResponseEntity<DataStructureOutputDTO> response = performGetById(UUID.randomUUID());

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should retrieve all data structures")
    void shouldRetrieveAllDataStructures() {
      createTestEntity();
      createTestEntity();

      ResponseEntity<RestPage<DataStructureOutputDTO>> response = performGetAll();

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      RestPage<DataStructureOutputDTO> page = response.getBody();
      assertThat(page.getContent()).as("Should have content").isNotNull();
      assertThat(page.getContent())
          .as("Should return at least 2 items")
          .hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("Should filter data structures by name")
    void shouldFilterDataStructuresByName() {
      DataStructureInputDTO input = createValidInput();
      input.setName("Searchable Structure");
      performCreate(input);

      ResponseEntity<RestPage<DataStructureOutputDTO>> response =
          performGetAll(Map.of("name", "Searchable"));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      RestPage<DataStructureOutputDTO> page = response.getBody();
      assertThat(page.getContent()).as("Should return filtered results").hasSizeGreaterThan(0);
    }
  }

  @Nested
  @DisplayName("Update DataStructure Tests")
  class UpdateDataStructureTests {

    @Test
    @DisplayName("Should update data structure successfully")
    void shouldUpdateDataStructureSuccessfully() {
      UUID dataStructureId = createTestEntity();

      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("Updated Data Structure");
      input.setDescription("Updated description");

      ResponseEntity<DataStructureOutputDTO> response = performUpdate(dataStructureId, input);

      assertThat(response.getStatusCode()).as("Should return OK status").isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).as("Response body should not be null").isNotNull();

      DataStructureOutputDTO output = response.getBody();
      assertThat(output.getId()).isEqualTo(dataStructureId);
      assertThat(output.getName()).isEqualTo("Updated Data Structure");
      assertThat(output.getDescription()).isEqualTo("Updated description");
    }

    @Test
    void update_withType_keepsTheTypeOfTheDataStructure() {
      UUID dataStructureId = createTestEntity();

      ResponseEntity<DataStructureOutputDTO> response =
          exchange(
              getEndpointPath() + "/" + dataStructureId,
              HttpMethod.PUT,
              createAuthHeaders(),
              Map.of(
                  "name", "Updated with a type", "description", "Has a type", "type", "STANDARD"),
              getOutputTypeReference());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getType()).isEqualTo(DataStructureType.CUSTOM);
    }

    @Test
    @DisplayName("Should return 404 when updating non-existent data structure")
    void shouldReturn404WhenUpdatingNonExistent() {
      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("Non-existent");
      input.setDescription("a description");

      ResponseEntity<DataStructureOutputDTO> response = performUpdate(UUID.randomUUID(), input);

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should fail to update data structure with blank name")
    void shouldFailToUpdateWithBlankName() {
      UUID dataStructureId = createTestEntity();

      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("");
      input.setDescription("Empty name");

      ResponseEntity<DataStructureOutputDTO> response = performUpdate(dataStructureId, input);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("Should fail to update data structure with blank description")
    void shouldFailToUpdateWithBlankDescription() {
      UUID dataStructureId = createTestEntity();

      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("Still has a name");
      input.setDescription("  ");

      ResponseEntity<DataStructureOutputDTO> response = performUpdate(dataStructureId, input);

      assertThat(response.getStatusCode())
          .as("Should return BAD_REQUEST status")
          .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("Should update a data structure whose version is released via PUT")
    void shouldUpdateDataStructureWithReleasedVersionViaPut() {
      DataStructure dataStructure = dataStructureWithReleasedVersion();

      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("Renamed with a released version");
      input.setDescription("Changed description");

      ResponseEntity<DataStructureOutputDTO> response = performUpdate(dataStructure.getId(), input);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getName()).isEqualTo("Renamed with a released version");
      assertThat(response.getBody().getDescription()).isEqualTo("Changed description");
    }

    @Test
    @DisplayName("Should patch the name of a data structure whose version is released")
    void shouldPatchNameOfDataStructureWithReleasedVersion() {
      DataStructure dataStructure = dataStructureWithReleasedVersion();

      ResponseEntity<DataStructureOutputDTO> response =
          performPatch(dataStructure.getId(), Map.of("name", "Patched with a released version"));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getName()).isEqualTo("Patched with a released version");
      assertThat(response.getBody().getDescription()).isEqualTo(dataStructure.getDescription());
    }

    @Test
    void patch_withType_isRejected() {
      UUID dataStructureId = createTestEntity();

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(
              getEndpointPath() + "/" + dataStructureId,
              HttpMethod.PATCH,
              createAuthHeaders(),
              Map.of("type", "STANDARD"));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(response.getBody().getDetail()).isEqualTo("Unknown field: /type");
    }
  }

  @Nested
  @DisplayName("Delete DataStructure Tests")
  class DeleteDataStructureTests {

    @Test
    @DisplayName("Should delete data structure successfully")
    void shouldDeleteDataStructureSuccessfully() {
      UUID dataStructureId = createTestEntity();

      ResponseEntity<Void> response = performDelete(dataStructureId);

      assertThat(response.getStatusCode())
          .as("Should return NO_CONTENT status")
          .isEqualTo(HttpStatus.NO_CONTENT);

      ResponseEntity<DataStructureOutputDTO> getResponse = performGetById(dataStructureId);
      assertThat(getResponse.getStatusCode())
          .as("Should return NOT_FOUND after deletion")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should return 404 when deleting non-existent data structure")
    void shouldReturn404WhenDeletingNonExistent() {
      ResponseEntity<Void> response = performDelete(UUID.randomUUID());

      assertThat(response.getStatusCode())
          .as("Should return NOT_FOUND status")
          .isEqualTo(HttpStatus.NOT_FOUND);
    }
  }

  @Nested
  @DisplayName("Assignment Tests")
  class AssignmentTests {

    private UUID createTestGroup() {
      Group group = portalData.group(b -> b.description("Test group for assignments"));
      return group.getId();
    }

    private UUID createTestRole() {
      Role role =
          portalData.role(b -> b.description("Test role for assignments").roleType(RoleType.DATA));
      return role.getId();
    }

    @Test
    @DisplayName("Should return empty list when no assignments exist for data structure")
    void shouldReturnEmptyAssignmentsList() {
      UUID dataStructureId = createTestEntity();

      ResponseEntity<List<AssignmentOutputDTO>> response =
          send(
              ENDPOINT + "/" + dataStructureId + "/assignments",
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<>() {});

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("Should return 404 when data structure does not exist")
    void shouldReturn404ForNonExistentDataStructure() {
      ResponseEntity<String> response =
          send(
              ENDPOINT + "/" + UUID.randomUUID() + "/assignments",
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              String.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("Should return 401 when not authenticated")
    void shouldReturn401WhenNotAuthenticated() {
      UUID dataStructureId = createTestEntity();

      ResponseEntity<String> response =
          send(
              ENDPOINT + "/" + dataStructureId + "/assignments",
              HttpMethod.GET,
              new HttpEntity<>(new HttpHeaders()),
              String.class);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Should create data structure with assignments")
    void shouldCreateDataStructureWithAssignments() {
      AssignmentScopedInputDTO assignment = new AssignmentScopedInputDTO();
      assignment.setGroupId(createTestGroup());
      assignment.setRoleId(createTestRole());

      DataStructureInputDTO input = new DataStructureInputDTO();
      input.setName("Data Structure With Assignments");
      input.setDescription("Test");
      input.setAssignments(Set.of(assignment));

      ResponseEntity<DataStructureOutputDTO> createResponse = performCreate(input);

      assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      UUID id = createResponse.getBody().getId();

      ResponseEntity<List<AssignmentOutputDTO>> assignmentsResponse =
          send(
              ENDPOINT + "/" + id + "/assignments",
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<>() {});

      assertThat(assignmentsResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(assignmentsResponse.getBody()).hasSize(1);
      assertThat(assignmentsResponse.getBody().getFirst().getScopeType())
          .isEqualTo(ScopeType.DATASTRUCTURE);
    }

    @Test
    @DisplayName("Should replace assignments when updating data structure")
    void shouldReplaceAssignmentsOnUpdate() {
      UUID groupId1 = createTestGroup();
      UUID groupId2 = createTestGroup();
      UUID roleId = createTestRole();

      AssignmentScopedInputDTO assignment1 = new AssignmentScopedInputDTO();
      assignment1.setGroupId(groupId1);
      assignment1.setRoleId(roleId);

      DataStructureInputDTO createInput = new DataStructureInputDTO();
      createInput.setName("Data Structure For Update " + System.currentTimeMillis());
      createInput.setDescription("Test");
      createInput.setAssignments(Set.of(assignment1));

      ResponseEntity<DataStructureOutputDTO> createResponse = performCreate(createInput);
      UUID id = createResponse.getBody().getId();

      AssignmentScopedInputDTO assignment2 = new AssignmentScopedInputDTO();
      assignment2.setGroupId(groupId2);
      assignment2.setRoleId(roleId);

      DataStructureInputDTO updateInput = new DataStructureInputDTO();
      updateInput.setName(createInput.getName());
      updateInput.setDescription("Updated");
      updateInput.setAssignments(Set.of(assignment2));

      performUpdate(id, updateInput);

      ResponseEntity<List<AssignmentOutputDTO>> assignmentsResponse =
          send(
              ENDPOINT + "/" + id + "/assignments",
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<>() {});

      assertThat(assignmentsResponse.getBody()).hasSize(1);
      assertThat(assignmentsResponse.getBody().getFirst().getGroup().getId()).isEqualTo(groupId2);
    }

    @Test
    @DisplayName(
        "Should replace assignments of a data structure whose version is released via PATCH")
    void shouldReplaceAssignmentsOfDataStructureWithReleasedVersionViaPatch() {
      UUID groupId1 = createTestGroup();
      UUID groupId2 = createTestGroup();
      UUID roleId = createTestRole();

      AssignmentScopedInputDTO assignment1 = new AssignmentScopedInputDTO();
      assignment1.setGroupId(groupId1);
      assignment1.setRoleId(roleId);

      DataStructureInputDTO createInput = createValidInput();
      createInput.setAssignments(Set.of(assignment1));
      UUID id = performCreate(createInput).getBody().getId();

      portalData.dataStructureVersion(
          dataStructureRepository.findById(id).orElseThrow(),
          b -> b.dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE));

      AssignmentScopedInputDTO assignment2 = new AssignmentScopedInputDTO();
      assignment2.setGroupId(groupId2);
      assignment2.setRoleId(roleId);

      ResponseEntity<DataStructureOutputDTO> response =
          performPatch(id, Map.of("assignments", Set.of(assignment2)));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

      ResponseEntity<List<AssignmentOutputDTO>> assignmentsResponse =
          send(
              ENDPOINT + "/" + id + "/assignments",
              HttpMethod.GET,
              new HttpEntity<>(createAuthHeaders()),
              new ParameterizedTypeReference<>() {});

      assertThat(assignmentsResponse.getBody()).hasSize(1);
      assertThat(assignmentsResponse.getBody().getFirst().getGroup().getId()).isEqualTo(groupId2);
    }
  }

  @Nested
  @DisplayName("InUse Guard Tests")
  class InUseGuardTests {

    private UUID inUseDataStructureId;

    @BeforeEach
    void setupInUseDataStructure() {
      performAdditionalCleanup();

      DataStructure ds =
          portalData.dataStructure(b ->
              b.name("InUse Data Structure")
                  .description("Data structure with a version referenced by a DataSource"));
      inUseDataStructureId = ds.getId();

      DataStructureVersion version =
          portalData.dataStructureVersion(
              ds,
              b ->
                  b.version("1.0.0")
                      .dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE)
                      .modelName("InUse Model"));

      portalData.dataSource(
          b -> b.dataSourceStatus(DataSourceStatus.AVAILABLE).dataStructureVersion(version));
    }

    @Test
    @DisplayName("Should return 409 when deleting in-use data structure")
    void shouldReturn409WhenDeletingInUseDataStructure() {
      ResponseEntity<Void> response = performDelete(inUseDataStructureId);

      assertThat(response.getStatusCode())
          .as("Should return CONFLICT status")
          .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("Should return inUse=true in output DTO when DataSource references a version")
    void shouldReturnInUseTrueInOutputDTO() {
      ResponseEntity<DataStructureOutputDTO> response = performGetById(inUseDataStructureId);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().isInUse())
          .as("inUse should be true when a DataSource references a version")
          .isTrue();
      assertThat(response.getBody().isInUseByReleased())
          .as("inUseByReleased should be true when an AVAILABLE DataSource pins a version")
          .isTrue();
    }

    @Test
    @DisplayName("Should report inUse and inUseByReleased on each version row")
    void shouldReportUsageOnEachVersionRow() {
      DataStructure ds = portalData.dataStructure();
      DataStructureVersion releasedUse =
          portalData.dataStructureVersion(
              ds, b -> b.dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE));
      DataStructureVersion draftUse =
          portalData.dataStructureVersion(
              ds, b -> b.dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE));
      DataStructureVersion unused =
          portalData.dataStructureVersion(
              ds, b -> b.dataStructureVersionStatus(DataStructureVersionStatus.DRAFT));
      portalData.dataSource(
          b -> b.dataSourceStatus(DataSourceStatus.AVAILABLE).dataStructureVersion(releasedUse));
      portalData.dataSource(
          b -> b.dataSourceStatus(DataSourceStatus.DRAFT).dataStructureVersion(draftUse));

      ResponseEntity<DataStructureOutputDTO> response = performGetById(ds.getId());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getDataStructureVersions())
          .extracting(
              DataStructureVersionUsageSummaryDTO::getId,
              DataStructureVersionUsageSummaryDTO::getDataStructureId,
              DataStructureVersionUsageSummaryDTO::isInUse,
              DataStructureVersionUsageSummaryDTO::isInUseByReleased)
          .containsExactlyInAnyOrder(
              tuple(releasedUse.getId(), ds.getId(), true, true),
              tuple(draftUse.getId(), ds.getId(), true, false),
              tuple(unused.getId(), ds.getId(), false, false));
    }

    @Test
    @DisplayName("Should return inUse=false when no DataSource references any version")
    void shouldReturnInUseFalseWhenNoDataSourceReferences() {
      DataStructure ds =
          portalData.dataStructure(
              b -> b.name("Not InUse Data Structure").description("No DataSources reference this"));

      ResponseEntity<DataStructureOutputDTO> response = performGetById(ds.getId());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody()).isNotNull();
      assertThat(response.getBody().isInUse())
          .as("inUse should be false when no DataSource references any version")
          .isFalse();
    }
  }

  @Nested
  @DisplayName("Create from a version")
  class CreateFromVersion {

    private static final String NS = "urn:core:platform:civitas:";

    @BeforeEach
    void mayReadEveryDataStructure() throws Exception {
      Group caller =
          portalData.groupOf(JWTParser.parse(getValidAccessToken()).getJWTClaimsSet().getSubject());
      portalData.assignment(caller, portalData.role(RoleDefault.DATA_ARCHITECT));
    }

    private ResponseEntity<String> call(HttpMethod method, String path, Object body) {
      return send(path, method, new HttpEntity<>(body, createAuthHeaders()), String.class);
    }

    private JsonNode json(ResponseEntity<String> response) {
      return mapper.readTree(response.getBody());
    }

    private UUID createStructure(String name) {
      return UUID.fromString(
          json(call(HttpMethod.POST, ENDPOINT, Map.of("name", name, "description", "source")))
              .get("id")
              .asString());
    }

    private UUID firstVersionOf(UUID structure) {
      return dataStructureVersionRepository
          .findAllByDataStructure_IdIn(List.of(structure))
          .getFirst()
          .getId();
    }

    private UUID newVersion(UUID structure) {
      return UUID.fromString(
          json(call(
                  HttpMethod.POST,
                  ENDPOINT + "/" + structure + "/versions",
                  Map.of("versionIncrement", "MAJOR")))
              .get("id")
              .asString());
    }

    private void save(UUID structure, UUID version, Map<String, Object> body) {
      Map<String, Object> withDescription = new LinkedHashMap<>(Map.of("description", "source"));
      withDescription.putAll(body);
      assertThat(
              call(
                      HttpMethod.PUT,
                      ENDPOINT + "/" + structure + "/versions/" + version,
                      withDescription)
                  .getStatusCode())
          .isEqualTo(HttpStatus.OK);
    }

    private JsonNode version(UUID structure, UUID version) {
      return json(call(HttpMethod.GET, ENDPOINT + "/" + structure + "/versions/" + version, null));
    }

    private JsonNode stored(String urn) {
      return mapper.valueToTree(gateway.fetchStoredModel(urn).orElseThrow().content());
    }

    private String member(UUID structure, String key) {
      return NS + "element:common:" + UrnParser.memberId(structure, key);
    }

    private ResponseEntity<String> createFrom(UUID sourceVersionId) {
      return createFrom(sourceVersionId, Map.of());
    }

    private ResponseEntity<String> createFrom(UUID sourceVersionId, Map<String, Object> more) {
      UUID source =
          dataStructureVersionRepository
              .findById(sourceVersionId)
              .orElseThrow()
              .getDataStructure()
              .getId();
      return createFrom(source, sourceVersionId, more);
    }

    private ResponseEntity<String> createFrom(
        UUID dataStructureId, UUID versionId, Map<String, Object> more) {
      Map<String, Object> body = new LinkedHashMap<>(more);
      body.put("name", "Copy");
      body.put("description", "A copy");
      return call(
          HttpMethod.POST,
          ENDPOINT
              + "/"
              + dataStructureId
              + "/versions/"
              + versionId
              + "/duplicate-as-datastructure",
          body);
    }

    private UUID created(ResponseEntity<String> response) {
      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      return UUID.fromString(json(response).get("id").asString());
    }

    private UUID createdVersion(ResponseEntity<String> response) {
      return UUID.fromString(
          json(response).path("dataStructureVersions").path(0).get("id").asString());
    }

    private List<Long> rowCounts() {
      JdbcClient jdbc = JdbcClient.create(dataSource);
      return Stream.of("data_structures", "data_structure_versions", "model_forge.artifact")
          .map(table -> jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single())
          .toList();
    }

    /** A model in the shape the data structure editor exports. */
    private Map<String, Object> model(String root, Map<String, Object> defs) {
      Map<String, Object> model = new LinkedHashMap<>();
      model.put("title", root);
      model.put("$ref", "#/$defs/" + root);
      model.put("$defs", defs);
      return model;
    }

    private Map<String, Object> object(Map<String, Object> properties) {
      return Map.of("type", "object", "properties", properties);
    }

    /** A data structure whose version lists Person, which embeds the own Address. */
    private UUID personAndAddress(UUID structure, UUID version) {
      save(
          structure,
          version,
          Map.of(
              "model",
              model(
                  "Person",
                  Map.of(
                      "Person", object(Map.of("home", Map.of("$ref", "#/$defs/Address"))),
                      "Address", object(Map.of("street", Map.of("type", "string")))))));
      return version;
    }

    @Test
    void createFromVersion_copiesExactlyTheSelectedVersion() {
      UUID other = createStructure("Other");
      save(
          other,
          firstVersionOf(other),
          Map.of("model", model("OtherRoot", Map.of("OtherRoot", object(Map.of())))));
      String otherPin = version(other, firstVersionOf(other)).get("modelUrn").asString();
      String otherMember = stored(otherPin).path("$defs").path("OtherRoot").path("$ref").asString();
      UUID source = createStructure("Source");
      UUID selected = firstVersionOf(source);
      save(
          source,
          selected,
          Map.of(
              "description", "Selected version",
              "modelName", "SourceModel",
              "importedStructureUrns", List.of(otherPin),
              "styles", Map.of("nodePositions", Map.of("Person", Map.of("x", 1, "y", 2))),
              "model",
                  model(
                      "Person",
                      Map.of(
                          "Person",
                              object(
                                  Map.of(
                                      "home", Map.of("$ref", "#/$defs/Address"),
                                      "other", Map.of("$ref", otherMember))),
                          "Address", object(Map.of("street", Map.of("type", "string")))))));
      personAndAddress(source, newVersion(source));
      JsonNode selectedVersion = version(source, selected);

      ResponseEntity<String> response = createFrom(selected);

      UUID copy = created(response);
      assertThat(response.getHeaders().getLocation().getPath()).endsWith(ENDPOINT + "/" + copy);
      JsonNode rows = json(response).get("dataStructureVersions");
      assertThat(rows).hasSize(1);
      assertThat(rows.get(0).get("version").asString()).isEqualTo("1.0.0");
      assertThat(rows.get(0).get("dataStructureVersionStatus").asString()).isEqualTo("DRAFT");
      assertThat(rows.get(0).get("description").asString()).isEqualTo("Selected version");
      assertThat(rows.get(0).get("inUse").asBoolean()).isFalse();
      assertThat(json(response).get("inUse").asBoolean()).isFalse();
      JsonNode copied = version(copy, createdVersion(response));
      assertThat(copied.get("modelName")).isEqualTo(selectedVersion.get("modelName"));
      assertThat(copied.get("importedStructureUrns"))
          .isEqualTo(selectedVersion.get("importedStructureUrns"));
      assertThat(copied.get("styles")).isEqualTo(selectedVersion.get("styles"));
      assertThat(copied.get("modelUrn").asString())
          .isEqualTo(NS + "datastructure:common:" + copy + ":1.0.0");
      ObjectNode expected =
          (ObjectNode)
              mapper.readTree(
                  mapper
                      .writeValueAsString(selectedVersion.get("model"))
                      .replace(
                          NS + "datastructure:common:" + source,
                          NS + "datastructure:common:" + copy)
                      .replace(member(source, "Person"), member(copy, "Person"))
                      .replace(member(source, "Address"), member(copy, "Address")));
      expected.put("title", "Copy");
      assertThat(copied.get("model")).isEqualTo(expected);
      assertThat(stored(member(copy, "Person") + ":1.0.0").at("/properties/other/$ref").asString())
          .isEqualTo(otherMember);
    }

    @Test
    void createFromVersion_namesTheModelAfterTheNewDataStructure() {
      UUID source = createStructure("Source");
      UUID copy = created(createFrom(personAndAddress(source, firstVersionOf(source))));

      assertThat(stored(NS + "datastructure:common:" + copy + ":1.0.0").get("title").asString())
          .isEqualTo("Copy");
    }

    @Test
    void createFromVersion_takesTheTypeOfTheSourceDataStructure() {
      UUID source = createStructure("Source");
      DataStructure adapted = dataStructureRepository.findById(source).orElseThrow();
      adapted.setType(DataStructureType.ADAPTED);
      dataStructureRepository.save(adapted);

      ResponseEntity<String> response = createFrom(firstVersionOf(source));

      assertThat(json(response).get("type").asString()).isEqualTo("ADAPTED");
      assertThat(dataStructureRepository.findById(created(response)).orElseThrow().getType())
          .isEqualTo(DataStructureType.ADAPTED);
    }

    @Test
    void createFromVersion_mintsOwnElementsUnderTheNewId() {
      UUID source = createStructure("Source");
      UUID selected = personAndAddress(source, firstVersionOf(source));
      String sourcePin = version(source, selected).get("modelUrn").asString();
      JsonNode sourceModel = stored(sourcePin);
      String sourcePerson = sourceModel.path("$defs").path("Person").path("$ref").asString();
      JsonNode sourcePersonContent = stored(sourcePerson);

      ResponseEntity<String> response = createFrom(selected);
      UUID copy = created(response);

      JsonNode copied = stored(NS + "datastructure:common:" + copy + ":1.0.0");
      assertThat(copied.path("$defs").path("Person").path("$ref").asString())
          .isEqualTo(member(copy, "Person") + ":1.0.0");
      assertThat(stored(member(copy, "Person") + ":1.0.0").at("/properties/home/$ref").asString())
          .startsWith(member(copy, "Address"));
      save(
          copy,
          createdVersion(response),
          Map.of("model", model("Person", Map.of("Person", object(Map.of())))));

      assertThat(stored(sourcePin)).isEqualTo(sourceModel);
      assertThat(stored(sourcePerson)).isEqualTo(sourcePersonContent);
    }

    @Test
    void createFromVersion_keepsReferencesToOtherDataStructuresPinned() {
      UUID other = createStructure("Other");
      save(
          other,
          firstVersionOf(other),
          Map.of("model", model("OtherRoot", Map.of("OtherRoot", object(Map.of())))));
      String otherMember =
          stored(version(other, firstVersionOf(other)).get("modelUrn").asString())
              .path("$defs")
              .path("OtherRoot")
              .path("$ref")
              .asString();
      UUID source = createStructure("Source");
      save(
          source,
          firstVersionOf(source),
          Map.of(
              "model",
              model(
                  "Person",
                  Map.of("Person", object(Map.of("other", Map.of("$ref", otherMember)))))));

      UUID copy = created(createFrom(firstVersionOf(source)));

      assertThat(gateway.foreignReferencesOf(copy, NS + "datastructure:common:" + copy + ":1.0.0"))
          .containsExactly(
              new ModelRegistryGateway.ModelReference(
                  UrnParser.logicalUrn(otherMember),
                  ModelRegistryGateway.ModelReference.Kind.EMBEDDED_PINNED,
                  NS + "datastructure:common:" + other));
      assertThat(stored(member(copy, "Person") + ":1.0.0").at("/properties/other/$ref").asString())
          .isEqualTo(otherMember);
    }

    // Guards against a copy that still shares the source's Elements, which would block the delete.
    @Test
    void createFromVersion_leavesTheSourceDeletable() {
      UUID source = createStructure("Source");
      created(createFrom(personAndAddress(source, firstVersionOf(source))));

      assertThat(call(HttpMethod.DELETE, ENDPOINT + "/" + source, null).getStatusCode())
          .isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void createFromVersion_withAnAliasedOwnElement_leavesTheSourceVersionDeletable() {
      UUID source = createStructure("Source");
      UUID selected = personAndAddress(source, firstVersionOf(source));
      newVersion(source);
      String address =
          stored(version(source, selected).get("modelUrn").asString())
              .path("$defs")
              .path("Address")
              .path("$ref")
              .asString();
      save(
          source,
          selected,
          Map.of(
              "model",
              model(
                  "Person",
                  Map.of(
                      "Person", object(Map.of("home", Map.of("$ref", "#/$defs/Address"))),
                      "Address", object(Map.of("street", Map.of("type", "string"))),
                      "BillingAddress", Map.of("$ref", address)))));

      UUID copy = created(createFrom(selected));

      JsonNode copied = stored(NS + "datastructure:common:" + copy + ":1.0.0");
      assertThat(copied.path("$defs").path("Address").path("$ref").asString())
          .isEqualTo(member(copy, "Address") + ":1.0.0");
      assertThat(copied.path("$defs").path("BillingAddress").path("$ref").asString())
          .isEqualTo(member(copy, "Address") + ":1.0.0");
      assertThat(
              call(HttpMethod.DELETE, ENDPOINT + "/" + source + "/versions/" + selected, null)
                  .getStatusCode())
          .isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void createFromVersion_ofACopy_copiesItsOwnElementsAgain() {
      UUID source = createStructure("Source");
      UUID first = firstVersionOf(source);
      save(
          source,
          first,
          Map.of(
              "model",
              model(
                  "Address",
                  Map.of(
                      "Address", object(Map.of("street", Map.of("type", "string"))),
                      "Country", Map.of("type", "string")))));
      JsonNode firstModel = stored(version(source, first).get("modelUrn").asString());
      UUID second = newVersion(source);
      save(
          source,
          second,
          Map.of(
              "model",
              model(
                  "Person",
                  Map.of(
                      "Person",
                      object(
                          Map.of(
                              "country",
                              Map.of("$ref", firstModel.at("/$defs/Country/$ref").asString()))),
                      "BillingAddress",
                      Map.of("$ref", firstModel.at("/$defs/Address/$ref").asString())))));
      ResponseEntity<String> firstCopy = createFrom(second);
      UUID copy = created(firstCopy);

      UUID copyOfCopy = created(createFrom(createdVersion(firstCopy)));

      JsonNode copied = stored(NS + "datastructure:common:" + copyOfCopy + ":1.0.0");
      assertThat(copied.path("$defs").propertyNames())
          .containsExactlyInAnyOrder("Person", "BillingAddress", "Country");
      copied
          .path("$defs")
          .properties()
          .forEach(entry -> {
            assertThat(entry.getValue().path("$ref").asString())
                .isEqualTo(member(copyOfCopy, entry.getKey()) + ":1.0.0");
            assertThat(entry.getValue().path("$ref").asString()).doesNotContain(copy.toString());
          });
    }

    @Test
    void createFromVersion_copiesAnAvailableVersion() {
      UUID source = createStructure("Source");
      UUID selected = firstVersionOf(source);
      save(source, selected, Map.of("model", model("Person", Map.of("Person", object(Map.of())))));
      assertThat(
              call(
                      HttpMethod.POST,
                      ENDPOINT + "/" + source + "/versions/" + selected + "/release",
                      null)
                  .getStatusCode())
          .isEqualTo(HttpStatus.OK);

      ResponseEntity<String> response = createFrom(selected);

      created(response);
      assertThat(
              json(response)
                  .path("dataStructureVersions")
                  .path(0)
                  .get("dataStructureVersionStatus")
                  .asString())
          .isEqualTo("DRAFT");
    }

    @Test
    void createFromVersion_copiesAnEmptyModel() {
      UUID source = createStructure("Source");

      ResponseEntity<String> response = createFrom(firstVersionOf(source));

      assertThat(json(response).path("dataStructureVersions")).hasSize(1);
      created(response);
    }

    @Test
    void createFromVersion_appliesRequestAssignmentsOnly() {
      UUID requested = portalData.group().getId();
      UUID role = portalData.role(b -> b.roleType(RoleType.DATA)).getId();
      UUID source = createStructure("Source");
      portalData.assignment(
          portalData.group(),
          portalData.role(RoleDefault.DATA_STEWARD),
          dataStructureRepository.findById(source).orElseThrow());

      UUID copy =
          created(
              createFrom(
                  firstVersionOf(source),
                  Map.of("assignments", List.of(Map.of("groupId", requested, "roleId", role)))));

      assertThat(json(call(HttpMethod.GET, ENDPOINT + "/" + copy + "/assignments", null)))
          .singleElement()
          .satisfies(assignment ->
              assertThat(assignment.path("group").get("id").asString())
                  .isEqualTo(requested.toString()));
    }

    @Test
    void createFromVersion_unknownVersion_answers404AndWritesNothing() {
      UUID source = createStructure("Source");
      List<Long> before = rowCounts();

      ResponseEntity<String> response = createFrom(source, UUID.randomUUID(), Map.of());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(rowCounts()).isEqualTo(before);
    }

    @Test
    void createFromVersion_withAModelGoneFromTheRegistry_answers409AndWritesNothing() {
      DataStructure source = portalData.dataStructure();
      DataStructureVersion gone =
          portalData.dataStructureVersion(
              source, b -> b.modelUrn(NS + "datastructure:common:" + source.getId() + ":1.0.0"));
      List<Long> before = rowCounts();

      ResponseEntity<String> response = createFrom(gone.getId());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(rowCounts()).isEqualTo(before);
    }

    @Test
    void createFromVersion_ofARootElementVersion_copiesItAsTheRootOfTheNewDataStructure() {
      DataStructureVersion rootElement =
          portalData.attachModel(
              portalData.dataStructureVersion(portalData.dataStructure()),
              portalData.dataStructureVersionModel("Legacy"));

      UUID copy = created(createFrom(rootElement.getId()));

      JsonNode copied = stored(NS + "datastructure:common:" + copy + ":1.0.0");
      assertThat(copied.path("$ref").asString()).isEqualTo(member(copy, "Legacy") + ":1.0.0");
      assertThat(stored(member(copy, "Legacy") + ":1.0.0").path("type").asString())
          .isEqualTo("object");
    }

    @Test
    void createFromVersion_ofARootElementSavedFromTheEditor_copiesTheSavedLibrary() {
      DataStructureVersion rootElement =
          portalData.attachModel(
              portalData.dataStructureVersion(portalData.dataStructure()),
              portalData.dataStructureVersionModel("Legacy"));
      UUID source = rootElement.getDataStructure().getId();
      save(
          source,
          rootElement.getId(),
          Map.of(
              "model",
              model(
                  "Person",
                  Map.of(
                      "Person", object(Map.of("home", Map.of("$ref", "#/$defs/Address"))),
                      "Address", object(Map.of())))));
      String sourcePin = version(source, rootElement.getId()).get("modelUrn").asString();
      assertThat(sourcePin).contains(":element:");
      JsonNode sourceModel = stored(sourcePin);

      UUID copy = created(createFrom(rootElement.getId()));

      assertThat(stored(NS + "datastructure:common:" + copy + ":1.0.0").path("$ref").asString())
          .isEqualTo(member(copy, "Person"));
      assertThat(stored(member(copy, "Person") + ":1.0.0").at("/properties/home/$ref").asString())
          .startsWith(member(copy, "Address"));
      assertThat(stored(sourcePin)).isEqualTo(sourceModel);
    }

    @Test
    void createFromVersion_leavesTheSourceUnchanged() {
      UUID source = createStructure("Source");
      UUID selected = personAndAddress(source, firstVersionOf(source));
      JsonNode structureBefore = json(call(HttpMethod.GET, ENDPOINT + "/" + source, null));
      JsonNode versionBefore = version(source, selected);

      created(createFrom(selected));

      assertThat(json(call(HttpMethod.GET, ENDPOINT + "/" + source, null)))
          .isEqualTo(structureBefore);
      assertThat(version(source, selected)).isEqualTo(versionBefore);
    }
  }

  private DataStructure dataStructureWithReleasedVersion() {
    DataStructure dataStructure = portalData.dataStructure();
    portalData.dataStructureVersion(
        dataStructure,
        b ->
            b.version("1.0.0")
                .dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE)
                .modelName("Released Model"));
    return dataStructure;
  }
}
