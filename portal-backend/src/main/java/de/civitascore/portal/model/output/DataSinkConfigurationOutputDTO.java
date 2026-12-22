package de.civitascore.portal.model.output;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Data;

/** The parts of a Data storage, each with its status. */
@Data
public class DataSinkConfigurationOutputDTO {

  @Schema(
      description =
          "The tables of a Geospatial (POSTGIS) Data storage, sorted by name, including tables"
              + " scheduled for deletion; empty for every other type")
  private List<DataSinkTableOutputDTO> tables = List.of();

  @Schema(
      description =
          "The entity types of an NGSI-LD Data storage, sorted; empty for every other type")
  private List<DataSinkEntityTypeOutputDTO> entityTypes = List.of();
}
