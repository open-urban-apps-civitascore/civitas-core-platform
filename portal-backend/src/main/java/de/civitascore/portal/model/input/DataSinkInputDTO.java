package de.civitascore.portal.model.input;

import com.fasterxml.jackson.annotation.JsonIgnore;
import de.civitascore.portal.model.embedded.DataSinkType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Input DTO for creating and replacing a Data storage of a Dataset. */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataSinkInputDTO extends DataSetOwnedInputDTO {

  @Schema(description = "The name of the Data storage.", example = "Geodaten-Speicher")
  @NotBlank(message = "Name is required") private String name;

  @Schema(description = "An optional description of the Data storage.")
  private String description;

  @Schema(
      description =
          "The type of the Data storage. A Dataset has at most one Data storage per type,"
              + " including one that is scheduled for deletion.")
  @NotNull private DataSinkType dataSinkType;

  @Schema(
      description =
          "The tables or entity types of the Data storage. Absent means none; a replace sends the"
              + " whole list.")
  @Valid private DataSinkConfigurationInputDTO configuration;

  /** Taken from the {@code confirmDataLoss} query parameter, never from the body. */
  @JsonIgnore private boolean confirmDataLoss;
}
