package de.civitascore.portal.model.output;

import de.civitascore.portal.model.output.summary.DataStructureVersionSummaryDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Output DTO for a table of a Geospatial Data storage. */
@Schema(description = "Table of a Geospatial Data storage")
@Data
@EqualsAndHashCode(callSuper = true)
public class DataSinkTableOutputDTO extends BaseOutputDTO {

  private UUID dataSetId;

  @Schema(description = "ID of the Data storage the table belongs to")
  private UUID dataSinkId;

  @Schema(description = "Name of the PostGIS table")
  private String name;

  @Schema(description = "Versioned CORE URN of the Data structure version of the rows")
  private String element;

  @Schema(description = "The Data structure version that element pins; unset if none is stored")
  private DataStructureVersionSummaryDTO dataStructureVersion;

  @Schema(accessMode = Schema.AccessMode.READ_ONLY)
  private DataSinkStatus status;

  @Schema(description = "True if any Layer shows this table")
  private boolean inUseByLayer;
}
