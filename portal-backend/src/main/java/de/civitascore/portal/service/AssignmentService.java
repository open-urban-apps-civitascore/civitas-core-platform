package de.civitascore.portal.service;

import de.civitascore.portal.mapper.AssignmentMapper;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.input.assignment.AssignmentInputDTO;
import de.civitascore.portal.repository.AssignmentRepository;
import de.civitascore.portal.util.InvalidInputException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Service for managing {@link Assignment} entities, which link groups and roles with optional
 * resource-level scoping (e.g., per datasource, dataset, or datastructure).
 */
@Service
@RequiredArgsConstructor
public class AssignmentService extends BaseService<Assignment, AssignmentInputDTO> {

  private final AssignmentRepository assignmentRepository;
  private final AssignmentMapper assignmentMapper;
  private final AssignmentFactory assignmentFactory;
  private final DashboardAccessSyncService dashboardAccessSyncService;

  @Override
  protected AssignmentRepository getRepository() {
    return assignmentRepository;
  }

  @Override
  protected AssignmentMapper getMapper() {
    return assignmentMapper;
  }

  @Override
  protected String getEntityName() {
    return Assignment.class.getSimpleName();
  }

  /**
   * Validates that a scope ID is provided when the scope type requires one before creating the
   * assignment.
   *
   * @param input the assignment creation input
   * @return the validated input
   * @throws InvalidInputException if a non-TENANT scope type is set without a scope ID
   */
  @Override
  protected AssignmentInputDTO preProcessCreateInput(AssignmentInputDTO input) {
    validateScopeId(input);
    return super.preProcessCreateInput(input);
  }

  /**
   * Validates that a scope ID is provided when the scope type requires one before updating the
   * assignment.
   *
   * @param input the assignment update input
   * @param existingEntity the current assignment entity
   * @return the validated input
   * @throws InvalidInputException if a non-TENANT scope type is set without a scope ID
   */
  @Override
  protected AssignmentInputDTO preProcessUpdateInput(
      AssignmentInputDTO input, Assignment existingEntity) {
    validateScopeId(input);
    // The previous scope/role may lose dashboard rights through this update.
    dashboardAccessSyncService.assignmentChanged(existingEntity);
    return super.preProcessUpdateInput(input, existingEntity);
  }

  /** Dashboard rights granted or changed by this assignment reach the engine at commit. */
  @Override
  protected Assignment postSave(Assignment entity, AssignmentInputDTO input) {
    dashboardAccessSyncService.assignmentChanged(entity);
    return super.postSave(entity, input);
  }

  /** Dashboard rights revoked by deleting this assignment reach the engine at commit. */
  @Override
  protected Assignment preProcessDelete(UUID id) {
    Assignment entity = super.preProcessDelete(id);
    dashboardAccessSyncService.assignmentChanged(entity);
    return entity;
  }

  private void validateScopeId(AssignmentInputDTO input) {
    if (input.getScopeType() != null
        && input.getScopeType() != ScopeType.TENANT
        && input.getScopeId() == null) {
      throw new InvalidInputException(
          "Assignment", "scopeId", "scopeId is required for scope type " + input.getScopeType());
    }
  }

  /**
   * Delegates entity assembly to the {@link AssignmentFactory}, which resolves group, role, and
   * scope references from the input DTO.
   *
   * @param entity the assignment entity
   * @param input the assignment input DTO
   * @return the fully assembled assignment entity
   */
  @Override
  protected Assignment postConvertToEntity(Assignment entity, AssignmentInputDTO input) {
    return assignmentFactory.build(entity, input);
  }

  /**
   * Finds all assignments for a user identified by their external (Keycloak) ID.
   *
   * @param externalId the external identity provider ID of the user
   * @return list of assignments associated with the user
   */
  public List<Assignment> findAllByUserExternalId(String externalId) {
    return getRepository().findAllByUserExternalId(externalId);
  }

  /**
   * Finds all assignments that reference the given role.
   *
   * @param roleId the role ID
   * @return list of assignments for the role
   */
  public List<Assignment> findAllByRoleId(UUID roleId) {
    return getRepository().findAllByRoleId(roleId);
  }

  /**
   * Finds all assignments with the given scope type that apply to the user via their group
   * memberships.
   *
   * @param userId the user ID
   * @param scopeType the scope type to filter by
   * @return list of matching assignments
   */
  public List<Assignment> findAllByUserIdAndScopeType(UUID userId, ScopeType scopeType) {
    return getRepository().findAllByUserIdAndScopeType(userId, scopeType);
  }

  /**
   * Finds all assignments with the given scope type for the given group.
   *
   * @param groupId the group ID
   * @param scopeType the scope type to filter by
   * @return list of matching assignments
   */
  public List<Assignment> findAllByGroupIdAndScopeType(UUID groupId, ScopeType scopeType) {
    return getRepository().findAllByGroupIdAndScopeType(groupId, scopeType);
  }

  /**
   * Finds all assignments with the given scope type that reference the given role.
   *
   * @param roleId the role ID
   * @param scopeType the scope type to filter by
   * @return list of matching assignments
   */
  public List<Assignment> findAllByRoleIdAndScopeType(UUID roleId, ScopeType scopeType) {
    return getRepository().findAllByRoleIdAndScopeType(roleId, scopeType);
  }

  /**
   * Finds all assignments scoped to a specific resource type and resource ID. Dispatches to the
   * appropriate repository query based on the {@link ScopeType}.
   *
   * @param scopeType the type of scoped resource (e.g., DATASOURCE, DATASET)
   * @param scopeId the ID of the scoped resource
   * @return list of matching assignments
   * @throws InvalidInputException if the scope type is unsupported
   */
  public List<Assignment> findAllByScopeTypeAndScopeId(ScopeType scopeType, UUID scopeId) {
    return switch (scopeType) {
      case DATASOURCE -> getRepository().findAllByScopeTypeAndDataSourceId(scopeType, scopeId);
      case DATASET -> getRepository().findAllByScopeTypeAndDatasetId(scopeType, scopeId);
      case DATASTRUCTURE ->
          getRepository().findAllByScopeTypeAndDataStructureId(scopeType, scopeId);
      case DATAPOOL -> getRepository().findAllByScopeTypeAndDataPoolId(scopeType, scopeId);
      default ->
          throw new InvalidInputException("Assignment", scopeType.name(), "Unsupported scope type");
    };
  }
}
