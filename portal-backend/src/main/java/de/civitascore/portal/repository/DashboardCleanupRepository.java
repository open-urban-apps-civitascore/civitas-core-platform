package de.civitascore.portal.repository;

import de.civitascore.portal.model.entity.DashboardCleanup;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Dashboard-service objects of deleted datasets that a cleanup saga must still remove. */
@Repository
public interface DashboardCleanupRepository extends JpaRepository<DashboardCleanup, UUID> {

  @Query("SELECT c.datasetId FROM DashboardCleanup c")
  List<UUID> findAllDatasetIds();

  /** Locks the row, so that two backend instances cannot start two cleanup sagas for it. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT c FROM DashboardCleanup c WHERE c.datasetId = :datasetId")
  Optional<DashboardCleanup> lockById(@Param("datasetId") UUID datasetId);
}
