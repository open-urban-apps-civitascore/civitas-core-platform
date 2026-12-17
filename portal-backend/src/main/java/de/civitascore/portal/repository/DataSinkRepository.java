package de.civitascore.portal.repository;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.entity.DataSink;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for {@link DataSink} entities. */
@Repository
public interface DataSinkRepository extends BaseRepository<DataSink, UUID> {

  /**
   * Find a DataSink by ID with related entities eagerly fetched, preventing N+1 queries.
   *
   * @param id the DataSink ID
   * @return the DataSink with eagerly fetched dataSet and pipelines
   */
  @EntityGraph(attributePaths = {"dataSet", "pipelines"})
  @Query("SELECT s FROM DataSink s WHERE s.id = :id")
  Optional<DataSink> findByIdWithRelations(UUID id);

  /** The DataSinks the given Pipeline writes into. */
  List<DataSink> findByPipelinesId(UUID pipelineId);

  /** The DataSinks of the given DataSet in every state. */
  List<DataSink> findByDataSetId(UUID dataSetId);

  List<DataSink> findByDataSetIdAndState(UUID dataSetId, DataSinkState state);

  /**
   * Whether each sink counts as released, keyed by the sink's logical URN: its Dataset is released,
   * or one of its tables or entity types is provisioned. A provisioned table or entity type keeps
   * the shape of the Data structure version it was created from, so that version must not return to
   * Draft and change its content.
   */
  @Query(
      "SELECT new de.civitascore.portal.repository.ReferrerReleaseState(s.configurationLogicalUrn,"
          + " CASE WHEN s.dataSet.dataSetStatus ="
          + " de.civitascore.portal.model.embedded.DataSetStatus.AVAILABLE"
          + " OR s.dataSet.pendingSagaType ="
          + " de.civitascore.portal.model.embedded.PendingSagaType.UNRELEASE"
          + " OR EXISTS (SELECT t FROM DataSinkTable t WHERE t.dataSink = s AND t.provisioned = true)"
          + " OR EXISTS (SELECT e FROM DataSinkEntityType e WHERE e.dataSink = s"
          + " AND e.provisioned = true)"
          + " THEN true ELSE false END)"
          + " FROM DataSink s WHERE s.configurationLogicalUrn IN :urns")
  List<ReferrerReleaseState> findReleaseStatesByConfigurationLogicalUrnIn(
      @Param("urns") Collection<String> urns);
}
