package de.civitascore.portal.repository;

import de.civitascore.portal.model.entity.DataSinkEntityType;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for {@link DataSinkEntityType} entities. */
@Repository
public interface DataSinkEntityTypeRepository extends BaseRepository<DataSinkEntityType, UUID> {}
