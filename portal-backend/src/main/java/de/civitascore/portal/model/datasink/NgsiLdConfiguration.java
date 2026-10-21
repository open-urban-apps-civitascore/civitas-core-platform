package de.civitascore.portal.model.datasink;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Data;

/**
 * Input configuration shape for an {@code NGSI_LD} DataSink. One sink holds the entities of one
 * NGSI-LD entity type; the entity IDs carry the dataset ID.
 */
@Schema(description = "Configuration for an NGSI_LD data sink")
@Data
public class NgsiLdConfiguration {

  @Schema(
      description =
          "Versioned CORE URN of the Element (a DataStructureVersion's model) that defines the"
              + " attributes of the entities.",
      requiredMode = Schema.RequiredMode.REQUIRED)
  private String element;

  @Schema(
      description =
          "NGSI-LD entity type of the entities. Unique among the dataset's NGSI_LD sinks.",
      pattern = "^[A-Za-z][A-Za-z0-9_]{0,62}$",
      example = "WeatherObserved",
      requiredMode = Schema.RequiredMode.REQUIRED)
  private String entityType;

  @Schema(
      description =
          "URL patterns that client subscriptions may notify. '*' is a whole host label and"
              + " matches one or more labels; the last two labels have no '*'. The scheme must be"
              + " https; http only when the entry says so."
              + " Loopback, private and cluster-internal hosts are not allowed. The dataset allows"
              + " the union over its NGSI_LD sinks.",
      example = "[\"https://*.stadt-x.de/\", \"https://partner.example.org/hook\"]")
  private List<String> notificationAllowlist;
}
