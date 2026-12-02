package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jwt.JWTParser;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.RoleDefault;
import de.civitascore.portal.model.embedded.VisualizationType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.input.DashboardInputDTO;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import de.civitascore.portal.repository.AssignmentRepository;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.util.RestPage;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

@DisplayName("Visualization Controller Integration Tests")
class VisualizationControllerIntegrationTest
    extends BaseControllerIntegrationTest<DashboardInputDTO, DashboardOutputDTO> {

  @Autowired protected PortalTestDataFactory portalData;
  @Autowired private DashboardRepository dashboardRepository;
  @Autowired private DataSetRepository dataSetRepository;

  @Autowired private AssignmentRepository assignmentRepository;

  private UUID dataSetId;
  private Assignment editorGrant;

  /**
   * The test user edits dashboards tenant-wide, so it also sees drafts. A reader without this right
   * sees only published dashboards (see {@link
   * #listVisualizations_reader_seesOnlyPublishedDashboards()}).
   */
  @BeforeEach
  void grantDashboardEditRight() throws Exception {
    String subject = JWTParser.parse(getValidAccessToken()).getJWTClaimsSet().getSubject();
    editorGrant =
        portalData.assignment(
            portalData.groupOf(subject), portalData.role(RoleDefault.DATA_ARCHITECT));
  }

  private void ensurePrerequisites() {
    if (dataSetId == null || dataSetRepository.findById(dataSetId).isEmpty()) {
      DataSet ds = portalData.dataSet();
      dataSetId = ds.getId();
    }
  }

  @Override
  protected String getEndpointPath() {
    ensurePrerequisites();
    return "/datasets/" + dataSetId + "/visualizations";
  }

  @Override
  protected void performAdditionalCleanup() {
    dashboardRepository.deleteAll();
    portalData.cleanAll();
    dataSetId = null;
  }

  @Override
  protected DashboardInputDTO createValidInput() {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setName("Traffic Dashboard");
    input.setDescription("city traffic");
    return input;
  }

  @Override
  protected DashboardInputDTO createInvalidInput() {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setName(""); // @NotBlank violation
    return input;
  }

  @Override
  protected DashboardInputDTO createUpdateInput() {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setName("Traffic Dashboard v2");
    return input;
  }

  @Override
  protected ParameterizedTypeReference<DashboardOutputDTO> getOutputTypeReference() {
    return new ParameterizedTypeReference<>() {};
  }

  @Override
  protected ParameterizedTypeReference<RestPage<DashboardOutputDTO>> getPageTypeReference() {
    return new ParameterizedTypeReference<>() {};
  }

  @Override
  protected UUID getIdFromOutput(DashboardOutputDTO output) {
    return output.getId();
  }

  // Visualizations are replace-only.
  @Override
  protected Set<HttpMethod> unservedItemMethods() {
    return Set.of(HttpMethod.PATCH);
  }

  // ── Dashboard-specific tests ───────────────────────────────────────────────

  @Test
  @DisplayName("Create sets dataSetId and visualizationType=DASHBOARD")
  void createVisualization_validInput_returnsDiscriminatorAndDataSet() {
    ensurePrerequisites();
    ResponseEntity<DashboardOutputDTO> response = performCreate(createValidInput());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    DashboardOutputDTO body = response.getBody();
    assertThat(body).isNotNull();
    assertThat(body.getDataSetId()).isEqualTo(dataSetId);
    assertThat(body.getVisualizationType()).isEqualTo(VisualizationType.DASHBOARD);
  }

  @Test
  @DisplayName("DELETE hard-deletes: row is physically gone and GET by id returns 404")
  void deleteVisualization_existingDashboard_removesTheRow() {
    UUID id = createTestEntity();

    ResponseEntity<Void> deleteResponse = performDelete(id);
    assertThat(deleteResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

    ResponseEntity<ProblemDetail> getResponse =
        exchangeForProblem(getEndpointPath() + "/" + id, HttpMethod.GET, createAuthHeaders(), null);
    assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  @DisplayName("GET /{id} under a foreign dataSetId returns 404")
  void getVisualization_foreignDataSet_returns404() {
    UUID id = createTestEntity();
    UUID foreignDataSetId = UUID.randomUUID();

    ResponseEntity<ProblemDetail> response =
        exchangeForProblem(
            "/datasets/" + foreignDataSetId + "/visualizations/" + id,
            HttpMethod.GET,
            createAuthHeaders(),
            null);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  @DisplayName("Deleted dashboard is absent from the collection list (row physically removed)")
  void listVisualizations_deletedDashboard_isAbsent() {
    UUID id = createTestEntity();

    ResponseEntity<Void> deleteResponse = performDelete(id);
    assertThat(deleteResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

    ResponseEntity<RestPage<DashboardOutputDTO>> listResponse = performGetAll();
    assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(listResponse.getBody()).isNotNull();
    List<UUID> ids =
        listResponse.getBody().getContent().stream().map(DashboardOutputDTO::getId).toList();
    assertThat(ids).doesNotContain(id);
  }

  @Test
  @DisplayName("GET collection under a foreign dataSetId returns an empty page (spec filter)")
  void listVisualizations_foreignDataSet_returnsEmptyPage() {
    createTestEntity(); // belongs to this.dataSetId, not the foreign one queried below

    UUID foreignDataSetId = UUID.randomUUID();
    ResponseEntity<RestPage<DashboardOutputDTO>> response =
        exchange(
            buildUri("/datasets/" + foreignDataSetId + "/visualizations", Map.of()),
            HttpMethod.GET,
            createAuthHeaders(),
            getPageTypeReference());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().getContent()).isEmpty();
  }

  @Test
  @DisplayName("A new dashboard is a draft; PUT publishes it and a PUT without released keeps it")
  void updateVisualization_releasedSentOrOmitted_publishesOrKeepsTheState() {
    ensurePrerequisites();
    ResponseEntity<DashboardOutputDTO> created = performCreate(createValidInput());
    assertThat(created.getBody()).isNotNull();
    assertThat(created.getBody().isReleased()).isFalse();
    UUID id = created.getBody().getId();

    DashboardInputDTO publish = createUpdateInput();
    publish.setReleased(true);
    ResponseEntity<DashboardOutputDTO> published = performUpdate(id, publish);
    assertThat(published.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(published.getBody()).isNotNull();
    assertThat(published.getBody().isReleased()).isTrue();
    assertThat(dashboardRepository.findById(id).orElseThrow().isReleased()).isTrue();

    ResponseEntity<DashboardOutputDTO> renamed = performUpdate(id, createUpdateInput());
    assertThat(renamed.getBody()).isNotNull();
    assertThat(renamed.getBody().isReleased()).isTrue();
  }

  @Test
  @DisplayName("PUT under a foreign dataSetId returns 404 and does not mutate the dashboard")
  void updateVisualization_foreignDataSet_returns404() {
    UUID id = createTestEntity();
    UUID foreignDataSetId = UUID.randomUUID();

    ResponseEntity<ProblemDetail> response =
        exchangeForProblem(
            "/datasets/" + foreignDataSetId + "/visualizations/" + id,
            HttpMethod.PUT,
            createAuthHeaders(),
            createUpdateInput());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(dashboardRepository.findById(id).orElseThrow().getName())
        .isEqualTo("Traffic Dashboard");
  }

  @Test
  @DisplayName("DELETE under a foreign dataSetId returns 404 and leaves the row in place")
  void deleteVisualization_foreignDataSet_returns404() {
    UUID id = createTestEntity();
    UUID foreignDataSetId = UUID.randomUUID();

    ResponseEntity<ProblemDetail> response =
        exchangeForProblem(
            "/datasets/" + foreignDataSetId + "/visualizations/" + id,
            HttpMethod.DELETE,
            createAuthHeaders(),
            null);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(dashboardRepository.findById(id)).isPresent();
  }

  private Dashboard saveDashboard(DataSet dataSet, String name) {
    return dashboardRepository.save(Dashboard.builder().name(name).dataSet(dataSet).build());
  }

  @Test
  @DisplayName("A reader without the edit right sees only published dashboards")
  void listVisualizations_reader_seesOnlyPublishedDashboards() {
    ensurePrerequisites();
    DataSet dataSet = dataSetRepository.findById(dataSetId).orElseThrow();
    Dashboard published =
        dashboardRepository.save(
            Dashboard.builder().name("published").dataSet(dataSet).released(true).build());
    Dashboard draft = saveDashboard(dataSet, "draft");
    assignmentRepository.delete(editorGrant);

    ResponseEntity<RestPage<DashboardOutputDTO>> list =
        exchange(
            getEndpointPath() + "?size=100",
            HttpMethod.GET,
            createAuthHeaders(),
            null,
            getPageTypeReference());
    assertThat(list.getBody().getContent())
        .extracting(DashboardOutputDTO::getName)
        .containsExactly("published");
    assertThat(performGetById(published.getId()).getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(performGetById(draft.getId()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }
}
