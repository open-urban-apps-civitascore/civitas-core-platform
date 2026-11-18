package de.civitascore.authz.repository.model.dto;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The data structure version a data source is bound to.
 *
 * <p>Returned by the {@code /api/v1/datasource-structure-version/{dataSourceId}} endpoint and
 * consumed by OPA: a data source write that keeps this version needs no read check on its data
 * structure. {@code null} when the data source has no version.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DataSourceStructureResponse {
  private UUID dataStructureVersionId;
}
