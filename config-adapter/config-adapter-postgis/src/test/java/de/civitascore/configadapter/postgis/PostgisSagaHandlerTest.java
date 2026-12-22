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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AdapterConfig;
import de.civitascore.configadapter.postgis.dialect.PostgisDialect;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PostgisSagaHandlerTest {

  private PostgisSagaHandler handler;
  private AdapterConfig mockConfig;
  private ConnectionProvider mockConnectionProvider;
  private Connection mockConnection;
  private Statement mockStatement;

  @BeforeEach
  void setUp() throws SQLException {
    handler = new PostgisSagaHandler();
    mockConfig = mock(AdapterConfig.class);
    mockConnectionProvider = mock(ConnectionProvider.class);
    mockConnection = mock(Connection.class);
    mockStatement = mock(Statement.class);

    when(mockConnectionProvider.getConnection()).thenReturn(mockConnection);
    when(mockConnection.createStatement()).thenReturn(mockStatement);
    PreparedStatement mockCatalogQuery = mock(PreparedStatement.class);
    when(mockConnection.prepareStatement(anyString())).thenReturn(mockCatalogQuery);
    when(mockCatalogQuery.executeQuery()).thenReturn(mock(ResultSet.class));

    when(mockConfig.getProperty("postgis.jdbc.url")).thenReturn("jdbc:postgresql://h/db");
    when(mockConfig.getProperty("postgis.jdbc.user")).thenReturn("user");
    when(mockConfig.getProperty("postgis.jdbc.password", "")).thenReturn("pw");
    when(mockConfig.getProperty("postgis.jdbc.maxPoolSize", "5")).thenReturn("5");
    when(mockConfig.getProperty("postgis.jdbc.connectionTimeoutMs", "5000")).thenReturn("5000");

    handler.setConnectionProvider(mockConnectionProvider);
    handler.initialize(mockConfig);
  }

  @Test
  void adapterNameIsPostgis() {
    assertEquals("postgis", handler.adapter());
  }

  @Nested
  class ForwardOperations {

    @Test
    void createTableExecutesDdlAndReturnsCompensationData() throws Exception {
      SagaCommandResult result =
          handler.handle(
              execute(
                  "CREATE_TABLE",
                  Map.of(
                      "tableConfig",
                      Map.of(
                          "resourceType",
                          "sql-table",
                          "schema",
                          "iot",
                          "name",
                          "readings",
                          "columns",
                          List.of(Map.of("name", "id", "type", "BIGINT", "nullable", false))))));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals("iot", result.compensationData().get("schema"));
      assertEquals("readings", result.compensationData().get("table"));
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(anyString());
      verify(mockConnection).commit();
    }

    @Test
    void createSchemaReturnsSchemaIdentifier() {
      SagaCommandResult result =
          handler.handle(
              execute(
                  "CREATE_SCHEMA",
                  Map.of("schemaConfig", Map.of("resourceType", "sql-schema", "name", "iot"))));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals("iot", result.compensationData().get("schema"));
    }

    @Test
    void createRoleWithGrantsExecutesCreateAndGrant() throws Exception {
      SagaCommandResult result =
          handler.handle(
              execute(
                  "CREATE_ROLE",
                  Map.of(
                      "roleConfig",
                      Map.of(
                          "resourceType",
                          "sql-role",
                          "name",
                          "analyst",
                          "canLogin",
                          true,
                          "grants",
                          List.of(Map.of("schema", "iot", "privileges", List.of("USAGE")))))));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals("analyst", result.compensationData().get("role"));

      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.times(2)).execute(sql.capture());
      assertTrue(
          sql.getAllValues().stream().anyMatch(s -> s.startsWith("CREATE ROLE \"analyst\"")));
      assertTrue(
          sql.getAllValues().stream().anyMatch(s -> s.startsWith("GRANT USAGE ON SCHEMA \"iot\"")));
    }

    @Test
    void encryptedPasswordWithoutMasterKeyFailsStep() {
      SagaCommandResult result =
          handler.handle(
              execute(
                  "CREATE_ROLE",
                  Map.of(
                      "roleConfig",
                      Map.of(
                          "resourceType",
                          "sql-role",
                          "name",
                          "analyst",
                          "canLogin",
                          true,
                          "password",
                          "ENC(Zm9vYmFy)"))));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("CIVITAS_MASTER_KEY"));
    }

    @Test
    void duplicateObjectIsAbsorbedAsSuccess() throws Exception {
      when(mockStatement.execute(anyString())).thenThrow(new SQLException("role exists", "42710"));

      SagaCommandResult result =
          handler.handle(
              execute(
                  "CREATE_ROLE",
                  Map.of("roleConfig", Map.of("resourceType", "sql-role", "name", "analyst"))));

      assertEquals("STEP_COMPLETED", result.type());
      verify(mockConnection).commit();
    }

    @Test
    void unknownOperationFailsStep() {
      SagaCommandResult result = handler.handle(execute("FROBNICATE", Map.of()));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("Unknown postgis operation"));
    }

    @Test
    void sqlErrorRollsBackAndFailsStep() throws Exception {
      when(mockStatement.execute(anyString())).thenThrow(new SQLException("boom", "42601"));

      SagaCommandResult result =
          handler.handle(
              execute(
                  "CREATE_SCHEMA",
                  Map.of("schemaConfig", Map.of("resourceType", "sql-schema", "name", "x"))));

      assertEquals("STEP_FAILED", result.type());
      verify(mockConnection).rollback();
      verify(mockConnection, never()).commit();
    }
  }

  @Nested
  class CompensationOperations {

    @Test
    void dropTableCompensationReturnsCompensationCompleted() throws Exception {
      SagaCommandResult result =
          handler.handle(compensate("DROP_TABLE", Map.of("schema", "iot", "table", "readings")));

      assertEquals("COMPENSATION_COMPLETED", result.type());
      verify(mockStatement).execute(anyString());
      verify(mockConnection).commit();
    }

    @Test
    void dropRoleCompensationAbsorbsMissingRole() throws Exception {
      when(mockStatement.execute(anyString())).thenThrow(new SQLException("role missing", "42704"));

      SagaCommandResult result = handler.handle(compensate("DROP_ROLE", Map.of("role", "analyst")));

      assertEquals("COMPENSATION_COMPLETED", result.type());
      verify(mockConnection).commit();
    }

    @Test
    void dropSchemaAsForwardStepReturnsStepCompleted() throws Exception {
      SagaCommandResult result =
          handler.handle(execute("DROP_SCHEMA", Map.of("schema", "iot", "cascade", true)));

      assertEquals("STEP_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement).execute(sql.capture());
      assertTrue(sql.getValue().contains("CASCADE"));
    }
  }

  @Nested
  class SinkProvisioning {

    @Test
    void provisionSinkCreatesSchemaTableAndRole() throws Exception {
      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", postgisSinkTrigger()));

      assertEquals("STEP_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeast(3)).execute(sql.capture());
      List<String> executed = sql.getAllValues();
      assertTrue(executed.stream().noneMatch(s -> s.contains("TO \"geoserver\"")));
      assertTrue(executed.stream().anyMatch(s -> s.startsWith("CREATE SCHEMA \"ds_42\"")));
      assertTrue(
          executed.stream()
              .anyMatch(s -> s.startsWith("CREATE TABLE \"ds_42\".\"sensor_readings\"")));
      assertTrue(executed.stream().anyMatch(s -> s.startsWith("CREATE ROLE \"ds_42_geo\"")));
      assertTrue(executed.stream().anyMatch(s -> s.startsWith("GRANT USAGE ON SCHEMA \"ds_42\"")));
      // schema USAGE alone can't read rows — the read role also needs table-level SELECT
      assertTrue(
          executed.stream()
              .anyMatch(
                  s -> s.equals("GRANT SELECT ON \"ds_42\".\"sensor_readings\" TO \"ds_42_geo\"")),
          "read role must be granted SELECT on the sink table");
      verify(mockConnection).commit();
    }

    @Test
    void provisionSinkDerivesSchemaFromDatasetIdWhenNoneConfigured() throws Exception {
      // No configuration.schema: the dedicated schema is derived from the trigger's datasetId (the
      // same WorkspaceNames rule GeoServer uses), so the table lands in ds_99, not public.
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-99",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of(
                          "tableName",
                          "sensor_readings",
                          "columns",
                          List.of(Map.of("name", "id", "type", "BIGINT", "nullable", false))))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      List<String> executed = sql.getAllValues();
      assertTrue(executed.stream().anyMatch(s -> s.startsWith("CREATE SCHEMA \"ds_99\"")));
      assertTrue(
          executed.stream()
              .anyMatch(s -> s.startsWith("CREATE TABLE \"ds_99\".\"sensor_readings\"")));
    }

    @Test
    void provisionSinkWithoutDatasetIdFailsRatherThanTargetingPublic() {
      // A POSTGIS provision must never silently create the table in the shared public schema; with
      // no datasetId the per-DataSet schema cannot be derived, so the step fails.
      Map<String, Object> trigger =
          Map.of(
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of(
                          "tableName",
                          "sensor_readings",
                          "columns",
                          List.of(Map.of("name", "id", "type", "BIGINT", "nullable", false))))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error() != null && result.error().contains("datasetId"), result.error());
    }

    private Map<String, Object> withStaticName(Map<String, Object> trigger) {
      Map<String, Object> withName = new HashMap<>(trigger);
      withName.put("staticName", "sensors_0000a042");
      return withName;
    }

    /** The readable schema already holds the given object of another dataset. */
    private PreparedStatement foreignObjectInReadableSchema(String name) throws SQLException {
      PreparedStatement query = mock(PreparedStatement.class);
      ResultSet rows = mock(ResultSet.class);
      when(rows.next()).thenReturn(true, false);
      when(rows.getString(1)).thenReturn(name);
      when(query.executeQuery()).thenReturn(rows);
      when(mockConnection.prepareStatement(new PostgisDialect().foreignReadableObjectsQuery()))
          .thenReturn(query);
      return query;
    }

    @Test
    void provisionSink_readableSchemaHoldsForeignObject_failsWithoutRetryAndCreatesNothing()
        throws Exception {
      PreparedStatement query = foreignObjectInReadableSchema("other_table");

      SagaCommandResult result =
          handler.handle(execute("PROVISION_SINK", withStaticName(postgisSinkTrigger())));

      assertEquals("STEP_FAILED", result.type());
      assertFalse(result.retryable());
      assertTrue(result.error().contains("sensors_0000a042"), result.error());
      verify(query).setString(1, "sensors_0000a042");
      verify(query).setString(2, "ds_42");
      verify(mockStatement, never()).execute(anyString());
      verify(mockConnection, never()).commit();
    }

    @Test
    void provisionSink_readableSchemaHoldsOnlyOwnViews_createsTheViews() throws Exception {
      SagaCommandResult result =
          handler.handle(execute("PROVISION_SINK", withStaticName(postgisSinkTrigger())));

      assertEquals("STEP_COMPLETED", result.type(), result.error());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      assertTrue(
          sql.getAllValues().stream()
              .anyMatch(s -> s.startsWith("CREATE VIEW \"sensors_0000a042\".\"sensor_readings\"")));
    }

    @Test
    void ensureReadableViews_readableSchemaHoldsForeignObject_failsWithoutRetry() throws Exception {
      foreignObjectInReadableSchema("foreign_view");

      SagaCommandResult result =
          handler.handle(execute("ENSURE_READABLE_VIEWS", withStaticName(postgisSinkTrigger())));

      assertEquals("STEP_FAILED", result.type());
      assertFalse(result.retryable());
      verify(mockStatement, never()).execute(anyString());
    }

    @Test
    void provisionSinkReportsWhatItCreatedAsCompensationData() {
      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", postgisSinkTrigger()));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(List.of("sensor_readings"), result.compensationData().get("createdTables"));
      assertEquals(true, result.compensationData().get("createdSchema"));
    }

    @Test
    void provisionSinkWithoutColumnsFails() {
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of("schema", "ds_42", "tableName", "no_cols"))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("at least one column"));
    }

    @Test
    void provisionSinkDerivesColumnsFromDataStructureWhenNoneConfigured() throws Exception {
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of("tableName", "sensor_observations"),
                      "dataStructure",
                      Map.of(
                          "$id",
                          "urn:core:datastructure:08e34478",
                          "title",
                          "Observation",
                          "definitions",
                          Map.of(
                              "Observation",
                              Map.of(
                                  "type",
                                  "object",
                                  "properties",
                                  Map.of(
                                      "station_id", Map.of("type", "string"),
                                      "temperature", Map.of("type", "string")),
                                  "required",
                                  List.of("station_id", "temperature")))))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      String createTable =
          sql.getAllValues().stream()
              .filter(s -> s.startsWith("CREATE TABLE"))
              .findFirst()
              .orElseThrow();
      assertTrue(createTable.contains("\"station_id\" TEXT NOT NULL"));
      assertTrue(createTable.contains("\"temperature\" TEXT NOT NULL"));
    }

    @Test
    void provisionSinkDerivesPrimaryKeyFromMarkerEvenWithExplicitColumns() throws Exception {
      // H1: the PK is derived from x-core-primaryKey even when columns are explicitly configured,
      // so
      // the table PRIMARY KEY matches the NiFi UPSERT Update Keys (no ON CONFLICT against a
      // constraint-less table). (Composite-key ORDER is covered by DataStructureSchemaTest.)
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of(
                          "tableName",
                          "sensor_observations",
                          "columns",
                          List.of(
                              Map.of("name", "station_id", "type", "TEXT"),
                              Map.of("name", "temperature", "type", "TEXT"))),
                      "dataStructure",
                      Map.of(
                          "properties",
                          Map.of(
                              "station_id", Map.of("type", "string", "x-core-primaryKey", true),
                              "temperature", Map.of("type", "string"))))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      String createTable =
          sql.getAllValues().stream()
              .filter(s -> s.startsWith("CREATE TABLE"))
              .findFirst()
              .orElseThrow();
      assertTrue(createTable.contains("PRIMARY KEY (\"station_id\")"), createTable);
    }

    @Test
    void explicitConfigPrimaryKeyOverridesMarker() throws Exception {
      // an explicit configuration.primaryKey wins over the x-core-primaryKey marker (same
      // precedence
      // as the NiFi adapter) — the table PRIMARY KEY is the explicit column, not the marked one
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of("tableName", "obs", "primaryKey", List.of("v")),
                      "dataStructure",
                      Map.of(
                          "properties",
                          Map.of(
                              "id", Map.of("type", "string", "x-core-primaryKey", true),
                              "v", Map.of("type", "string"))))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      String createTable =
          sql.getAllValues().stream()
              .filter(s -> s.startsWith("CREATE TABLE"))
              .findFirst()
              .orElseThrow();
      assertTrue(createTable.contains("PRIMARY KEY (\"v\")"), createTable);
      assertFalse(createTable.contains("PRIMARY KEY (\"id\")"), createTable);
    }

    @Test
    void primaryKeyReferencingMissingColumnIsRejected() {
      // explicit columns omit the x-core-primaryKey field → a PRIMARY KEY referencing a missing
      // column would be emitted; reject with a clear error instead of broken DDL
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of(
                          "tableName",
                          "obs",
                          "columns",
                          List.of(Map.of("name", "temperature", "type", "TEXT"))),
                      "dataStructure",
                      Map.of(
                          "properties",
                          Map.of(
                              "station_id", Map.of("type", "string", "x-core-primaryKey", true),
                              "temperature", Map.of("type", "string"))))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("not present in the table"));
    }

    @Test
    void partialCompositeDerivedPrimaryKeyReferencingMissingColumnIsRejected() {
      // A composite schema key (tenant_id + station_id) where explicit columns only contain one
      // component must not collapse to PRIMARY KEY (tenant_id): that would silently tighten
      // uniqueness. The missing component is rejected rather than dropped.
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of(
                          "tableName",
                          "sensor_observations",
                          "columns",
                          List.of(Map.of("name", "tenant_id", "type", "TEXT"))),
                      "dataStructure",
                      Map.of(
                          "properties",
                          Map.of(
                              "tenant_id", Map.of("type", "string", "x-core-primaryKey", true),
                              "station_id",
                                  Map.of("type", "string", "x-core-primaryKey", true))))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("not present in the table"));
    }

    @Test
    void emptyExplicitPrimaryKeyFallsBackToSchemaMarker() throws Exception {
      // An explicit but empty configuration.primaryKey is treated as absent, so the schema-derived
      // marker still applies (the override contract is specifically a *non-empty* list).
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of("tableName", "sensor_observations", "primaryKey", List.of()),
                      "dataStructure",
                      Map.of(
                          "properties",
                          Map.of(
                              "station_id", Map.of("type", "string", "x-core-primaryKey", true),
                              "temperature", Map.of("type", "string"))))));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      String createTable =
          sql.getAllValues().stream()
              .filter(s -> s.startsWith("CREATE TABLE"))
              .findFirst()
              .orElseThrow();
      assertTrue(createTable.contains("PRIMARY KEY (\"station_id\")"));
    }

    @Test
    void provisionSinkWithoutPostgisSinkFails() {
      Map<String, Object> trigger =
          Map.of("datasinks", List.of(Map.of("type", "KAFKA", "configuration", Map.of())));

      SagaCommandResult result = handler.handle(execute("PROVISION_SINK", trigger));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("at least one POSTGIS data sink"));
    }

    @Test
    void nonListDatasinksFailsStep() {
      // a present-but-non-list datasinks is a corrupt payload; it must fail loud, not be treated as
      // "no sinks"
      SagaCommandResult result =
          handler.handle(execute("PROVISION_SINK", Map.of("datasinks", "not-a-list")));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("datasinks must be a list"), result.error());
    }

    @Test
    void nonObjectDatasinkEntryFailsStep() {
      // one malformed entry must fail the whole command, not silently drop it and provision a
      // partial set the saga still reports as success
      SagaCommandResult result =
          handler.handle(execute("PROVISION_SINK", Map.of("datasinks", List.of("not-an-object"))));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("datasinks entries must be objects"), result.error());
    }

    @Test
    void deprovisionSinkDropsRoleTableAndEmptySchema() throws Exception {
      SagaCommandResult result =
          handler.handle(compensate("DEPROVISION_SINK", postgisSinkTrigger()));

      assertEquals("COMPENSATION_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      List<String> executed = sql.getAllValues();
      assertTrue(executed.stream().anyMatch(s -> s.startsWith("DROP ROLE \"ds_42_geo\"")));
      assertTrue(
          executed.stream()
              .anyMatch(s -> s.startsWith("DROP TABLE \"ds_42\".\"sensor_readings\"")));
      // The dedicated per-DataSet schema is removed with RESTRICT (only if empty)...
      assertTrue(executed.contains("DROP SCHEMA \"ds_42\" RESTRICT"));
      // ...and only after its table is dropped, so the schema is empty when the DROP SCHEMA runs.
      int tableIdx = executed.indexOf("DROP TABLE \"ds_42\".\"sensor_readings\"");
      int schemaIdx = executed.indexOf("DROP SCHEMA \"ds_42\" RESTRICT");
      assertTrue(schemaIdx > tableIdx, "schema must be dropped after its table");
      verify(mockConnection).commit();
    }

    @Test
    void deprovisionSinkNeverDropsThePublicSchema() throws Exception {
      // A datasetId that normalizes to the shared `public` schema must never trigger a DROP SCHEMA.
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "public",
              "datasinks",
              List.of(
                  Map.of(
                      "type", "POSTGIS", "configuration", Map.of("tableName", "sensor_readings"))));

      SagaCommandResult result = handler.handle(compensate("DEPROVISION_SINK", trigger));

      assertEquals("COMPENSATION_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      assertTrue(sql.getAllValues().stream().noneMatch(s -> s.startsWith("DROP SCHEMA")));
    }

    @Test
    void deprovisionSinkAbsorbsMissingObjects() throws Exception {
      when(mockStatement.execute(anyString()))
          .thenThrow(new SQLException("undefined table", "42P01"));

      SagaCommandResult result = handler.handle(execute("DEPROVISION_SINK", postgisSinkTrigger()));

      assertEquals("STEP_COMPLETED", result.type());
      verify(mockConnection).commit();
    }

    @Test
    void deprovisionSinkWorksWithoutColumnDefinitions() throws Exception {
      // A delete trigger carries only the sink identifiers — dropping needs no column derivation.
      // The schema is derived from datasetId (ds-42 → ds_42), not from configuration.
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type", "POSTGIS", "configuration", Map.of("tableName", "sensor_readings"))));

      SagaCommandResult result = handler.handle(compensate("DEPROVISION_SINK", trigger));

      assertEquals("COMPENSATION_COMPLETED", result.type());
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      assertTrue(
          sql.getAllValues().stream()
              .anyMatch(s -> s.startsWith("DROP TABLE \"ds_42\".\"sensor_readings\"")));
    }

    @Test
    void deprovisionSinkWithPrimaryKeyMarkerSchemaSucceeds() throws Exception {
      // regression: the delete trigger carries the dataStructure (with an x-core-primaryKey marker)
      // but no explicit columns. Deprovision must NOT derive/validate the PK (the table is being
      // dropped, not built) — otherwise "PK not in columns" would wrongly fail the delete saga.
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of(
                      "type",
                      "POSTGIS",
                      "configuration",
                      Map.of("tableName", "sensor_readings"),
                      "dataStructure",
                      Map.of(
                          "properties",
                          Map.of(
                              "stationid", Map.of("type", "string", "x-core-primaryKey", true),
                              "temperature", Map.of("type", "string"))))));

      SagaCommandResult result = handler.handle(compensate("DEPROVISION_SINK", trigger));

      assertEquals("COMPENSATION_COMPLETED", result.type());
    }

    @Test
    void unprovisionSinksDropsPendingRoleTableAndSchemaWhenNoActivePostgisSinkRemains()
        throws Exception {
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(Map.of("type", "FROST", "configuration", Map.of())),
              "pendingUnprovisionDatasinks",
              List.of(pendingSink("sensor_readings", "ds_42_geo")));

      SagaCommandResult result = handler.handle(execute("UNPROVISION_SINKS", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          List.of(
              "DROP OWNED BY \"ds_42_geo\"",
              "DROP ROLE \"ds_42_geo\"",
              "DROP TABLE \"ds_42\".\"sensor_readings\"",
              "DROP SCHEMA \"ds_42\" RESTRICT"),
          executedSql());
      verify(mockConnection).commit();
    }

    @Test
    void unprovisionSinksKeepsTheSchemaAndTheActiveTableWhileAnActivePostgisSinkRemains()
        throws Exception {
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "active_table"))),
              "pendingUnprovisionDatasinks",
              List.of(pendingSink("sensor_readings", "ds_42_geo")));

      SagaCommandResult result = handler.handle(execute("UNPROVISION_SINKS", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      List<String> executed = executedSql();
      assertTrue(executed.contains("DROP TABLE \"ds_42\".\"sensor_readings\""), executed::toString);
      assertTrue(executed.stream().noneMatch(s -> s.startsWith("DROP SCHEMA")), executed::toString);
      assertTrue(executed.stream().noneMatch(s -> s.contains("active_table")), executed::toString);
    }

    @Test
    void unprovisionSinksKeepsATableThatAnActivePostgisSinkAlsoNames() throws Exception {
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "datasinks",
              List.of(
                  Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "shared_table"))),
              "pendingUnprovisionDatasinks",
              List.of(
                  pendingSink("shared_table", "ds_42_shared"),
                  pendingSink("sensor_readings", "ds_42_geo")));

      SagaCommandResult result = handler.handle(execute("UNPROVISION_SINKS", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      List<String> executed = executedSql();
      assertTrue(executed.contains("DROP TABLE \"ds_42\".\"sensor_readings\""), executed::toString);
      assertTrue(executed.stream().noneMatch(s -> s.contains("shared")), executed::toString);
    }

    @Test
    void unprovisionSinksAbsorbsMissingObjects() throws Exception {
      when(mockStatement.execute(anyString()))
          .thenThrow(new SQLException("undefined object", "42704"));
      Map<String, Object> trigger =
          Map.of(
              "datasetId",
              "ds-42",
              "pendingUnprovisionDatasinks",
              List.of(pendingSink("sensor_readings", "ds_42_geo")));

      SagaCommandResult result = handler.handle(execute("UNPROVISION_SINKS", trigger));

      assertEquals("STEP_COMPLETED", result.type());
      verify(mockConnection).commit();
    }

    private Map<String, Object> pendingSink(String tableName, String readRole) {
      return Map.of(
          "type",
          "POSTGIS",
          "configuration",
          Map.of("tableName", tableName, "readRole", Map.of("name", readRole)));
    }

    private List<String> executedSql() throws SQLException {
      ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
      verify(mockStatement, org.mockito.Mockito.atLeastOnce()).execute(sql.capture());
      return sql.getAllValues();
    }

    private Map<String, Object> postgisSinkTrigger() {
      return Map.of(
          "datasetId",
          "ds-42",
          "datasinks",
          List.of(
              Map.of(
                  "type",
                  "POSTGIS",
                  "configuration",
                  Map.of(
                      "schema",
                      "ds_42",
                      "tableName",
                      "sensor_readings",
                      "columns",
                      List.of(Map.of("name", "id", "type", "BIGINT", "nullable", false)),
                      "geometryColumns",
                      List.of(Map.of("name", "geom", "geometryType", "POINT", "srid", 4326)),
                      "primaryKey",
                      List.of("id"),
                      "readRole",
                      Map.of(
                          "name",
                          "ds_42_geo",
                          "canLogin",
                          true,
                          "privileges",
                          List.of("USAGE"))))));
    }
  }

  private static SagaCommandMessage execute(String operation, Map<String, Object> payload) {
    return new SagaCommandMessage(
        "EXECUTE_STEP", "msg-1", "saga-1", "step-1", "postgis", operation, payload);
  }

  private static SagaCommandMessage compensate(String operation, Map<String, Object> payload) {
    return new SagaCommandMessage(
        "COMPENSATE_STEP", "msg-1", "saga-1", "step-1", "postgis", operation, payload);
  }
}
