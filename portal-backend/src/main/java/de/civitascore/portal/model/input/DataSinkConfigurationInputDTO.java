package de.civitascore.portal.model.input;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * The parts of a Data storage: the tables of a POSTGIS storage or the entity types of an NGSI_LD
 * storage.
 */
@Data
public class DataSinkConfigurationInputDTO {

  @Schema(
      description =
          "The tables of a Geospatial (POSTGIS) Data storage. The list replaces the stored one: an"
              + " entry with an id keeps that table, an entry without an id adds a table, and a"
              + " missing table is removed. Empty for every other type.")
  @JsonSetter(nulls = Nulls.FAIL)
  private List<@Valid @NotNull DataSinkTableInputDTO> tables = new ArrayList<>();

  @Schema(
      description =
          "The entity types of an NGSI-LD Data storage. An entry without an id adds an entity type;"
              + " an existing entity type cannot change or go. Empty for every other type.")
  @JsonSetter(nulls = Nulls.FAIL)
  private List<@Valid @NotNull DataSinkEntityTypeInputDTO> entityTypes = new ArrayList<>();
}
