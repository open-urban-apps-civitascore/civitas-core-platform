package de.civitascore.portal.service;

import de.civitascore.portal.configuration.SagaProperties;
import de.civitascore.portal.messaging.saga.DataSetSagaPublisher;
import de.civitascore.portal.model.entity.DashboardCleanup;
import de.civitascore.portal.repository.DashboardCleanupRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Removes the dashboard-service objects of deleted datasets after the optional dashboard step of
 * their delete saga failed.
 *
 * <p>The delete saga goes on when its dashboard step fails, and the portal deletes the dataset. The
 * portal then knows the dashboard-service objects only through {@link DashboardCleanup}: {@link
 * #record} keeps the dataset id and the dashboard-service ids of its dashboards. A scheduled job
 * starts a {@code DATASET_DASHBOARD_CLEANUP} saga for each row. The row goes when that saga
 * succeeds; after a failure, the next run starts it again. A saga without a result after one
 * interval counts as lost and starts again too.
 *
 * <p>The saga result carries the dataset id of a deleted dataset. {@link #handlesResult} tells the
 * result listener that such a result belongs here and not to {@link DataSetService}; the saga id
 * stored on the row identifies the saga this service started.
 */
@Slf4j
@Service
public class DashboardCleanupService {

  private final DashboardCleanupRepository repository;
  private final DataSetSagaPublisher sagaPublisher;
  private final TransactionTemplate transactionTemplate;
  private final SagaProperties sagaProperties;
  private final Clock clock;

  @Autowired
  public DashboardCleanupService(
      DashboardCleanupRepository repository,
      DataSetSagaPublisher sagaPublisher,
      TransactionTemplate transactionTemplate,
      SagaProperties sagaProperties) {
    this(repository, sagaPublisher, transactionTemplate, sagaProperties, Clock.systemUTC());
  }

  DashboardCleanupService(
      DashboardCleanupRepository repository,
      DataSetSagaPublisher sagaPublisher,
      TransactionTemplate transactionTemplate,
      SagaProperties sagaProperties,
      Clock clock) {
    this.repository = repository;
    this.sagaPublisher = sagaPublisher;
    this.transactionTemplate = transactionTemplate;
    this.sagaProperties = sagaProperties;
    this.clock = clock;
  }

  /**
   * Keeps the dashboard-service objects of a dataset that is deleted now. Runs in the caller's
   * transaction, so the row commits together with the delete of the dataset.
   */
  public void record(UUID datasetId, List<String> externalDashboardIds) {
    DashboardCleanup cleanup = repository.findById(datasetId).orElseGet(DashboardCleanup::new);
    cleanup.setDatasetId(datasetId);
    cleanup.setExternalDashboardIds(List.copyOf(externalDashboardIds));
    cleanup.setSagaId(null);
    if (cleanup.getCreatedAt() == null) {
      cleanup.setCreatedAt(Instant.now(clock));
    }
    repository.save(cleanup);
    log.warn(
        "Dashboard objects of deleted dataset {} stay in the dashboard service; a cleanup saga"
            + " removes them",
        datasetId);
  }

  /** Starts a cleanup saga for every row that has none in flight. */
  @Scheduled(
      initialDelayString = "${saga.dashboard-cleanup-interval:PT15M}",
      fixedDelayString = "${saga.dashboard-cleanup-interval:PT15M}")
  public void retryCleanups() {
    for (UUID datasetId : repository.findAllDatasetIds()) {
      try {
        transactionTemplate.executeWithoutResult(status -> startCleanup(datasetId));
      } catch (RuntimeException e) {
        // The next run tries again; one broken row must not stop the others.
        log.error("Dashboard cleanup could not start for deleted dataset {}", datasetId, e);
      }
    }
  }

  private void startCleanup(UUID datasetId) {
    DashboardCleanup cleanup = repository.lockById(datasetId).orElse(null);
    if (cleanup == null) {
      return;
    }
    Instant now = Instant.now(clock);
    boolean inFlight =
        cleanup.getSagaId() != null
            && cleanup.getLastAttemptAt() != null
            && cleanup
                .getLastAttemptAt()
                .plus(sagaProperties.dashboardCleanupInterval())
                .isAfter(now);
    if (inFlight) {
      return;
    }
    UUID sagaId = UUID.randomUUID();
    cleanup.setSagaId(sagaId);
    cleanup.setLastAttemptAt(now);
    repository.save(cleanup);
    List<String> dashboardIds =
        cleanup.getExternalDashboardIds() == null
            ? List.of()
            : List.copyOf(cleanup.getExternalDashboardIds());
    sagaPublisher.publishDashboardCleanupRequested(sagaId, datasetId, dashboardIds);
    log.info("Dashboard cleanup saga {} started for deleted dataset {}", sagaId, datasetId);
  }

  /**
   * True if a saga result for this dataset belongs here: the dataset is deleted and has a cleanup
   * row. {@link #handleCompleted} and {@link #handleFailed} ignore a result whose saga id is not
   * the one of the saga in flight, for example a late result of the delete saga.
   */
  @Transactional(readOnly = true)
  public boolean handlesResult(UUID datasetId) {
    return repository.existsById(datasetId);
  }

  /** Removes the row after a successful cleanup saga. */
  @Transactional
  public void handleCompleted(UUID datasetId, String sagaId) {
    repository
        .lockById(datasetId)
        .filter(cleanup -> matches(cleanup, sagaId))
        .ifPresent(cleanup -> {
          repository.delete(cleanup);
          log.info("Dashboard objects of deleted dataset {} are removed", datasetId);
        });
  }

  /** Keeps the row after a failed cleanup saga; the next scheduled run starts it again. */
  @Transactional
  public void handleFailed(UUID datasetId, String sagaId, String error) {
    repository
        .lockById(datasetId)
        .filter(cleanup -> matches(cleanup, sagaId))
        .ifPresent(cleanup -> {
          cleanup.setSagaId(null);
          repository.save(cleanup);
          log.warn(
              "Dashboard cleanup for deleted dataset {} failed, the next run repeats it: {}",
              datasetId,
              Encode.forJava(error));
        });
  }

  private static boolean matches(DashboardCleanup cleanup, String sagaId) {
    return cleanup.getSagaId() != null && Objects.equals(cleanup.getSagaId().toString(), sagaId);
  }
}
