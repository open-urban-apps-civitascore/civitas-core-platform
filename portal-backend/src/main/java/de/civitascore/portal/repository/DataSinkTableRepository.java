package de.civitascore.portal.repository;

import de.civitascore.portal.model.entity.DataSinkTable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for {@link DataSinkTable} entities. */
@Repository
public interface DataSinkTableRepository extends BaseRepository<DataSinkTable, UUID> {

  /** The tables of the given DataSink in every state. */
  List<DataSinkTable> findByDataSinkId(UUID dataSinkId);

  /** The table of the DataSet with this name in any state, ignoring case like PostgreSQL does. */
  @Query(
      "SELECT t FROM DataSinkTable t WHERE t.dataSet.id = :dataSetId"
          + " AND lower(t.name) = lower(:name)")
  Optional<DataSinkTable> findByDataSetIdAndNameIgnoreCase(
      @Param("dataSetId") UUID dataSetId, @Param("name") String name);
}
