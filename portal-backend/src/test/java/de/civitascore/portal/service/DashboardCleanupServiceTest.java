package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.configuration.SagaProperties;
import de.civitascore.portal.messaging.saga.DataSetSagaPublisher;
import de.civitascore.portal.model.entity.DashboardCleanup;
import de.civitascore.portal.repository.DashboardCleanupRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class DashboardCleanupServiceTest {

  private static final Instant NOW = Instant.parse("2026-11-21T10:00:00Z");

  @Mock private DashboardCleanupRepository repository;
  @Mock private DataSetSagaPublisher sagaPublisher;
  @Mock private TransactionTemplate transactionTemplate;

  private DashboardCleanupService service;

  @BeforeEach
  void setUp() {
    service =
        new DashboardCleanupService(
            repository,
            sagaPublisher,
            transactionTemplate,
            new SagaProperties("topic", 5, Duration.ofMinutes(15)),
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private void runTransactionsDirectly() {
    doAnswer(
            invocation -> {
              Consumer<TransactionStatus> action = invocation.getArgument(0);
              action.accept(null);
              return null;
            })
        .when(transactionTemplate)
        .executeWithoutResult(any());
  }

  private static DashboardCleanup cleanup(UUID datasetId, UUID sagaId, Instant lastAttempt) {
    DashboardCleanup cleanup = new DashboardCleanup();
    cleanup.setDatasetId(datasetId);
    cleanup.setExternalDashboardIds(List.of("13"));
    cleanup.setSagaId(sagaId);
    cleanup.setCreatedAt(NOW.minusSeconds(3600));
    cleanup.setLastAttemptAt(lastAttempt);
    return cleanup;
  }

  @Test
  void record_deletedDataset_keepsItsDashboardIds() {
    UUID datasetId = UUID.randomUUID();
    when(repository.findById(datasetId)).thenReturn(Optional.empty());

    service.record(datasetId, List.of("13", "14"));

    ArgumentCaptor<DashboardCleanup> saved = ArgumentCaptor.forClass(DashboardCleanup.class);
    verify(repository).save(saved.capture());
    assertThat(saved.getValue().getDatasetId()).isEqualTo(datasetId);
    assertThat(saved.getValue().getExternalDashboardIds()).containsExactly("13", "14");
    assertThat(saved.getValue().getSagaId()).isNull();
    assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
  }

  @Test
  void retryCleanups_rowWithoutSagaInFlight_startsACleanupSaga() {
    runTransactionsDirectly();
    UUID datasetId = UUID.randomUUID();
    DashboardCleanup row = cleanup(datasetId, null, null);
    when(repository.findAllDatasetIds()).thenReturn(List.of(datasetId));
    when(repository.lockById(datasetId)).thenReturn(Optional.of(row));

    service.retryCleanups();

    assertThat(row.getSagaId()).isNotNull();
    assertThat(row.getLastAttemptAt()).isEqualTo(NOW);
    verify(sagaPublisher)
        .publishDashboardCleanupRequested(row.getSagaId(), datasetId, List.of("13"));
  }

  @Test
  void retryCleanups_sagaInFlight_startsNothing() {
    runTransactionsDirectly();
    UUID datasetId = UUID.randomUUID();
    DashboardCleanup row = cleanup(datasetId, UUID.randomUUID(), NOW.minusSeconds(60));
    when(repository.findAllDatasetIds()).thenReturn(List.of(datasetId));
    when(repository.lockById(datasetId)).thenReturn(Optional.of(row));

    service.retryCleanups();

    verify(sagaPublisher, never()).publishDashboardCleanupRequested(any(), any(), any());
  }

  @Test
  void retryCleanups_noResultWithinOneInterval_startsAgain() {
    runTransactionsDirectly();
    UUID datasetId = UUID.randomUUID();
    UUID lostSaga = UUID.randomUUID();
    DashboardCleanup row = cleanup(datasetId, lostSaga, NOW.minus(Duration.ofMinutes(16)));
    when(repository.findAllDatasetIds()).thenReturn(List.of(datasetId));
    when(repository.lockById(datasetId)).thenReturn(Optional.of(row));

    service.retryCleanups();

    assertThat(row.getSagaId()).isNotEqualTo(lostSaga);
    verify(sagaPublisher)
        .publishDashboardCleanupRequested(eq(row.getSagaId()), eq(datasetId), any());
  }

  @Test
  void retryCleanups_oneStartFails_startsTheOtherRows() {
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    when(repository.findAllDatasetIds()).thenReturn(List.of(first, second));
    doThrow(new IllegalStateException("Kafka down"))
        .doNothing()
        .when(transactionTemplate)
        .executeWithoutResult(any());

    service.retryCleanups();

    verify(transactionTemplate, times(2)).executeWithoutResult(any());
  }

  @Test
  void handleCompleted_cleanupSaga_removesTheRow() {
    UUID datasetId = UUID.randomUUID();
    UUID sagaId = UUID.randomUUID();
    DashboardCleanup row = cleanup(datasetId, sagaId, NOW);
    when(repository.lockById(datasetId)).thenReturn(Optional.of(row));

    service.handleCompleted(datasetId, sagaId.toString());

    verify(repository).delete(row);
  }

  @Test
  void handleCompletedAndFailed_resultOfAnotherSaga_changesNothing() {
    UUID datasetId = UUID.randomUUID();
    DashboardCleanup row = cleanup(datasetId, UUID.randomUUID(), NOW);
    when(repository.lockById(datasetId)).thenReturn(Optional.of(row));

    // For example a late result of the delete saga of the dataset.
    service.handleCompleted(datasetId, UUID.randomUUID().toString());
    service.handleFailed(datasetId, null, "late");

    verify(repository, never()).delete(any());
    verify(repository, never()).save(any());
    assertThat(row.getSagaId()).isNotNull();
  }

  @Test
  void handleFailed_cleanupSaga_keepsTheRowForTheNextRun() {
    UUID datasetId = UUID.randomUUID();
    UUID sagaId = UUID.randomUUID();
    DashboardCleanup row = cleanup(datasetId, sagaId, NOW);
    when(repository.lockById(datasetId)).thenReturn(Optional.of(row));

    service.handleFailed(datasetId, sagaId.toString(), "dashboard service down");

    assertThat(row.getSagaId()).isNull();
    verify(repository).save(row);
    verify(repository, never()).delete(any());
  }

  @Test
  void handlesResult_datasetWithOrWithoutCleanup_trueOnlyWithCleanup() {
    UUID withCleanup = UUID.randomUUID();
    UUID without = UUID.randomUUID();
    when(repository.existsById(withCleanup)).thenReturn(true);
    when(repository.existsById(without)).thenReturn(false);

    assertThat(service.handlesResult(withCleanup)).isTrue();
    assertThat(service.handlesResult(without)).isFalse();
  }
}
