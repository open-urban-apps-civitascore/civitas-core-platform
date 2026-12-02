package de.civitascore.portal.model.output.assembler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.DashboardMapperImpl;
import de.civitascore.portal.model.embedded.DashboardFilterExpansion;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.ModelRegistryGateway.RegistryDocument;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.security.ScopeAccessAuthorizer;
import de.civitascore.portal.security.ScopeAccessAuthorizer.DashboardEditScopes;
import de.civitascore.portal.service.DashboardModelStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

@ExtendWith(MockitoExtension.class)
class DashboardAssemblerTest {

  private static final String MODEL_URN = "urn:core:platform:civitas:dashboard:common:traffic";
  private static final String SYNC_ERROR = "Trino: line 1:8: Column 'x' cannot be resolved";
  private static final DashboardEditScopes READ_ONLY =
      new DashboardEditScopes(false, Set.of(), Set.of());

  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private DashboardRepository dashboardRepository;
  @Mock private ScopeAccessAuthorizer scopeAccessAuthorizer;

  private DashboardAssembler assembler;

  @BeforeEach
  void setUp() {
    assembler =
        new DashboardAssembler(
            new DashboardMapperImpl(),
            new DashboardModelStore(modelRegistryGateway, dashboardRepository),
            scopeAccessAuthorizer);
  }

  private static Dashboard dashboard(String modelUrn) {
    Dashboard dashboard = new Dashboard();
    dashboard.setId(UUID.randomUUID());
    dashboard.setName("Row name");
    dashboard.setDescription("Row description");
    dashboard.setReleased(false);
    dashboard.setModelUrn(modelUrn);
    return dashboard;
  }

  @Test
  void toOutput_modelDiffersFromRow_namePublicationStateFromRowAndDisplayOptionsFromModel() {
    when(modelRegistryGateway.fetchPayload(MODEL_URN))
        .thenReturn(
            Optional.of(
                new RegistryDocument(
                    Map.of(
                        "title",
                        "Model name",
                        "description",
                        "Model description",
                        "released",
                        true,
                        "standaloneMode",
                        2,
                        "showFilters",
                        false,
                        "filterExpansion",
                        "COLLAPSED"),
                    null)));

    DashboardOutputDTO output = assembler.toOutput(dashboard(MODEL_URN));

    assertThat(output.getName()).isEqualTo("Row name");
    assertThat(output.getDescription()).isEqualTo("Row description");
    assertThat(output.isReleased()).isFalse();
    assertThat(output.getStandaloneMode()).isEqualTo(2);
    assertThat(output.isShowFilters()).isFalse();
    assertThat(output.getFilterExpansion()).isEqualTo(DashboardFilterExpansion.COLLAPSED);
  }

  @Test
  void toOutput_dashboardWithoutModel_defaultDisplayOptions() {
    DashboardOutputDTO output = assembler.toOutput(dashboard(null));

    assertThat(output.getStandaloneMode()).isEqualTo(1);
    assertThat(output.isShowFilters()).isTrue();
    assertThat(output.getFilterExpansion()).isEqualTo(DashboardFilterExpansion.DEFAULT);
  }

  @Test
  void toOutput_modelWithUnknownFilterExpansion_defaultFilterExpansion() {
    when(modelRegistryGateway.fetchPayload(MODEL_URN))
        .thenReturn(Optional.of(new RegistryDocument(Map.of("filterExpansion", "SIDEWAYS"), null)));

    DashboardOutputDTO output = assembler.toOutput(dashboard(MODEL_URN));

    assertThat(output.getFilterExpansion()).isEqualTo(DashboardFilterExpansion.DEFAULT);
  }

  @Test
  void toOutput_pageOfDashboards_readsAllModelsWithOneCall() {
    List<Dashboard> dashboards = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      dashboards.add(dashboard(MODEL_URN + i));
    }
    dashboards.add(dashboard(null));
    when(modelRegistryGateway.fetchPayloads(anyCollection()))
        .thenReturn(Map.of(MODEL_URN + 0, new RegistryDocument(Map.of("standaloneMode", 3), null)));

    Page<DashboardOutputDTO> page = assembler.toOutput(new PageImpl<>(dashboards));

    assertThat(page.getContent()).hasSize(6);
    assertThat(page.getContent().get(0).getStandaloneMode()).isEqualTo(3);
    assertThat(page.getContent().get(1).getStandaloneMode()).isEqualTo(1);
    assertThat(page.getContent().get(5).isShowFilters()).isTrue();
    verify(modelRegistryGateway, times(1)).fetchPayloads(anyCollection());
    verify(modelRegistryGateway, never()).fetchPayload(any());
  }

  private static Dashboard dashboardWithSyncError() {
    DataSet dataSet = new DataSet();
    dataSet.setId(UUID.randomUUID());
    dataSet.setDashboardSyncError(SYNC_ERROR);
    Dashboard dashboard = dashboard(null);
    dashboard.setDataSet(dataSet);
    return dashboard;
  }

  @Test
  void toOutput_syncErrorAndEditor_keepsSyncError() {
    Dashboard dashboard = dashboardWithSyncError();
    when(scopeAccessAuthorizer.dashboardEditScopes())
        .thenReturn(
            new DashboardEditScopes(false, Set.of(dashboard.getDataSet().getId()), Set.of()));

    DashboardOutputDTO output = assembler.toOutput(dashboard);

    assertThat(output.getSyncError()).isEqualTo(SYNC_ERROR);
  }

  @Test
  void toOutput_syncErrorAndReader_hidesSyncError() {
    when(scopeAccessAuthorizer.dashboardEditScopes()).thenReturn(READ_ONLY);

    DashboardOutputDTO output = assembler.toOutput(dashboardWithSyncError());

    assertThat(output.getSyncError()).isNull();
  }

  @Test
  void toOutput_pageWithSyncErrorAndMixedEditScopes_showsSyncErrorOnlyToEditor() {
    Dashboard editable = dashboardWithSyncError();
    Dashboard readOnly = dashboardWithSyncError();
    when(modelRegistryGateway.fetchPayloads(anyCollection())).thenReturn(Map.of());
    when(scopeAccessAuthorizer.dashboardEditScopes())
        .thenReturn(
            new DashboardEditScopes(false, Set.of(editable.getDataSet().getId()), Set.of()));

    Page<DashboardOutputDTO> page = assembler.toOutput(new PageImpl<>(List.of(editable, readOnly)));

    assertThat(page.getContent().get(0).getSyncError()).isEqualTo(SYNC_ERROR);
    assertThat(page.getContent().get(1).getSyncError()).isNull();
    verify(scopeAccessAuthorizer, times(1)).dashboardEditScopes();
  }

  @Test
  void toOutput_noSyncError_doesNotReadEditScopes() {
    assembler.toOutput(dashboard(null));

    verify(scopeAccessAuthorizer, never()).dashboardEditScopes();
  }
}
