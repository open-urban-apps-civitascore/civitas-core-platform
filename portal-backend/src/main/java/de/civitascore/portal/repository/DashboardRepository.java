package de.civitascore.portal.repository;

import de.civitascore.portal.model.entity.Dashboard;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Persistence of the dashboards of a dataset. */
@Repository
public interface DashboardRepository extends BaseRepository<Dashboard, UUID> {

  Optional<Dashboard> findByExternalDashboardId(String externalDashboardId);

  boolean existsByExternalDashboardId(String externalDashboardId);

  /** The ids of the given datasets that have at least one dashboard. */
  @Query("SELECT DISTINCT d.dataSet.id FROM Dashboard d WHERE d.dataSet.id IN :dataSetIds")
  Set<UUID> findDataSetIdsWithDashboards(@Param("dataSetIds") Collection<UUID> dataSetIds);

  List<Dashboard> findByDataSetId(UUID dataSetId);
}
