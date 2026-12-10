package de.civitascore.portal.repository;

import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import java.time.Instant;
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
import org.springframework.transaction.annotation.Transactional;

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

  /**
   * Stores the static name (readable schema name) once; an already stored name is never replaced.
   */
  @Modifying
  @Transactional
  @Query("UPDATE DataSet d SET d.staticName = :name" + " WHERE d.id = :id AND d.staticName IS NULL")
  int assignStaticName(@Param("id") UUID id, @Param("name") String name);

  /** Whether another dataset already has this static name (readable schema name). */
  boolean existsByStaticNameAndIdNot(String staticName, UUID id);

  /** The static name (readable schema name) of a dataset, if any. */
  @Query("SELECT d.staticName FROM DataSet d WHERE d.id = :id")
  Optional<String> findStaticName(@Param("id") UUID id);

  /** Id, name and manifest of every dataset that has no static name yet. */
  @Query(
      "SELECT d.id AS id, d.name AS name, d.manifestLogicalUrn AS manifestLogicalUrn"
          + " FROM DataSet d WHERE d.staticName IS NULL")
  List<StaticNameCandidate> findWithoutStaticName();

  /** A dataset without a static name, without the entity graph. */
  interface StaticNameCandidate {
    UUID getId();

    String getName();

    String getManifestLogicalUrn();
  }

  /**
   * Marks the dashboard rights of the given datasets as not yet in the dashboard engine. A change
   * of rights starts the retry of the dashboard sync again from zero.
   *
   * @return the number of marked datasets
   */
  @Modifying
  @Transactional
  @Query(
      "UPDATE DataSet d SET d.dashboardAccessStale = true, d.dashboardSyncAttempts = 0,"
          + " d.dashboardSyncNextAttemptAt = null WHERE d.id IN :ids")
  int markDashboardAccessStale(@Param("ids") Collection<UUID> ids);

  /**
   * Ids of the datasets whose scheduled retry of the dashboard sync is due: marked, no saga in
   * flight, and the time of the next attempt is reached.
   */
  @Query(
      "SELECT d.id FROM DataSet d WHERE d.dashboardAccessStale = true"
          + " AND d.pendingSagaType IS NULL AND d.dashboardSyncNextAttemptAt <= :now")
  List<UUID> findIdsDueForDashboardSyncRetry(@Param("now") Instant now);

  /** Ids of all datasets in the given status. */
  @Query("SELECT d.id FROM DataSet d WHERE d.dataSetStatus = :status")
  List<UUID> findIdsByDataSetStatus(@Param("status") DataSetStatus status);

  /**
   * Locks the dataset row for the rest of the transaction and returns its current pending saga type
   * straight from the database. Serializes concurrent dashboard changes: a second request waits for
   * the first to commit and then sees the saga the first one started.
   *
   * @param id the dataset id
   * @return the pending saga type name, or {@code null} when no saga is in flight
   */
  @Query(
      value = "SELECT pending_saga_type FROM datasets WHERE id = :id FOR UPDATE",
      nativeQuery = true)
  String lockAndReadPendingSagaType(@Param("id") UUID id);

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
