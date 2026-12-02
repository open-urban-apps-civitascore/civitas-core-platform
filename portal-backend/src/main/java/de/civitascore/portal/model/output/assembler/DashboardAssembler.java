package de.civitascore.portal.model.output.assembler;

import de.civitascore.portal.mapper.DashboardMapper;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import de.civitascore.portal.security.DashboardVisibility;
import de.civitascore.portal.security.ScopeAccessAuthorizer;
import de.civitascore.portal.security.ScopeAccessAuthorizer.DashboardEditScopes;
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
 * model in Model Forge. Only a caller who may edit the dashboard gets the sync error text, because
 * it can contain internal details of the dashboard service.
 */
@Component
@RequiredArgsConstructor
public class DashboardAssembler implements BaseAssembler<Dashboard, DashboardOutputDTO> {

  private final DashboardMapper dashboardMapper;
  private final DashboardModelStore dashboardModelStore;
  private final ScopeAccessAuthorizer scopeAccessAuthorizer;

  @Override
  public DashboardOutputDTO mapToBaseDto(Dashboard entity) {
    DashboardOutputDTO output = dashboardMapper.toOutput(entity);
    setDisplayOptions(output, dashboardModelStore.displayOptions(entity));
    return output;
  }

  @Override
  public DashboardOutputDTO enrichDto(DashboardOutputDTO dto, Dashboard entity) {
    if (dto.getSyncError() != null) {
      hideSyncErrorFromReader(dto, entity, scopeAccessAuthorizer.dashboardEditScopes());
    }
    return dto;
  }

  /** Reads the models of all dashboards of the page with one registry read. */
  @Override
  public Page<DashboardOutputDTO> toOutput(Page<Dashboard> entities) {
    Map<UUID, DisplayOptions> options = dashboardModelStore.displayOptions(entities.getContent());
    // Read the edit scopes once per page, and only when a sync error is in the page.
    boolean hasSyncError =
        entities.getContent().stream()
            .anyMatch(
                e -> e.getDataSet() != null && e.getDataSet().getDashboardSyncError() != null);
    DashboardEditScopes editScopes =
        hasSyncError ? scopeAccessAuthorizer.dashboardEditScopes() : null;
    return entities.map(entity -> {
      DashboardOutputDTO output = dashboardMapper.toOutput(entity);
      setDisplayOptions(output, options.getOrDefault(entity.getId(), DisplayOptions.DEFAULT));
      if (output.getSyncError() != null) {
        hideSyncErrorFromReader(output, entity, editScopes);
      }
      return output;
    });
  }

  private static void hideSyncErrorFromReader(
      DashboardOutputDTO output, Dashboard entity, DashboardEditScopes editScopes) {
    if (!DashboardVisibility.canEdit(editScopes, entity)) {
      output.setSyncError(null);
    }
  }

  private static void setDisplayOptions(DashboardOutputDTO output, DisplayOptions options) {
    output.setStandaloneMode(options.standaloneMode());
    output.setShowFilters(options.showFilters());
    output.setFilterExpansion(options.filterExpansion());
  }
}
