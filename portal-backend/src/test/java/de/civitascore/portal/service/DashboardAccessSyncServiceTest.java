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

import de.civitascore.portal.configuration.DashboardSyncRetryProperties;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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

  private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final DashboardSyncRetryProperties RETRY =
      new DashboardSyncRetryProperties(
          Duration.ofSeconds(30), Duration.ofMinutes(1), 2.0, Duration.ofMinutes(30), 10);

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
            new SyncTaskExecutor(),
            RETRY,
            CLOCK);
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
  void assignmentChanged_datasetWithoutDashboards_startsNoSaga() {
    DataSet dataSet = availableDataSet();
    when(dashboardRepository.findDataSetIdsWithDashboards(anyCollection())).thenReturn(Set.of());

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    verify(dataSetRepository, never()).markDashboardAccessStale(anyCollection());
    verify(sagaPublisher, never()).publishDashboardSyncRequested(any());
  }

  @Test
  void roleDashboardRightsChanged_assignmentsOfRole_startsSyncForTheirDatasets() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    // The role lost its dashboard right: the assignment no longer grants one, but its dataset
    // must still be synced to revoke it.
    service.roleDashboardRightsChanged(List.of(datasetAssignment(role("DATASET_READ"), dataSet)));

    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void dashboardPermissions_roleWithMixedPermissions_returnsOnlyDashboardRights() {
    assertThat(
            DashboardAccessSyncService.dashboardPermissions(
                role("DATASET_READ", "DATASET_DASHBOARD_READ", "DATASET_DASHBOARD_UPDATE")))
        .containsExactlyInAnyOrder("DATASET_DASHBOARD_READ", "DATASET_DASHBOARD_UPDATE");
    assertThat(DashboardAccessSyncService.dashboardPermissions(role("DATASET_READ"))).isEmpty();
  }

  @Test
  void assignmentChanged_dashboardAssignment_startsSyncForItsDataset() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void dataSetAccessChanged_movedDataset_startsSync() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.dataSetAccessChanged(dataSet.getId());

    verify(dataSetRepository).markDashboardAccessStale(Set.of(dataSet.getId()));
    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void dataSetAccessChanged_backgroundSync_locksTheRowBeforeReadingIt() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.dataSetAccessChanged(dataSet.getId());

    InOrder order = inOrder(dataSetRepository);
    order.verify(dataSetRepository).lockAndReadPendingSagaType(dataSet.getId());
    order.verify(dataSetRepository).findById(dataSet.getId());
  }

  @Test
  void assignmentChanged_noDashboardPermission_isIgnored() {
    DataSet dataSet = availableDataSet();

    service.assignmentChanged(datasetAssignment(role("DATASET_READ", "DATASET_UPDATE"), dataSet));

    verifyNoInteractions(dataSetRepository, sagaPublisher);
  }

  @Test
  void assignmentChanged_datapoolAssignment_startsSyncForEveryDatasetOfThePool() {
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
  void assignmentChanged_sagaInFlight_keepsTheMarkAndStartsNoSaga() {
    DataSet dataSet = availableDataSet();
    dataSet.setPendingSagaType(PendingSagaType.CREATE);
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    verify(sagaPublisher, never()).publishDashboardSyncRequested(any());
    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.CREATE);
    assertThat(dataSet.isDashboardAccessStale()).isTrue();
  }

  @Test
  void syncIfStale_endOfSagaInFlight_startsTheWaitingSync() {
    DataSet dataSet = availableDataSet();
    dataSet.setDashboardAccessStale(true);

    service.syncIfStale(dataSet);

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    assertThat(dataSet.isDashboardAccessStale()).isFalse();
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void syncIfStale_datasetWithoutMark_startsNoSaga() {
    DataSet dataSet = availableDataSet();

    service.syncIfStale(dataSet);

    verifyNoInteractions(sagaPublisher);
  }

  @Test
  void assignmentChanged_inTransaction_marksBeforeCommitAndPublishesAfterCommit() {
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
  void assignmentChanged_datasetWithoutFrostProject_startsSync() {
    DataSet dataSet = availableDataSet();
    dataSet.setProjectId(null); // only PostGIS sinks
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void assignmentChanged_unreleasedDataset_startsNoSaga() {
    DataSet dataSet = availableDataSet();
    dataSet.setDataSetStatus(DataSetStatus.DRAFT);
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_READ"), dataSet));

    verify(sagaPublisher, never()).publishDashboardSyncRequested(any());
  }

  @Test
  void assignmentChanged_publishFails_keepsMarkAndPlansRetry() {
    DataSet dataSet = availableDataSet();
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));
    doThrow(new IllegalStateException("model missing"))
        .when(sagaPublisher)
        .publishDashboardSyncRequested(dataSet);

    service.assignmentChanged(datasetAssignment(role("DATASET_DASHBOARD_UPDATE"), dataSet));

    assertThat(dataSet.getPendingSagaType()).isNull();
    assertThat(dataSet.isDashboardAccessStale()).isTrue();
    // The scheduled retry tries again.
    assertThat(dataSet.getDashboardSyncAttempts()).isEqualTo(1);
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
    assertThat(dataSet.getDashboardSyncError())
        .isEqualTo(DashboardAccessSyncService.SYNC_NOT_STARTED);
  }

  @Test
  void accessNotDelivered_noSagaRunning_marksWithoutStartingASaga() {
    DataSet dataSet = availableDataSet();

    service.accessNotDelivered(dataSet, null);

    assertThat(dataSet.isDashboardAccessStale()).isTrue();
    verify(dataSetRepository).save(dataSet);
    verifyNoInteractions(sagaPublisher);
  }

  @Test
  void accessNotDelivered_newSagaCarriesTheRights_keepsOnlyTheError() {
    DataSet dataSet = availableDataSet();
    dataSet.setPendingSagaType(PendingSagaType.UPDATE);

    service.accessNotDelivered(dataSet, "Superset unavailable");

    assertThat(dataSet.isDashboardAccessStale()).isFalse();
    assertThat(dataSet.getDashboardSyncAttempts()).isZero();
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isNull();
    assertThat(dataSet.getDashboardSyncError()).isEqualTo("Superset unavailable");
  }

  @Test
  void accessNotDelivered_unreleasedDataset_setsNoMark() {
    DataSet dataSet = availableDataSet();
    dataSet.setDataSetStatus(DataSetStatus.READY);

    service.accessNotDelivered(dataSet, null);

    assertThat(dataSet.isDashboardAccessStale()).isFalse();
  }

  // ── Scheduled retry of a failed dashboard sync ─────────────────────────────

  @Test
  void accessNotDelivered_firstFailure_plansRetryAfterInitialDelay() {
    DataSet dataSet = availableDataSet();

    service.accessNotDelivered(dataSet, "Superset unavailable");

    assertThat(dataSet.isDashboardAccessStale()).isTrue();
    assertThat(dataSet.getDashboardSyncAttempts()).isEqualTo(1);
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
    assertThat(dataSet.getDashboardSyncError()).isEqualTo("Superset unavailable");
    verify(dataSetRepository).save(dataSet);
  }

  @Test
  void accessNotDelivered_repeatedFailures_multipliesTheDelayUpToTheMaximum() {
    DataSet dataSet = availableDataSet();
    dataSet.setDashboardSyncAttempts(3);

    service.accessNotDelivered(dataSet, "Superset unavailable");

    assertThat(dataSet.getDashboardSyncAttempts()).isEqualTo(4);
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(8)));

    dataSet.setDashboardAccessStale(false);
    dataSet.setDashboardSyncAttempts(7);
    service.accessNotDelivered(dataSet, "Superset unavailable");

    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
  }

  @Test
  void accessNotDelivered_limitReached_plansNoRetry() {
    DataSet dataSet = availableDataSet();
    dataSet.setDashboardSyncAttempts(10);

    service.accessNotDelivered(dataSet, "Superset unavailable");

    assertThat(dataSet.isDashboardAccessStale()).isTrue();
    assertThat(dataSet.getDashboardSyncAttempts()).isEqualTo(11);
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isNull();
    assertThat(dataSet.getDashboardSyncError()).isEqualTo("Superset unavailable");
  }

  @Test
  void accessNotDelivered_retryAlreadyPlanned_keepsThePlan() {
    DataSet dataSet = availableDataSet();
    dataSet.setDashboardAccessStale(true);
    dataSet.setDashboardSyncAttempts(2);
    dataSet.setDashboardSyncNextAttemptAt(NOW.plus(Duration.ofMinutes(2)));

    service.accessNotDelivered(dataSet, "Superset unavailable");

    assertThat(dataSet.getDashboardSyncAttempts()).isEqualTo(2);
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
  }

  @Test
  void accessNotDelivered_longError_keepsTheStartOfIt() {
    DataSet dataSet = availableDataSet();

    service.accessNotDelivered(dataSet, "x".repeat(5000));

    assertThat(dataSet.getDashboardSyncError())
        .hasSize(DashboardAccessSyncService.MAX_ERROR_LENGTH);
  }

  @Test
  void accessDelivered_afterFailures_clearsTheRetryState() {
    DataSet dataSet = availableDataSet();
    dataSet.setDashboardSyncAttempts(3);
    dataSet.setDashboardSyncNextAttemptAt(NOW);
    dataSet.setDashboardSyncError("Superset unavailable");

    service.accessDelivered(dataSet);

    assertThat(dataSet.getDashboardSyncAttempts()).isZero();
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isNull();
    assertThat(dataSet.getDashboardSyncError()).isNull();
  }

  private DataSet dueDataSet() {
    DataSet dataSet = availableDataSet();
    dataSet.setDashboardAccessStale(true);
    dataSet.setDashboardSyncAttempts(2);
    dataSet.setDashboardSyncNextAttemptAt(NOW.minusSeconds(1));
    when(dataSetRepository.findIdsDueForDashboardSyncRetry(NOW))
        .thenReturn(List.of(dataSet.getId()));
    lenient().when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));
    return dataSet;
  }

  @Test
  void retryDueSyncs_retryDueAndNoSagaRunning_startsTheSync() {
    DataSet dataSet = dueDataSet();

    service.retryDueSyncs();

    InOrder order = inOrder(dataSetRepository, sagaPublisher);
    order.verify(dataSetRepository).lockAndReadPendingSagaType(dataSet.getId());
    order.verify(dataSetRepository).findById(dataSet.getId());
    order.verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
    assertThat(dataSet.getPendingSagaType()).isEqualTo(PendingSagaType.DASHBOARD_SYNC);
    assertThat(dataSet.isDashboardAccessStale()).isFalse();
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isNull();
    // A failure of this retry counts on from here.
    assertThat(dataSet.getDashboardSyncAttempts()).isEqualTo(2);
  }

  @Test
  void retryDueSyncs_sagaRunning_startsNothing() {
    DataSet dataSet = dueDataSet();
    dataSet.setPendingSagaType(PendingSagaType.UPDATE);

    service.retryDueSyncs();

    verify(sagaPublisher, never()).publishDashboardSyncRequested(any());
    assertThat(dataSet.getDashboardSyncNextAttemptAt()).isNotNull();
  }

  @Test
  void retryDueSyncs_retryNotDueAnyMore_startsNothing() {
    DataSet dataSet = dueDataSet();
    // Another replica or a change of rights planned anew since the query.
    dataSet.setDashboardSyncNextAttemptAt(NOW.plus(Duration.ofMinutes(1)));

    service.retryDueSyncs();

    verify(sagaPublisher, never()).publishDashboardSyncRequested(any());
  }

  @Test
  void retryDueSyncs_oneDataSetFails_triesTheOthers() {
    DataSet broken = availableDataSet();
    DataSet dataSet = dueDataSet();
    when(dataSetRepository.findIdsDueForDashboardSyncRetry(NOW))
        .thenReturn(List.of(broken.getId(), dataSet.getId()));
    when(dataSetRepository.findById(broken.getId())).thenThrow(new IllegalStateException("down"));

    service.retryDueSyncs();

    verify(sagaPublisher).publishDashboardSyncRequested(dataSet);
  }

  @Test
  void isRetryDue_rightsNotStale_false() {
    DataSet dataSet = availableDataSet();
    dataSet.setDashboardSyncNextAttemptAt(NOW.minusSeconds(1));

    assertThat(DashboardAccessSyncService.isRetryDue(dataSet, NOW)).isFalse();
  }
}
