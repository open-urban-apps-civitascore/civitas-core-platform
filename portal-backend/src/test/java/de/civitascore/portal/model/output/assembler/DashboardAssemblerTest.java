package de.civitascore.portal.model.output.assembler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.DashboardMapperImpl;
import de.civitascore.portal.model.embedded.DashboardFilterExpansion;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.ModelRegistryGateway.RegistryDocument;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.service.DashboardModelStore;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DashboardAssemblerTest {

  private static final String MODEL_URN = "urn:core:platform:civitas:dashboard:common:traffic";

  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private DashboardRepository dashboardRepository;

  private DashboardAssembler assembler;

  @BeforeEach
  void setUp() {
    assembler =
        new DashboardAssembler(
            new DashboardMapperImpl(),
            new DashboardModelStore(modelRegistryGateway, dashboardRepository));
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
}
