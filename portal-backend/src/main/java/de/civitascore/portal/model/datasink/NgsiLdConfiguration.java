package de.civitascore.portal.model.datasink;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * Input configuration shape for an {@code NGSI_LD} DataSink. One sink holds the entities of one
 * NGSI-LD entity type, in the broker tenant of the dataset. The allowlist of notification targets
 * is on the named NGSI-LD API (R-49), not here.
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
          "NGSI-LD entity type of the entities. Several NGSI_LD sinks of the dataset can have"
              + " the same entity type; they must use the same data structure version.",
      pattern = "^[A-Za-z][A-Za-z0-9_]{0,62}$",
      example = "WeatherObserved",
      requiredMode = Schema.RequiredMode.REQUIRED)
  private String entityType;
}
