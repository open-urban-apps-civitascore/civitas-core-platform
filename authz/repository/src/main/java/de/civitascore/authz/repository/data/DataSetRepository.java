package de.civitascore.authz.repository.data;

import de.civitascore.portal.model.entity.DataSet;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Read-only repository for dataset→datapool membership lookups.
 *
 * <p>Used by {@link de.civitascore.authz.repository.service.DatasetPoolService} to resolve the
 * datapool a single dataset belongs to (DATAPOOL grants cover every dataset of the pool), and the
 * reverse direction (every dataset in a set of pools) for OPA's dataset-listing rules. Reads the
 * same portal database as the portal backend via the shared {@code portal-model} entities.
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

  @Query("select d.id from DataSet d where d.dataPool.id in :poolIds")
  List<UUID> findIdsByDataPoolIdIn(@Param("poolIds") Collection<UUID> poolIds);

  /** Id and static name of every dataset that has a static name, without the entity graph. */
  @Query(
      "select d.id as id, d.staticName as staticName from DataSet d where d.staticName is not null")
  List<DatasetStaticName> findAllStaticNames();

  /** Projection for {@link #findAllStaticNames()}. */
  interface DatasetStaticName {
    UUID getId();

    String getStaticName();
  }

  /** The datasets with the given static name (readable schema name). */
  @Query("select d.id from DataSet d where d.staticName = :staticName")
  List<UUID> findIdsByStaticName(@Param("staticName") String staticName);
}
