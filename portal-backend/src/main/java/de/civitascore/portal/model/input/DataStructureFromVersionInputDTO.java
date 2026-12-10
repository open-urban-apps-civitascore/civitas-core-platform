package de.civitascore.portal.model.input;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * A new data structure whose version 1.0.0 is a copy of {@code sourceVersionId}. {@code
 * DataStructureService} sets {@code sourceVersionId} from the request path, so a request body
 * cannot set it.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DataStructureFromVersionInputDTO extends DataStructureInputDTO {

  @JsonIgnore private UUID sourceVersionId;
}
