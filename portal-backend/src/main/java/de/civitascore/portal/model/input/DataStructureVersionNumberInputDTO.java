package de.civitascore.portal.model.input;

import de.civitascore.portal.modelregistry.VersionBump;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import lombok.Data;

/** The version number a new or duplicated data structure version gets. */
@Data
public class DataStructureVersionNumberInputDTO {

  @Schema(
      description =
          "MAJOR for the next major above the highest version, MINOR for the next minor in the"
              + " major of baseVersionId",
      requiredMode = Schema.RequiredMode.REQUIRED)
  @NotNull(message = "'versionIncrement' is required") private VersionBump versionIncrement;

  @Schema(
      description =
          "The version of this data structure whose major a MINOR counts in. Defaults to the"
              + " duplicated version on a duplicate, and to the highest version on a create.")
  private UUID baseVersionId;
}
