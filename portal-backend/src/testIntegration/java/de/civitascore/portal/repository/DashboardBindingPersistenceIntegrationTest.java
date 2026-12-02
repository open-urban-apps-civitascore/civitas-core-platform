package de.civitascore.portal.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

@DisplayName("Dashboard Binding Persistence Tests")
class DashboardBindingPersistenceIntegrationTest extends BaseKeycloakIntegrationTest {

  @Autowired private DashboardRepository dashboardRepository;
  @Autowired private DataSetRepository dataSetRepository;
  @Autowired private EntityManager entityManager;

  @AfterEach
  void cleanup() {
    dashboardRepository.deleteAllInBatch();
    dataSetRepository.deleteAllInBatch();
  }

  private DataSet newDataSet() {
    DataSet ds = new DataSet();
    ds.setName("dataset-" + UUID.randomUUID().toString().substring(0, 8));
    return dataSetRepository.saveAndFlush(ds);
  }

  private Dashboard newDashboard(DataSet dataSet) {
    Dashboard dashboard = new Dashboard();
    dashboard.setExternalDashboardId("dash-" + UUID.randomUUID().toString().substring(0, 8));
    dashboard.setName("Dashboard");
    dashboard.setDataSet(dataSet);
    return dashboard;
  }

  @Test
  @DisplayName("Dashboard persists with its defaults")
  void saveAndFlush_newDashboard_persistsTheDefaults() {
    UUID id = dashboardRepository.saveAndFlush(newDashboard(newDataSet())).getId();
    entityManager.clear();

    Dashboard loaded = dashboardRepository.findById(id).orElseThrow();
    assertThat(loaded.isReleased()).isFalse();
    assertThat(loaded.isSyncFailed()).isFalse();
  }

  @Test
  @DisplayName("A dashboard requires a dataset (the FK is mandatory)")
  void saveAndFlush_dashboardWithoutDataSet_throws() {
    Dashboard dashboard = newDashboard(null);

    assertThatThrownBy(() -> dashboardRepository.saveAndFlush(dashboard))
        .isInstanceOf(ConstraintViolationException.class)
        .hasMessageContaining("dataSet");
  }

  @Test
  @DisplayName("Duplicate external dashboard id is rejected by the unique constraint")
  void saveAndFlush_duplicateExternalDashboardId_throws() {
    DataSet ds = newDataSet();
    Dashboard first = newDashboard(ds);
    first.setExternalDashboardId("dash-fixed");
    dashboardRepository.saveAndFlush(first);

    Dashboard second = newDashboard(ds);
    second.setExternalDashboardId("dash-fixed");

    assertThatThrownBy(() -> dashboardRepository.saveAndFlush(second))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("uk_dashboards_external_dashboard_id");
  }

  @Test
  @DisplayName("findByDataSetId returns the dashboards of a platform dataset")
  void findByDataSetId_platformDataset_returnsItsDashboards() {
    DataSet dsA = newDataSet();
    DataSet dsB = newDataSet();
    Dashboard a1 = newDashboard(dsA);
    Dashboard a2 = newDashboard(dsA);
    Dashboard b1 = newDashboard(dsB);
    dashboardRepository.saveAllAndFlush(List.of(a1, a2, b1));
    entityManager.clear();

    assertThat(dashboardRepository.findByDataSetId(dsA.getId()))
        .extracting(Dashboard::getExternalDashboardId)
        .containsExactlyInAnyOrder(a1.getExternalDashboardId(), a2.getExternalDashboardId());
  }

  @Test
  @DisplayName("Dashboard lookups by external dashboard id resolve and existence checks work")
  void findAndExistsByExternalDashboardId_storedId_findsTheDashboard() {
    Dashboard dashboard = newDashboard(newDataSet());
    dashboard.setExternalDashboardId("dash-lookup");
    dashboardRepository.saveAndFlush(dashboard);
    entityManager.clear();

    assertThat(dashboardRepository.findByExternalDashboardId("dash-lookup")).isPresent();
    assertThat(dashboardRepository.findByExternalDashboardId("missing")).isEmpty();
    assertThat(dashboardRepository.existsByExternalDashboardId("dash-lookup")).isTrue();
    assertThat(dashboardRepository.existsByExternalDashboardId("missing")).isFalse();
  }

  @Test
  @DisplayName("Several dashboards may await engine confirmation with a null external id at once")
  void saveAndFlush_severalDashboardsWithoutExternalId_succeeds() {
    Dashboard first = newDashboard(newDataSet());
    first.setExternalDashboardId(null);
    Dashboard second = newDashboard(newDataSet());
    second.setExternalDashboardId(null);

    dashboardRepository.saveAndFlush(first);
    assertThatCode(() -> dashboardRepository.saveAndFlush(second)).doesNotThrowAnyException();
  }

  @Test
  void findIdsDueForDashboardSyncRetry_mixedDataSets_returnsOnlyDueOnesWithoutSaga() {
    Instant now = Instant.parse("2026-12-02T10:00:00Z");
    DataSet due = newDataSet();
    due.setDashboardAccessStale(true);
    due.setDashboardSyncNextAttemptAt(now.minusSeconds(60));
    DataSet later = newDataSet();
    later.setDashboardAccessStale(true);
    later.setDashboardSyncNextAttemptAt(now.plusSeconds(60));
    DataSet sagaRunning = newDataSet();
    sagaRunning.setDashboardAccessStale(true);
    sagaRunning.setDashboardSyncNextAttemptAt(now.minusSeconds(60));
    sagaRunning.setPendingSagaType(PendingSagaType.UPDATE);
    DataSet gaveUp = newDataSet();
    gaveUp.setDashboardAccessStale(true);
    gaveUp.setDashboardSyncAttempts(11);
    dataSetRepository.saveAllAndFlush(List.of(due, later, sagaRunning, gaveUp));

    assertThat(dataSetRepository.findIdsDueForDashboardSyncRetry(now)).containsExactly(due.getId());
  }

  @Test
  void markDashboardAccessStale_afterFailedSyncs_startsTheRetryFromZero() {
    DataSet dataSet = newDataSet();
    dataSet.setDashboardSyncAttempts(11);
    dataSet.setDashboardSyncNextAttemptAt(Instant.parse("2026-12-02T10:00:00Z"));
    dataSet.setDashboardSyncError("Superset unavailable");
    dataSetRepository.saveAndFlush(dataSet);

    dataSetRepository.markDashboardAccessStale(List.of(dataSet.getId()));
    entityManager.clear();

    DataSet loaded = dataSetRepository.findById(dataSet.getId()).orElseThrow();
    assertThat(loaded.isDashboardAccessStale()).isTrue();
    assertThat(loaded.getDashboardSyncAttempts()).isZero();
    assertThat(loaded.getDashboardSyncNextAttemptAt()).isNull();
    assertThat(loaded.getDashboardSyncError()).isEqualTo("Superset unavailable");
  }
}
