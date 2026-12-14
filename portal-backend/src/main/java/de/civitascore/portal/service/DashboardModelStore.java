package de.civitascore.portal.service;

import de.civitascore.portal.model.embedded.DashboardFilterExpansion;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.input.DashboardInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.util.InvalidInputException;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Writes the Dashboard model to Model Forge and reads its display options. This is the only writer
 * of the model. The model holds the title, the description and the publication state as copies of
 * the dashboard row, and the display options, which only the model holds. The row keeps the model
 * URN.
 */
@Component
@RequiredArgsConstructor
public class DashboardModelStore {

  private static final String TITLE = "title";
  private static final String DESCRIPTION = "description";
  private static final String RELEASED = "released";
  private static final String STANDALONE_MODE = "standaloneMode";
  private static final String SHOW_FILTERS = "showFilters";
  private static final String FILTER_EXPANSION = "filterExpansion";

  private final ModelRegistryGateway modelRegistryGateway;
  private final DashboardRepository dashboardRepository;

  /**
   * How the dashboard link shows the dashboard. Only the Dashboard model in Model Forge holds these
   * values.
   *
   * @param standaloneMode standalone rendering mode from 0 to 3
   * @param showFilters whether the dashboard shows its filter bar
   * @param filterExpansion initial state of the filter bar
   */
  public record DisplayOptions(
      int standaloneMode, boolean showFilters, DashboardFilterExpansion filterExpansion) {

    /** The options of a dashboard that has no model yet. */
    public static final DisplayOptions DEFAULT =
        new DisplayOptions(1, true, DashboardFilterExpansion.DEFAULT);

    /** These options with the values that the input sets; a null input value keeps the option. */
    public DisplayOptions with(DashboardInputDTO input) {
      if (input == null) {
        return this;
      }
      return new DisplayOptions(
          input.getStandaloneMode() == null ? standaloneMode : input.getStandaloneMode(),
          input.getShowFilters() == null ? showFilters : input.getShowFilters(),
          input.getFilterExpansion() == null ? filterExpansion : input.getFilterExpansion());
    }

    /** Reads the options from a Dashboard model. A missing or unknown value gives the default. */
    public static DisplayOptions of(Map<String, Object> model) {
      if (model == null) {
        return DEFAULT;
      }
      int mode =
          model.get(STANDALONE_MODE) instanceof Number number
              ? number.intValue()
              : DEFAULT.standaloneMode();
      boolean filters =
          model.get(SHOW_FILTERS) instanceof Boolean value ? value : DEFAULT.showFilters();
      DashboardFilterExpansion expansion = DEFAULT.filterExpansion();
      if (model.get(FILTER_EXPANSION) instanceof String value) {
        for (DashboardFilterExpansion candidate : DashboardFilterExpansion.values()) {
          if (candidate.name().equals(value)) {
            expansion = candidate;
          }
        }
      }
      return new DisplayOptions(mode, filters, expansion);
    }
  }

  /**
   * As {@link #store(DataSet, Dashboard, DashboardInputDTO)} without input: the display options
   * stay as they are in the model.
   */
  public void store(DataSet dataSet, Dashboard dashboard) {
    store(dataSet, dashboard, null);
  }

  /**
   * Writes the dashboard model into the manifest of its dataset and saves the model URN on the
   * dashboard. Title, description and publication state come from the dashboard row, so the model
   * and the row have the same values after the same transaction. The display options come from the
   * input; an option that the input does not set keeps its value from the stored model. Like all
   * payload artifacts, the model has one version (1.0.0), and each store overwrites it.
   *
   * @throws InvalidInputException if the dataset has no Model Forge manifest
   */
  public void store(DataSet dataSet, Dashboard dashboard, DashboardInputDTO input) {
    String manifestUrn = dataSet == null ? null : dataSet.getManifestLogicalUrn();
    if (manifestUrn == null || manifestUrn.isBlank()) {
      throw new InvalidInputException(
          "DataSet",
          dataSet == null ? null : dataSet.getId(),
          "DataSet has no Model Forge manifest");
    }
    DisplayOptions options = displayOptions(dashboard).with(input);
    Map<String, Object> content = new LinkedHashMap<>();
    content.put(TITLE, dashboard.getName());
    if (dashboard.getDescription() != null) {
      content.put(DESCRIPTION, dashboard.getDescription());
    }
    content.put(RELEASED, dashboard.isReleased());
    content.put(STANDALONE_MODE, options.standaloneMode());
    content.put(SHOW_FILTERS, options.showFilters());
    content.put(FILTER_EXPANSION, options.filterExpansion().name());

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

  /**
   * The display options of many dashboards, read from Model Forge with one registry read. A
   * dashboard without a model, or whose model is missing, gets the default.
   *
   * @return the options keyed by dashboard id
   */
  public Map<UUID, DisplayOptions> displayOptions(Collection<Dashboard> dashboards) {
    Map<String, ModelRegistryGateway.RegistryDocument> models =
        modelRegistryGateway.fetchPayloads(
            dashboards.stream().map(Dashboard::getModelUrn).filter(Objects::nonNull).toList());
    Map<UUID, DisplayOptions> options = new HashMap<>();
    for (Dashboard dashboard : dashboards) {
      ModelRegistryGateway.RegistryDocument model =
          dashboard.getModelUrn() == null ? null : models.get(dashboard.getModelUrn());
      options.put(
          dashboard.getId(),
          model == null ? DisplayOptions.DEFAULT : DisplayOptions.of(model.content()));
    }
    return options;
  }

  /** The display options of the dashboard; the default when it has no model yet. */
  public DisplayOptions displayOptions(Dashboard dashboard) {
    if (dashboard.getModelUrn() == null) {
      return DisplayOptions.DEFAULT;
    }
    return DisplayOptions.of(
        modelRegistryGateway
            .fetchPayload(dashboard.getModelUrn())
            .map(ModelRegistryGateway.RegistryDocument::content)
            .orElse(null));
  }
}
