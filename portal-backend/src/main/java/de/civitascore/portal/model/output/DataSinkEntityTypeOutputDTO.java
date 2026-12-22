package de.civitascore.portal.model.output;

import de.civitascore.portal.model.output.summary.DataStructureVersionSummaryDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Output DTO for an entity type of an NGSI-LD Data storage. */
@Schema(description = "Entity type of an NGSI-LD Data storage")
@Data
@EqualsAndHashCode(callSuper = true)
public class DataSinkEntityTypeOutputDTO extends BaseOutputDTO {

  @Schema(description = "ID of the Data storage the entity type belongs to")
  private UUID dataSinkId;

  private String entityType;

  @Schema(description = "Versioned CORE URN of the Data structure version of the entities")
  private String element;

  @Schema(description = "The Data structure version that element pins; unset if none is stored")
  private DataStructureVersionSummaryDTO dataStructureVersion;

  @Schema(accessMode = Schema.AccessMode.READ_ONLY)
  private DataSinkStatus status;
}
