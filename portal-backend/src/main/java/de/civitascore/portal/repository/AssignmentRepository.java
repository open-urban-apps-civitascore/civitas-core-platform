package de.civitascore.portal.repository;

import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.Group;
import de.civitascore.portal.model.entity.Role;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.NonNull;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for {@link Assignment} entities. */
@Repository
public interface AssignmentRepository extends BaseRepository<Assignment, UUID> {

  /**
   * Find an assignment by ID with all related entities eagerly fetched. This prevents N+1 query
   * problems when loading assignments with their relationships.
   *
   * @param id the assignment ID
   * @return the assignment with eagerly fetched group, role, and scope entities
   */
  @EntityGraph(
      attributePaths = {"group", "role", "dataset", "dataSource", "dataStructure", "dataPool"})
  @Override
  @NonNull Optional<Assignment> findById(@NonNull UUID id);

  /**
   * Find all assignments for the given role ID with groups eagerly fetched. This prevents N+1 query
   * problems when loading assignments with their roles.
   *
   * @param roleId the role ID
   * @return the assignments with eagerly fetched groups
   */
  @EntityGraph(attributePaths = {"group"})
  @Query("SELECT a FROM Assignment a WHERE a.role.id = :roleId")
  List<Assignment> findAllByRoleId(@Param("roleId") UUID roleId);

  /**
   * Find all assignments for a data source with the given scope type.
   *
   * @param scopeType the scope type to filter by
   * @param dataSourceId the data source ID
   * @return assignments with eagerly fetched group, role, and dataSource
   */
  @EntityGraph(attributePaths = {"group", "role", "dataSource"})
  List<Assignment> findAllByScopeTypeAndDataSourceId(ScopeType scopeType, UUID dataSourceId);

  /**
   * Find all assignments for a dataset with the given scope type.
   *
   * @param scopeType the scope type to filter by
   * @param datasetId the dataset ID
   * @return assignments with eagerly fetched group, role, and dataset
   */
  @EntityGraph(attributePaths = {"group", "role", "dataset"})
  List<Assignment> findAllByScopeTypeAndDatasetId(ScopeType scopeType, UUID datasetId);

  /**
   * Find all assignments for a data structure with the given scope type.
   *
   * @param scopeType the scope type to filter by
   * @param dataStructureId the data structure ID
   * @return assignments with eagerly fetched group, role, and dataStructure
   */
  @EntityGraph(attributePaths = {"group", "role", "dataStructure"})
  List<Assignment> findAllByScopeTypeAndDataStructureId(ScopeType scopeType, UUID dataStructureId);

  /**
   * Find all assignments for a datapool with the given scope type.
   *
   * @param scopeType the scope type to filter by
   * @param dataPoolId the datapool ID
   * @return assignments with eagerly fetched group, role, and dataPool
   */
  @EntityGraph(attributePaths = {"group", "role", "dataPool"})
  List<Assignment> findAllByScopeTypeAndDataPoolId(ScopeType scopeType, UUID dataPoolId);

  /**
   * Check if an unscoped assignment exists for the given group and role.
   *
   * @param group the group
   * @param role the role
   * @return true if an unscoped assignment exists
   */
  boolean existsByGroupAndRoleAndScopeTypeIsNull(Group group, Role role);

  /**
   * Check if a scoped assignment exists for the given group, role, and scope type.
   *
   * @param group the group
   * @param role the role
   * @param scopeType the scope type
   * @return true if a matching scoped assignment exists
   */
  boolean existsByGroupAndRoleAndScopeType(Group group, Role role, ScopeType scopeType);

  /**
   * Find all assignments for a user identified by their external identity provider ID. Resolves
   * assignments via the user's group memberships with all related entities eagerly fetched.
   *
   * @param externalId the user's external identity provider ID (e.g., Keycloak subject)
   * @return assignments with eagerly fetched group, role, permissions, and scope entities
   */
  @EntityGraph(
      attributePaths = {
        "group",
        "role",
        "role.permissions",
        "dataStructure",
        "dataSource",
        "dataset",
        "dataPool"
      })
  @Query(
      "SELECT a FROM Assignment a"
          + " WHERE a.group IN (SELECT ug FROM User u JOIN u.groups ug"
          + " WHERE u.externalId = :externalId)")
  List<Assignment> findAllByUserExternalId(@Param("externalId") String externalId);

  /** Groups holding {@code permission} through any DATA-scoped assignment (any dataset/pool). */
  @Query(
      "SELECT DISTINCT a.group.id FROM Assignment a JOIN a.role.permissions p"
          + " WHERE p.name = :permission AND a.scopeType IN ("
          + " de.civitascore.portal.model.embedded.ScopeType.TENANT,"
          + " de.civitascore.portal.model.embedded.ScopeType.DATASET,"
          + " de.civitascore.portal.model.embedded.ScopeType.DATAPOOL)")
  List<UUID> findGroupIdsWithPermission(@Param("permission") String permission);

  /** Groups whose effective dataset scope grants the requested permission. */
  @Query(
      "SELECT DISTINCT a.group.id FROM Assignment a JOIN a.role.permissions p"
          + " WHERE p.name = :permission AND ("
          + " a.scopeType = de.civitascore.portal.model.embedded.ScopeType.TENANT"
          + " OR (a.scopeType = de.civitascore.portal.model.embedded.ScopeType.DATASET"
          + " AND a.dataset.id = :datasetId)"
          + " OR (a.scopeType = de.civitascore.portal.model.embedded.ScopeType.DATAPOOL"
          + " AND a.dataPool.id = :poolId))")
  List<UUID> findGroupIdsWithDatasetPermission(
      @Param("permission") String permission,
      @Param("datasetId") UUID datasetId,
      @Param("poolId") UUID poolId);

  /**
   * Finds all assignments with the given scope type that apply to a user via their group
   * memberships.
   *
   * @param userId the user ID
   * @param scopeType the scope type to filter by
   * @return assignments with eagerly fetched group, role, and scope entities
   */
  @EntityGraph(
      attributePaths = {
        "group",
        "role",
        "role.permissions",
        "dataStructure",
        "dataSource",
        "dataset",
        "dataPool"
      })
  @Query(
      "SELECT a FROM Assignment a"
          + " WHERE a.scopeType = :scopeType"
          + " AND a.group IN (SELECT ug FROM User u JOIN u.groups ug WHERE u.id = :userId)")
  List<Assignment> findAllByUserIdAndScopeType(
      @Param("userId") UUID userId, @Param("scopeType") ScopeType scopeType);

  /**
   * Finds all assignments with the given scope type for a specific group.
   *
   * @param groupId the group ID
   * @param scopeType the scope type to filter by
   * @return assignments with eagerly fetched group, role, and scope entities
   */
  @EntityGraph(
      attributePaths = {
        "group",
        "role",
        "role.permissions",
        "dataStructure",
        "dataSource",
        "dataset",
        "dataPool"
      })
  @Query("SELECT a FROM Assignment a WHERE a.group.id = :groupId AND a.scopeType = :scopeType")
  List<Assignment> findAllByGroupIdAndScopeType(
      @Param("groupId") UUID groupId, @Param("scopeType") ScopeType scopeType);

  /**
   * Finds all assignments with the given scope type that reference a specific role.
   *
   * @param roleId the role ID
   * @param scopeType the scope type to filter by
   * @return assignments with eagerly fetched group, role, and scope entities
   */
  @EntityGraph(
      attributePaths = {
        "group",
        "role",
        "role.permissions",
        "dataStructure",
        "dataSource",
        "dataset",
        "dataPool"
      })
  @Query("SELECT a FROM Assignment a WHERE a.role.id = :roleId AND a.scopeType = :scopeType")
  List<Assignment> findAllByRoleIdAndScopeType(
      @Param("roleId") UUID roleId, @Param("scopeType") ScopeType scopeType);
}
