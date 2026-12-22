package de.civitascore.portal.model.output;

import de.civitascore.portal.model.embedded.DataStructureType;
import de.civitascore.portal.model.output.summary.DataStructureVersionUsageSummaryDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Output DTO representing a data structure for API responses. */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataStructureOutputDTO extends BaseOutputDTO {

  public static final String TYPE_DESCRIPTION =
      "How the model of the data structure relates to a standard model from a repository. All"
          + " versions of the data structure share it. STANDARD: imported unchanged from a"
          + " repository of standard models. ADAPTED: imported from such a repository, then"
          + " changed. CUSTOM: built on the platform";

  @Schema(example = "Traffic Sensor Schema")
  private String name;

  @Schema(example = "Schema for traffic sensor readings")
  private String description;

  @Schema(description = TYPE_DESCRIPTION, accessMode = Schema.AccessMode.READ_ONLY)
  private DataStructureType type;

  private List<DataStructureVersionUsageSummaryDTO> dataStructureVersions = new ArrayList<>();

  @Schema(
      description =
          "Whether anything references one of this data structure's versions, released or draft."
              + " While true, it cannot be deleted",
      accessMode = Schema.AccessMode.READ_ONLY)
  private boolean inUse;

  @Schema(
      description =
          "Whether a released entity, or a Data sink with provisioned storage, references one of"
              + " this data structure's versions. While true, those versions cannot be unreleased",
      accessMode = Schema.AccessMode.READ_ONLY)
  private boolean inUseByReleased;
}
