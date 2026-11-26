package de.civitascore.authz.repository.model.dto;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The data structure a data structure version belongs to.
 *
 * <p>Returned by the {@code /api/v1/structure-version/{versionId}} endpoint and consumed by OPA:
 * read rights are granted on the data structure, never on a single version.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StructureVersionResponse {
  private UUID dataStructureId;
}
