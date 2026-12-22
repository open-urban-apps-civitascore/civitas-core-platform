package de.civitascore.portal.security;

import de.civitascore.portal.model.embedded.PermissionName;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.security.dto.PrincipalUserDetails;
import de.civitascore.portal.service.AssignmentService;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Authorizes that the current caller may reference scope-bearing entities by ID in a request body.
 *
 * <p>OPA authorizes the endpoint and emits a scope header, but it never sees the request body — and
 * that header is typed to the route's own scope (derived from the first path segment). A body that
 * references a <em>different</em> scope type (e.g. {@code dataSourceIds} on the DATASET-rooted
 * {@code POST /datasets/{id}/pipelines}) is therefore not covered by the header. This authorizer
 * closes that gap.
 *
 * <p>Grant rule for a requested set of {@code scopeType} IDs:
 *
 * <ul>
 *   <li>A TENANT caller (header wildcard {@code *}) may reference anything — OPA only emits the
 *       wildcard for a tenant-wide grant, which cascades to every resource type.
 *   <li>Otherwise the caller's assignments are resolved from the database: an unscoped/TENANT
 *       assignment carrying the type's READ permission grants all; failing that, every referenced
 *       ID must be covered by an assignment of the matching scope type carrying that permission.
 *   <li>A missing scope header (direct backend access bypassing APISIX/OPA) denies.
 * </ul>
 *
 * <p>Every decision — grant and deny — is logged for audit.
 */
@Component
@Slf4j
public class ScopeAccessAuthorizer {

  private static final Map<ScopeType, PermissionName> READ_PERMISSIONS =
      Map.of(
          ScopeType.DATASOURCE, PermissionName.DATASOURCE_READ,
          ScopeType.DATAPOOL, PermissionName.DATAPOOL_READ,
          ScopeType.DATASTRUCTURE, PermissionName.DATASTRUCTURE_READ,
          ScopeType.DATASET, PermissionName.DATASET_READ);

  private final AssignmentService assignmentService;
  private final ObjectProvider<AllowedScopes> allowedScopesProvider;

  public ScopeAccessAuthorizer(
      AssignmentService assignmentService, ObjectProvider<AllowedScopes> allowedScopesProvider) {
    this.assignmentService = assignmentService;
    this.allowedScopesProvider = allowedScopesProvider;
  }

  /**
   * Authorizes that the current caller may reference every given entity of the given scope type.
   *
   * @param scopeType the scope type of the referenced entities (e.g. {@link ScopeType#DATASOURCE})
   * @param requestedIds the entity IDs referenced by the request body
   * @throws AccessDeniedException if the caller is unauthenticated, the scope header is absent, or
   *     the caller is not authorized for one of the referenced entities
   */
  public void authorizeReferences(ScopeType scopeType, Collection<UUID> requestedIds) {
    if (requestedIds == null || requestedIds.isEmpty()) {
      return;
    }

    AllowedScopes scopes = allowedScopesProvider.getObject();
    if (!scopes.isHeaderPresent()) {
      log.warn("{} access denied: no scope header present (direct backend access)", scopeType);
      throw new AccessDeniedException("Missing scope information for " + scopeType + " access");
    }

    String externalId = currentUserExternalId();

    // A wildcard header is a decision the PDP (OPA) has already made: the caller has tenant-wide
    // access, which cascades to every resource type. The backend only fills the gap where OPA
    // cannot see the body-referenced ids — it does not re-adjudicate a decision OPA already took.
    if (scopes.isWildcard()) {
      log.info(
          "{} access granted (tenant) for user {} referencing {}",
          scopeType,
          Encode.forJava(externalId),
          requestedIds);
      return;
    }

    authorizeFromAssignments(scopeType, requestedIds, externalId);
  }

  /**
   * Authorizes that the current caller may read every given entity, from the caller's assignments
   * alone. The scope header does not count: it reflects the route's own permission, so its wildcard
   * on a write route proves no read access.
   *
   * @param scopeType the scope type of the entities (e.g. {@link ScopeType#DATASTRUCTURE})
   * @param requestedIds the entity IDs to be read
   * @throws AccessDeniedException if the caller is unauthenticated or may not read one of them
   */
  public void authorizeReadAccess(ScopeType scopeType, Collection<UUID> requestedIds) {
    if (requestedIds == null || requestedIds.isEmpty()) {
      return;
    }
    authorizeFromAssignments(scopeType, requestedIds, currentUserExternalId());
  }

  private void authorizeFromAssignments(
      ScopeType scopeType, Collection<UUID> requestedIds, String externalId) {
    PermissionName readPermission = READ_PERMISSIONS.get(scopeType);
    if (readPermission == null) {
      // Fail closed: an unmapped scope type is a wiring error, but a security guard must never
      // grant on an unrecognized input.
      log.error("{} access denied: no read permission mapped for scope type", scopeType);
      throw new AccessDeniedException("No read permission mapping for scope type " + scopeType);
    }
    List<Assignment> assignments = assignmentService.findAllByUserExternalId(externalId);

    // A non-wildcard caller may still hold a tenant/unscoped assignment for the referenced type
    // (OPA scopes its header to the route type, so it would not surface such a grant here).
    if (hasTenantWideRead(assignments, readPermission)) {
      log.info(
          "{} access granted (tenant assignment) for user {} referencing {}",
          scopeType,
          Encode.forJava(externalId),
          requestedIds);
      return;
    }

    Set<UUID> permittedIds = permittedScopeIds(assignments, scopeType, readPermission);
    List<UUID> unauthorized =
        requestedIds.stream().filter(id -> !permittedIds.contains(id)).toList();

    if (!unauthorized.isEmpty()) {
      log.warn(
          "{} access denied (out-of-scope) for user {}: requested={} unauthorized={}",
          scopeType,
          Encode.forJava(externalId),
          requestedIds,
          unauthorized);
      throw new AccessDeniedException(
          "Not authorized to reference " + scopeType + " " + unauthorized);
    }

    log.info(
        "{} access granted (scoped) for user {} referencing {}",
        scopeType,
        Encode.forJava(externalId),
        requestedIds);
  }

  /**
   * The scopes in which the caller may edit dashboards ({@code DATASET_DASHBOARD_UPDATE}) and so
   * may also see dashboards that CORE has not published. They come from the caller's assignments:
   * the scope header of a dashboard read route reflects only the read permission.
   */
  public DashboardEditScopes dashboardEditScopes() {
    List<Assignment> assignments =
        assignmentService.findAllByUserExternalId(currentUserExternalId());
    PermissionName update = PermissionName.DATASET_DASHBOARD_UPDATE;
    return new DashboardEditScopes(
        hasTenantWideRead(assignments, update),
        permittedScopeIds(assignments, ScopeType.DATASET, update),
        permittedScopeIds(assignments, ScopeType.DATAPOOL, update));
  }

  /**
   * Where a caller may edit dashboards: everywhere ({@code tenantWide}), or on the given datasets
   * and on the datasets of the given Data pools.
   */
  public record DashboardEditScopes(boolean tenantWide, Set<UUID> datasetIds, Set<UUID> poolIds) {}

  private String currentUserExternalId() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof PrincipalUserDetails principal
        && principal.getUserId() != null) {
      return principal.getUserId().toString();
    }
    log.warn("Scope access denied: no authenticated user principal");
    throw new AccessDeniedException("No authenticated user for scope access");
  }

  private boolean hasTenantWideRead(List<Assignment> assignments, PermissionName readPermission) {
    return assignments.stream()
        .filter(a -> a.getScopeType() == null || a.getScopeType() == ScopeType.TENANT)
        .anyMatch(a -> grantsPermission(a, readPermission));
  }

  private Set<UUID> permittedScopeIds(
      List<Assignment> assignments, ScopeType scopeType, PermissionName readPermission) {
    return assignments.stream()
        .filter(a -> a.getScopeType() == scopeType)
        .filter(a -> a.getScope() != null)
        .filter(a -> grantsPermission(a, readPermission))
        .map(a -> a.getScope().getId())
        .collect(Collectors.toSet());
  }

  private boolean grantsPermission(Assignment assignment, PermissionName permission) {
    return assignment.getRole() != null
        && assignment.getRole().getPermissions() != null
        && assignment.getRole().getPermissions().stream()
            .anyMatch(p -> permission.name().equals(p.getName()));
  }
}
