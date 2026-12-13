package de.civitascore.portal.repository;

import de.civitascore.portal.model.entity.UseCase;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

/**
 * The journal of installs. The install adds use cases, and an uninstall marks them. Nothing removes
 * them.
 */
public interface UseCaseRepository extends JpaRepository<UseCase, UUID> {

  /**
   * Whether the Data pool has an active use case of the package. A Data pool can have only one
   * active use case of a package. For a package without a Data pool, the Data pool is null, and an
   * instance can have only one active use case of such a package. The unique index {@code
   * uq_use_cases_active_package_datapool} also stops the second of two installs that run at the
   * same time.
   *
   * @param packageId the identity of the package
   * @param datapoolId the Data pool of the use case, or null for a package without a Data pool
   * @return whether such an active use case exists
   */
  default boolean existsActive(String packageId, UUID datapoolId) {
    return datapoolId == null
        ? existsByPackageIdAndDatapoolIdIsNullAndUninstalledAtIsNull(packageId)
        : existsByPackageIdAndDatapoolIdAndUninstalledAtIsNull(packageId, datapoolId);
  }

  boolean existsByPackageIdAndDatapoolIdIsNullAndUninstalledAtIsNull(String packageId);

  boolean existsByPackageIdAndDatapoolIdAndUninstalledAtIsNull(String packageId, UUID datapoolId);

  /**
   * Returns the use case and locks its row until the transaction ends. The uninstall reads the use
   * case this way. A second uninstall of the same use case that runs at the same time waits here
   * until the first one commits. Then it sees that the use case is uninstalled.
   *
   * @param id the id of the use case
   * @return the use case, if it exists
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<UseCase> findLockedById(UUID id);
}
