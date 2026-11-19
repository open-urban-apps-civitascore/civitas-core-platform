package de.civitascore.portal.model.input;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Input DTO for updating data structure version resources. A {@code model} that is absent leaves
 * the stored model as it is; an empty one stores a model without members.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataStructureVersionInputDTO extends DataStructureVersionMetaInputDTO {

  private String modelName;

  @Schema(
      description =
          "Data model definition as a JSON Schema document. Absent keeps the stored model; an"
              + " empty object stores an empty model.")
  private Map<String, Object> model;

  private Map<String, Object> styles;

  /**
   * The published structures the diagram was built from, each pinned at the version it was loaded
   * at. The editor derives them from the diagram, like the model document.
   */
  private List<String> importedStructureUrns;
}
