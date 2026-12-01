package de.civitascore.portal.model.input;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** A new data structure, whose version 1.0.0 is empty or a copy of {@code sourceVersionId}. */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataStructureCreateInputDTO extends DataStructureInputDTO {

  @Schema(
      description =
          "A version to copy as version 1.0.0 of the new data structure; without it, version"
              + " 1.0.0 has an empty model.")
  private UUID sourceVersionId;
}
