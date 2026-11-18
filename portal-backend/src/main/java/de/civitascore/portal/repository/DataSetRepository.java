package de.civitascore.portal.repository;

import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.NonNull;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for {@link DataSet} entities. */
@Repository
public interface DataSetRepository extends NamedEntityRepository<DataSet, UUID> {

  // pipelines.dataSources is fetched because every dataset write re-asserts the DataSource→DataPool
  // scope rule across the existing pipelines; without it that check costs one lazy select per
  // pipeline.
  @EntityGraph(
      attributePaths = {
        "pipelines",
        "pipelines.runtimeStatus",
        "pipelines.dataSources",
        "namedApis"
      })
  @Override
  @NonNull Optional<DataSet> findById(@NonNull UUID id);

  /** Variant for saga trigger publishing: also fetches {@code pipelines.dataSources}. */
  @EntityGraph(attributePaths = {"pipelines", "pipelines.dataSources", "namedApis"})
  @Query("SELECT d FROM DataSet d WHERE d.id = :id")
  Optional<DataSet> findByIdWithPipelineDataSources(@Param("id") UUID id);

  /**
   * Moves a dataset from {@code expectedPoolId} to {@code target} in one statement, so no
   * concurrent move or new saga can slip in between check and write.
   *
   * @return 1 if the dataset was still in {@code expectedPoolId} with no saga in flight and is now
   *     in {@code target}, 0 otherwise
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "UPDATE DataSet d SET d.dataPool = :target, d.modifiedAt = :now, d.modifiedBy = :by"
          + " WHERE d.id = :id AND d.dataPool.id = :expectedPoolId AND d.pendingSagaType IS NULL")
  int moveFromPool(
      @Param("id") UUID id,
      @Param("expectedPoolId") UUID expectedPoolId,
      @Param("target") DataPool target,
      @Param("now") LocalDateTime now,
      @Param("by") UUID by);

  /** As {@link #moveFromPool}, for a dataset that must still have no pool. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "UPDATE DataSet d SET d.dataPool = :target, d.modifiedAt = :now, d.modifiedBy = :by"
          + " WHERE d.id = :id AND d.dataPool IS NULL AND d.pendingSagaType IS NULL")
  int moveFromNoPool(
      @Param("id") UUID id,
      @Param("target") DataPool target,
      @Param("now") LocalDateTime now,
      @Param("by") UUID by);

  /**
   * Find all datasets assigned to a specific datapool.
   *
   * @param dataPoolId the datapool ID
   * @return all datasets assigned to the datapool
   */
  List<DataSet> findAllByDataPoolId(UUID dataPoolId);

  /**
   * Check if any dataset is assigned to the given datapool.
   *
   * @param dataPoolId the datapool ID
   * @return true if at least one dataset is assigned
   */
  boolean existsByDataPoolId(UUID dataPoolId);

  /** Whether each dataset is released, keyed by its manifest's logical URN. */
  @Query(
      "SELECT new de.civitascore.portal.repository.ReferrerReleaseState(d.manifestLogicalUrn,"
          + " CASE WHEN d.dataSetStatus ="
          + " de.civitascore.portal.model.embedded.DataSetStatus.AVAILABLE"
          + " OR d.pendingSagaType ="
          + " de.civitascore.portal.model.embedded.PendingSagaType.UNRELEASE"
          + " THEN true ELSE false END)"
          + " FROM DataSet d WHERE d.manifestLogicalUrn IN :urns")
  List<ReferrerReleaseState> findReleaseStatesByManifestLogicalUrnIn(
      @Param("urns") Collection<String> urns);
}
