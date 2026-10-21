package de.civitascore.authz.repository.data;

import de.civitascore.portal.model.entity.DataSet;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Read-only repository for dataset→datapool membership lookups.
 *
 * <p>Used by {@link de.civitascore.authz.repository.service.DatasetPoolService} to resolve the
 * datapool a single dataset belongs to (Epic 1 union inheritance). Reads the same portal database
 * as the portal backend via the shared {@code portal-model} entities.
 */
@Repository
public interface DataSetRepository extends JpaRepository<DataSet, UUID> {

  /**
   * Loads the dataset together with its named APIs in one query (left join), so that the
   * dataset-pool lookup can read "Enable subscriptions" without a second query.
   *
   * @param id the dataset id
   * @return the dataset with initialized named APIs, or empty if it does not exist
   */
  @EntityGraph(attributePaths = "namedApis")
  Optional<DataSet> findWithNamedApisById(UUID id);
}
