package de.civitascore.portal.model.output;

import de.civitascore.portal.model.datasink.DataSinkConfigurationOutput;
import de.civitascore.portal.model.output.summary.DataStructureVersionSummaryDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Data;

/** Output configuration shape for an {@code NGSI_LD} DataSink. */
@Schema(description = "Configuration for an NGSI_LD data sink (output)")
@Data
public class NgsiLdConfigurationOutput implements DataSinkConfigurationOutput {

  @Schema(
      description =
          "Versioned CORE URN of the Element (a DataStructureVersion's model) that defines the"
              + " attributes of the entities")
  private String element;

  /** Read-only projection of {@link #element}; the input side stays URN-only. */
  @Schema(
      description =
          "The DataStructureVersion pinned by 'element', resolved via its model URN; absent when"
              + " no stored version carries that URN",
      accessMode = Schema.AccessMode.READ_ONLY)
  private DataStructureVersionSummaryDTO dataStructureVersion;

  @Schema(description = "NGSI-LD entity type of the entities", example = "WeatherObserved")
  private String entityType;

  @Schema(description = "URL patterns that client subscriptions may notify")
  private List<String> notificationAllowlist;
}
