package de.civitascore.portal.model.input;

import lombok.Data;
import lombok.EqualsAndHashCode;

/** A new data structure version, which starts with an empty model. */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataStructureVersionCreateInputDTO extends DataStructureVersionNumberInputDTO {

  private String description;
}
