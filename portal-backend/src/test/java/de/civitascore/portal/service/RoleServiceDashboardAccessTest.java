package de.civitascore.portal.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.RoleMapper;
import de.civitascore.portal.model.embedded.PermissionType;
import de.civitascore.portal.model.embedded.RoleType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.Permission;
import de.civitascore.portal.model.entity.Role;
import de.civitascore.portal.model.input.RoleInputDTO;
import de.civitascore.portal.repository.AssignmentRepository;
import de.civitascore.portal.repository.PermissionRepository;
import de.civitascore.portal.repository.RoleRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** A role change syncs dashboard access only when the dashboard rights of the role change. */
@ExtendWith(MockitoExtension.class)
class RoleServiceDashboardAccessTest {

  @Mock private RoleRepository roleRepository;
  @Mock private RoleMapper roleMapper;
  @Mock private PermissionService permissionService;
  @Mock private PermissionRepository permissionRepository;
  @Mock private AssignmentRepository assignmentRepository;
  @Mock private DashboardAccessSyncService dashboardAccessSyncService;

  private RoleService service;
  private final Permission datasetRead = permission("DATASET_READ");
  private final Permission dashboardRead = permission("DATASET_DASHBOARD_READ");

  @BeforeEach
  void setUp() {
    service =
        new RoleService(
            roleRepository,
            roleMapper,
            permissionService,
            assignmentRepository,
            dashboardAccessSyncService);
  }

  @Test
  void postConvertToEntity_dashboardRightsKept_startsNoSync() {
    Role role = role(datasetRead, dashboardRead);
    RoleInputDTO input = new RoleInputDTO();
    input.setDescription("New description");

    service.postConvertToEntity(role, input);

    verify(dashboardAccessSyncService, never()).roleDashboardRightsChanged(any());
  }

  @Test
  void postConvertToEntity_otherPermissionChanged_startsNoSync() {
    Role role = role(dashboardRead);
    RoleInputDTO input = withPermissions(dashboardRead, datasetRead);

    service.postConvertToEntity(role, input);

    verify(dashboardAccessSyncService, never()).roleDashboardRightsChanged(any());
  }

  @Test
  void postConvertToEntity_dashboardRightRemoved_syncsTheAssignmentsOfTheRole() {
    Role role = role(datasetRead, dashboardRead);
    List<Assignment> assignments = List.of(new Assignment());
    when(assignmentRepository.findAllByRoleId(role.getId())).thenReturn(assignments);
    RoleInputDTO input = withPermissions(datasetRead);

    service.postConvertToEntity(role, input);

    verify(dashboardAccessSyncService).roleDashboardRightsChanged(assignments);
  }

  @Test
  void postConvertToEntity_dashboardRightAdded_syncsTheAssignmentsOfTheRole() {
    Role role = role(datasetRead);
    List<Assignment> assignments = List.of(new Assignment());
    when(assignmentRepository.findAllByRoleId(role.getId())).thenReturn(assignments);
    RoleInputDTO input = withPermissions(datasetRead, dashboardRead);

    service.postConvertToEntity(role, input);

    verify(dashboardAccessSyncService).roleDashboardRightsChanged(assignments);
  }

  private RoleInputDTO withPermissions(Permission... permissions) {
    List<UUID> ids = java.util.Arrays.stream(permissions).map(Permission::getId).toList();
    when(permissionService.getRepository()).thenReturn(permissionRepository);
    when(permissionRepository.findAllById(ids)).thenReturn(List.of(permissions));
    RoleInputDTO input = new RoleInputDTO();
    input.setPermissionIds(ids);
    return input;
  }

  private static Role role(Permission... permissions) {
    Role role = new Role();
    role.setId(UUID.randomUUID());
    role.setRoleType(RoleType.DATA);
    role.setPermissions(new HashSet<>(Set.of(permissions)));
    return role;
  }

  private static Permission permission(String name) {
    Permission permission = new Permission();
    permission.setId(UUID.randomUUID());
    permission.setName(name);
    permission.setPermissionType(PermissionType.DATA);
    return permission;
  }
}
