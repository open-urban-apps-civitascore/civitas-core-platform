package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.messaging.saga.SagaResultPayload;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.embedded.RoleType;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Group;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.entity.Role;
import de.civitascore.portal.model.input.DataSetInputDTO;
import de.civitascore.portal.model.output.assembler.DataSetAssembler;
import de.civitascore.portal.repository.AssignmentRepository;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.repository.PipelineRepository;
import de.civitascore.portal.security.dto.PrincipalUserDetails;
import de.civitascore.portal.service.removal.RemovalNotConfirmedException;
import de.civitascore.portal.util.InvalidInputException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@DisplayName("DataSet Service Integration Tests")
class DataSetServiceIntegrationTest extends BaseKeycloakIntegrationTest {

  @Autowired private DataSetService dataSetService;
  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataSetRepository dataSetRepository;
  @Autowired private DataSinkRepository dataSinkRepository;
  @Autowired private DataSinkService dataSinkService;
  @Autowired private LayerRepository layerRepository;
  @Autowired private PipelineRepository pipelineRepository;

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  /** Helper method to create a sample styles map for Pipeline. */
  private Map<String, Object> createSampleStyles() {
    Map<String, Object> styles = new HashMap<>();
    styles.put("nodes", List.of(Map.of("id", "1", "type", "input")));
    styles.put("edges", List.of());
    Map<String, Object> viewport = new HashMap<>();
    viewport.put("x", 0);
    viewport.put("y", 0);
    viewport.put("zoom", 1);
    styles.put("viewport", viewport);
    return styles;
  }

  /**
   * Helper method to create a sample CORE Pipeline model map. The stored model is validated against
   * pipeline.schema.json (top-level {@code nodes}/{@code edges} required; Model Forge stamps {@code
   * $schema}/{@code id}), so the fixture emits a clean, schema-valid document.
   */
  private Map<String, Object> createSampleModel() {
    Map<String, Object> model = new HashMap<>();
    model.put(
        "nodes",
        List.of(
            Map.of("id", "start-1", "kind", "start", "label", "Start"),
            Map.of("id", "end-1", "kind", "end", "label", "End")));
    model.put("edges", List.of(Map.of("id", "edge-1", "source", "start-1", "target", "end-1")));
    return model;
  }

  @Test
  @Transactional
  @DisplayName("Should retrieve dataset with all relationships")
  void getDataSetWithRelationships() {
    DataSet dataSet = createInitialDataSet();
    UUID dataSetId = dataSet.getId();

    Pipeline pipeline1 = createPipelineForDataSet(dataSet, "Pipeline 1");
    Pipeline pipeline2 = createPipelineForDataSet(dataSet, "Pipeline 2");
    dataSet.getPipelines().addAll(Set.of(pipeline1, pipeline2));

    Assignment assignment1 = createAssignmentForDataSet(dataSet, "Test Assignment 1");
    Assignment assignment2 = createAssignmentForDataSet(dataSet, "Test Assignment 2");
    dataSet.getAssignments().addAll(Set.of(assignment1, assignment2));

    dataSet = dataSetRepository.save(dataSet);

    Optional<DataSet> retrievedDataSetOpt = dataSetService.findById(dataSet.getId());

    assertThat(retrievedDataSetOpt).isPresent();
    DataSet retrievedDataSet = retrievedDataSetOpt.get();

    assertThat(retrievedDataSet.getId()).isEqualTo(dataSet.getId());
    assertThat(retrievedDataSet.getName()).isEqualTo(dataSet.getName());
    assertThat(retrievedDataSet.getDescription()).isEqualTo(dataSet.getDescription());
    assertThat(retrievedDataSet.getDataSetStatus()).isEqualTo(DataSetStatus.DRAFT);

    assertThat(retrievedDataSet.getPipelines())
        .isNotNull()
        .hasSize(2)
        .extracting(Pipeline::getName)
        .containsExactlyInAnyOrder(pipeline1.getName(), pipeline2.getName());

    retrievedDataSet
        .getPipelines()
        .forEach(pipeline -> {
          assertThat(pipeline.getDataSet()).isNotNull();
          assertThat(pipeline.getDataSet().getId()).isEqualTo(dataSetId);
        });

    assertThat(retrievedDataSet.getAssignments())
        .isNotNull()
        .hasSize(2)
        .extracting(assignment -> assignment.getRole().getName())
        .containsExactlyInAnyOrder(
            assignment1.getRole().getName(), assignment2.getRole().getName());

    retrievedDataSet
        .getAssignments()
        .forEach(assignment -> {
          assertThat(assignment.getDataset()).isNotNull();
          assertThat(assignment.getDataset().getId()).isEqualTo(dataSetId);
        });
  }

  /**************
   * Helper methods to create test data with relationships
   *************/

  private SagaResultPayload sagaResultFor(UUID datasetId) {
    return new SagaResultPayload(
        datasetId.toString(), null, null, null, null, null, null, null, null, null);
  }

  private DataSet createInitialDataSet() {
    return portalData.dataSet(b -> b.description("Test dataset for relationship testing"));
  }

  private Pipeline createPipelineForDataSet(DataSet dataSet, String name) {
    DataSource ds1 = portalData.dataSource(b -> b.dataSourceStatus(DataSourceStatus.AVAILABLE));
    DataSource ds2 = portalData.dataSource(b -> b.dataSourceStatus(DataSourceStatus.AVAILABLE));
    DataSource ds3 = portalData.dataSource(b -> b.dataSourceStatus(DataSourceStatus.AVAILABLE));

    Pipeline pipeline =
        portalData.pipeline(
            dataSet,
            b ->
                b.name(name + "_" + System.currentTimeMillis())
                    .description("Test pipeline for " + name)
                    .dataSources(new HashSet<>(Set.of(ds1, ds2, ds3))));
    return portalData.attachPipelineDefinition(pipeline, createSampleModel(), createSampleStyles());
  }

  private Assignment createAssignmentForDataSet(DataSet dataSet, String roleName) {
    Group group = portalData.group(b -> b.description("Test group for " + roleName));
    Role role =
        portalData.role(b -> b.description("Test role for " + roleName).roleType(RoleType.DATA));

    return portalData.assignment(group, role, dataSet);
  }

  @Nested
  @DisplayName("Assignment PATCH replacement")
  class AssignmentPatchTests {

    @Autowired private DataSetAssembler dataSetAssembler;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AssignmentRepository assignmentRepository;

    /** An assignment change needs a caller; the roles here carry no permissions to check. */
    @BeforeEach
    void authenticateCaller() {
      PrincipalUserDetails caller =
          PrincipalUserDetails.builder().userId(UUID.randomUUID()).build();
      SecurityContextHolder.getContext()
          .setAuthentication(new UsernamePasswordAuthenticationToken(caller, null, List.of()));
    }

    @AfterEach
    void clearCaller() {
      SecurityContextHolder.clearContext();
    }

    /**
     * Faithfully reproduces the controller PATCH path: load current entity, map to input DTO, apply
     * the JSON-merge patch via Jackson's readerForUpdating, then update through the service.
     */
    private void patchAssignments(UUID datasetId, UUID groupId, UUID roleId) throws Exception {
      DataSet current = dataSetService.findByIdOrThrow(datasetId);
      DataSetInputDTO currentDto = dataSetAssembler.toInput(current);
      String patchJson =
          "{\"assignments\":[{\"groupId\":\"%s\",\"roleId\":\"%s\"}]}".formatted(groupId, roleId);
      DataSetInputDTO patched =
          objectMapper.readerForUpdating(currentDto).readValue(objectMapper.readTree(patchJson));
      dataSetService.update(datasetId, patched);
    }

    @Test
    @DisplayName("Removing role A and adding role B in one PATCH leaves only role B")
    void patchReplacesAssignmentRole() throws Exception {
      DataSet dataSet = portalData.dataSet();
      Group group = portalData.group();
      Role roleA = portalData.role(b -> b.roleType(RoleType.DATA));
      Role roleB = portalData.role(b -> b.roleType(RoleType.DATA));

      // Step 1: assign role A and save (PATCH with [A])
      patchAssignments(dataSet.getId(), group.getId(), roleA.getId());
      assertThat(
              assignmentRepository.findAllByScopeTypeAndDatasetId(
                  ScopeType.DATASET, dataSet.getId()))
          .extracting(a -> a.getRole().getId())
          .containsExactly(roleA.getId());

      // Step 2: remove role A, add role B in one PATCH (PATCH with [B])
      patchAssignments(dataSet.getId(), group.getId(), roleB.getId());

      assertThat(
              assignmentRepository.findAllByScopeTypeAndDatasetId(
                  ScopeType.DATASET, dataSet.getId()))
          .extracting(a -> a.getRole().getId())
          .containsExactly(roleB.getId());
    }

    @Test
    @DisplayName("Re-PATCHing the same role is idempotent and preserves the assignment id")
    void patchSameRoleIsIdempotent() throws Exception {
      DataSet dataSet = portalData.dataSet();
      Group group = portalData.group();
      Role roleA = portalData.role(b -> b.roleType(RoleType.DATA));

      patchAssignments(dataSet.getId(), group.getId(), roleA.getId());
      List<Assignment> first =
          assignmentRepository.findAllByScopeTypeAndDatasetId(ScopeType.DATASET, dataSet.getId());
      assertThat(first).hasSize(1);
      UUID assignmentId = first.get(0).getId();

      // Patch the identical assignment again — must not duplicate or violate the unique constraint.
      patchAssignments(dataSet.getId(), group.getId(), roleA.getId());
      List<Assignment> second =
          assignmentRepository.findAllByScopeTypeAndDatasetId(ScopeType.DATASET, dataSet.getId());

      assertThat(second).hasSize(1);
      assertThat(second.get(0).getId()).isEqualTo(assignmentId);
    }

    @Test
    @DisplayName(
        "Embedded DATA assignment inherits the parent entity's scope, never stays unscoped")
    void embeddedDataAssignmentInheritsDatasetScope() throws Exception {
      DataSet dataSet = portalData.dataSet();
      Group group = portalData.group();
      Role dataRole = portalData.role(b -> b.roleType(RoleType.DATA));

      patchAssignments(dataSet.getId(), group.getId(), dataRole.getId());

      assertThat(
              assignmentRepository.findAllByScopeTypeAndDatasetId(
                  ScopeType.DATASET, dataSet.getId()))
          .singleElement()
          .satisfies(a -> {
            assertThat(a.getGroup().getId()).isEqualTo(group.getId());
            assertThat(a.getRole().getId()).isEqualTo(dataRole.getId());
          });
    }
  }

  @Nested
  @DisplayName("Stage DataSet Tests")
  class StageDataSetTests {

    @Test
    @Transactional
    @DisplayName("Should mark dataset as ready with pipelines")
    void shouldStageDataSetWithPipelines() {
      DataSet dataSet = createInitialDataSet();
      Pipeline pipeline = createPipelineForDataSet(dataSet, "Pipeline for Stage");
      dataSet.getPipelines().add(pipeline);
      dataSet = dataSetRepository.save(dataSet);

      DataSet readyDataSet = dataSetService.stage(dataSet.getId());

      assertThat(readyDataSet.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
    }

    @Test
    @Transactional
    @DisplayName("Should throw InvalidInputException when marking already ready dataset as ready")
    void shouldThrowExceptionWhenMarkingReadyAlreadyReadyDataSet() {
      DataSet dataSet = createInitialDataSet();
      Pipeline pipeline = createPipelineForDataSet(dataSet, "Pipeline for Stage");
      dataSet.getPipelines().add(pipeline);
      dataSet = dataSetRepository.save(dataSet);

      DataSet readyDataSet = dataSetService.stage(dataSet.getId());
      UUID readyDataSetId = readyDataSet.getId();

      assertThatThrownBy(() -> dataSetService.stage(readyDataSetId))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Only DRAFT datasets can be staged");
    }

    @Test
    @Transactional
    @DisplayName(
        "Should throw InvalidInputException when marking dataset as ready without pipelines")
    void shouldThrowExceptionWhenMarkingReadyDataSetWithoutPipelines() {
      DataSet dataSet = createInitialDataSet();

      assertThatThrownBy(() -> dataSetService.stage(dataSet.getId()))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("DataSet must contain a Pipeline, a Data storage or a named API");
    }
  }

  @Nested
  @DisplayName("Delete With Layers Tests")
  class DeleteWithLayersTests {

    private DataSink postgisStorage(DataSet dataSet) {
      return portalData.dataSink(dataSet, null, s -> s.setDataSinkType(DataSinkType.POSTGIS));
    }

    private DataSinkTable tableOf(DataSink sink) {
      DataStructureVersion version =
          portalData.attachModel(
              portalData.dataStructureVersion(portalData.dataStructure()),
              portalData.dataStructureVersionModel("Road"));
      return portalData.table(sink, "roads", version.getModelUrn());
    }

    /**
     * Without a cascade from the table into its layers, the delete leaves the layers behind and
     * Hibernate nulls their non-null {@code data_sink_table_id}, rolling the whole transaction back
     * — the dataset then survives a saga whose infrastructure teardown already succeeded.
     */
    @Test
    @DisplayName(
        "Should remove layers together with their sink when a provisioned dataset is torn"
            + " down")
    void shouldRemoveLayersWithSinkOnSagaDeleteCompleted() {
      DataSet dataSet = createInitialDataSet();
      DataSink sink = postgisStorage(dataSet);
      Layer layer = portalData.layer(dataSet, tableOf(sink));

      dataSet.setDataSetStatus(DataSetStatus.READY);
      dataSet.setProvisioned(true);
      dataSet.setPendingSagaType(PendingSagaType.DELETE);
      dataSetRepository.save(dataSet);

      dataSetService.handleSagaCompleted(dataSet.getId(), sagaResultFor(dataSet.getId()));

      assertThat(layerRepository.findById(layer.getId())).isEmpty();
      assertThat(dataSinkRepository.findById(sink.getId())).isEmpty();
      assertThat(dataSetRepository.findById(dataSet.getId())).isEmpty();
    }

    @Test
    @DisplayName("Should remove a dataset that was never provisioned together with its layers")
    void shouldRemoveLayersWithSinkOnDirectDelete() {
      DataSet dataSet = createInitialDataSet();
      DataSink sink = postgisStorage(dataSet);
      Layer layer = portalData.layer(dataSet, tableOf(sink));

      dataSetService.deleteById(dataSet.getId());

      assertThat(layerRepository.findById(layer.getId())).isEmpty();
      assertThat(dataSinkRepository.findById(sink.getId())).isEmpty();
      assertThat(dataSetRepository.findById(dataSet.getId())).isEmpty();
    }
  }

  @Nested
  @DisplayName("Delete With Provisioned Sinks Tests")
  class DeleteWithProvisionedSinksTests {

    /** A teardown that skips provisioned sinks leaves a table that nothing can delete. */
    @Test
    @DisplayName(
        "Should remove a provisioned sink that refuses a standalone delete when its dataset is"
            + " torn down")
    void shouldRemoveProvisionedSinkOnSagaDeleteCompleted() {
      DataSet dataSet = portalData.dataSet(b -> b.dataSetStatus(DataSetStatus.DRAFT));
      Pipeline pipeline = portalData.pipeline(dataSet);
      DataSink sink = portalData.dataSink(dataSet, null);
      UUID id = dataSet.getId();

      completeSaga(id, DataSetStatus.AVAILABLE, PendingSagaType.CREATE);
      completeSaga(id, DataSetStatus.READY, PendingSagaType.UNRELEASE);
      dataSetService.unstage(id);

      assertThatThrownBy(() -> dataSinkService.deleteById(sink.getId()))
          .isInstanceOf(RemovalNotConfirmedException.class);
      assertThat(dataSinkRepository.findById(sink.getId())).isPresent();

      completeSaga(id, DataSetStatus.DRAFT, PendingSagaType.DELETE);

      assertThat(dataSinkRepository.findById(sink.getId())).isEmpty();
      assertThat(pipelineRepository.findById(pipeline.getId())).isEmpty();
      assertThat(dataSetRepository.findById(id)).isEmpty();
    }

    /** Stands in for the saga trigger, which needs a message broker this context does not run. */
    private void completeSaga(UUID id, DataSetStatus status, PendingSagaType type) {
      DataSet dataSet = dataSetRepository.findById(id).orElseThrow();
      dataSet.setDataSetStatus(status);
      dataSet.setPendingSagaType(type);
      dataSetRepository.save(dataSet);
      dataSetService.handleSagaCompleted(id, sagaResultFor(id));
    }
  }
}
