package de.civitascore.portal.model.input;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import lombok.Data;

/** Moves a dataset into another data pool, or out of every pool. */
@Data
@Schema(
    description =
        "Moves a dataset into another data pool, or out of every pool. datapoolId is required;"
            + " null means no pool.")
public class DataSetMoveInputDTO {

  @Schema(
      description = "The data pool to move the dataset into; null removes it from its pool.",
      example = "6ba7b810-9dad-41d1-80b4-00c04fd430c8",
      requiredMode = Schema.RequiredMode.REQUIRED,
      nullable = true)
  private UUID datapoolId;
}
