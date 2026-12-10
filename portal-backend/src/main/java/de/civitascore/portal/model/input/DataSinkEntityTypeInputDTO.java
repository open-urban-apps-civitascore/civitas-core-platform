package de.civitascore.portal.model.input;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** Input DTO for adding an entity type to an NGSI-LD Data storage. */
@Data
public class DataSinkEntityTypeInputDTO {

  @Schema(
      description =
          "NGSI-LD entity type: starts with a letter, letters, digits and underscores, at most 63"
              + " characters, not a term of the NGSI-LD core context")
  @NotBlank private String entityType;

  @Schema(
      description =
          "Versioned CORE URN of the Data structure version of the entities. Fixed once the entity"
              + " type exists: a Dataset uses one version per entity type.")
  @NotBlank private String element;
}
