package de.civitascore.portal.model.input;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import de.civitascore.portal.model.embedded.DashboardFilterExpansion;
import de.civitascore.portal.model.embedded.VisualizationType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Write payload of a dashboard: the name, description and display options that the portal manages,
 * and the CORE publication state. The dashboard saga step brings them to the dashboard service.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Dashboard visualization write payload")
public final class DashboardInputDTO extends VisualizationInputDTO {

  /** Injected by the controller from the {dataSetId} path variable; never read from the body. */
  @JsonIgnore private UUID dataSetId;

  @Schema(description = "Whether the dashboard is published; null keeps the current state")
  private Boolean released;

  @Min(0) @Max(3) @Schema(description = "Standalone display mode from 0 to 3")
  private Integer standaloneMode;

  @Schema(description = "Whether the dashboard shows its filter bar")
  private Boolean showFilters;

  @Schema(description = "Initial filter bar state: DEFAULT, COLLAPSED or EXPANDED")
  private DashboardFilterExpansion filterExpansion;

  @Override
  @JsonProperty("visualizationType")
  public VisualizationType getVisualizationType() {
    return VisualizationType.DASHBOARD;
  }
}
