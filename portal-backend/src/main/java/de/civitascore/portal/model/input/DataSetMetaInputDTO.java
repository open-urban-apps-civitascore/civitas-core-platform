package de.civitascore.portal.model.input;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** The metadata of a dataset: the fields that stay changeable while the dataset is released. */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataSetMetaInputDTO extends BaseDataEntityInputDTO {

  @NotBlank(message = "Name is required and must be between 3 and 255 characters") @Size(min = 3, max = 255, message = "Name must be between 3 and 255 characters") private String name;

  @NotBlank(message = "Description is required") private String description;

  @Schema(description = "Whether this dataset is publicly accessible, defaults to false")
  private Boolean openDataAccess = false;

  @Schema(
      description =
          "On create, the data pool the dataset is created in; null or omitted creates it without a"
              + " pool. On update, only the dataset's current pool is accepted: change the pool"
              + " with POST /v1/datasets/{id}/move.")
  private UUID datapoolId;

  /**
   * Whether the body contained {@code datapoolId}, so an update can tell "sent" from "omitted".
   * Derived from the setter, never from the wire.
   */
  @JsonIgnore
  @Schema(hidden = true)
  private boolean datapoolIdPresent;

  public void setDatapoolId(UUID datapoolId) {
    this.datapoolId = datapoolId;
    this.datapoolIdPresent = true;
  }
}
