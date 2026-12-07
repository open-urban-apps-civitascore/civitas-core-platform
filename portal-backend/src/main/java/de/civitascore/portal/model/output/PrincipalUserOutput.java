package de.civitascore.portal.model.output;

import de.civitascore.portal.model.embedded.UserTitleType;
import de.civitascore.portal.security.dto.PrincipalUserDetails;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Output DTO representing the authenticated principal user for API responses. */
public record PrincipalUserOutput(
    @Schema(description = "User's unique identifier", example = "testuser") String username,
    @Schema(description = "User's email address", example = "user@example.com") String email,
    @Schema(description = "User's title", example = "MS") UserTitleType title,
    @Schema(description = "User's first name", example = "John") String firstName,
    @Schema(description = "User's last name", example = "Doe") String lastName,
    @Schema(description = "User's assignments with role, permissions, scope and group")
        List<MeAssignmentOutputDTO> assignments,
    @Schema(description = "Platform features that the portal offers on this installation")
        Features features) {

  /**
   * Platform features that an Operator switches on or off for the installation.
   *
   * @param ngsiLd whether new NGSI-LD Data storages and named APIs can be created
   */
  @Schema(name = "PlatformFeatures")
  public record Features(
      @Schema(description = "NGSI-LD Data storages and named APIs are available") boolean ngsiLd) {}

  public static PrincipalUserOutput fromPrincipal(
      PrincipalUserDetails principal, List<MeAssignmentOutputDTO> assignments, Features features) {
    return new PrincipalUserOutput(
        principal.getUsername(),
        principal.getEmail(),
        principal.getTitle(),
        principal.getGivenName(),
        principal.getFamilyName(),
        assignments,
        features);
  }
}
