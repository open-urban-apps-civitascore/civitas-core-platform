package de.civitascore.portal.model.output;

import de.civitascore.portal.model.embedded.DataSinkType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Output DTO for a Data storage of a Dataset. */
@Schema(description = "Data storage of a Dataset; a Dataset has at most one per type")
@Data
@EqualsAndHashCode(callSuper = true)
public class DataSinkOutputDTO extends BaseOutputDTO {

  private UUID dataSetId;

  @Schema(description = "Ids of the Pipelines that write into this Data storage, sorted")
  private List<UUID> pipelineIds = List.of();

  private DataSinkType dataSinkType;

  @Schema(accessMode = Schema.AccessMode.READ_ONLY)
  private DataSinkStatus status;

  @Schema(description = "True if a Pipeline writes into this Data storage")
  private boolean inUseByPipeline;

  @Schema(description = "True if any Layer shows a table of this Data storage")
  private boolean inUseByLayer;

  @Schema(
      description =
          "The tables of a Geospatial (POSTGIS) Data storage, sorted by name; empty for every"
              + " other type")
  private List<DataSinkTableOutputDTO> tables = List.of();

  @Schema(
      description =
          "The entity types of an NGSI-LD Data storage, sorted; empty for every other type")
  private List<DataSinkEntityTypeOutputDTO> entityTypes = List.of();

  @Schema(
      description =
          "Versioned CORE URN of this Data storage's definition in Model Forge. A sink node refers"
              + " to the storage by the same URN with the version 'latest'.")
  private String configurationUrn;
}
