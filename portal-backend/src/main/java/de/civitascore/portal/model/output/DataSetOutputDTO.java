package de.civitascore.portal.model.output;

import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.output.summary.DataPoolSummaryDTO;
import de.civitascore.portal.model.output.summary.PipelineSummaryDTO;
import de.civitascore.portal.model.output.summary.UserSummaryDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Output DTO representing a dataset for API responses. */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataSetOutputDTO extends BaseOutputDTO {

  @Schema(example = "Traffic Count 2025")
  private String name;

  @Schema(example = "Hourly vehicle counts at major intersections")
  private String description;

  @Schema(example = "DRAFT")
  private DataSetStatus dataSetStatus;

  private List<PipelineSummaryDTO> pipelines = new ArrayList<>();

  @Schema(
      description =
          "Named API endpoints exposed by this dataset. Each"
              + " entry's previewUrl is server-populated from the configured data-plane domain.")
  private List<NamedApiOutputDTO> namedApis = new ArrayList<>();

  @Schema(description = "Whether this dataset is publicly accessible")
  private Boolean openDataAccess;

  @Schema(description = "Datapool this dataset is assigned to")
  private DataPoolSummaryDTO datapool;

  private UserSummaryDTO createdBy;

  @Schema(
      description =
          "Public APISIX-fronted URL for this dataset, populated after a successful release saga",
      accessMode = Schema.AccessMode.READ_ONLY,
      example = "https://api.core.civitasconnect.digital/datasets/traffic-count-2025")
  private String publicUrl;

  @Schema(
      description =
          "Type of saga currently in progress (CREATE, UPDATE, UNRELEASE, DELETE,"
              + " DASHBOARD_SYNC), or null when idle",
      accessMode = Schema.AccessMode.READ_ONLY)
  private PendingSagaType pendingSagaType;

  @Schema(
      description =
          "Whether a provisioning saga has completed successfully, so whatever sinks the dataset"
              + " carried at release physically exist (a PostGIS table / FROST project). Stays true"
              + " across an unrelease. Decides whether a delete needs the teardown saga.",
      accessMode = Schema.AccessMode.READ_ONLY)
  private Boolean provisioned;

  @Schema(
      description =
          "A change of dashboard rights has not reached the dashboard service yet. A dashboard"
              + " sync saga brings it there; after a failed sync, the end of the next saga of the"
              + " dataset or the next change of dashboard rights repeats it. Dashboard and data"
              + " access are checked live and do not depend on it.",
      accessMode = Schema.AccessMode.READ_ONLY)
  private boolean dashboardAccessStale;
}
