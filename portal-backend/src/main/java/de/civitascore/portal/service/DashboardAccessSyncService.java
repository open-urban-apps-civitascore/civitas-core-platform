package de.civitascore.portal.service;

import de.civitascore.portal.configuration.DashboardSyncRetryProperties;
import de.civitascore.portal.messaging.saga.DataSetSagaPublisher;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.embedded.PermissionName;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.Permission;
import de.civitascore.portal.model.entity.Role;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataSetRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps the dashboard engine's access lists in step with CORE rights.
 *
 * <p>The dashboard service checks dashboard view/edit rights live against OPA, but three things are
 * only written by the dataset saga: the dashboard Subjects used for listing, the editors of the
 * engine datasets, and the engine's dataset-creator role. When an assignment, a role's permissions
 * or a group's assignments change in a way that touches dashboard rights, the affected AVAILABLE
 * datasets with dashboards get a {@code DATASET_DASHBOARD_SYNC} saga, which reconciles all three
 * exactly and changes no other infrastructure.
 *
 * <p>Changes are collected per transaction. Just before commit, one bulk update marks the affected
 * datasets with {@link DataSet#isDashboardAccessStale()}, so the mark commits together with the
 * access change. After commit, a background task starts one sync saga per marked dataset, each in
 * its own transaction: a tenant-wide change must not hold the request for one saga per dataset. A
 * dataset whose saga is in flight keeps the mark; {@link DataSetService} calls {@link
 * #syncIfStale(DataSet)} when that saga ends.
 *
 * <p>A saga that fails, or that completes with a failed dashboard step, did not bring the rights to
 * the engine. {@link #accessNotDelivered(DataSet, String)} then sets the mark again, keeps the
 * error text and plans a retry with exponential backoff ({@link DashboardSyncRetryProperties}). The
 * scheduled job {@link #retryDueSyncs()} starts the retries. After the limit, the retry stops; the
 * next change of the dataset, of its dashboards or of the dashboard rights starts again from zero.
 * Several backend replicas can run the job: each retry locks the dataset row and starts a saga only
 * when none is in flight, like {@link DashboardCleanupService}.
 */
@Slf4j
@Service
public class DashboardAccessSyncService {

  private static final Set<String> DASHBOARD_PERMISSIONS =
      Set.of(
          PermissionName.DATASET_DASHBOARD_READ.name(),
          PermissionName.DATASET_DASHBOARD_UPDATE.name());

  private static final Object RESOURCE_KEY = DashboardAccessSyncService.class;

  /** Error text when the sync saga could not start; the log has the cause. */
  static final String SYNC_NOT_STARTED = "The dashboard sync could not start.";

  /** The longest error text that the dataset keeps. */
  static final int MAX_ERROR_LENGTH = 2000;

  private final DataSetRepository dataSetRepository;
  private final DashboardRepository dashboardRepository;
  private final DataSetSagaPublisher sagaPublisher;
  private final TransactionTemplate transactionTemplate;
  private final TaskExecutor taskExecutor;
  private final DashboardSyncRetryProperties retryProperties;
  private final Clock clock;

  @Autowired
  public DashboardAccessSyncService(
      DataSetRepository dataSetRepository,
      DashboardRepository dashboardRepository,
      DataSetSagaPublisher sagaPublisher,
      TransactionTemplate transactionTemplate,
      // The scheduler of @EnableScheduling is a TaskExecutor too; the syncs run on the executor.
      @Qualifier(TaskExecutionAutoConfiguration.APPLICATION_TASK_EXECUTOR_BEAN_NAME) TaskExecutor taskExecutor,
      DashboardSyncRetryProperties retryProperties) {
    this(
        dataSetRepository,
        dashboardRepository,
        sagaPublisher,
        transactionTemplate,
        taskExecutor,
        retryProperties,
        Clock.systemUTC());
  }

  DashboardAccessSyncService(
      DataSetRepository dataSetRepository,
      DashboardRepository dashboardRepository,
      DataSetSagaPublisher sagaPublisher,
      TransactionTemplate transactionTemplate,
      TaskExecutor taskExecutor,
      DashboardSyncRetryProperties retryProperties,
      Clock clock) {
    this.dataSetRepository = dataSetRepository;
    this.dashboardRepository = dashboardRepository;
    this.sagaPublisher = sagaPublisher;
    this.transactionTemplate = transactionTemplate;
    this.taskExecutor = taskExecutor;
    this.retryProperties = retryProperties;
    this.clock = clock;
  }

  /** Registers the datasets covered by these assignments, if they carry dashboard rights. */
  public void assignmentsChanged(Collection<Assignment> assignments) {
    if (assignments == null) {
      return;
    }
    assignments.forEach(this::assignmentChanged);
  }

  /** Registers the datasets covered by this assignment, if it carries dashboard rights. */
  public void assignmentChanged(Assignment assignment) {
    if (assignment == null || !grantsDashboardAccess(assignment.getRole())) {
      return;
    }
    register(affectedDatasetIds(assignment));
  }

  /**
   * Registers a dataset whose dashboard rights changed without a change of an assignment, for
   * example after a move to another Data pool.
   */
  public void dataSetAccessChanged(UUID datasetId) {
    if (datasetId != null) {
      register(Set.of(datasetId));
    }
  }

  /**
   * Registers every dataset reachable through the assignments of a role whose dashboard rights
   * changed. A change of the role that keeps its dashboard rights (for example of its description)
   * does not reach this method, see {@link #dashboardPermissions(Role)}.
   */
  public void roleDashboardRightsChanged(Collection<Assignment> assignmentsOfRole) {
    for (Assignment assignment : assignmentsOfRole) {
      register(affectedDatasetIds(assignment));
    }
  }

  static boolean grantsDashboardAccess(Role role) {
    return !dashboardPermissions(role).isEmpty();
  }

  /** The dashboard permissions of the role, by name. */
  static Set<String> dashboardPermissions(Role role) {
    if (role == null || role.getPermissions() == null) {
      return Set.of();
    }
    return role.getPermissions().stream()
        .filter(Objects::nonNull)
        .map(Permission::getName)
        .filter(DASHBOARD_PERMISSIONS::contains)
        .collect(Collectors.toSet());
  }

  private Set<UUID> affectedDatasetIds(Assignment assignment) {
    ScopeType scopeType = assignment.getScopeType();
    if (scopeType == null) {
      return Set.of(); // SYSTEM roles never carry DATA permissions.
    }
    return switch (scopeType) {
      case TENANT ->
          new LinkedHashSet<>(dataSetRepository.findIdsByDataSetStatus(DataSetStatus.AVAILABLE));
      case DATASET ->
          assignment.getDataset() == null ? Set.of() : Set.of(assignment.getDataset().getId());
      case DATAPOOL ->
          assignment.getDataPool() == null
              ? Set.of()
              : dataSetRepository.findAllByDataPoolId(assignment.getDataPool().getId()).stream()
                  .map(DataSet::getId)
                  .collect(Collectors.toCollection(LinkedHashSet::new));
      default -> Set.of();
    };
  }

  /**
   * Marks the datasets for a sync. Only a dataset with dashboards has dashboard rights in the
   * engine, so the others start no saga.
   */
  private void register(Set<UUID> candidateIds) {
    if (candidateIds.isEmpty()) {
      return;
    }
    Set<UUID> withDashboards = dashboardRepository.findDataSetIdsWithDashboards(candidateIds);
    Set<UUID> datasetIds = new LinkedHashSet<>(candidateIds);
    datasetIds.retainAll(withDashboards);
    if (datasetIds.isEmpty()) {
      return;
    }
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      dataSetRepository.markDashboardAccessStale(datasetIds);
      datasetIds.forEach(this::syncInOwnTransaction);
      return;
    }
    @SuppressWarnings("unchecked")
    Set<UUID> pending = (Set<UUID>) TransactionSynchronizationManager.getResource(RESOURCE_KEY);
    if (pending == null) {
      Set<UUID> collected = new LinkedHashSet<>();
      TransactionSynchronizationManager.bindResource(RESOURCE_KEY, collected);
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void beforeCommit(boolean readOnly) {
              dataSetRepository.markDashboardAccessStale(collected);
            }

            @Override
            public void afterCommit() {
              Set<UUID> ids = Set.copyOf(collected);
              taskExecutor.execute(() -> ids.forEach(id -> syncInOwnTransaction(id)));
            }

            @Override
            public void afterCompletion(int status) {
              TransactionSynchronizationManager.unbindResourceIfPossible(RESOURCE_KEY);
            }
          });
      pending = collected;
    }
    pending.addAll(datasetIds);
  }

  private void syncInOwnTransaction(UUID datasetId) {
    try {
      transactionTemplate.executeWithoutResult(status -> {
        // Lock before reading, so that the saves in syncIfStale cannot write back an old mark.
        dataSetRepository.lockAndReadPendingSagaType(datasetId);
        dataSetRepository.findById(datasetId).ifPresent(this::syncIfStale);
      });
    } catch (RuntimeException e) {
      log.error("Dashboard access sync failed for dataset {}", datasetId, e);
    }
  }

  /**
   * Starts a dashboard sync saga that brings the dashboard rights to the engine, if the dataset
   * carries the mark and no saga runs. Runs in the caller's transaction.
   */
  public void syncIfStale(DataSet dataSet) {
    if (!dataSet.isDashboardAccessStale()) {
      return;
    }
    // A dataset without FROST sinks has no FROST project id, but its dashboards are in the engine.
    if (dataSet.getDataSetStatus() != DataSetStatus.AVAILABLE) {
      // No engine state yet; the release saga will carry the current rights.
      dataSet.setDashboardAccessStale(false);
      dataSet.resetDashboardSyncRetry();
      dataSetRepository.save(dataSet);
      return;
    }
    // Lock the row: a concurrent request or saga result must not start a second saga.
    if (dataSet.getPendingSagaType() != null
        || dataSetRepository.lockAndReadPendingSagaType(dataSet.getId()) != null) {
      log.info(
          "Dashboard access sync for dataset {} waits for the saga in flight", dataSet.getId());
      return;
    }
    dataSet.setPendingSagaType(PendingSagaType.DASHBOARD_SYNC);
    dataSet.setDashboardAccessStale(false);
    dataSetRepository.save(dataSet);
    try {
      sagaPublisher.publishDashboardSyncRequested(dataSet);
      log.info("Dashboard access sync triggered for dataset {}", dataSet.getId());
    } catch (RuntimeException e) {
      // A dataset that cannot be published (e.g. a broken model reference) keeps the mark and its
      // previous engine access lists; the scheduled retry tries again.
      dataSet.setPendingSagaType(null);
      log.error("Dashboard access sync could not be triggered for dataset {}", dataSet.getId(), e);
      accessNotDelivered(dataSet, SYNC_NOT_STARTED);
    }
  }

  /**
   * Sets the mark again after a saga that did not bring the dashboard rights to the engine, keeps
   * the error text and plans the next retry. Call it after {@link #syncIfStale(DataSet)}. It starts
   * no saga, because an immediate retry repeats a failure that persists. A dataset that already has
   * a new saga in flight needs no mark: that saga carries the current rights. A dataset whose retry
   * is already planned keeps it. After the limit of retries, no retry is planned. Runs in the
   * caller's transaction.
   *
   * @param error the error text of the failed saga or dashboard step, or null
   */
  public void accessNotDelivered(DataSet dataSet, String error) {
    if (dataSet.getDataSetStatus() != DataSetStatus.AVAILABLE) {
      return;
    }
    dataSet.setDashboardSyncError(truncate(error));
    boolean retryPlanned =
        dataSet.isDashboardAccessStale() && dataSet.getDashboardSyncNextAttemptAt() != null;
    if (dataSet.getPendingSagaType() != null || retryPlanned) {
      dataSetRepository.save(dataSet);
      return;
    }
    int failed = dataSet.getDashboardSyncAttempts() + 1;
    dataSet.setDashboardSyncAttempts(failed);
    dataSet.setDashboardAccessStale(true);
    if (failed > retryProperties.maxAttempts()) {
      dataSet.setDashboardSyncNextAttemptAt(null);
      log.warn(
          "Dashboard sync for dataset {} failed {} times in a row; no more retries. The next change"
              + " of the dataset, its dashboards or the dashboard rights tries again",
          dataSet.getId(),
          failed);
    } else {
      Instant next = Instant.now(clock).plus(retryProperties.delayAfter(failed));
      dataSet.setDashboardSyncNextAttemptAt(next);
      log.info(
          "Dashboard sync for dataset {} failed; retry {} of {} at {}",
          dataSet.getId(),
          failed,
          retryProperties.maxAttempts(),
          next);
    }
    dataSetRepository.save(dataSet);
  }

  /**
   * Clears the retry state after a saga that brought the dashboards and their rights to the engine.
   * Runs in the caller's transaction; the caller saves the dataset.
   */
  public void accessDelivered(DataSet dataSet) {
    dataSet.resetDashboardSyncRetry();
    dataSet.setDashboardSyncError(null);
  }

  /** Starts the dashboard syncs whose scheduled retry is due, each in its own transaction. */
  @Scheduled(
      initialDelayString = "${saga.dashboard-sync-retry.poll-interval:PT30S}",
      fixedDelayString = "${saga.dashboard-sync-retry.poll-interval:PT30S}")
  public void retryDueSyncs() {
    Instant now = Instant.now(clock);
    for (UUID datasetId : dataSetRepository.findIdsDueForDashboardSyncRetry(now)) {
      try {
        transactionTemplate.executeWithoutResult(status -> retryIfDue(datasetId, now));
      } catch (RuntimeException e) {
        // The next run tries again; one broken dataset must not stop the others.
        log.error("Dashboard sync retry could not start for dataset {}", datasetId, e);
      }
    }
  }

  private void retryIfDue(UUID datasetId, Instant now) {
    // Lock before reading: another replica may run the same retry at the same time.
    dataSetRepository.lockAndReadPendingSagaType(datasetId);
    DataSet dataSet = dataSetRepository.findById(datasetId).orElse(null);
    if (dataSet == null || !isRetryDue(dataSet, now)) {
      return;
    }
    dataSet.setDashboardSyncNextAttemptAt(null);
    log.info(
        "Dashboard sync retry {} of {} for dataset {}",
        dataSet.getDashboardSyncAttempts(),
        retryProperties.maxAttempts(),
        datasetId);
    syncIfStale(dataSet);
  }

  static boolean isRetryDue(DataSet dataSet, Instant now) {
    return dataSet.isDashboardAccessStale()
        && dataSet.getPendingSagaType() == null
        && dataSet.getDashboardSyncNextAttemptAt() != null
        && !dataSet.getDashboardSyncNextAttemptAt().isAfter(now);
  }

  private static String truncate(String error) {
    if (error == null || error.length() <= MAX_ERROR_LENGTH) {
      return error;
    }
    return error.substring(0, MAX_ERROR_LENGTH);
  }
}
