package de.civitascore.portal.model.output;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import de.civitascore.portal.model.datasink.DataSinkConfigurationOutput;
import de.civitascore.portal.model.embedded.DataSinkType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Output DTO for DataSink entities. */
@Schema(description = "DataSink details")
@Data
@EqualsAndHashCode(callSuper = true)
public class DataSinkOutputDTO extends BaseOutputDTO {

  private UUID dataSetId;

  @Schema(
      description =
          "Ids of the Pipelines that write into this DataSink, sorted. More than one only for an"
              + " NGSI_LD DataSink")
  private List<UUID> pipelineIds = List.of();

  private DataSinkType dataSinkType;

  @Schema(description = "True if this DataSink is linked to a Pipeline")
  private boolean inUseByPipeline;

  @Schema(description = "True if any Layer publishes this DataSink")
  private boolean inUseByLayer;

  @Schema(
      description =
          "True if this DataSink's storage physically exists. Set once a provisioning saga has"
              + " completed; never reset to false.",
      accessMode = Schema.AccessMode.READ_ONLY)
  private boolean provisioned;

  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
  @JsonSubTypes({
    @JsonSubTypes.Type(value = FrostConfigurationOutput.class, name = "FROST"),
    @JsonSubTypes.Type(value = PostgisConfigurationOutput.class, name = "POSTGIS"),
    @JsonSubTypes.Type(value = NgsiLdConfigurationOutput.class, name = "NGSI_LD")
  })
  @Schema(
      oneOf = {
        PostgisConfigurationOutput.class,
        FrostConfigurationOutput.class,
        NgsiLdConfigurationOutput.class
      })
  private DataSinkConfigurationOutput configuration;

  @Schema(
      description = "Versioned CORE URN of this DataSink's configuration artifact in Model Forge")
  private String configurationUrn;
}
