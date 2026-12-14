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

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.civitascore.configadapter.adapter.SagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AdapterConfig;
import de.civitascore.configadapter.model.dataset.DataStructureSchema;
import de.civitascore.configadapter.model.dataset.DatasetSchemaNames;
import de.civitascore.configadapter.model.dataset.WorkspaceNames;
import de.civitascore.configadapter.model.postgis.ColumnConfig;
import de.civitascore.configadapter.model.postgis.DbRoleConfig;
import de.civitascore.configadapter.model.postgis.GeometryColumnConfig;
import de.civitascore.configadapter.model.postgis.IndexConfig;
import de.civitascore.configadapter.model.postgis.PostgisConfigValue;
import de.civitascore.configadapter.model.postgis.SchemaConfig;
import de.civitascore.configadapter.model.postgis.SchemaGrant;
import de.civitascore.configadapter.model.postgis.SchemaPrivilege;
import de.civitascore.configadapter.model.postgis.TableConfig;
import de.civitascore.configadapter.postgis.ddl.DataStructureTableMapper;
import de.civitascore.configadapter.postgis.ddl.GrantReconciler;
import de.civitascore.configadapter.postgis.dialect.SqlDialect;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Saga command handler for PostGIS, mirroring the FROST / APISIX / NiFi handlers but executing DDL
 * over JDBC instead of HTTP. Discovered via {@link java.util.ServiceLoader} and registered in the
 * saga orchestrator's handler registry.
 *
 * <p>Two families of operations:
 *
 * <p><b>1. Generic resource operations</b> (nested config payload under {@code tableConfig} /
 * {@code schemaConfig} / {@code roleConfig}, each carrying its {@code resourceType} discriminator):
 *
 * <ul>
 *   <li>{@code CREATE_TABLE} ↔ {@code DROP_TABLE}
 *   <li>{@code CREATE_SCHEMA} ↔ {@code DROP_SCHEMA}
 *   <li>{@code CREATE_ROLE} ↔ {@code DROP_ROLE}
 * </ul>
 *
 * <p><b>2. Dataset-saga sink provisioning</b> — {@code PROVISION_SINK} ↔ {@code DEPROVISION_SINK}.
 * These read the dataset trigger directly (no nested config) and provision the PostGIS objects a
 * GeoServer datastore publishes from. For every {@code POSTGIS} entry in the trigger's {@code
 * datasinks}, the {@code configuration} carries the table definition:
 *
 * <pre>{@code
 * { "type": "POSTGIS",
 *   "configuration": {
 *     "tableName": "sensor_readings",    // required; the table GeoServer reads
 *     "columns": [ {name,type,...} ],    // optional explicit override (see below)
 *     "geometryColumns": [ {name,geometryType,srid,...} ],
 *     "primaryKey": ["id"],              // optional override (non-empty); else derived from schema
 *     "indexes": [ {...} ],
 *     "readRole": { "name":"ds_42_geo", "canLogin":true,
 *                   "password":"ENC(...)", "privileges":["USAGE"] } },  // optional GeoServer role
 *   "dataStructure": { ... } }           // resolved JSON Schema from Model Forge
 * }</pre>
 *
 * <p>The schema is not part of {@code configuration}: it is derived from the trigger's {@code
 * datasetId} (see below).
 *
 * <p>Columns come from explicit {@code configuration.columns} when present, otherwise derived from
 * {@code dataStructure} via {@link DataStructureTableMapper}; at least one column or geometry
 * column must result for provisioning (deprovisioning needs only the identifiers). The primary key
 * comes from explicit {@code configuration.primaryKey} when present, otherwise from the {@code
 * x-core-primaryKey} markers in {@code dataStructure}.
 *
 * <p>The per-DataSet schema name is derived from the trigger's {@code datasetId} via {@link
 * de.civitascore.configadapter.model.dataset.WorkspaceNames#fromDatasetId} — the same rule the
 * GeoServer workspace uses, so the table lands in the schema GeoServer reads from. A provision
 * without a {@code datasetId} is rejected rather than silently falling back to {@code public}.
 *
 * <p>{@code PROVISION_SINK} creates the schema, table, and read role + grants for each sink in one
 * transaction; {@code DEPROVISION_SINK} drops the table and role, then drops the per-DataSet schema
 * ({@code RESTRICT} — left in place if still non-empty; never {@code public}). Both re-derive their
 * targets from {@code datasinks} + {@code datasetId}. As a compensation, {@code DEPROVISION_SINK}
 * drops only the tables and schema the provision created rather than found: a re-release finds the
 * tables an unrelease kept, and a later step's failure must not destroy their data.
 *
 * <p>{@code UNPROVISION_SINKS} drops the table and read role of each {@code POSTGIS} entry in the
 * trigger's {@code pendingUnprovisionDatasinks} in one transaction. It drops the per-DataSet schema
 * only when {@code datasinks} holds no {@code POSTGIS} sink, so the tables of active sinks survive.
 *
 * <p>CREATE/PROVISION are idempotent (duplicate-object SQLStates absorbed); DROP/DEPROVISION are
 * idempotent (missing-object SQLStates absorbed), so steps and compensations are safe to retry.
 *
 * <p>Role passwords may be encrypted {@code ENC(...)} values, decrypted with {@code
 * CIVITAS_MASTER_KEY} exactly as in {@link PostgisAdapter}. Plaintext passwords are never logged.
 */
public class PostgisSagaHandler implements SagaCommandHandler {

  private static final Logger logger = LoggerFactory.getLogger(PostgisSagaHandler.class);

  private static final String ADAPTER_NAME = "postgis";
  private static final String COMPENSATE_TYPE = "COMPENSATE_STEP";
  private static final String DATASINK_TYPE_POSTGIS = "POSTGIS";
  private static final String SINKS = "datasinks";
  private static final String PENDING_SINKS = "pendingUnprovisionDatasinks";
  private static final String KEY_CREATED_TABLES = "createdTables";
  private static final String KEY_CREATED_SCHEMA = "createdSchema";

  /** The shared schema that predates per-DataSet schemas; never dropped on deprovision. */
  private static final String SHARED_PUBLIC_SCHEMA = "public";

  private final ObjectMapper objectMapper =
      new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

  private final SqlDdlSupport ddl = new SqlDdlSupport();

  /** No-arg constructor for ServiceLoader discovery. Call {@link #initialize} before use. */
  public PostgisSagaHandler() {}

  @Override
  public String adapter() {
    return ADAPTER_NAME;
  }

  @Override
  public void initialize(AdapterConfig config) {
    String jdbcUrl = ddl.initialize(config);
    logger.info(
        "PostgisSagaHandler initialized for: {}",
        Encode.forJava(SqlDdlSupport.sanitizeJdbcUrl(jdbcUrl)));
  }

  /** Test seam — inject a pre-configured provider before {@link #initialize(AdapterConfig)}. */
  void setConnectionProvider(ConnectionProvider connectionProvider) {
    ddl.setConnectionProvider(connectionProvider);
  }

  /** Test seam — inject an alternate dialect. */
  void setDialect(SqlDialect dialect) {
    ddl.setDialect(dialect);
  }

  @Override
  public SagaCommandResult handle(SagaCommandMessage command) {
    boolean compensation = COMPENSATE_TYPE.equals(command.type());
    try {
      return switch (command.operation()) {
        case "CREATE_TABLE" -> createTable(command);
        case "DROP_TABLE" -> dropTable(command, compensation);
        case "CREATE_SCHEMA" -> createSchema(command);
        case "DROP_SCHEMA" -> dropSchema(command, compensation);
        case "CREATE_ROLE" -> createRole(command);
        case "DROP_ROLE" -> dropRole(command, compensation);
        case "PROVISION_SINK" -> provisionSink(command);
        case "ENSURE_READABLE_VIEWS" -> ensureReadableViews(command);
        case "DEPROVISION_SINK" -> deprovisionSink(command, compensation);
        case "UNPROVISION_SINKS" -> unprovisionSinks(command);
        default -> unknownOperation(command, compensation);
      };
    } catch (Exception e) {
      String error = command.operation() + " failed: " + SqlDdlSupport.redact(e.getMessage());
      logger.error(
          "PostGIS {} failed for saga {}",
          Encode.forJava(command.operation()),
          Encode.forJava(command.sagaId()),
          e);
      return compensation
          ? SagaCommandResult.compensationFailure(command.sagaId(), command.stepId(), error)
          : SagaCommandResult.failure(command.sagaId(), command.stepId(), error);
    }
  }

  // ─── Forward operations ────────────────────────────────────────────────────

  private SagaCommandResult createTable(SagaCommandMessage command) throws SQLException {
    TableConfig table = convert(command, "tableConfig", TableConfig.class);
    ddl.runDdl(dialect().createTable(table), true, false);

    Map<String, Object> identifiers = new LinkedHashMap<>();
    if (table.getSchema() != null && !table.getSchema().isBlank()) {
      identifiers.put("schema", table.getSchema());
    }
    identifiers.put("table", table.getName());
    logger.info(
        "PostGIS table {} created, saga={}",
        Encode.forJava(table.qualifiedName()),
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.success(
        command.sagaId(), command.stepId(), Map.copyOf(identifiers), Map.copyOf(identifiers));
  }

  private SagaCommandResult createSchema(SagaCommandMessage command) throws SQLException {
    SchemaConfig schema = convert(command, "schemaConfig", SchemaConfig.class);
    ddl.runDdl(dialect().createSchema(schema), true, false);

    Map<String, Object> identifiers = Map.of("schema", schema.getName());
    logger.info(
        "PostGIS schema {} created, saga={}",
        Encode.forJava(schema.getName()),
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.success(command.sagaId(), command.stepId(), identifiers, identifiers);
  }

  private SagaCommandResult createRole(SagaCommandMessage command) throws SQLException {
    DbRoleConfig role = convert(command, "roleConfig", DbRoleConfig.class);
    String password = ddl.resolvePassword(role.getPassword());

    List<String> statements = new ArrayList<>(dialect().createRole(role, password));
    appendGrantStatements(statements, role.getName(), role.getGrants());
    ddl.runDdl(statements, true, false);

    Map<String, Object> identifiers = Map.of("role", role.getName());
    logger.info(
        "PostGIS role {} created, saga={}",
        Encode.forJava(role.getName()),
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.success(command.sagaId(), command.stepId(), identifiers, identifiers);
  }

  // ─── Dataset-saga sink provisioning ─────────────────────────────────────────

  private SagaCommandResult provisionSink(SagaCommandMessage command) throws SQLException {
    List<SinkSpec> sinks = parseSinks(command, SINKS, true);
    List<Map<String, Object>> provisioned = new ArrayList<>();
    String schema = datasetSchemaName(command);
    String readableSchema = readableDatasetSchemaName(command);
    List<String> createdTables = new ArrayList<>();
    AtomicBoolean createdSchema = new AtomicBoolean();
    ddl.runDdl(
        connection -> {
          createdSchema.set(!exists(connection, dialect().schemaExistsQuery(), schema));
          requireOwnReadableSchema(connection, readableSchema, schema, command);
          List<String> statements = new ArrayList<>();
          for (SinkSpec sink : sinks) {
            TableConfig table = sink.table();
            if (!exists(connection, dialect().tableExistsQuery(), schema, table.getName())) {
              createdTables.add(table.getName());
            }
            // createTable already emits CREATE SCHEMA for the table's schema.
            statements.addAll(dialect().createTable(table));
            addReadableView(statements, readableSchema, table);
            if (sink.role() != null) {
              String password = ddl.resolvePassword(sink.role().getPassword());
              statements.addAll(dialect().createRole(sink.role(), password));
              appendGrantStatements(statements, sink.role().getName(), sink.role().getGrants());
              statements.add(
                  dialect()
                      .grantSelectOnTable(
                          sink.role().getName(), table.getSchema(), table.getName()));
            }
            provisioned.add(sink.identifiers());
          }
          return statements;
        },
        true,
        false);

    logger.info(
        "PostGIS sink(s) provisioned: {}, of which newly created: {}, saga={}",
        Encode.forJava(String.valueOf(provisioned)),
        Encode.forJava(String.valueOf(createdTables)),
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.success(
        command.sagaId(),
        command.stepId(),
        Map.of("provisionedSinks", provisioned),
        Map.of(KEY_CREATED_TABLES, createdTables, KEY_CREATED_SCHEMA, createdSchema.get()));
  }

  private static boolean exists(Connection connection, String query, String... binds)
      throws SQLException {
    try (PreparedStatement ps = connection.prepareStatement(query)) {
      for (int i = 0; i < binds.length; i++) {
        ps.setString(i + 1, binds[i]);
      }
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  private SagaCommandResult ensureReadableViews(SagaCommandMessage command) throws SQLException {
    String readableSchema = readableDatasetSchemaName(command);
    String schema = datasetSchemaName(command);
    if (readableSchema == null || schema == null) {
      throw new IllegalArgumentException("Dataset identity is required to create readable views");
    }
    List<SinkSpec> sinks = parseSinks(command, SINKS, false);
    ddl.runDdl(
        connection -> {
          requireOwnReadableSchema(connection, readableSchema, schema, command);
          List<String> statements = new ArrayList<>();
          for (SinkSpec sink : sinks) {
            addReadableView(statements, readableSchema, sink.table());
          }
          return statements;
        },
        false,
        false);
    return done(command, false);
  }

  /**
   * Fails the step when the readable schema already holds an object that is not a view of the
   * physical schema of this dataset. CREATE SCHEMA IF NOT EXISTS keeps a retry idempotent, but
   * without this check a dataset with the static name of another dataset would put its views into
   * the readable schema of the other one, and readers of one dataset could read the tables of the
   * other one. The failure is not retryable: a retry finds the same objects.
   *
   * @throws IllegalStateException if the readable schema holds a foreign object
   */
  private void requireOwnReadableSchema(
      Connection connection, String readableSchema, String schema, SagaCommandMessage command)
      throws SQLException {
    if (readableSchema == null || schema == null) {
      return;
    }
    List<String> foreign = new ArrayList<>();
    try (PreparedStatement ps =
        connection.prepareStatement(dialect().foreignReadableObjectsQuery())) {
      ps.setString(1, readableSchema);
      ps.setString(2, schema);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          foreign.add(rs.getString(1));
        }
      }
    }
    if (!foreign.isEmpty()) {
      logger.error(
          "Readable schema {} holds objects that are not views of schema {}: {}, saga={}",
          Encode.forJava(readableSchema),
          Encode.forJava(schema),
          Encode.forJava(String.valueOf(foreign)),
          Encode.forJava(command.sagaId()));
      throw new IllegalStateException(
          "Readable schema "
              + readableSchema
              + " already holds objects of another dataset; the views are not created");
    }
  }

  private void addReadableView(List<String> statements, String readableSchema, TableConfig table) {
    if (readableSchema == null) {
      return;
    }
    String alias = dialect().quoteIdent(readableSchema);
    String sourceSchema = dialect().quoteIdent(table.getSchema());
    String tableName = dialect().quoteIdent(table.getName());
    String view = alias + "." + tableName;
    statements.add("CREATE SCHEMA IF NOT EXISTS " + alias);
    // PostgreSQL expands SELECT * when it creates the view, and CREATE OR REPLACE VIEW cannot drop,
    // rename or reorder columns. Drop and create the view in the same transaction, so that it
    // always shows the current columns of the table and readers never see it missing.
    statements.add("DROP VIEW IF EXISTS " + view);
    statements.add("CREATE VIEW " + view + " AS SELECT * FROM " + sourceSchema + "." + tableName);
    if (ddl.trinoReaderRole() != null && !ddl.trinoReaderRole().isBlank()) {
      String readerRole = dialect().quoteIdent(ddl.trinoReaderRole());
      statements.add("GRANT USAGE ON SCHEMA " + alias + " TO " + readerRole);
      statements.add("GRANT SELECT ON " + view + " TO " + readerRole);
    }
  }

  private SagaCommandResult deprovisionSink(SagaCommandMessage command, boolean compensation)
      throws SQLException {
    List<SinkSpec> sinks = parseSinks(command, SINKS, false);
    ProvisionedByThisSaga createdBySaga =
        compensation ? ProvisionedByThisSaga.from(command.payload()) : null;
    String readableSchema = readableDatasetSchemaName(command);
    List<String> statements = new ArrayList<>();
    Set<String> schemasToDrop = new LinkedHashSet<>();
    boolean keptSink = false;
    for (SinkSpec sink : sinks) {
      if (createdBySaga != null && !createdBySaga.tables().contains(sink.table().getName())) {
        logger.info(
            "PostGIS table {} predates this saga, keeping it and its data, saga={}",
            Encode.forJava(sink.table().qualifiedName()),
            Encode.forJava(command.sagaId()));
        keptSink = true;
        continue;
      }
      statements.addAll(dropSinkObjects(sink, readableSchema));
      if (sink.hasDroppableSchema() && (createdBySaga == null || createdBySaga.schema())) {
        schemasToDrop.add(sink.schema().getName());
      }
    }
    statements.addAll(dropSchemasAfterTheirTables(schemasToDrop));
    // A kept table keeps its view, so the readable schema is not empty and must stay.
    if (!keptSink) {
      statements.addAll(dropReadableSchema(readableSchema));
    }
    ddl.runDdl(statements, false, true);

    logger.info("PostGIS sink(s) deprovisioned, saga={}", Encode.forJava(command.sagaId()));
    return done(command, compensation);
  }

  private SagaCommandResult unprovisionSinks(SagaCommandMessage command) throws SQLException {
    List<SinkSpec> pendingSinks = parseSinks(command, PENDING_SINKS, false);
    Set<String> activeTables =
        new HashSet<>(
            postgisSinkEntries(command, SINKS).stream()
                .map(sink -> stringValue(mapValue(sink, "configuration"), "tableName"))
                .toList());
    boolean activeSinkRemains = !activeTables.isEmpty();
    String readableSchema = readableDatasetSchemaName(command);
    List<String> statements = new ArrayList<>();
    Set<String> schemasToDrop = new LinkedHashSet<>();
    for (SinkSpec sink : pendingSinks) {
      if (activeTables.contains(sink.table().getName())) {
        logger.warn(
            "PostGIS table {} is also named by an active sink, keeping it and its data, saga={}",
            Encode.forJava(sink.table().qualifiedName()),
            Encode.forJava(command.sagaId()));
        continue;
      }
      statements.addAll(dropSinkObjects(sink, readableSchema));
      if (!activeSinkRemains && sink.hasDroppableSchema()) {
        schemasToDrop.add(sink.schema().getName());
      }
    }
    statements.addAll(dropSchemasAfterTheirTables(schemasToDrop));
    if (!activeSinkRemains) {
      statements.addAll(dropReadableSchema(readableSchema));
    }
    ddl.runDdl(statements, false, true);

    logger.info(
        "PostGIS pending sink(s) unprovisioned: {}, schema dropped: {}, saga={}",
        Encode.forJava(String.valueOf(pendingSinks.stream().map(SinkSpec::identifiers).toList())),
        !schemasToDrop.isEmpty(),
        Encode.forJava(command.sagaId()));
    return done(command, false);
  }

  /**
   * Drops a sink's role, its view in the readable schema and its table. The view goes before the
   * table, because DROP TABLE without CASCADE fails while a view depends on the table.
   */
  private List<String> dropSinkObjects(SinkSpec sink, String readableSchema) {
    List<String> statements = new ArrayList<>();
    if (sink.role() != null) {
      statements.addAll(dialect().dropRole(sink.role()));
    }
    if (readableSchema != null) {
      statements.add(
          "DROP VIEW IF EXISTS "
              + dialect().quoteIdent(readableSchema)
              + "."
              + dialect().quoteIdent(sink.table().getName()));
    }
    statements.addAll(dialect().dropTable(sink.table().getSchema(), sink.table().getName()));
    return statements;
  }

  /** Drops the readable schema after its views; RESTRICT, so a non-empty schema fails the step. */
  private List<String> dropReadableSchema(String readableSchema) {
    if (readableSchema == null) {
      return List.of();
    }
    SchemaConfig aliasSchema = new SchemaConfig();
    aliasSchema.setName(readableSchema);
    return dialect().dropSchema(aliasSchema);
  }

  /**
   * Drops each per-DataSet schema once, after its tables: a DataSet's sinks share one schema, so a
   * per-sink drop would hit sibling tables. RESTRICT (never CASCADE) means a schema left
   * unexpectedly non-empty fails the step; nothing is force-dropped.
   */
  private List<String> dropSchemasAfterTheirTables(Set<String> schemaNames) {
    List<String> statements = new ArrayList<>();
    for (String schemaName : schemaNames) {
      SchemaConfig schema = new SchemaConfig();
      schema.setName(schemaName);
      statements.addAll(dialect().dropSchema(schema));
    }
    return statements;
  }

  // ─── Drop operations (also serve as compensations) ──────────────────────────

  private SagaCommandResult dropTable(SagaCommandMessage command, boolean compensation)
      throws SQLException {
    String schema = optionalString(command, "schema");
    String table = requireString(command, "table");
    ddl.runDdl(dialect().dropTable(schema, table), false, true);
    logger.info(
        "PostGIS table {} dropped, saga={}",
        Encode.forJava(qualified(schema, table)),
        Encode.forJava(command.sagaId()));
    return done(command, compensation);
  }

  private SagaCommandResult dropSchema(SagaCommandMessage command, boolean compensation)
      throws SQLException {
    SchemaConfig schema = new SchemaConfig();
    schema.setName(requireString(command, "schema"));
    schema.setCascade(booleanValue(command.payload(), "cascade"));
    ddl.runDdl(dialect().dropSchema(schema), false, true);
    logger.info(
        "PostGIS schema {} dropped, saga={}",
        Encode.forJava(schema.getName()),
        Encode.forJava(command.sagaId()));
    return done(command, compensation);
  }

  private SagaCommandResult dropRole(SagaCommandMessage command, boolean compensation)
      throws SQLException {
    DbRoleConfig role = new DbRoleConfig();
    role.setName(requireString(command, "role"));
    ddl.runDdl(dialect().dropRole(role), false, true);
    logger.info(
        "PostGIS role {} dropped, saga={}",
        Encode.forJava(role.getName()),
        Encode.forJava(command.sagaId()));
    return done(command, compensation);
  }

  /** Renders the desired grants for a freshly created role (no current state to reconcile). */
  private void appendGrantStatements(
      List<String> statements, String roleName, List<SchemaGrant> grants) {
    ddl.appendGrantStatements(statements, roleName, GrantReconciler.reconcile(grants, Map.of()));
  }

  // ─── Helpers ──────────────────────────────────────────────────────────────

  private SqlDialect dialect() {
    return ddl.dialect();
  }

  private SagaCommandResult done(SagaCommandMessage command, boolean compensation) {
    return compensation
        ? SagaCommandResult.compensationSuccess(command.sagaId(), command.stepId())
        : SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  private SagaCommandResult unknownOperation(SagaCommandMessage command, boolean compensation) {
    String error = "Unknown postgis operation: " + command.operation();
    logger.warn("Unknown postgis operation: {}", Encode.forJava(command.operation()));
    return compensation
        ? SagaCommandResult.compensationFailure(command.sagaId(), command.stepId(), error)
        : SagaCommandResult.failure(command.sagaId(), command.stepId(), error);
  }

  /**
   * Converts a nested config map into the expected {@link PostgisConfigValue} subtype. The map must
   * carry the {@code resourceType} discriminator (e.g. {@code "sql-table"}), exactly as the config
   * travels inside CloudEvents.
   */
  private <T extends PostgisConfigValue> T convert(
      SagaCommandMessage command, String key, Class<T> type) {
    Object value = command.payload().get(key);
    if (value == null) {
      throw new IllegalArgumentException(
          command.operation() + " payload missing required field: " + key);
    }
    PostgisConfigValue config = objectMapper.convertValue(value, PostgisConfigValue.class);
    if (!type.isInstance(config)) {
      throw new IllegalArgumentException(
          command.operation()
              + " payload field '"
              + key
              + "' is a "
              + config.getClass().getSimpleName()
              + ", expected "
              + type.getSimpleName());
    }
    return type.cast(config);
  }

  /**
   * The table names and the schema flag a {@code PROVISION_SINK} records for what it created rather
   * than found. Only a compensation reads them; a forward {@code DEPROVISION_SINK} removes
   * everything.
   */
  private record ProvisionedByThisSaga(Set<String> tables, boolean schema) {
    /**
     * Returns {@code null}, so that everything is dropped, when the compensation data carries no
     * record. The saga runs a sink compensation only after a successful provision, so only a broken
     * process definition gets here.
     */
    static ProvisionedByThisSaga from(Map<String, Object> payload) {
      if (!(payload.get(KEY_CREATED_TABLES) instanceof List<?> tables)
          || !(payload.get(KEY_CREATED_SCHEMA) instanceof Boolean schema)) {
        return null;
      }
      Set<String> tableNames = new HashSet<>();
      tables.forEach(table -> tableNames.add(String.valueOf(table)));
      return new ProvisionedByThisSaga(tableNames, schema);
    }
  }

  /** One PostGIS data sink resolved into the objects to provision/drop. */
  private record SinkSpec(SchemaConfig schema, TableConfig table, DbRoleConfig role) {
    boolean hasDroppableSchema() {
      return schema != null
          && schema.getName() != null
          && !schema.getName().isBlank()
          && !SHARED_PUBLIC_SCHEMA.equalsIgnoreCase(schema.getName());
    }

    Map<String, Object> identifiers() {
      Map<String, Object> id = new LinkedHashMap<>();
      if (table.getSchema() != null && !table.getSchema().isBlank()) {
        id.put("schema", table.getSchema());
      }
      id.put("table", table.getName());
      if (role != null) {
        id.put("role", role.getName());
      }
      return id;
    }
  }

  /**
   * Parses the trigger's sink list {@code field} into per-sink specs. See the class javadoc for the
   * {@code POSTGIS} sink {@code configuration} shape. Used by every sink operation so the forward
   * and rollback paths resolve the same identifiers; only the provisioning path needs the column
   * definitions ({@code requireColumns}) — dropping a table requires just its name, so a delete
   * trigger may omit columns and {@code dataStructure}.
   */
  private List<SinkSpec> parseSinks(
      SagaCommandMessage command, String field, boolean requireColumns) {
    List<SinkSpec> specs = new ArrayList<>();
    for (Map<String, Object> sink : postgisSinkEntries(command, field)) {
      Map<String, Object> config = mapValue(sink, "configuration");
      String tableName = stringValue(config, "tableName");
      if (tableName == null || tableName.isBlank()) {
        throw new IllegalArgumentException("POSTGIS data sink is missing configuration.tableName");
      }
      // The per-DataSet schema is always derived from the trigger's datasetId (same WorkspaceNames
      // rule the GeoServer workspace uses), so PostGIS, GeoServer and NiFi all agree on one name.
      // A dataset provision must never silently fall back to the shared public schema, so fail fast
      // when no datasetId is present (an anomaly — PROVISION_SINK is a dataset-saga-only
      // operation).
      String schemaName = datasetSchemaName(command);
      if (requireColumns && (schemaName == null || schemaName.isBlank())) {
        throw new IllegalArgumentException(
            "POSTGIS data sink '"
                + tableName
                + "' cannot derive a per-DataSet schema: the trigger carries no datasetId");
      }

      SchemaConfig schema = null;
      if (schemaName != null && !schemaName.isBlank()) {
        schema = new SchemaConfig();
        schema.setName(schemaName);
      }

      List<GeometryColumnConfig> geometryColumns =
          convertList(config.get("geometryColumns"), GeometryColumnConfig.class);
      List<ColumnConfig> columns = convertList(config.get("columns"), ColumnConfig.class);
      @SuppressWarnings("unchecked")
      Map<String, Object> dataStructure =
          sink.get("dataStructure") instanceof Map<?, ?> model ? (Map<String, Object>) model : null;
      // The primary key only matters when the table is created (PROVISION). For DEPROVISION
      // (requireColumns=false) columns are intentionally not derived, so deriving/validating a PK
      // there would wrongly fail — the table is being dropped, not built.
      // The rule which columns are derived is shared with the GeoServer adapter, so a layer asks
      // only for typed columns that the table has.
      if (requireColumns
          && DataStructureSchema.derivesSinkColumns(config)
          && dataStructure != null) {
        DataStructureTableMapper.TableColumns derived =
            DataStructureTableMapper.deriveColumns(
                dataStructure, DataStructureSchema.explicitGeometryColumnNames(config));
        columns = derived.columns();
        if (!derived.geometryColumns().isEmpty()) {
          geometryColumns = new ArrayList<>(geometryColumns);
          geometryColumns.addAll(derived.geometryColumns());
        }
      }

      // Explicit configuration wins; otherwise the schema's x-core-primaryKey marker via the shared
      // resolver — the same "explicit wins, else marker" rule the NiFi adapter uses, so the table
      // PRIMARY KEY and the NiFi UPSERT keys cannot diverge.
      List<String> primaryKey =
          requireColumns
              ? DataStructureSchema.resolvePrimaryKey(config.get("primaryKey"), dataStructure)
              : List.of();
      // The primary key must reference actual table columns; otherwise the emitted PRIMARY KEY(...)
      // would name a missing column and provisioning fails with broken DDL. This can happen when
      // columns are configured explicitly but a primary-key column (marked or explicit) is omitted
      // —
      // including a partial composite key, which would also silently tighten the table's
      // uniqueness.
      if (!primaryKey.isEmpty()) {
        Set<String> columnNames = new HashSet<>();
        columns.forEach(column -> columnNames.add(column.name()));
        geometryColumns.forEach(geometry -> columnNames.add(geometry.name()));
        List<String> missingKeyColumns =
            primaryKey.stream().filter(key -> !columnNames.contains(key)).toList();
        if (!missingKeyColumns.isEmpty()) {
          throw new IllegalArgumentException(
              "POSTGIS data sink '"
                  + tableName
                  + "' primary key references column(s) not present in the table: "
                  + missingKeyColumns);
        }
      }

      TableConfig table = new TableConfig();
      table.setSchema(schemaName);
      table.setName(tableName);
      table.setColumns(columns);
      table.setGeometryColumns(geometryColumns);
      table.setPrimaryKey(primaryKey);
      table.setIndexes(convertList(config.get("indexes"), IndexConfig.class));
      if (requireColumns && table.getColumns().isEmpty() && table.getGeometryColumns().isEmpty()) {
        throw new IllegalArgumentException(
            "POSTGIS data sink '" + tableName + "' configuration must define at least one column");
      }

      specs.add(new SinkSpec(schema, table, parseReadRole(config, schemaName)));
    }
    if (specs.isEmpty()) {
      throw new IllegalArgumentException(
          command.operation() + " requires at least one POSTGIS data sink in the payload");
    }
    return specs;
  }

  private static List<Map<String, Object>> postgisSinkEntries(
      SagaCommandMessage command, String field) {
    return mapList(command.payload(), field).stream()
        .filter(sink -> DATASINK_TYPE_POSTGIS.equals(sink.get("type")))
        .toList();
  }

  private DbRoleConfig parseReadRole(Map<String, Object> config, String schemaName) {
    if (!(config.get("readRole") instanceof Map<?, ?> roleMap)) {
      return null;
    }
    @SuppressWarnings("unchecked")
    Map<String, Object> roleConfig = (Map<String, Object>) roleMap;
    String name = stringValue(roleConfig, "name");
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("POSTGIS sink readRole is missing 'name'");
    }
    DbRoleConfig role = new DbRoleConfig();
    role.setName(name);
    role.setCanLogin(booleanValue(roleConfig, "canLogin"));
    role.setPassword(stringValue(roleConfig, "password"));
    if (schemaName != null && !schemaName.isBlank()) {
      role.setGrants(
          List.of(
              new SchemaGrant(schemaName, parsePrivileges(roleConfig.get("privileges")), null)));
    }
    return role;
  }

  private static List<SchemaPrivilege> parsePrivileges(Object raw) {
    if (raw instanceof List<?> list && !list.isEmpty()) {
      List<SchemaPrivilege> privileges = new ArrayList<>();
      for (Object value : list) {
        privileges.add(SchemaPrivilege.valueOf(String.valueOf(value).toUpperCase()));
      }
      return privileges;
    }
    return List.of(SchemaPrivilege.USAGE);
  }

  private <T> List<T> convertList(Object raw, Class<T> elementType) {
    if (!(raw instanceof List<?> list) || list.isEmpty()) {
      return List.of();
    }
    return objectMapper.convertValue(
        list, objectMapper.getTypeFactory().constructCollectionType(List.class, elementType));
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> mapList(Map<String, Object> payload, String key) {
    Object raw = payload.get(key);
    if (raw == null) {
      return List.of();
    }
    if (!(raw instanceof List<?> list)) {
      throw new IllegalArgumentException(key + " must be a list");
    }
    List<Map<String, Object>> result = new ArrayList<>(list.size());
    for (Object item : list) {
      // Reject a non-map entry rather than silently dropping it: a malformed entry must fail the
      // whole command, not yield a partial provision the saga still reports as success.
      if (!(item instanceof Map<?, ?> map)) {
        throw new IllegalArgumentException(key + " entries must be objects");
      }
      result.add((Map<String, Object>) map);
    }
    return result;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> mapValue(Map<String, Object> parent, String key) {
    return parent.get(key) instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
  }

  private static String stringValue(Map<String, Object> map, String key) {
    return map.get(key) instanceof String s ? s : null;
  }

  /**
   * The dedicated per-DataSet schema, derived from the trigger's {@code datasetId} via the shared
   * {@link WorkspaceNames#fromDatasetId} rule — the same derivation the GeoServer workspace uses,
   * so the sink table lands in the schema GeoServer reads from. Returns {@code null} when the
   * payload carries no {@code datasetId} (e.g. a non-dataset caller), leaving the table
   * unqualified.
   */
  private static String datasetSchemaName(SagaCommandMessage command) {
    return command.payload().get("datasetId") instanceof String datasetId && !datasetId.isBlank()
        ? WorkspaceNames.fromDatasetId(datasetId)
        : null;
  }

  /**
   * Readable Trino schema backed by views; the physical PostGIS schema stays UUID based. The name
   * is the one CORE stored for the dataset, so a renamed dataset keeps its views.
   */
  private static String readableDatasetSchemaName(SagaCommandMessage command) {
    return DatasetSchemaNames.fromPayload(command.payload());
  }

  /** A payload boolean; absent or non-{@code Boolean} → false. */
  private static boolean booleanValue(Map<String, Object> map, String key) {
    return map.get(key) instanceof Boolean b && b;
  }

  private static String requireString(SagaCommandMessage command, String key) {
    Object value = command.payload().get(key);
    if (!(value instanceof String s) || s.isBlank()) {
      throw new IllegalArgumentException(
          command.operation() + " payload missing required String field: " + key);
    }
    return s;
  }

  private static String optionalString(SagaCommandMessage command, String key) {
    Object value = command.payload().get(key);
    return value instanceof String s && !s.isBlank() ? s : null;
  }

  private static String qualified(String schema, String name) {
    return schema == null || schema.isBlank() ? name : schema + "." + name;
  }

  @Override
  public void close() {
    ddl.close();
  }
}
