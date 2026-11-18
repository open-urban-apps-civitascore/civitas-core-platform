package de.civitascore.authz.repository.data;

import de.civitascore.portal.model.entity.DataSource;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Read-only repository for the data structure version a data source is bound to.
 *
 * <p>Used by {@link de.civitascore.authz.repository.service.DataStructureLookupService}. Reads the
 * same portal database as the portal backend via the shared {@code portal-model} entities.
 */
@Repository
public interface DataSourceRepository extends JpaRepository<DataSource, UUID> {}
