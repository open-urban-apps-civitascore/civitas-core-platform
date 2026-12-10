/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.postgis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AppConfig;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.configuration2.MapConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Integration test for {@link PostgisSagaHandler} against a real PostgreSQL/PostGIS container.
 * Exercises the saga forward operations and their compensations end-to-end against the database.
 */
class PostgisSagaHandlerIT extends AbstractPostgisIT {

  private PostgisSagaHandler handler;

  @BeforeEach
  void setUp() {
    Map<String, Object> props = new HashMap<>();
    props.put("postgis.jdbc.url", jdbcUrl());
    props.put("postgis.jdbc.user", username());
    props.put("postgis.jdbc.password", password());
    props.put("postgis.jdbc.maxPoolSize", "2");
    props.put("postgis.jdbc.connectionTimeoutMs", "5000");

    handler = new PostgisSagaHandler();
    handler.initialize(new AppConfig(new MapConfiguration(props)));
  }

  @AfterEach
  void tearDown() {
    if (handler != null) {
      handler.close();
    }
  }

  @Test
  void createTableThenCompensateDropsIt() throws Exception {
    SagaCommandResult created =
        handler.handle(
            execute(
                "CREATE_TABLE",
                Map.of(
                    "tableConfig",
                    Map.of(
                        "resourceType",
                        "sql-table",
                        "name",
                        "saga_widgets_it",
                        "columns",
                        List.of(Map.of("name", "id", "type", "BIGINT", "nullable", false))))));

    assertEquals("STEP_COMPLETED", created.type());
    assertTrue(tableExists(null, "saga_widgets_it"));

    SagaCommandResult compensated =
        handler.handle(compensate("DROP_TABLE", Map.of("table", "saga_widgets_it")));

    assertEquals("COMPENSATION_COMPLETED", compensated.type());
    assertFalse(tableExists(null, "saga_widgets_it"));
  }

  @Test
  void createSchemaThenCompensateDropsIt() throws Exception {
    SagaCommandResult created =
        handler.handle(
            execute(
                "CREATE_SCHEMA",
                Map.of(
                    "schemaConfig",
                    Map.of("resourceType", "sql-schema", "name", "saga_schema_it"))));

    assertEquals("STEP_COMPLETED", created.type());
    assertTrue(schemaExists("saga_schema_it"));

    SagaCommandResult compensated =
        handler.handle(compensate("DROP_SCHEMA", Map.of("schema", "saga_schema_it")));

    assertEquals("COMPENSATION_COMPLETED", compensated.type());
    assertFalse(schemaExists("saga_schema_it"));
  }

  @Test
  void createRoleWithGrantThenCompensateDropsRole() throws Exception {
    executeSql("CREATE SCHEMA IF NOT EXISTS \"saga_grant_it\"");

    SagaCommandResult created =
        handler.handle(
            execute(
                "CREATE_ROLE",
                Map.of(
                    "roleConfig",
                    Map.of(
                        "resourceType",
                        "sql-role",
                        "name",
                        "saga_role_it",
                        "grants",
                        List.of(
                            Map.of("schema", "saga_grant_it", "privileges", List.of("USAGE")))))));

    assertEquals("STEP_COMPLETED", created.type());
    assertTrue(roleExists("saga_role_it"));
    assertTrue(hasSchemaPrivilege("saga_role_it", "saga_grant_it", "USAGE"));

    SagaCommandResult compensated =
        handler.handle(compensate("DROP_ROLE", Map.of("role", "saga_role_it")));

    assertEquals("COMPENSATION_COMPLETED", compensated.type());
    assertFalse(roleExists("saga_role_it"));
  }

  @Test
  void dropMissingTableCompensationIsIdempotent() {
    SagaCommandResult compensated =
        handler.handle(compensate("DROP_TABLE", Map.of("table", "never_existed_saga_it")));

    assertEquals("COMPENSATION_COMPLETED", compensated.type());
  }

  @Test
  void provisionSinkCreatesObjectsThenDeprovisionRemovesTableRoleAndSchema() throws Exception {
    Map<String, Object> trigger = postgisSinkTrigger();

    SagaCommandResult provisioned = handler.handle(execute("PROVISION_SINK", trigger));
    assertEquals("STEP_COMPLETED", provisioned.type());
    assertTrue(schemaExists("sink_it"), "schema should be created");
    assertTrue(tableExists("sink_it", "observations"), "table should be created");
    assertTrue(roleExists("sink_it_geo"), "read role should be created");
    assertTrue(
        hasSchemaPrivilege("sink_it_geo", "sink_it", "USAGE"),
        "read role should hold USAGE on the schema");
    assertTrue(
        hasTablePrivilege("sink_it_geo", "sink_it.observations", "SELECT"),
        "read role must hold SELECT on the sink table (USAGE alone cannot read rows)");

    SagaCommandResult deprovisioned = handler.handle(compensate("DEPROVISION_SINK", trigger));
    assertEquals("COMPENSATION_COMPLETED", deprovisioned.type());
    assertFalse(tableExists("sink_it", "observations"), "table should be dropped");
    assertFalse(roleExists("sink_it_geo"), "read role should be dropped");
    assertFalse(schemaExists("sink_it"), "the now-empty per-DataSet schema should be dropped");
  }

  @Test
  void ensureReadableViewsFollowsAChangedTable() throws Exception {
    Map<String, Object> trigger = new HashMap<>(postgisSinkTrigger());
    trigger.put("staticName", "sink_view_it_0000a001");
    assertEquals("STEP_COMPLETED", handler.handle(execute("PROVISION_SINK", trigger)).type());
    assertTrue(viewColumns("sink_view_it_0000a001", "observations").contains("geom"));

    // A column change that CREATE OR REPLACE VIEW rejects ("cannot drop columns from view").
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password());
        Statement statement = connection.createStatement()) {
      statement.execute("DROP VIEW sink_view_it_0000a001.observations");
      statement.execute("ALTER TABLE sink_it.observations DROP COLUMN geom");
      statement.execute("ALTER TABLE sink_it.observations ADD COLUMN reading DOUBLE PRECISION");
      statement.execute(
          "CREATE VIEW sink_view_it_0000a001.observations AS SELECT id, reading AS geom, reading"
              + " FROM sink_it.observations");
    }

    SagaCommandResult ensured = handler.handle(execute("ENSURE_READABLE_VIEWS", trigger));

    assertEquals("STEP_COMPLETED", ensured.type(), ensured.error());
    assertEquals(List.of("id", "reading"), viewColumns("sink_view_it_0000a001", "observations"));
    handler.handle(compensate("DEPROVISION_SINK", trigger));
  }

  @Test
  void provisionSink_readableSchemaOfAnotherDataset_failsAndKeepsTheOtherViews() throws Exception {
    Map<String, Object> first = new HashMap<>(sinkTrigger("shared-a-it", "first"));
    first.put("staticName", "shared_view_it_0000a004");
    assertEquals("STEP_COMPLETED", handler.handle(execute("PROVISION_SINK", first)).type());
    Map<String, Object> second = new HashMap<>(sinkTrigger("shared-b-it", "second"));
    second.put("staticName", "shared_view_it_0000a004");

    SagaCommandResult result = handler.handle(execute("PROVISION_SINK", second));
    SagaCommandResult retried = handler.handle(execute("PROVISION_SINK", first));

    assertEquals("STEP_FAILED", result.type());
    assertFalse(result.retryable());
    assertTrue(viewColumns("shared_view_it_0000a004", "second").isEmpty());
    assertEquals("STEP_COMPLETED", retried.type(), retried.error());
    handler.handle(compensate("DEPROVISION_SINK", first));
  }

  private static List<String> viewColumns(String schema, String view) throws SQLException {
    List<String> columns = new ArrayList<>();
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password());
        var statement =
            connection.prepareStatement(
                "SELECT column_name FROM information_schema.columns"
                    + " WHERE table_schema = ? AND table_name = ? ORDER BY ordinal_position")) {
      statement.setString(1, schema);
      statement.setString(2, view);
      try (ResultSet rs = statement.executeQuery()) {
        while (rs.next()) {
          columns.add(rs.getString(1));
        }
      }
    }
    return columns;
  }

  @Test
  void compensatingAReProvisionKeepsTheTableAndItsRows() throws Exception {
    Map<String, Object> trigger = sinkTrigger("reuse-it", "kept");
    handler.handle(execute("PROVISION_SINK", trigger));
    insertRow("reuse_it", "kept");

    SagaCommandResult reProvisioned = handler.handle(execute("PROVISION_SINK", trigger));
    SagaCommandResult compensated =
        handler.handle(
            compensate("DEPROVISION_SINK", withCompensationData(trigger, reProvisioned)));

    assertEquals("COMPENSATION_COMPLETED", compensated.type());
    assertEquals(1, rowCount("reuse_it", "kept"));
  }

  @Test
  void compensatingAReProvisionKeepsTheReadableSchemaOfTheKeptTable() throws Exception {
    Map<String, Object> trigger = new HashMap<>(sinkTrigger("reuse-view-it", "kept"));
    trigger.put("staticName", "reuse_view_it_0000a002");
    handler.handle(execute("PROVISION_SINK", trigger));

    SagaCommandResult reProvisioned = handler.handle(execute("PROVISION_SINK", trigger));
    SagaCommandResult compensated =
        handler.handle(
            compensate("DEPROVISION_SINK", withCompensationData(trigger, reProvisioned)));

    assertEquals("COMPENSATION_COMPLETED", compensated.type(), compensated.error());
    assertTrue(tableExists("reuse_view_it", "kept"));
    assertTrue(schemaExists("reuse_view_it_0000a002"));
    assertFalse(viewColumns("reuse_view_it_0000a002", "kept").isEmpty());
  }

  @Test
  void deprovisionDropsTheViewAndTheReadableSchema() throws Exception {
    Map<String, Object> trigger = new HashMap<>(sinkTrigger("delete-view-it", "doomed"));
    trigger.put("staticName", "delete_view_it_0000a003");
    handler.handle(execute("PROVISION_SINK", trigger));
    assertFalse(viewColumns("delete_view_it_0000a003", "doomed").isEmpty());

    SagaCommandResult deleted = handler.handle(execute("DEPROVISION_SINK", trigger));

    assertEquals("STEP_COMPLETED", deleted.type(), deleted.error());
    assertFalse(tableExists("delete_view_it", "doomed"));
    assertFalse(schemaExists("delete_view_it_0000a003"));
    assertFalse(schemaExists("delete_view_it"));
  }

  @Test
  void unprovisionSinksKeepsTheReadableSchemaWithTheViewOfTheActiveSink() throws Exception {
    Map<String, Object> activeSink = sinkWithReadRole("active_v", "unprov_view_it_active_geo");
    Map<String, Object> pendingSink = sinkWithReadRole("pending_v", "unprov_view_it_pending_geo");
    handler.handle(
        execute(
            "PROVISION_SINK",
            Map.of(
                "datasetId",
                "unprov-view-it",
                "staticName",
                "unprov_view_it_0000a004",
                "datasinks",
                List.of(activeSink, pendingSink))));

    SagaCommandResult result =
        handler.handle(
            execute(
                "UNPROVISION_SINKS",
                Map.of(
                    "datasetId",
                    "unprov-view-it",
                    "staticName",
                    "unprov_view_it_0000a004",
                    "datasinks",
                    List.of(activeSink),
                    "pendingUnprovisionDatasinks",
                    List.of(pendingSink))));

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    assertTrue(viewColumns("unprov_view_it_0000a004", "pending_v").isEmpty());
    assertFalse(viewColumns("unprov_view_it_0000a004", "active_v").isEmpty());
  }

  @Test
  void compensationDropsOnlyTheTablesTheProvisionCreated() throws Exception {
    handler.handle(execute("PROVISION_SINK", sinkTrigger("mixed-it", "existing")));
    Map<String, Object> trigger = sinkTrigger("mixed-it", "existing", "added");

    SagaCommandResult provisioned = handler.handle(execute("PROVISION_SINK", trigger));
    SagaCommandResult compensated =
        handler.handle(compensate("DEPROVISION_SINK", withCompensationData(trigger, provisioned)));

    assertEquals("COMPENSATION_COMPLETED", compensated.type());
    assertTrue(tableExists("mixed_it", "existing"));
    assertFalse(tableExists("mixed_it", "added"));
  }

  @Test
  void compensatingAFirstProvisionDropsTableAndSchema() throws Exception {
    Map<String, Object> trigger = sinkTrigger("fresh-it", "fresh");

    SagaCommandResult provisioned = handler.handle(execute("PROVISION_SINK", trigger));
    SagaCommandResult compensated =
        handler.handle(compensate("DEPROVISION_SINK", withCompensationData(trigger, provisioned)));

    assertEquals("COMPENSATION_COMPLETED", compensated.type());
    assertFalse(tableExists("fresh_it", "fresh"));
    assertFalse(schemaExists("fresh_it"));
  }

  @Test
  void forwardDeprovisionDropsTablesAnEarlierProvisionCreated() throws Exception {
    Map<String, Object> trigger = sinkTrigger("delete-it", "doomed");
    handler.handle(execute("PROVISION_SINK", trigger));
    SagaCommandResult reProvisioned = handler.handle(execute("PROVISION_SINK", trigger));

    SagaCommandResult deleted =
        handler.handle(execute("DEPROVISION_SINK", withCompensationData(trigger, reProvisioned)));

    assertEquals("STEP_COMPLETED", deleted.type());
    assertFalse(tableExists("delete_it", "doomed"));
    assertFalse(schemaExists("delete_it"));
  }

  @Test
  void unprovisionSinksDropsThePendingTableAndRoleAndKeepsTheActiveSiblingAndSchema()
      throws Exception {
    Map<String, Object> activeSink = sinkWithReadRole("active_t", "unprov_it_active_geo");
    Map<String, Object> pendingSink = sinkWithReadRole("pending_t", "unprov_it_pending_geo");
    handler.handle(
        execute(
            "PROVISION_SINK",
            Map.of("datasetId", "unprov-it", "datasinks", List.of(activeSink, pendingSink))));
    insertRow("unprov_it", "active_t");

    SagaCommandResult result =
        handler.handle(
            execute(
                "UNPROVISION_SINKS",
                Map.of(
                    "datasetId",
                    "unprov-it",
                    "datasinks",
                    List.of(activeSink),
                    "pendingUnprovisionDatasinks",
                    List.of(pendingSink))));

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    assertFalse(tableExists("unprov_it", "pending_t"));
    assertFalse(roleExists("unprov_it_pending_geo"));
    assertTrue(schemaExists("unprov_it"));
    assertEquals(1, rowCount("unprov_it", "active_t"));
    assertTrue(roleExists("unprov_it_active_geo"));
    assertTrue(hasTablePrivilege("unprov_it_active_geo", "unprov_it.active_t", "SELECT"));
  }

  @Test
  void unprovisionSinksDropsTheSchemaWithTheLastPostgisSink() throws Exception {
    Map<String, Object> pendingSink = sinkWithReadRole("last_t", "unprov_last_it_geo");
    handler.handle(
        execute(
            "PROVISION_SINK",
            Map.of("datasetId", "unprov-last-it", "datasinks", List.of(pendingSink))));

    SagaCommandResult result =
        handler.handle(
            execute(
                "UNPROVISION_SINKS",
                Map.of(
                    "datasetId",
                    "unprov-last-it",
                    "pendingUnprovisionDatasinks",
                    List.of(pendingSink))));

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    assertFalse(tableExists("unprov_last_it", "last_t"));
    assertFalse(roleExists("unprov_last_it_geo"));
    assertFalse(schemaExists("unprov_last_it"));
  }

  @Test
  void unprovisionSinksToleratesMissingTableRoleAndSchema() {
    SagaCommandResult result =
        handler.handle(
            execute(
                "UNPROVISION_SINKS",
                Map.of(
                    "datasetId",
                    "unprov-absent-it",
                    "pendingUnprovisionDatasinks",
                    List.of(sinkWithReadRole("absent_t", "unprov_absent_it_geo")))));

    assertEquals("STEP_COMPLETED", result.type(), result.error());
  }

  private static Map<String, Object> sinkWithReadRole(String table, String readRole) {
    return Map.of(
        "type",
        "POSTGIS",
        "configuration",
        Map.of(
            "tableName",
            table,
            "columns",
            List.of(Map.of("name", "id", "type", "BIGINT", "nullable", false)),
            "primaryKey",
            List.of("id"),
            "readRole",
            Map.of("name", readRole, "privileges", List.of("USAGE"))));
  }

  /** The payload a saga compensation receives: the step's compensation data over the trigger. */
  private static Map<String, Object> withCompensationData(
      Map<String, Object> trigger, SagaCommandResult step) {
    Map<String, Object> payload = new HashMap<>(trigger);
    payload.putAll(step.compensationData());
    return payload;
  }

  private static Map<String, Object> sinkTrigger(String datasetId, String... tables) {
    List<Map<String, Object>> sinks = new ArrayList<>();
    for (String table : tables) {
      sinks.add(
          Map.of(
              "type",
              "POSTGIS",
              "configuration",
              Map.of(
                  "tableName",
                  table,
                  "columns",
                  List.of(Map.of("name", "id", "type", "BIGINT", "nullable", false)),
                  "primaryKey",
                  List.of("id"))));
    }
    return Map.of("datasetId", datasetId, "datasinks", sinks);
  }

  private static void insertRow(String schema, String table) throws SQLException {
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password());
        Statement statement = connection.createStatement()) {
      statement.execute("INSERT INTO " + schema + "." + table + " (id) VALUES (1)");
    }
  }

  private static int rowCount(String schema, String table) throws SQLException {
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password());
        Statement statement = connection.createStatement();
        ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + schema + "." + table)) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  private static Map<String, Object> postgisSinkTrigger() {
    // datasetId "sink-it" derives to schema "sink_it" (WorkspaceNames: '-' → '_'); the schema is
    // never taken from configuration.
    return Map.of(
        "datasetId",
        "sink-it",
        "datasinks",
        List.of(
            Map.of(
                "type",
                "POSTGIS",
                "configuration",
                Map.of(
                    "tableName",
                    "observations",
                    "columns",
                    List.of(Map.of("name", "id", "type", "BIGINT", "nullable", false)),
                    "geometryColumns",
                    List.of(Map.of("name", "geom", "geometryType", "POINT", "srid", 4326)),
                    "primaryKey",
                    List.of("id"),
                    "readRole",
                    Map.of("name", "sink_it_geo", "privileges", List.of("USAGE"))))));
  }

  // --- Helpers ---

  private static SagaCommandMessage execute(String operation, Map<String, Object> payload) {
    return new SagaCommandMessage(
        "EXECUTE_STEP", "msg-1", "saga-it-1", "step-1", "postgis", operation, payload);
  }

  private static SagaCommandMessage compensate(String operation, Map<String, Object> payload) {
    return new SagaCommandMessage(
        "COMPENSATE_STEP", "msg-1", "saga-it-1", "step-1", "postgis", operation, payload);
  }

  private static boolean schemaExists(String schema) throws SQLException {
    return count("SELECT count(*) FROM information_schema.schemata WHERE schema_name = ?", schema)
        > 0;
  }

  private static boolean roleExists(String role) throws SQLException {
    return count("SELECT count(*) FROM pg_roles WHERE rolname = ?", role) > 0;
  }

  private static boolean hasSchemaPrivilege(String role, String schema, String privilege)
      throws SQLException {
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password());
        PreparedStatement ps =
            connection.prepareStatement("SELECT has_schema_privilege(?, ?, ?)")) {
      ps.setString(1, role);
      ps.setString(2, schema);
      ps.setString(3, privilege);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() && rs.getBoolean(1);
      }
    }
  }

  private static boolean hasTablePrivilege(String role, String table, String privilege)
      throws SQLException {
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password());
        PreparedStatement ps = connection.prepareStatement("SELECT has_table_privilege(?, ?, ?)")) {
      ps.setString(1, role);
      ps.setString(2, table);
      ps.setString(3, privilege);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() && rs.getBoolean(1);
      }
    }
  }

  private static int count(String sql, String param) throws SQLException {
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password());
        PreparedStatement ps = connection.prepareStatement(sql)) {
      ps.setString(1, param);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getInt(1) : 0;
      }
    }
  }
}
