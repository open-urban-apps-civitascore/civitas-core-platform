package de.civitascore.authz.repository;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.authz.repository.model.dto.UserContextResponse;
import de.civitascore.authz.repository.model.dto.UserContextResponse.AssignmentContext;
import de.civitascore.authz.repository.model.dto.UserContextResponse.GroupContext;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Integration tests for the UserContext API endpoint.
 *
 * <p>Uses Testcontainers to spin up an isolated PostgreSQL instance for each test run.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@AutoConfigureRestTestClient
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UserContextControllerIT {

  @Container @ServiceConnection
  // renovate: datasource=docker
  static PostgreSQLContainer postgres =
      new PostgreSQLContainer("postgres:16-alpine")
          .withDatabaseName("testdb")
          .withUsername("test")
          .withPassword("test");

  @Autowired private RestTestClient client;

  @Autowired private DataSource dataSource;

  @BeforeAll
  void initDatabase() {
    ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
    populator.addScript(new ClassPathResource("schema.sql"));
    populator.addScript(new ClassPathResource("seed-test-data.sql"));
    populator.execute(dataSource);
  }

  @Test
  void getUserContext_withValidExternalId_returnsUserContext() {
    EntityExchangeResult<UserContextResponse> response =
        client
            .get()
            .uri("/api/v1/user-context/e0000001-0000-0000-0000-000000000001")
            .exchange()
            .returnResult(UserContextResponse.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
    assertThat(response.getResponseBody()).isNotNull();

    UserContextResponse body = response.getResponseBody();
    assertThat(body.getUserId())
        .isEqualTo(UUID.fromString("d1111111-1111-1111-1111-111111111111"));
    assertThat(body.getExternalId()).isEqualTo("e0000001-0000-0000-0000-000000000001");
    assertThat(body.getGroups()).hasSize(1);

    GroupContext group = body.getGroups().get(0);
    assertThat(group.getName()).isEqualTo("Readers Group");
    assertThat(group.getAssignments()).hasSize(1);

    AssignmentContext assignment = group.getAssignments().get(0);
    assertThat(assignment.getRoleName()).isEqualTo("DataReader");
    assertThat(assignment.getRoleType()).isEqualTo("DATA");
    assertThat(assignment.getScopeType()).isEqualTo("TENANT");
    assertThat(assignment.getScopeId()).isNull(); // TENANT scope has no scope entity
    assertThat(assignment.getPermissions()).containsExactly("dataset:read");
  }

  @Test
  void getUserContext_withMultipleGroups_returnsAllGroupsAndAssignments() {
    EntityExchangeResult<UserContextResponse> response =
        client
            .get()
            .uri("/api/v1/user-context/e0000002-0000-0000-0000-000000000002")
            .exchange()
            .returnResult(UserContextResponse.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
    assertThat(response.getResponseBody()).isNotNull();

    UserContextResponse body = response.getResponseBody();
    assertThat(body.getExternalId()).isEqualTo("e0000002-0000-0000-0000-000000000002");
    assertThat(body.getGroups()).hasSize(2);

    List<String> groupNames = body.getGroups().stream().map(GroupContext::getName).toList();
    assertThat(groupNames).containsExactlyInAnyOrder("Readers Group", "Editors Group");

    GroupContext editorsGroup =
        body.getGroups().stream()
            .filter(g -> g.getName().equals("Editors Group"))
            .findFirst()
            .orElseThrow();
    assertThat(editorsGroup.getAssignments()).hasSize(2);

    List<String> roleNames =
        editorsGroup.getAssignments().stream().map(AssignmentContext::getRoleName).toList();
    assertThat(roleNames).containsExactlyInAnyOrder("DataEditor", "TenantAdmin");
  }

  @Test
  void getUserContext_withNoGroups_returnsEmptyGroups() {
    EntityExchangeResult<UserContextResponse> response =
        client
            .get()
            .uri("/api/v1/user-context/e0000003-0000-0000-0000-000000000003")
            .exchange()
            .returnResult(UserContextResponse.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
    assertThat(response.getResponseBody()).isNotNull();

    UserContextResponse body = response.getResponseBody();
    assertThat(body.getExternalId()).isEqualTo("e0000003-0000-0000-0000-000000000003");
    assertThat(body.getGroups()).isEmpty();
  }

  @Test
  void getUserContext_withNonExistentExternalId_returns404() {
    EntityExchangeResult<UserContextResponse> response =
        client
            .get()
            .uri("/api/v1/user-context/00000000-0000-0000-0000-000000000000")
            .exchange()
            .returnResult(UserContextResponse.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void getUserContext_withInvalidExternalIdFormat_returns400() {
    EntityExchangeResult<String> response =
        client
            .get()
            .uri("/api/v1/user-context/not-a-uuid")
            .exchange()
            .returnResult(String.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void healthEndpoint_called_returnsUp() {
    EntityExchangeResult<String> response =
        client
            .get()
            .uri("/actuator/health")
            .exchange()
            .returnResult(String.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
    assertThat(response.getResponseBody()).contains("UP");
  }

  // ============================================
  // Edge case tests
  // ============================================

  @Test
  void getUserContext_withGroupButNoAssignments_returnsEmptyAssignmentsList() {
    EntityExchangeResult<UserContextResponse> response =
        client
            .get()
            .uri("/api/v1/user-context/e0000004-0000-0000-0000-000000000004")
            .exchange()
            .returnResult(UserContextResponse.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
    assertThat(response.getResponseBody()).isNotNull();

    UserContextResponse body = response.getResponseBody();
    assertThat(body.getExternalId()).isEqualTo("e0000004-0000-0000-0000-000000000004");
    assertThat(body.getGroups()).hasSize(1);

    GroupContext group = body.getGroups().get(0);
    assertThat(group.getName()).isEqualTo("Empty Assignments Group");
    assertThat(group.getAssignments()).isEmpty();
  }

  @Test
  void getUserContext_withRoleHavingNoPermissions_returnsEmptyPermissionsList() {
    EntityExchangeResult<UserContextResponse> response =
        client
            .get()
            .uri("/api/v1/user-context/e0000005-0000-0000-0000-000000000005")
            .exchange()
            .returnResult(UserContextResponse.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
    assertThat(response.getResponseBody()).isNotNull();

    UserContextResponse body = response.getResponseBody();
    assertThat(body.getExternalId()).isEqualTo("e0000005-0000-0000-0000-000000000005");
    assertThat(body.getGroups()).hasSize(1);

    GroupContext group = body.getGroups().get(0);
    assertThat(group.getAssignments()).hasSize(1);

    AssignmentContext assignment = group.getAssignments().get(0);
    assertThat(assignment.getRoleName()).isEqualTo("EmptyRole");
    assertThat(assignment.getPermissions()).isEmpty();
  }

  @Test
  void getUserContext_withManyPermissions_returnsAllPermissionsSorted() {
    EntityExchangeResult<UserContextResponse> response =
        client
            .get()
            .uri("/api/v1/user-context/e0000006-0000-0000-0000-000000000006")
            .exchange()
            .returnResult(UserContextResponse.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
    assertThat(response.getResponseBody()).isNotNull();

    UserContextResponse body = response.getResponseBody();
    assertThat(body.getExternalId()).isEqualTo("e0000006-0000-0000-0000-000000000006");

    GroupContext group = body.getGroups().get(0);
    AssignmentContext assignment = group.getAssignments().get(0);

    // Verify all 10 permissions are returned
    assertThat(assignment.getPermissions()).hasSize(10);

    // Verify they are sorted alphabetically
    assertThat(assignment.getPermissions())
        .containsExactly(
            "alpha:write",
            "beta:delete",
            "delta:update",
            "epsilon:list",
            "gamma:create",
            "iota:import",
            "kappa:admin",
            "lambda:view",
            "theta:export",
            "zebra:read");
  }

  @Test
  void getUserContext_withSameRoleAtDifferentScopes_returnsBothAssignments() {
    EntityExchangeResult<UserContextResponse> response =
        client
            .get()
            .uri("/api/v1/user-context/e0000007-0000-0000-0000-000000000007")
            .exchange()
            .returnResult(UserContextResponse.class);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
    assertThat(response.getResponseBody()).isNotNull();

    UserContextResponse body = response.getResponseBody();
    assertThat(body.getExternalId()).isEqualTo("e0000007-0000-0000-0000-000000000007");

    GroupContext group = body.getGroups().get(0);
    assertThat(group.getName()).isEqualTo("Multi Scope Group");
    assertThat(group.getAssignments()).hasSize(2);

    // Both assignments have the same role (DataReader) but different scopes
    List<String> roleNames =
        group.getAssignments().stream().map(AssignmentContext::getRoleName).toList();
    assertThat(roleNames).containsOnly("DataReader");

    // Different scope types
    List<String> scopeTypes =
        group.getAssignments().stream().map(AssignmentContext::getScopeType).toList();
    assertThat(scopeTypes).containsExactlyInAnyOrder("TENANT", "DATAPOOL");

    // TENANT assignment has no scope entity (scopeId is null)
    AssignmentContext tenantAssignment =
        group.getAssignments().stream()
            .filter(a -> "TENANT".equals(a.getScopeType()))
            .findFirst()
            .orElseThrow();
    assertThat(tenantAssignment.getScopeId()).isNull();

    // DATAPOOL assignment has scopeId from datapool_id FK column
    AssignmentContext datapoolAssignment =
        group.getAssignments().stream()
            .filter(a -> "DATAPOOL".equals(a.getScopeType()))
            .findFirst()
            .orElseThrow();
    assertThat(datapoolAssignment.getScopeId())
        .isEqualTo("f7777777-7777-7777-7777-777777777777");
  }
}
