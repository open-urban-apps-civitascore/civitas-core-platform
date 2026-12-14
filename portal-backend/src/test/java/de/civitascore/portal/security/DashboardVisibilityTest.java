package de.civitascore.portal.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.security.ScopeAccessAuthorizer.DashboardEditScopes;
import de.civitascore.portal.util.ResourceNotFoundException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("DashboardVisibility")
class DashboardVisibilityTest {

  private static final DashboardEditScopes READ_ONLY =
      new DashboardEditScopes(false, Set.of(), Set.of());

  @Mock private ScopeAccessAuthorizer scopeAccessAuthorizer;
  @InjectMocks private DashboardVisibility visibility;

  private static Dashboard dashboard(boolean released, UUID datasetId, UUID poolId) {
    DataSet dataSet = new DataSet();
    dataSet.setId(datasetId);
    if (poolId != null) {
      DataPool pool = new DataPool();
      pool.setId(poolId);
      dataSet.setDataPool(pool);
    }
    Dashboard dashboard = new Dashboard();
    dashboard.setId(UUID.randomUUID());
    dashboard.setDataSet(dataSet);
    dashboard.setReleased(released);
    return dashboard;
  }

  @Test
  @DisplayName("shows a published dashboard without checking the edit right")
  void requireVisible_publishedDashboard_returnsItWithoutEditCheck() {
    Dashboard published = dashboard(true, UUID.randomUUID(), null);

    assertThat(visibility.requireVisible(published)).isSameAs(published);
    verify(scopeAccessAuthorizer, never()).dashboardEditScopes();
  }

  @Test
  @DisplayName("hides a draft from a caller who may only read dashboards")
  void requireVisible_draftAndReader_throwsNotFound() {
    when(scopeAccessAuthorizer.dashboardEditScopes()).thenReturn(READ_ONLY);

    assertThatThrownBy(() -> visibility.requireVisible(dashboard(false, UUID.randomUUID(), null)))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  @DisplayName("shows a draft to a caller who may edit the dashboards of the dataset or its pool")
  void canEdit_editorOfDatasetPoolOrTenant_true() {
    UUID datasetId = UUID.randomUUID();
    UUID poolId = UUID.randomUUID();

    assertThat(
            DashboardVisibility.canEdit(
                new DashboardEditScopes(false, Set.of(datasetId), Set.of()),
                dashboard(false, datasetId, null)))
        .isTrue();
    assertThat(
            DashboardVisibility.canEdit(
                new DashboardEditScopes(false, Set.of(), Set.of(poolId)),
                dashboard(false, UUID.randomUUID(), poolId)))
        .isTrue();
    assertThat(
            DashboardVisibility.canEdit(
                new DashboardEditScopes(true, Set.of(), Set.of()),
                dashboard(false, UUID.randomUUID(), null)))
        .isTrue();
    assertThat(DashboardVisibility.canEdit(READ_ONLY, dashboard(false, datasetId, poolId)))
        .isFalse();
  }
}
