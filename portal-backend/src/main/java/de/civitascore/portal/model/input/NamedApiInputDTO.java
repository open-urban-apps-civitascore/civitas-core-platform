package de.civitascore.portal.model.input;

import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.input.validation.NamedApiAllowedSlug;
import de.civitascore.portal.model.input.validation.NamedApiAllowedSlugValidator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * Input DTO for a named API endpoint exposed by a dataset. Used in {@link
 * DataSetInputDTO#getNamedApis()} for POST/PUT/PATCH bodies.
 *
 * <p>Note: {@code previewUrl} is intentionally absent on the input side — it is server-built and
 * lives only on {@link de.civitascore.portal.model.output.NamedApiOutputDTO}.
 */
@Data
public class NamedApiInputDTO {

  @NotBlank(message = "Name is required") @Size(max = 255, message = "Name must be at most 255 characters") @Schema(
      description = "Human-readable display label for this named API. Max 255 characters.",
      example = "Traffic Sensor Readings")
  private String name;

  @NotBlank(message = "Slug is required") @NamedApiAllowedSlug
  @Size(max = 32, message = "Slug must be at most 32 characters") @Schema(
      description =
          "URL slug used as the path segment in the public route"
              + " /v1/datasets/{datasetId}/{slug}. Lowercase alphanumeric with internal hyphens,"
              + " max 32 characters, unique within a dataset, not one of the reserved platform"
              + " names (apis, usable-datasources, api, v1, admin), immutable while AVAILABLE.",
      example = "traffic",
      pattern = NamedApiAllowedSlugValidator.SHAPE_REGEX)
  private String slug;

  @NotNull(message = "Standard is required") @Schema(
      description =
          "API standard. CUSTOM allows free-form, non-standard APIs. Immutable once the dataset"
              + " reaches AVAILABLE.",
      example = "STA")
  private ApiStandard standard;

  @Size(max = 32, message = "Version must be at most 32 characters") @Schema(
      description =
          "Optional standard version (e.g. \"1.1\" for STA). Free-form string, max 32"
              + " characters.",
      example = "1.1")
  private String version;

  @Size(max = 150, message = "Description must be at most 150 characters") @Schema(
      description =
          "Optional free-form description of the named API surfaced in the dataset form and"
              + " discovery responses. Max 150 characters.",
      example = "Live traffic counter readings from city sensors.")
  private String description;

  @Schema(
      description =
          "\"Enable subscriptions\": clients can subscribe to changes of the entities through this"
              + " API. Only an NGSI_LD API can have it on; true for another standard gives 400."
              + " Optional, defaults to false. When it is off, creating subscriptions is rejected.",
      example = "false",
      defaultValue = "false")
  private Boolean subscriptionsEnabled = false;

  @Schema(
      description =
          "\"Enable data writes\": clients can create, change and delete entities through this"
              + " API. Only an NGSI_LD API can have it on; true for another standard gives 400."
              + " Optional, defaults to false. When it is off, write requests are rejected.",
      example = "false",
      defaultValue = "false")
  private Boolean writesEnabled = false;

  @Schema(
      description =
          "Allowlist of notification targets: URL patterns that client subscriptions through this"
              + " API may notify. Only an NGSI_LD API can have entries; a non-empty list for"
              + " another standard gives 400. Optional; absent or null is an empty list, and then"
              + " no subscription is possible. At most 100 entries. '*' is a whole host label and"
              + " matches one or more labels; the last two labels have no '*'. The scheme must be"
              + " https; http only when the entry says so. Loopback, private and cluster-internal"
              + " hosts are not allowed.",
      example = "[\"https://*.stadt-x.de/\", \"https://partner.example.org/hook\"]")
  private List<String> notificationAllowlist = new ArrayList<>();
}
