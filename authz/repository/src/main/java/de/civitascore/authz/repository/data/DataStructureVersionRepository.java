package de.civitascore.authz.repository.data;

import de.civitascore.portal.model.entity.DataStructureVersion;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Read-only repository for the data structure a data structure version belongs to.
 *
 * <p>Used by {@link de.civitascore.authz.repository.service.DataStructureLookupService}. Reads the
 * same portal database as the portal backend via the shared {@code portal-model} entities.
 */
@Repository
public interface DataStructureVersionRepository extends JpaRepository<DataStructureVersion, UUID> {}
