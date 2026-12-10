package de.civitascore.portal.service;

import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.util.InvalidInputException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Stores the user-controlled configuration of a dashboard in Model Forge and keeps only its URN on
 * the relational row. The row remains the engine-id and authorization binding.
 */
@Component
@RequiredArgsConstructor
public class DashboardModelStore {

  private final ModelRegistryGateway modelRegistryGateway;
  private final DashboardRepository dashboardRepository;

  /**
   * Writes the dashboard model into the manifest of its dataset and saves the model URN on the
   * dashboard. Like all payload artifacts, the model has one version (1.0.0), and each store
   * overwrites it.
   *
   * @throws InvalidInputException if the dataset has no Model Forge manifest
   */
  public void store(DataSet dataSet, Dashboard dashboard) {
    String manifestUrn = dataSet == null ? null : dataSet.getManifestLogicalUrn();
    if (manifestUrn == null || manifestUrn.isBlank()) {
      throw new InvalidInputException(
          "DataSet",
          dataSet == null ? null : dataSet.getId(),
          "DataSet has no Model Forge manifest");
    }
    Map<String, Object> content = new LinkedHashMap<>();
    content.put("title", dashboard.getName());
    if (dashboard.getDescription() != null) {
      content.put("description", dashboard.getDescription());
    }
    content.put("released", dashboard.isReleased());
    content.put("standaloneMode", dashboard.getStandaloneMode());
    content.put("showFilters", dashboard.isShowFilters());
    content.put("filterExpansion", dashboard.getFilterExpansion().name());

    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storePayload(
            PayloadKind.DASHBOARD,
            Optional.ofNullable(dashboard.getModelUrn()),
            dashboard.getId(),
            dashboard.getName(),
            content,
            null,
            manifestUrn);
    dashboard.setModelUrn(pin.logicalUrn());
    dashboardRepository.save(dashboard);
  }
}
