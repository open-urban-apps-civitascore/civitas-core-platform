package de.civitascore.portal.model.input;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** A table of a Geospatial Data storage in the storage's configuration. */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataSinkTableInputDTO extends BaseInputDTO {

  @Schema(description = "Id of an existing table; absent for a new table")
  private UUID id;

  // ASCII-only, so the case-insensitive uniqueness check matches PostgreSQL's case folding.
  // PostgreSQL truncates a longer name, so the size limit rejects it here.
  @Schema(
      description =
          "Name of the PostGIS table, unique in the Dataset ignoring case. Fixed once the table is"
              + " provisioned.")
  @NotBlank @Size(max = 63) @Pattern(
      regexp = "^[A-Za-z_][A-Za-z0-9_]*$",
      message =
          "Table name must start with a letter or underscore and contain only letters, digits and"
              + " underscores")
  private String name;

  @Schema(
      description =
          "Versioned CORE URN of the Data structure version of the rows. Fixed once the table is"
              + " provisioned.")
  @NotBlank private String element;
}
