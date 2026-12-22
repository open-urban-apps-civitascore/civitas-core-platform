package de.civitascore.portal.service;

import de.civitascore.portal.mapper.DataPoolMapper;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.User;
import de.civitascore.portal.model.input.DataPoolInputDTO;
import de.civitascore.portal.repository.DataPoolRepository;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSourceRepository;
import de.civitascore.portal.repository.UserRepository;
import de.civitascore.portal.security.AllowedScopes;
import de.civitascore.portal.security.AssignmentChangeAuthorizer;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for managing {@link DataPool} entities. Enforces the constraints that a datapool cannot
 * be deleted while datasets are still assigned to it or while datasources are still scoped to it.
 */
@Service
public class DataPoolService extends BaseDataEntityService<DataPool, DataPoolInputDTO> {

  private final DataPoolRepository dataPoolRepository;
  private final DataPoolMapper dataPoolMapper;
  private final DataSetRepository dataSetRepository;
  private final DataSourceRepository dataSourceRepository;
  private final UserRepository userRepository;
  private final AssignmentFactory assignmentFactory;
  private final AssignmentChangeAuthorizer assignmentChangeAuthorizer;
  private final ObjectProvider<AllowedScopes> allowedScopesProvider;
  private final DashboardAccessSyncService dashboardAccessSyncService;

  public DataPoolService(
      DataPoolRepository dataPoolRepository,
      DataPoolMapper dataPoolMapper,
      DataSetRepository dataSetRepository,
      DataSourceRepository dataSourceRepository,
      UserRepository userRepository,
      AssignmentFactory assignmentFactory,
      AssignmentChangeAuthorizer assignmentChangeAuthorizer,
      ObjectProvider<AllowedScopes> allowedScopesProvider,
      DashboardAccessSyncService dashboardAccessSyncService) {
    this.dataPoolRepository = dataPoolRepository;
    this.dataPoolMapper = dataPoolMapper;
    this.dataSetRepository = dataSetRepository;
    this.dataSourceRepository = dataSourceRepository;
    this.userRepository = userRepository;
    this.assignmentFactory = assignmentFactory;
    this.assignmentChangeAuthorizer = assignmentChangeAuthorizer;
    this.allowedScopesProvider = allowedScopesProvider;
    this.dashboardAccessSyncService = dashboardAccessSyncService;
  }

  @Override
  protected DataPoolRepository getRepository() {
    return dataPoolRepository;
  }

  @Override
  protected DataPoolMapper getMapper() {
    return dataPoolMapper;
  }

  @Override
  protected String getEntityName() {
    return DataPool.class.getSimpleName();
  }

  @Override
  protected AssignmentFactory getAssignmentFactory() {
    return assignmentFactory;
  }

  @Override
  protected AssignmentChangeAuthorizer getAssignmentChangeAuthorizer() {
    return assignmentChangeAuthorizer;
  }

  @Override
  protected ObjectProvider<AllowedScopes> getAllowedScopes() {
    return allowedScopesProvider;
  }

  /**
   * Resolves the optional {@code contactPersonId} into the managed {@link User} entity. Null is
   * accepted; an unknown ID is rejected with {@link ResourceNotFoundException} (HTTP 404).
   */
  @Override
  protected DataPool postConvertToEntity(DataPool entity, DataPoolInputDTO input) {
    List<Assignment> before =
        entity.getAssignments() == null ? List.of() : List.copyOf(entity.getAssignments());
    DataPool processed = super.postConvertToEntity(entity, input);
    registerDashboardAccessChange(processed, before);
    if (input.getContactPersonId() == null) {
      processed.setContactPerson(null);
      return processed;
    }
    User contactPerson =
        userRepository
            .findById(input.getContactPersonId())
            .orElseThrow(() -> new ResourceNotFoundException("User", input.getContactPersonId()));
    processed.setContactPerson(contactPerson);
    return processed;
  }

  /**
   * A changed assignment with a dashboard right changes the dashboard rights of every dataset in
   * the data pool. The assignment endpoints register such changes themselves; this covers the
   * assignments in the request body of the data pool.
   */
  private void registerDashboardAccessChange(DataPool pool, Collection<Assignment> before) {
    if (pool.getId() == null) {
      return; // A new data pool has no datasets yet.
    }
    Collection<Assignment> after =
        pool.getAssignments() == null ? List.of() : pool.getAssignments();
    Set<String> beforeKeys = keys(before);
    Set<String> afterKeys = keys(after);
    boolean dashboardAccessChanged =
        before.stream()
                .filter(a -> !afterKeys.contains(key(a)))
                .anyMatch(a -> DashboardAccessSyncService.grantsDashboardAccess(a.getRole()))
            || after.stream()
                .filter(a -> !beforeKeys.contains(key(a)))
                .anyMatch(a -> DashboardAccessSyncService.grantsDashboardAccess(a.getRole()));
    if (dashboardAccessChanged) {
      dataSetRepository.findAllByDataPoolId(pool.getId()).stream()
          .map(DataSet::getId)
          .forEach(dashboardAccessSyncService::dataSetAccessChanged);
    }
  }

  private static Set<String> keys(Collection<Assignment> assignments) {
    return assignments.stream().map(DataPoolService::key).collect(Collectors.toSet());
  }

  /** The same identity as the assignment change check: group and role. */
  private static String key(Assignment assignment) {
    return Objects.toString(assignment.getGroup() == null ? null : assignment.getGroup().getId())
        + "/"
        + Objects.toString(assignment.getRole() == null ? null : assignment.getRole().getId());
  }

  /**
   * Deletes a datapool by ID. Fails if any datasets are still assigned to this datapool.
   *
   * @param id the datapool ID
   * @throws ResourceNotFoundException if no datapool with the given ID exists
   * @throws ResourceInUseException if datasets are still assigned to this datapool
   */
  @Override
  @Transactional
  public void deleteById(UUID id) {
    findByIdOrThrow(id);
    if (dataSetRepository.existsByDataPoolId(id)) {
      throw new ResourceInUseException(
          "DataPool", id, "Cannot delete datapool — Dataset(s) are still assigned to it");
    }
    if (dataSourceRepository.existsByScopedDataPools_Id(id)) {
      throw new ResourceInUseException(
          "DataPool", id, "Cannot delete datapool — DataSource(s) are still scoped to it");
    }
    super.deleteById(id);
  }
}
