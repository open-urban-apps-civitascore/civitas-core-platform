package de.civitascore.portal.model.output.assembler;

import de.civitascore.portal.mapper.DashboardMapper;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import de.civitascore.portal.service.DashboardModelStore;
import de.civitascore.portal.service.DashboardModelStore.DisplayOptions;
import lombok.RequiredArgsConstructor;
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

  private static void setDisplayOptions(DashboardOutputDTO output, DisplayOptions options) {
    output.setStandaloneMode(options.standaloneMode());
    output.setShowFilters(options.showFilters());
    output.setFilterExpansion(options.filterExpansion());
  }
}
