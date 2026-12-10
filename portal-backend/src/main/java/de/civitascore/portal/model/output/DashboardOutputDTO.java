package de.civitascore.portal.model.output;

import com.fasterxml.jackson.annotation.JsonProperty;
import de.civitascore.portal.model.embedded.DashboardFilterExpansion;
import de.civitascore.portal.model.embedded.VisualizationType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Read payload of a dashboard: the portal values, the dataset context that the frontend needs for
 * permission checks, and the sync state of the dashboard service.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Dashboard visualization read payload")
public final class DashboardOutputDTO extends VisualizationOutputDTO {

  @Schema(
      description = "UUID of the platform DataSet this dashboard belongs to (1:N)",
      maxLength = 36)
  private UUID dataSetId;

  @Schema(description = "Name of the platform DataSet this dashboard belongs to", maxLength = 255)
  private String dataSetName;

  @Schema(
      description = "UUID of the Data pool that supplies inherited Dashboard permissions",
      maxLength = 36)
  private UUID dataPoolId;

  @Schema(description = "Whether the platform DataSet allows public data access")
  private boolean dataSetOpenDataAccess;

  @Schema(
      description = "Object id in the dashboard engine; null until the engine confirms it",
      maxLength = 255)
  private String externalDashboardId;

  @Schema(description = "The last synchronization of this dashboard to the dashboard engine failed")
  private boolean syncFailed;

  @Schema(
      description =
          "Error text of the last failed dashboard synchronization of the dataset; null after a"
              + " successful one",
      maxLength = 2000)
  private String syncError;

  @Schema(
      description =
          "Failed dashboard synchronizations of the dataset in a row. A change of the dataset, of"
              + " its dashboards or of the dashboard rights sets it back to 0")
  private int syncAttempts;

  @Schema(
      description =
          "When the scheduled retry synchronizes the dashboards of the dataset again; null when no"
              + " retry is planned, also after the last allowed retry")
  private Instant nextSyncAttemptAt;

  @Schema(description = "Whether the dashboard is published in the dashboard engine")
  private boolean released;

  @Schema(description = "Standalone display mode from 0 to 3", minimum = "0", maximum = "3")
  private int standaloneMode;

  @Schema(description = "Whether the dashboard shows its filter bar")
  private boolean showFilters;

  @Schema(description = "Initial filter bar state: DEFAULT, COLLAPSED or EXPANDED")
  private DashboardFilterExpansion filterExpansion;

  @Override
  @JsonProperty("visualizationType")
  public VisualizationType getVisualizationType() {
    return VisualizationType.DASHBOARD;
  }
}
