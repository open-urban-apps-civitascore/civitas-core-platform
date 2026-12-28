package de.civitascore.portal.model.input;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import lombok.Data;

/** Request to install one package on this instance. */
@Data
public class UseCaseInputDTO {

  @Schema(
      description =
          "The Data pool of the Data sources and of the Datasets of the package. It is necessary"
              + " when the package has a member of the kind datasource or dataset. A Data pool can"
              + " have only one active use case of a package.")
  private UUID datapoolId;

  @Valid @NotNull(message = "package is required") @JsonProperty("package")
  @Schema(description = "The package to install")
  private PackageManifestInputDTO packageManifest;
}
