package de.civitascore.portal.model.output.summary;

import de.civitascore.portal.model.embedded.DataStructureType;
import de.civitascore.portal.model.output.DataStructureOutputDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Lightweight summary DTO for data structure entities, used in list endpoints and nested
 * references.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataStructureSummaryDTO extends BaseSummaryNamedDTO {
  @Schema(
      description = DataStructureOutputDTO.TYPE_DESCRIPTION,
      accessMode = Schema.AccessMode.READ_ONLY)
  private DataStructureType type;
}
