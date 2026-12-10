package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.messaging.saga.DataSetSagaPublisher;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.Permission;
import de.civitascore.portal.model.entity.Role;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataSetRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class DashboardAccessSyncServiceTest {

  @Mock private DataSetRepository dataSetRepository;
  @Mock private DataSetSagaPublisher sagaPublisher;
  @Mock private DashboardRepository dashboardRepository;
  private DashboardAccessSyncService service;
  private final Map<UUID, DataSet> datasets = new HashMap<>();

  @BeforeEach
  void setUp() {
    service =
        new DashboardAccessSyncService(
            dataSetRepository,
            dashboardRepository,
            sagaPublisher,
            new TransactionTemplate(mock(PlatformTransactionManager.class)),
            new SyncTaskExecutor());
    // By default every dataset of a test has dashboards.
    lenient()
        .when(dashboardRepository.findDataSetIdsWithDashboards(anyCollection()))
        .thenAnswer(invocation -> Set.copyOf((Collection<UUID>) invocation.getArgument(0)));
    // The bulk update marks the rows; mirror it on the entities the test holds.
    lenient()
        .when(dataSetRepository.markDashboardAccessStale(anyCollection()))
        .thenAnswer(invocation -> {
          Collection<UUID> ids = invocation.getArgument(0);
          ids.stream()
              .map(datasets::get)
              .filter(Objects::nonNull)
              .forEach(dataSet -> dataSet.setDashboardAccessStale(true));
          return ids.size();
        });
  }

  @AfterEach
  void tearDown() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  private static Role role(String... permissionNames) {
    Role role = new Role();
    Set<Permission> permissions = new HashSet<>();
    for (String name : permissionNames) {
      Permission permission = new Permission();
      permission.setName(name);
      permissions.add(permission);
    }
    role.setPermissions(permissions);
    return role;
  }

  private DataSet availableDataSet() {
    DataSet dataSet = new DataSet();
    dataSet.setId(UUID.randomUUID());
    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setProjectId("apisix-project-1");
    datasets.put(dataSet.getId(), dataSet);
    return dataSet;
  }

  private static Assignment datasetAssignment(Role role, DataSet dataSet) {
    Assignment assignment = new Assignment();
    assignment.setRole(role);
    assignment.setScopeType(ScopeType.DATASET);
    assignment.setDataset(dataSet);
    return assignment;
  }

  @Test
  void datasetWithoutDashboardsStartsNoSaga() {
    DataSet dataSet = availableDataSet();
    when(dashboardRepository.findDataSetIdsWithDashboards(anyCollection())).thenReturn(Set.of());

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    verify(dataSetRepository, never()).markDashboardAccessStale(anyCollection());
    verify(sagaPublisher, never()).publishDashboardSyncRequested(any());
  }

  @Test
  void roleDashboardRightsChangeTriggersSyncSagaForTheDatasetsOfItsAssignments() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    // The role lost its dashboard right: the assignment no longer grants one, but its dataset
    // must still be synced to revoke it.
    service.roleDashboardRightsChanged(List.of(datasetAssignment(role("DATASET_READ"), dataSet)));

    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void dashboardPermissionsAreTheDashboardRightsOfTheRole() {
    assertThat(
            DashboardAccessSyncService.dashboardPermissions(
                role("DATASET_READ", "DATASET_DASHBOARD_READ", "DATASET_DASHBOARD_UPDATE")))
        .containsExactlyInAnyOrder("DATASET_DASHBOARD_READ", "DATASET_DASHBOARD_UPDATE");
    assertThat(DashboardAccessSyncService.dashboardPermissions(role("DATASET_READ"))).isEmpty();
  }

  @Test
  void dashboardAssignmentTriggersSyncSagaForItsDataset() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void movedDatasetTriggersSyncSaga() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.dataSetAccessChanged(dataSet.getId());

    verify(dataSetRepository).markDashboardAccessStale(Set.of(dataSet.getId()));
    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void backgroundSyncLocksTheRowBeforeReadingIt() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.dataSetAccessChanged(dataSet.getId());

    InOrder order = inOrder(dataSetRepository);
    order.verify(dataSetRepository).lockAndReadPendingSagaType(dataSet.getId());
    order.verify(dataSetRepository).findById(dataSet.getId());
  }

  @Test
  void assignmentWithoutDashboardPermissionIsIgnored() {
    DataSet dataSet = availableDataSet();

    service.assignmentChanged(datasetAssignment(role("DATASET_READ", "DATASET_UPDATE"), dataSet));

    verifyNoInteractions(dataSetRepository, sagaPublisher);
  }

  @Test
  void datapoolAssignmentTriggersEveryDatasetOfThePool() {
    DataPool pool = new DataPool();
    pool.setId(UUID.randomUUID());
    DataSet first = availableDataSet();
    DataSet second = availableDataSet();
    when(dataSetRepository.findAllByDataPoolId(pool.getId())).thenReturn(List.of(first, second));
    when(dataSetRepository.findById(first.getId())).thenReturn(Optional.of(first));
    when(dataSetRepository.findById(second.getId())).thenReturn(Optional.of(second));
    Assignment assignment = new Assignment();
    assignment.setRole(role("DATASET_DASHBOARD_UPDATE"));
    assignment.setScopeType(ScopeType.DATAPOOL);
    assignment.setDataPool(pool);

    service.assignmentChanged(assignment);

    verify(sagaPublisher).publishDashboardSyncRequested(first);
    verify(sagaPublisher).publishDashboardSyncRequested(second);
  }

  @Test
  void datasetWithSagaInFlightIsSkipped() {
    DataSet dataSet = availableDataSet();
    dataSet.setPendingSagaType(PendingSagaType.CREATE);
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    verify(sagaPublisher, never()).publishDashboardSyncRequested(any());
    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.CREATE);
    assertThat(dataSet.isDashboardAccessStale()).isTrue();
  }

  @Test
  void endOfSagaInFlightStartsTheWaitingSync() {
    DataSet dataSet = availableDataSet();
    dataSet.setDashboardAccessStale(true);

    service.syncIfStale(dataSet);

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    assertThat(dataSet.isDashboardAccessStale()).isFalse();
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void datasetWithoutTheMarkIsNotSynced() {
    DataSet dataSet = availableDataSet();

    service.syncIfStale(dataSet);

    verifyNoInteractions(sagaPublisher);
  }

  @Test
  void inTransactionOnlyMarksBeforeCommitAndPublishesAfterCommit() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));
    TransactionSynchronizationManager.initSynchronization();

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));
    verifyNoInteractions(sagaPublisher);

    List<TransactionSynchronization> synchronizations =
        TransactionSynchronizationManager.getSynchronizations();
    synchronizations.forEach(synchronization -> synchronization.beforeCommit(false));
    verify(dataSetRepository).markDashboardAccessStale(Set.of(dataSet.getId()));
    verifyNoInteractions(sagaPublisher);

    synchronizations.forEach(TransactionSynchronization::afterCommit);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void datasetWithoutFrostProjectIsSynced() {
    DataSet dataSet = availableDataSet();
    dataSet.setProjectId(null); // only PostGIS sinks
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void unreleasedDatasetIsSkipped() {
    DataSet dataSet = availableDataSet();
    dataSet.setDataSetStatus(DataSetStatus.DRAFT);
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    verify(sagaPublisher, never()).publishDashboardSyncRequested(any());
  }

  @Test
  void publishFailureDoesNotLeaveDatasetBlocked() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));
    doThrow(new IllegalStateException("model missing"))
        .when(sagaPublisher)
        .publishDashboardSyncRequested(dataSet);

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_UPDATE"), dataSet));

    assertThat(dataSet.getPendingSagaType()).isNull();
    assertThat(dataSet.isDashboardAccessStale()).isTrue();
  }

  @Test
  void undeliveredAccessIsMarkedWithoutStartingASaga() {
    DataSet dataSet = availableDataSet();

    service.accessNotDelivered(dataSet);

    assertThat(dataSet.isDashboardAccessStale()).isTrue();
    verify(dataSetRepository).save(dataSet);
    verifyNoInteractions(sagaPublisher);
  }

  @Test
  void undeliveredAccessIsNotMarkedWhileANewSagaCarriesTheRights() {
    DataSet dataSet = availableDataSet();
    dataSet.setPendingSagaType(PendingSagaType.UPDATE);

    service.accessNotDelivered(dataSet);

    assertThat(dataSet.isDashboardAccessStale()).isFalse();
    verify(dataSetRepository, never()).save(any());
  }

  @Test
  void undeliveredAccessOfAnUnreleasedDatasetIsNotMarked() {
    DataSet dataSet = availableDataSet();
    dataSet.setDataSetStatus(DataSetStatus.READY);

    service.accessNotDelivered(dataSet);

    assertThat(dataSet.isDashboardAccessStale()).isFalse();
  }
}
