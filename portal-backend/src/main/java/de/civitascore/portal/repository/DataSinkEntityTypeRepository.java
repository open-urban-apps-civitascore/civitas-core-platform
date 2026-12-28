package de.civitascore.portal.repository;

import de.civitascore.portal.model.entity.DataSinkEntityType;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for {@link DataSinkEntityType} entities. */
@Repository
public interface DataSinkEntityTypeRepository extends BaseRepository<DataSinkEntityType, UUID> {

  /** The entity types of the given DataSink in every state. */
  List<DataSinkEntityType> findByDataSinkId(UUID dataSinkId);
}
