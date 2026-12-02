package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.DashboardMapper;
import de.civitascore.portal.mapper.DashboardMapperImpl;
import de.civitascore.portal.messaging.saga.DataSetSagaPublisher;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.input.DashboardInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.ModelRegistryGateway.ModelPin;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.problem.ProblemType;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.SagaInFlightException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

  @Mock private DashboardRepository dashboardRepository;
  @Mock private DashboardMapper dashboardMapper;
  @Mock private DataSetRepository dataSetRepository;
  @Mock private DataSetSagaPublisher sagaPublisher;
  @Mock private ModelRegistryGateway modelRegistryGateway;
  private DashboardService service;

  private UUID dataSetId;
  private DataSet dataSet;

  @BeforeEach
  void setUp() {
    service =
        new DashboardService(
            dashboardRepository,
            dashboardMapper,
            dataSetRepository,
            sagaPublisher,
            modelRegistryGateway,
            new DashboardModelStore(modelRegistryGateway, dashboardRepository));
    dataSetId = UUID.randomUUID();
    dataSet = new DataSet();
    dataSet.setId(dataSetId);
    dataSet.setManifestLogicalUrn("urn:core:platform:civitas:dataset:common:test");
    lenient()
        .when(
            modelRegistryGateway.storePayload(
                eq(PayloadKind.DASHBOARD), any(), any(), any(), any(), any(), any()))
        .thenReturn(
            new ModelPin(
                "urn:core:platform:civitas:dashboard:common:test",
                "urn:core:platform:civitas:dashboard:common:test:1.0.0",
                "1.0.0"));
  }

  @Test
  void postConvertToEntity_existingDataSet_bindsTheDataSet() {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setName("Traffic");
    input.setDataSetId(dataSetId);
    when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet));

    Dashboard result = service.postConvertToEntity(new Dashboard(), input);

    assertThat(result.getDataSet()).isEqualTo(dataSet);
  }

  @Test
  void postConvertToEntity_dataSetMissing_throwsNotFound() {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setName("Traffic");
    input.setDataSetId(dataSetId);
    when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.postConvertToEntity(new Dashboard(), input))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void findByIdAndDataSetOrThrow_otherDataSet_throwsNotFound() {
    UUID dashboardId = UUID.randomUUID();
    Dashboard dashboard = new Dashboard();
    dashboard.setId(dashboardId);
    dashboard.setDataSet(dataSet);
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));

    assertThatThrownBy(() -> service.findByIdAndDataSetOrThrow(dashboardId, UUID.randomUUID()))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void findByIdAndDataSetOrThrow_sameDataSet_returnsTheDashboard() {
    UUID dashboardId = UUID.randomUUID();
    Dashboard dashboard = new Dashboard();
    dashboard.setId(dashboardId);
    dashboard.setDataSet(dataSet);
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));

    assertThat(service.findByIdAndDataSetOrThrow(dashboardId, dataSetId)).isSameAs(dashboard);
  }

  @Test
  void findByIdAndDataSetOrThrow_dashboardWithoutDataSet_throwsNotFound() {
    UUID dashboardId = UUID.randomUUID();
    Dashboard dashboard = new Dashboard();
    dashboard.setId(dashboardId); // dataSet left null
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));

    assertThatThrownBy(() -> service.findByIdAndDataSetOrThrow(dashboardId, dataSetId))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void preProcessUpdateInput_otherDataSet_throwsNotFound() {
    Dashboard existing = new Dashboard();
    existing.setId(UUID.randomUUID());
    existing.setDataSet(dataSet);
    DashboardInputDTO input = new DashboardInputDTO();
    input.setDataSetId(UUID.randomUUID()); // a dataSet other than the one the dashboard is bound to

    assertThatThrownBy(() -> service.preProcessUpdateInput(input, existing))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void preProcessUpdateInput_sameDataSet_acceptsTheInput() {
    Dashboard existing = new Dashboard();
    existing.setId(UUID.randomUUID());
    existing.setDataSet(dataSet);
    DashboardInputDTO input = new DashboardInputDTO();
    input.setDataSetId(dataSetId); // matches the bound dataSet (the controller injects this)

    assertThat(service.preProcessUpdateInput(input, existing)).isSameAs(input);
  }

  @Test
  void postSave_availableDataSet_startsSyncSaga() {
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setProjectId("apisix-project-1"); // has engine infrastructure
    Dashboard dashboard = new Dashboard();
    dashboard.setDataSet(dataSet);

    service.postSave(dashboard, new DashboardInputDTO());

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    verify(dataSetRepository).save(dataSet);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void postSave_draftDataSet_startsNoSaga() {
    dataSet.setDataSetStatus(DataSetStatus.DRAFT);
    Dashboard dashboard = new Dashboard();
    dashboard.setDataSet(dataSet);

    service.postSave(dashboard, new DashboardInputDTO());

    assertThat(dataSet.getPendingSagaType()).isNull();
    verify(sagaPublisher, never()).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void postSave_dataSetWithoutManifest_throwsInvalidInput() {
    dataSet.setManifestLogicalUrn(null);
    Dashboard dashboard = new Dashboard();
    dashboard.setDataSet(dataSet);

    assertThatThrownBy(() -> service.postSave(dashboard, new DashboardInputDTO()))
        .isInstanceOf(InvalidInputException.class);
    verify(modelRegistryGateway, never())
        .storePayload(eq(PayloadKind.DASHBOARD), any(), any(), any(), any(), any(), any());
  }

  @Test
  void postSave_availableDataSetWithoutFrostProject_startsSyncSaga() {
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    // projectId left null: a dataset with only PostGIS sinks has no FROST project, but its
    // dashboards exist in the engine and must be synced.
    Dashboard dashboard = new Dashboard();
    dashboard.setDataSet(dataSet);

    service.postSave(dashboard, new DashboardInputDTO());

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void postSave_failedDashboardSyncsBefore_startsTheRetryFromZero() {
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setDashboardAccessStale(true);
    dataSet.setDashboardSyncAttempts(11);
    dataSet.setDashboardSyncNextAttemptAt(java.time.Instant.now());
    Dashboard dashboard = new Dashboard();
    dashboard.setDataSet(dataSet);

    service.postSave(dashboard, new DashboardInputDTO());

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    assertThat(dataSet.getDashboardSyncAttempts()).isZero();
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isNull();
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void postSave_sagaInFlight_throwsSagaInFlight() {
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setProjectId("apisix-project-1");
    dataSet.setPendingSagaType(PendingSagaType.CREATE); // a saga is already running
    Dashboard dashboard = new Dashboard();
    dashboard.setDataSet(dataSet);

    assertThatThrownBy(() -> service.postSave(dashboard, new DashboardInputDTO()))
        .isInstanceOf(SagaInFlightException.class);
    verify(modelRegistryGateway, never())
        .storePayload(eq(PayloadKind.DASHBOARD), any(), any(), any(), any(), any(), any());
    verify(sagaPublisher, never()).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void preProcessCreateInput_create_locksTheDataSetBeforeTheInsert() {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setDataSetId(dataSetId);

    service.preProcessCreateInput(input);

    verify(dataSetRepository).lockAndReadPendingSagaType(dataSetId);
    verify(dashboardRepository, never()).save(any());
  }

  @Test
  void preProcessCreateInput_sagaInFlight_throwsSagaInFlight() {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setDataSetId(dataSetId);
    when(dataSetRepository.lockAndReadPendingSagaType(dataSetId)).thenReturn("UPDATE");

    assertThatThrownBy(() -> service.preProcessCreateInput(input))
        .isInstanceOfSatisfying(
            SagaInFlightException.class,
            ex -> {
              assertThat(ex.type()).isEqualTo(ProblemType.SAGA_IN_FLIGHT);
              assertThat(ex.getPendingSagaType()).isEqualTo(PendingSagaType.UPDATE);
              assertThat(ex.getDataSetId()).isEqualTo(dataSetId);
            });
  }

  @Test
  void postSave_concurrentRequestStartedSaga_throwsSagaInFlight() {
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setProjectId("apisix-project-1");
    // Loaded before the concurrent request committed: the in-memory flag is still empty.
    dataSet.setPendingSagaType(null);
    when(dataSetRepository.lockAndReadPendingSagaType(dataSet.getId())).thenReturn("UPDATE");
    Dashboard dashboard = new Dashboard();
    dashboard.setDataSet(dataSet);

    assertThatThrownBy(() -> service.postSave(dashboard, new DashboardInputDTO()))
        .isInstanceOf(SagaInFlightException.class);
    verify(sagaPublisher, never()).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void deleteById_availableDataSet_startsSyncSaga() {
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setProjectId("apisix-project-1");
    UUID dashboardId = UUID.randomUUID();
    Dashboard dashboard = new Dashboard();
    dashboard.setId(dashboardId);
    dashboard.setDataSet(dataSet);
    when(dashboardRepository.existsById(dashboardId)).thenReturn(true);
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));

    service.deleteById(dashboardId);

    verify(dashboardRepository).deleteById(dashboardId);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void deleteById_sagaInFlight_throwsAndKeepsTheRow() {
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setProjectId("apisix-project-1");
    dataSet.setPendingSagaType(PendingSagaType.UPDATE); // a saga is already running
    UUID dashboardId = UUID.randomUUID();
    Dashboard dashboard = new Dashboard();
    dashboard.setId(dashboardId);
    dashboard.setDataSet(dataSet);
    when(dashboardRepository.existsById(dashboardId)).thenReturn(true);
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));

    // The guard runs in preProcessDelete, so a refused delete must leave the row intact.
    assertThatThrownBy(() -> service.deleteById(dashboardId))
        .isInstanceOf(SagaInFlightException.class);
    verify(dashboardRepository, never()).deleteById(dashboardId);
  }

  @Test
  void deleteById_existingDashboard_removesTheRow() {
    // The service adds no soft-delete override, so deletion delegates straight to the repository's
    // physical removal. The hard-delete behaviour itself is pinned by the integration tests.
    UUID dashboardId = UUID.randomUUID();
    when(dashboardRepository.existsById(dashboardId)).thenReturn(true);
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.empty());

    service.deleteById(dashboardId);

    verify(dashboardRepository).deleteById(dashboardId);
  }

  @Test
  void deleteById_unreleasedDataSet_keepsExternalIdForTheNextSaga() {
    // An unrelease leaves the dashboard in the dashboard service; no saga can remove it now.
    dataSet.setDataSetStatus(DataSetStatus.READY);
    dataSet.setProjectId("apisix-project-1");
    UUID dashboardId = UUID.randomUUID();
    Dashboard dashboard = new Dashboard();
    dashboard.setId(dashboardId);
    dashboard.setDataSet(dataSet);
    dashboard.setExternalDashboardId("42");
    when(dashboardRepository.existsById(dashboardId)).thenReturn(true);
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));

    service.deleteById(dashboardId);

    assertThat(dataSet.getDeletedDashboardIds()).containsExactly("42");
    verify(dataSetRepository).save(dataSet);
    verify(sagaPublisher, never()).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void deleteById_withoutExternalId_keepsCoreDashboardIdForTheNextSaga() {
    // A failed saga can have created the dashboard before CORE got its external id. The dashboard
    // service uses the CORE dashboard id as UUID and finds the dashboard by it.
    dataSet.setDataSetStatus(DataSetStatus.READY);
    UUID dashboardId = UUID.randomUUID();
    Dashboard dashboard = new Dashboard();
    dashboard.setId(dashboardId);
    dashboard.setDataSet(dataSet);
    when(dashboardRepository.existsById(dashboardId)).thenReturn(true);
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));

    service.deleteById(dashboardId);

    assertThat(dataSet.getDeletedDashboardIds()).containsExactly(dashboardId.toString());
    verify(dataSetRepository).save(dataSet);
  }

  @Test
  void deleteById_availableDataSet_handsExternalIdToTheSyncSaga() {
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setProjectId("apisix-project-1");
    dataSet.setDeletedDashboardIds(List.of("41"));
    UUID dashboardId = UUID.randomUUID();
    Dashboard dashboard = new Dashboard();
    dashboard.setId(dashboardId);
    dashboard.setDataSet(dataSet);
    dashboard.setExternalDashboardId("42");
    when(dashboardRepository.existsById(dashboardId)).thenReturn(true);
    when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));

    service.deleteById(dashboardId);

    assertThat(dataSet.getDeletedDashboardIds()).containsExactly("41", "42");
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void postSave_unreleaseInFlight_throwsSagaInFlight() {
    // The unrelease already set READY; a change now would race the teardown.
    dataSet.setDataSetStatus(DataSetStatus.READY);
    dataSet.setPendingSagaType(PendingSagaType.UNRELEASE);
    Dashboard dashboard = new Dashboard();
    dashboard.setDataSet(dataSet);

    assertThatThrownBy(() -> service.postSave(dashboard, new DashboardInputDTO()))
        .isInstanceOf(SagaInFlightException.class);
  }

  // ── The publication state is the same in the row and in the Dashboard model ──

  private DashboardService serviceWithRealMapper() {
    lenient().when(dashboardRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    lenient().when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet));
    return new DashboardService(
        dashboardRepository,
        new DashboardMapperImpl(),
        dataSetRepository,
        sagaPublisher,
        modelRegistryGateway,
        new DashboardModelStore(modelRegistryGateway, dashboardRepository));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> lastStoredModel() {
    ArgumentCaptor<Map<String, Object>> content = ArgumentCaptor.forClass(Map.class);
    verify(modelRegistryGateway, atLeastOnce())
        .storePayload(
            eq(PayloadKind.DASHBOARD), any(), any(), any(), content.capture(), any(), any());
    return content.getValue();
  }

  private static DashboardInputDTO dashboardInput(UUID dataSetId, Boolean released) {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setName("Traffic");
    input.setDataSetId(dataSetId);
    input.setReleased(released);
    return input;
  }

  @Test
  void create_releasedDashboard_rowAndModelAreReleased() {
    DashboardService realService = serviceWithRealMapper();

    Dashboard created = realService.create(dashboardInput(dataSetId, true));

    assertThat(created.isReleased()).isTrue();
    assertThat(lastStoredModel()).containsEntry("released", true);
  }

  @Test
  void update_releasedOmitted_rowAndModelKeepTheState() {
    DashboardService realService = serviceWithRealMapper();
    Dashboard existing = realService.create(dashboardInput(dataSetId, true));
    existing.setId(UUID.randomUUID());
    when(dashboardRepository.findById(existing.getId())).thenReturn(Optional.of(existing));

    Dashboard updated = realService.update(existing.getId(), dashboardInput(dataSetId, null));

    assertThat(updated.isReleased()).isTrue();
    assertThat(lastStoredModel()).containsEntry("released", true);
  }

  @Test
  void update_publishAndUnpublish_rowAndModelHaveTheSameState() {
    DashboardService realService = serviceWithRealMapper();
    Dashboard existing = realService.create(dashboardInput(dataSetId, false));
    existing.setId(UUID.randomUUID());
    when(dashboardRepository.findById(existing.getId())).thenReturn(Optional.of(existing));

    Dashboard published = realService.update(existing.getId(), dashboardInput(dataSetId, true));
    assertThat(published.isReleased()).isTrue();
    assertThat(lastStoredModel()).containsEntry("released", published.isReleased());

    Dashboard unpublished = realService.update(existing.getId(), dashboardInput(dataSetId, false));
    assertThat(unpublished.isReleased()).isFalse();
    assertThat(lastStoredModel()).containsEntry("released", unpublished.isReleased());
  }

  @Test
  void update_displayOptionOmitted_keepsTheOptionOfTheStoredModel() {
    DashboardService realService = serviceWithRealMapper();
    Dashboard existing = realService.create(dashboardInput(dataSetId, false));
    existing.setId(UUID.randomUUID());
    when(dashboardRepository.findById(existing.getId())).thenReturn(Optional.of(existing));
    when(modelRegistryGateway.fetchPayload(existing.getModelUrn()))
        .thenReturn(
            Optional.of(
                new ModelRegistryGateway.RegistryDocument(
                    Map.of("standaloneMode", 3, "showFilters", true, "filterExpansion", "EXPANDED"),
                    null)));
    DashboardInputDTO input = dashboardInput(dataSetId, null);
    input.setShowFilters(false);

    realService.update(existing.getId(), input);

    assertThat(lastStoredModel())
        .containsEntry("standaloneMode", 3)
        .containsEntry("showFilters", false)
        .containsEntry("filterExpansion", "EXPANDED");
  }

  @Test
  void create_noDisplayOptions_storesTheDefaults() {
    serviceWithRealMapper().create(dashboardInput(dataSetId, false));

    assertThat(lastStoredModel())
        .containsEntry("title", "Traffic")
        .containsEntry("standaloneMode", 1)
        .containsEntry("showFilters", true)
        .containsEntry("filterExpansion", "DEFAULT");
  }
}
