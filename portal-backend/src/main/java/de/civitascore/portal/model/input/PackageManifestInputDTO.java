package de.civitascore.portal.model.input;

import de.civitascore.portal.model.entity.UseCase;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/**
 * The package to install: its identity, its version and its members. The request contains the
 * content of each member.
 */
@Data
public class PackageManifestInputDTO {

  /**
   * The largest number of members in one package. One request creates an artifact for each member,
   * so the limit also limits the work of one request.
   */
  public static final int MAX_MEMBERS = 200;

  @NotBlank(message = "id is required") @Size(max = UseCase.PACKAGE_ID_LENGTH, message = "id must not exceed {max} characters") @Schema(
      description =
          "The identity of the package. The journal keeps it as it is and does not interpret it."
              + " It does not have to be a CORE URN.",
      example = "tree-cadastre")
  private String id;

  @Size(max = UseCase.PACKAGE_VERSION_LENGTH, message = "version must not exceed {max} characters") @Schema(description = "The version of the package", example = "1.0.0")
  private String version;

  // The element constraints apply to each member. A cascaded @Valid alone skips a null member.
  @NotEmpty(message = "members is required") @Size(max = MAX_MEMBERS, message = "members must not have more than {max} entries") @Schema(description = "The members of the package")
  private List<@NotNull(message = "members must not contain null") @Valid PackageMemberInputDTO>
      members;
}
