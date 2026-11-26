package de.civitascore.portal.model.output;

import de.civitascore.portal.model.embedded.ApiStandard;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.Data;

/**
 * Output DTO for a named API endpoint exposed by a dataset (per concepts #1379 / #1383 / #1384, ADR
 * #1362). Used in {@link DataSetOutputDTO#getNamedApis()} for GET responses.
 *
 * <p>Mirrors {@link de.civitascore.portal.model.input.NamedApiInputDTO} plus a server-built {@code
 * previewUrl}, which is the predicted public URL once the dataset reaches AVAILABLE, and the
 * server-built {@code links}.
 */
@Data
public class NamedApiOutputDTO {

  @Schema(
      description = "Id of the named API; a Layer names the API that publishes it by this id.",
      accessMode = Schema.AccessMode.READ_ONLY)
  private UUID id;

  @Schema(
      description = "Human-readable display label for this named API.",
      example = "Traffic Sensor Readings")
  private String name;

  @Schema(
      description =
          "URL slug used as the path segment in the public route"
              + " /v1/datasets/{datasetId}/{slug}.",
      example = "traffic")
  private String slug;

  @Schema(description = "API standard.", example = "STA")
  private ApiStandard standard;

  @Schema(description = "Optional standard version (e.g. \"1.1\" for STA).", example = "1.1")
  private String version;

  @Schema(
      description = "Optional free-form description of the named API. Max 150 characters.",
      example = "Live traffic counter readings from city sensors.")
  private String description;

  @Schema(
      description =
          "\"Enable subscriptions\": clients can subscribe to changes of the entities through this"
              + " API. Always false for a standard other than NGSI_LD.",
      example = "false")
  private boolean subscriptionsEnabled;

  @Schema(
      description =
          "\"Enable data writes\": clients can create, change and delete entities through this"
              + " API. Always false for a standard other than NGSI_LD.",
      example = "false")
  private boolean writesEnabled;

  @Schema(
      description =
          "Allowlist of notification targets: URL patterns that client subscriptions through this"
              + " API may notify. Empty when no subscription is possible. Always empty for a"
              + " standard other than NGSI_LD.",
      example = "[\"https://*.stadt-x.de/\"]")
  private List<String> notificationAllowlist = new ArrayList<>();

  @Schema(
      description =
          "Predicted public URL once the dataset reaches AVAILABLE: "
              + "{publicUrl}/{slug}, where publicUrl is the base the saga provisioned the APISIX"
              + " route under (APISIX_API_PUBLIC_URL). Falls back to"
              + " {civitas.api.base-url}/v1/datasets/{datasetId}/{slug} for datasets provisioned"
              + " before the saga set publicUrl. Server-populated; absent before the dataset is"
              + " persisted.",
      accessMode = Schema.AccessMode.READ_ONLY,
      example =
          "https://api.core.civitasconnect.digital/v1/datasets/b7c8b5d4-3d9c-4e3b-9a12-6b7c3f1d9e2a/traffic")
  private String previewUrl;

  @Schema(
      description =
          "Related resources of the named API. For an NGSI_LD API: one link with rel"
              + " 'ngsi-ld-context' for each entity type of the NGSI_LD data sinks of the dataset,"
              + " pointing to the JSON-LD @context of the entity type below this API"
              + " ({previewUrl}/ngsi-ld/v1/jsonldContexts/{urn}:{entityType}) and titled with the"
              + " entity type."
              + " Empty for other standards. Server-populated.",
      accessMode = Schema.AccessMode.READ_ONLY)
  private List<Link> links = new ArrayList<>();

  /**
   * A related resource of a named API.
   *
   * @param rel the relation type, e.g. {@code ngsi-ld-context}
   * @param href the absolute URL of the resource
   * @param title a human-readable title, e.g. the NGSI-LD entity type
   */
  @Schema(name = "NamedApiLink", description = "A related resource of a named API.")
  public record Link(
      @Schema(example = "ngsi-ld-context") String rel,
      @Schema(
              example =
                  "https://api.example.org/v1/datasets/b7c8b5d4-3d9c-4e3b-9a12-6b7c3f1d9e2a/weather/ngsi-ld/v1/jsonldContexts/urn:core:platform:civitas:element:common:4efe004c-2dcb-8c11-b006-ca19ac540baf:1.0.0:WeatherObserved")
          String href,
      @Schema(example = "WeatherObserved") String title) {}
}
