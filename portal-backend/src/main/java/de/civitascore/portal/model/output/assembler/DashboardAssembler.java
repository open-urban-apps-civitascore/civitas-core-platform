package de.civitascore.portal.model.output.assembler;

import de.civitascore.portal.mapper.DashboardMapper;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import de.civitascore.portal.service.DashboardModelStore;
import de.civitascore.portal.service.DashboardModelStore.DisplayOptions;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

/**
 * Builds the dashboard output DTO. Name, description and publication state come from the dashboard
 * row, the same values that the visibility rule reads. The display options come from the Dashboard
 * model in Model Forge.
 */
@Component
@RequiredArgsConstructor
public class DashboardAssembler implements BaseAssembler<Dashboard, DashboardOutputDTO> {

  private final DashboardMapper dashboardMapper;
  private final DashboardModelStore dashboardModelStore;

  @Override
  public DashboardOutputDTO mapToBaseDto(Dashboard entity) {
    DashboardOutputDTO output = dashboardMapper.toOutput(entity);
    setDisplayOptions(output, dashboardModelStore.displayOptions(entity));
    return output;
  }

  /** Reads the models of all dashboards of the page with one registry read. */
  @Override
  public Page<DashboardOutputDTO> toOutput(Page<Dashboard> entities) {
    Map<UUID, DisplayOptions> options = dashboardModelStore.displayOptions(entities.getContent());
    return entities.map(entity -> {
      DashboardOutputDTO output = dashboardMapper.toOutput(entity);
      setDisplayOptions(output, options.getOrDefault(entity.getId(), DisplayOptions.DEFAULT));
      return enrichDto(output, entity);
    });
  }

  private static void setDisplayOptions(DashboardOutputDTO output, DisplayOptions options) {
    output.setStandaloneMode(options.standaloneMode());
    output.setShowFilters(options.showFilters());
    output.setFilterExpansion(options.filterExpansion());
  }
}
