/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow;

import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.graphWithCron;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.graphWithGeoPoint;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.graphWithMapping;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.graphWithoutMapping;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.map;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.mqttSource;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.ngsiLdSink;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.planner;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.postgisSink;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.postgisSinkWithPk;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.req;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.sqlSource;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.sqlSourceBasic;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.sqlSourceWith;
import static de.civitascore.configadapter.nifi.flow.NifiTestFixtures.stretchedKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.civitascore.configadapter.crypto.CredentialEncryptor;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.model.dataset.Datasource;
import de.civitascore.configadapter.nifi.credentials.CredentialResolver;
import de.civitascore.configadapter.nifi.flow.stage.sink.FrostSinkSpec;
import de.civitascore.configadapter.nifi.flow.stage.sink.PostgisSinkSpec;
import de.civitascore.configadapter.nifi.flow.stage.sink.SinkSpec;
import de.civitascore.configadapter.nifi.flow.stage.source.MqttTruststoreConfig;
import de.civitascore.configadapter.nifi.mapping.SinkPort;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;

class FlowDeploymentPlannerTest {

  private static final String SECRET = "sup3r-s3cret-mqtt-pw";

  private final ObjectMapper mapper = new ObjectMapper();

  /** The first processor of the given type in a flow snapshot. */
  private JsonNode processorOfType(String snapshot, String typeSuffix) throws Exception {
    for (JsonNode p : mapper.readTree(snapshot).get("flowContents").get("processors")) {
      if (p.path("type").asText().endsWith(typeSuffix)) {
        return p;
      }
    }
    throw new AssertionError("no processor of type " + typeSuffix);
  }

  /** The fields of the basic mapping fixture, in mapping order. */
  private static final String BASIC_PROJECTION =
      "recordOf('station_id', /'station_id', 'temperature', /'temperature',"
          + " 'observed_at', /'observed_at')";

  /**
   * The value of the projection that ends the mapping (the UpdateRecord that replaces the root),
   * after a check that its {@code success} feeds the first processor of {@code downstreamType}.
   */
  private String projectionFeeding(String snapshot, String downstreamType) throws Exception {
    JsonNode flow = mapper.readTree(snapshot).get("flowContents");
    JsonNode projection = null;
    for (JsonNode p : flow.get("processors")) {
      if (p.path("type").asText().endsWith(".UpdateRecord") && p.path("properties").has("/")) {
        assertTrue(projection == null, "one projection per mapping node");
        projection = p;
      }
    }
    if (projection == null) {
      throw new AssertionError("no projection after the mapping");
    }
    String downstream = processorOfType(snapshot, downstreamType).get("identifier").asText();
    String projectionId = projection.get("identifier").asText();
    boolean feeds =
        StreamSupport.stream(flow.get("connections").spliterator(), false)
            .anyMatch(
                c ->
                    projectionId.equals(c.path("source").path("id").asText())
                        && downstream.equals(c.path("destination").path("id").asText())
                        && "success".equals(c.path("selectedRelationships").get(0).asText()));
    assertTrue(feeds, "the projection feeds " + downstreamType);
    return projection.path("properties").path("/").asText();
  }

  @Test
  void whereWithCursorPlaceholderIsRejected() throws Exception {
    // #5: the Redpanda cursor idiom (":last_id") is not bound by NiFi and would be invalid SQL
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("where", "id > :last_id");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-sql-cursor", graphWithMapping(), source, postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void whereWithPositionalPlaceholderIsRejected() throws Exception {
    // #5: a JDBC '?' positional placeholder is not bound by NiFi either — must be rejected too
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("where", "col = ?");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-sql-q", graphWithMapping(), source, postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void whereWithStatementSeparatorIsRejected() throws Exception {
    // NiFi appends the clause verbatim and the driver runs every statement of the query
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("where", "x > 1; SELECT 1");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-sql-semi", graphWithMapping(), source, postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void whereWithExpressionLanguageReferenceIsRejected() throws Exception {
    // a NiFi Expression Language reference in 'where' is evaluated in the environment scope and
    // would
    // exfiltrate an env var (e.g. the NiFi admin password) into the SQL sent to the tenant DB
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("where", "1=0 OR x='${SINGLE_USER_CREDENTIALS_PASSWORD}'");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-sql-el", graphWithMapping(), source, postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void whereWithPostgresCastIsAllowed() throws Exception {
    // a PostgreSQL '::' type cast is valid literal SQL, not a ':name' placeholder — must NOT be
    // rejected
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("where", "created_at::date >= '2024-01-01'");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(req("p-sql-cast", graphWithMapping(), source, postgisSinkWithPk()));
      assertTrue(
          plan.snapshotJson().contains("created_at::date >= '2024-01-01'"),
          "cast WHERE is bound, not rejected");
    }
  }

  @Test
  void primaryKeyOnSinkWritesUpsertKeyedOnIt() throws Exception {
    // x-core-primaryKey on the target → PutDatabaseRecord UPSERT keyed on it, so a re-reading cron
    // source updates instead of duplicating rows. NiFi needs the key columns explicitly (Update
    // Keys); it does not derive them from the table's PRIMARY KEY.
    Datasource source = sqlSourceBasic();
    SinkSpec sink = new PostgisSinkSpec("sensor_observations", List.of("id"));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver).plan(req("p-sql-upsert", graphWithMapping(), source, sink));
      String snapshot = plan.snapshotJson();
      assertTrue(snapshot.contains("\"Statement Type\":\"UPSERT\""), "UPSERT statement type");
      assertTrue(snapshot.contains("\"Update Keys\":\"id\""), "Update Keys = primary key");
      assertTrue(
          snapshot.contains("\"Database Type\":\"PostgreSQL\""),
          "PostgreSQL adapter required for UPSERT (ON CONFLICT)");
    }
  }

  @Test
  void compositePrimaryKeyWritesAllKeyColumnsToUpdateKeys() throws Exception {
    // a multi-column PK must join ALL key columns into Update Keys, not just the first — otherwise
    // the UPSERT ON CONFLICT target would not match the composite PRIMARY KEY
    Datasource source = sqlSourceBasic();
    SinkSpec sink = new PostgisSinkSpec("sensor_observations", List.of("tenant", "id"));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(req("p-sql-ckpk", graphWithMapping(), source, sink))
              .snapshotJson();
      assertTrue(snapshot.contains("\"Update Keys\":\"tenant,id\""), "all key columns joined");
    }
  }

  @Test
  void withoutPrimaryKeyTheSinkStaysInsert() throws Exception {
    // no marker → keep the fragment's INSERT default (no UPSERT/Update Keys forced on). Uses an
    // MQTT
    // source: a push source delivers new data per message, so a PK is not required (unlike a
    // re-reading SQL source, which the planner rejects without one).
    Datasource source = mqttSource(null);
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver).plan(req("p-mqtt-insert", graphWithMapping(), source, postgisSink()));
      assertFalse(
          plan.snapshotJson().contains("\"Statement Type\":\"UPSERT\""), "no UPSERT without a PK");
    }
  }

  @Test
  void mappedPostgisWritesOnlyTheTargetFields() throws Exception {
    // The record reaches PutDatabaseRecord with the mapped fields only; a source field of the same
    // name as a column is no longer written unless the Mapping maps it (H-12).
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(req("p-mqtt-proj", graphWithMapping(), mqttSource(null), postgisSinkWithPk()));
      assertEquals(BASIC_PROJECTION, projectionFeeding(plan.snapshotJson(), ".PutDatabaseRecord"));
    }
  }

  @Test
  void perDatasetSchemaBindsOntoTheWrite() throws Exception {
    // The dedicated per-DataSet schema lands on PutDatabaseRecord's "Schema Name", so the write
    // targets that schema instead of the connection default (public). The template default is now
    // null, so an unset schema would fall back to search_path rather than forcing public.
    Datasource source = mqttSource(null);
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(
                  req(
                      "p-mqtt-schema",
                      graphWithMapping(),
                      source,
                      new PostgisSinkSpec("sensor_observations", "ds_test", List.of())));
      assertTrue(
          plan.snapshotJson().contains("\"Schema Name\":\"ds_test\""),
          "per-DataSet schema bound onto PutDatabaseRecord");
    }
  }

  @Test
  void whereWithTimeLiteralIsAllowed() throws Exception {
    // a ':' inside a quoted time literal must not be mistaken for a placeholder
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("where", "ts >= '2024-01-01 12:00:00'");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(req("p-sql-time", graphWithMapping(), source, postgisSinkWithPk()));
      assertTrue(
          plan.snapshotJson().contains("ts >= '2024-01-01 12:00:00'"),
          "time-literal WHERE is bound, not rejected");
    }
  }

  @Test
  void sslModeInDsnIsPreservedInJdbcUrl() throws Exception {
    // #4: TLS to the source DB is configured via the dsn's sslmode (PgJDBC honors it in the URL);
    // the dsn→jdbc conversion must preserve query parameters
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("dsn", "postgres://srcdb:5432/in?sslmode=require");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver).plan(req("p-sql-ssl", graphWithMapping(), source, postgisSinkWithPk()));
      assertTrue(
          plan.snapshotJson().contains("jdbc:postgresql://srcdb:5432/in?sslmode=require"),
          "sslmode preserved in the JDBC URL");
    }
  }

  @Test
  void fileBasedClientCertTlsIsRejected() throws Exception {
    // #4: cert-file TLS (sslcert/sslkey/sslrootcert) needs files we cannot provision into NiFi —
    // reject rather than deploy a connection that silently fails
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty(
        "dsn", "postgres://srcdb:5432/in?sslmode=verify-full&sslcert=/x.pem");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-sql-mtls", graphWithMapping(), source, postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void allowlistedNonSslModeDsnParamIsAccepted() throws Exception {
    // guards the allowlist happy-path: a permitted parameter other than sslmode must pass and be
    // preserved, so accidentally dropping one from ALLOWED_DSN_PARAMS is caught, not only rejection
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("dsn", "postgres://srcdb:5432/in?applicationname=civitas");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(req("p-sql-appname", graphWithMapping(), source, postgisSinkWithPk()));
      assertTrue(
          plan.snapshotJson().contains("jdbc:postgresql://srcdb:5432/in?applicationname=civitas"),
          "allowlisted parameter preserved in the JDBC URL");
    }
  }

  @Test
  void classLoadingDsnParamIsRejected() throws Exception {
    // a PgJDBC parameter that loads a class (socketFactory) is a code-execution/SSRF surface on the
    // tenant-controlled probe URL — reject anything outside the safe parameter allowlist
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("dsn", "postgres://srcdb:5432/in?socketFactory=org.example.Evil");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-sql-sf", graphWithMapping(), source, postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void sqlSourceConnectionProbeFailureFailsLoud() throws Exception {
    // #3: an unreachable / mis-credentialed source must fail the plan loudly, not deploy a flow
    // that silently produces no data
    SqlSourceProbe failing =
        (url, user, pw) -> {
          throw new FatalAdapterException(
              AdapterErrorCode.NIFI_TEMPLATE_ERROR, "unreachable: " + url);
        };
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FlowDeploymentPlanner probing = planner(resolver, failing);
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  probing.plan(
                      req("p-probe", graphWithMapping(), sqlSource(null), postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void sqlColumnsAndWhereClauseAreBound() throws Exception {
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(
                  req(
                      "p-sql-cols",
                      graphWithMapping(),
                      sqlSourceWith("postgres", "events", List.of("id", "name"), "id > 10"),
                      postgisSinkWithPk()));
      String snapshot = plan.snapshotJson();
      // a specific column list is bound (not "*"), and the WHERE clause flows onto the query
      assertTrue(snapshot.contains("\"Columns to Return\":\"id,name\""), "columns bound");
      assertTrue(snapshot.contains("\"Additional WHERE Clause\":\"id > 10\""), "where bound");
    }
  }

  @Test
  void allColumnsWildcardLeavesColumnsToReturnUnset() throws Exception {
    // columns ["*"] (or empty) means all columns — QueryDatabaseTableRecord's default; the adapter
    // must NOT bind a literal "Columns to Return":"*" which NiFi would treat as a column named '*'.
    // The fragment ships the property as null, so the bound value must stay null/empty.
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(
                  req(
                      "p-sql-allcols",
                      graphWithMapping(),
                      sqlSourceWith("postgres", "events", List.of("*"), null),
                      postgisSinkWithPk()))
              .snapshotJson();
      var cols =
          processorOfType(snapshot, "QueryDatabaseTableRecord")
              .path("properties")
              .path("Columns to Return");
      assertTrue(
          cols.isMissingNode() || cols.isNull() || cols.asText("").isEmpty(),
          "no specific columns bound for '*'");
    }
  }

  @Test
  void positionalBindPlaceholderInWhereIsRejected() throws Exception {
    // Postgres positional ($1) and numeric (:1) bind params can't be honored either (NiFi appends
    // the clause verbatim)
    for (String where : List.of("id = $1", "active AND rank > :1")) {
      try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
        FatalAdapterException ex =
            assertThrows(
                FatalAdapterException.class,
                () ->
                    planner(resolver)
                        .plan(
                            req(
                                "p-sql-posph",
                                graphWithMapping(),
                                sqlSourceWith("postgres", "events", List.of("*"), where),
                                postgisSinkWithPk())));
        assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
      }
    }
  }

  @Test
  void frostMappingOutsideTheStaCatalogIsRejected() throws Exception {
    // FROST accepts a mapping only onto the closed STA target catalog — free target paths
    // (here the PostGIS-shaped graphWithMapping) can never become envelope JSON keys
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(
                          req(
                              "p-frost-map",
                              graphWithMapping(),
                              mqttSource(null),
                              new FrostSinkSpec(
                                  "1", SinkPort.THING_TREE, NifiTestFixtures.STA_KEYS))));
      assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
      assertTrue(ex.getMessage().contains("unsupported FROST mapping target path"));
    }
  }

  @Test
  void frostMappingMissingLookupKeysIsRejected() throws Exception {
    // A mapped group must cover its required lookup keys — otherwise the flow deploys and routes
    // every message to the error sink, invisible to the tenant. Fail the plan instead.
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(
                          req(
                              "p-frost-incomplete",
                              NifiTestFixtures.graphWithIncompleteFrostMapping(),
                              mqttSource(null),
                              new FrostSinkSpec(
                                  "1", SinkPort.THING_TREE, NifiTestFixtures.STA_KEYS))));
      assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
      assertTrue(
          ex.getMessage().contains("must map the thing match key(s): $.properties.reference"));
    }
  }

  @Test
  void sqlToFrostWithoutMappingIsPlanned() throws Exception {
    // Without a mapping the records must already have the structure of the port. A SQL source
    // emits records, so no ConvertRecord is added, and the split hands one record to the writer.
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(
                  req(
                      "p-sql-frost-nomap",
                      graphWithoutMapping(),
                      sqlSource(null),
                      new FrostSinkSpec("1", SinkPort.THING_TREE, null)))
              .snapshotJson();
      assertFalse(snapshot.contains("ConvertRecord"), "SQL already emits records");
      processorOfType(snapshot, "PutFrostRecord");
    }
  }

  @Test
  void mqttToFrostWithoutMappingConvertsToRecords() throws Exception {
    // MQTT delivers raw JSON: without a mapping the flow still converts it to records, so that the
    // split hands PutFrostRecord one JSON object per record and never the whole message.
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(
                  req(
                      "p-mqtt-frost-nomap",
                      graphWithoutMapping(),
                      mqttSource(null),
                      new FrostSinkSpec("1", SinkPort.THING_TREE, null)))
              .snapshotJson();
      processorOfType(snapshot, "ConvertRecord");
      assertEquals(
          "$[*]",
          processorOfType(snapshot, "SplitJson")
              .path("properties")
              .path("JsonPath Expression")
              .asText(),
          "the record-writer array is split into records");
    }
  }

  @Test
  void mqttToFrostWithMappingIsPlanned() throws Exception {
    // MQTT delivers raw bytes, so the mapped FROST flow needs the record chain (ConvertRecord +
    // UpdateRecord) before the envelope rebuild region.
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(
                  req(
                      "p-mqtt-frost-map",
                      NifiTestFixtures.graphWithFrostMapping(),
                      mqttSource(null),
                      new FrostSinkSpec("7", SinkPort.THING_TREE, NifiTestFixtures.STA_KEYS)))
              .snapshotJson();
      processorOfType(snapshot, "ConvertRecord");
      assertEquals(
          "$[*]",
          processorOfType(snapshot, "SplitJson")
              .path("properties")
              .path("JsonPath Expression")
              .asText(),
          "the record-writer array is split before the legs");
      assertTrue(snapshot.contains("/sta_0_name"), "flat mapping fields are bound");
      assertTrue(
          snapshot.contains("${sta_2_reference:escapeJson()}"),
          "the entity bodies reference the captured attributes");
      // The projection keeps exactly the flat fields the sink captures: the FROST chain reads no
      // source field past the Mapping.
      String projection = projectionFeeding(snapshot, "SplitJson");
      List<String> captured = new ArrayList<>();
      for (JsonNode p : mapper.readTree(snapshot).get("flowContents").get("processors")) {
        if (p.path("type").asText().endsWith("EvaluateJsonPath")) {
          p.path("properties")
              .fields()
              .forEachRemaining(
                  e -> {
                    if (e.getValue().asText().equals("$." + e.getKey())) {
                      captured.add(e.getKey());
                    }
                  });
        }
      }
      assertEquals(6, captured.size());
      StringBuilder expected = new StringBuilder("recordOf(");
      for (String key : captured) {
        if (expected.length() > "recordOf(".length()) {
          expected.append(", ");
        }
        expected.append('\'').append(key).append("', /'").append(key).append('\'');
      }
      assertEquals(expected.append(')').toString(), projection);
    }
  }

  @Test
  void sqlToFrostWithMappingIsPlanned() throws Exception {
    // A SQL source already emits records (no convert), needs no primary key for FROST (the PK
    // guard is PostGIS-specific), and is accepted because the mapping rebuilds the envelope.
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(
                  req(
                      "p-sql-frost-map",
                      NifiTestFixtures.graphWithFrostMapping(),
                      sqlSource(null),
                      new FrostSinkSpec("7", SinkPort.THING_TREE, NifiTestFixtures.STA_KEYS)))
              .snapshotJson();
      processorOfType(snapshot, "QueryDatabaseTableRecord");
      assertFalse(snapshot.contains("ConvertRecord"), "SQL records need no convert step");
      // quotes inside the bound template are JSON-escaped in the snapshot, so match a quote-free
      // placeholder instead of the raw template bytes
      assertTrue(snapshot.contains("${sta_2_reference:escapeJson()}"), "entity bodies are bound");
    }
  }

  @Test
  void frostSinkIsScopedToTheSagaProject() throws Exception {
    // the flow must target the dataset's FROST project: Things under /Projects(n), the Datastream
    // lookup filtered by Thing/Projects/id — root-scoped writes would be invisible through the
    // project-scoped named API
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(
                  req(
                      "p-frost-scoped",
                      graphWithoutMapping(),
                      mqttSource(null),
                      new FrostSinkSpec("7", SinkPort.THING_TREE, null)));
      String snapshot = plan.snapshotJson();
      // The project scopes the writes through the processor property now, not through forty URLs.
      assertTrue(
          snapshot.contains("\"FROST Project Id\":\"7\""),
          "the flow must carry the saga's project");
      assertFalse(snapshot.contains("secret"), "FROST secret must not enter the snapshot");
      assertEquals(
          "secret",
          plan.sensitivePropsByComponent().get("FrostPublish").get("Basic Auth Password"),
          "the Basic Auth password must be patched onto FROST processors after upload");
    }
  }

  @Test
  void unsupportedSqlDriverIsRejected() throws Exception {
    // only PostgreSQL is wired (the bundled NiFi JDBC driver); any other driver fails the plan
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(
                          req(
                              "p-sql-drv",
                              graphWithMapping(),
                              sqlSourceWith("mysql", "events", List.of("*"), null),
                              postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void sqlSourceWithBlankDsnIsRejected() throws Exception {
    // without a DSN the pool URL is unset and the flow would silently fall back to the fragment's
    // demo database — fail loud instead
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("dsn", "   ");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-sql-nodsn", graphWithMapping(), source, postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void sqlSourcePlaintextPasswordIsRejected() throws Exception {
    // a non-ENC(...) password must be rejected: a plaintext secret must never enter the snapshot,
    // and a probe-only bind would pass while the deployed pool fails to authenticate
    Datasource source = sqlSource("plaintext-secret");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-sql-plainpw", graphWithMapping(), source, postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void mqttSourcePlaintextPasswordIsRejected() throws Exception {
    // same rule as the SQL source: a non-ENC(...) password must never enter the snapshot, and
    // silently dropping it would deploy a flow that connects to the broker unauthenticated
    Datasource source = mqttSource("plaintext-secret");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-mqtt-plainpw", graphWithMapping(), source, postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void sqlSourceWithoutTableIsRejected() throws Exception {
    // QueryDatabaseTableRecord cannot run without a table — reject rather than deploy a broken flow
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(
                          req(
                              "p-sql-notable",
                              graphWithMapping(),
                              sqlSourceWith("postgres", null, List.of("*"), null),
                              postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void buildsDeployablePlanWithoutLeakingSecrets() throws Exception {
    byte[] key = stretchedKey();
    String enc =
        "ENC("
            + CredentialEncryptor.encrypt(
                SECRET, key, CredentialEncryptor.DATASOURCE_CREDENTIAL_CONTEXT)
            + ")";

    try (CredentialResolver resolver = new CredentialResolver(key)) {
      DeploymentPlan plan =
          planner(resolver).plan(req("b222", graphWithMapping(), mqttSource(enc), postgisSink()));

      // process-group name is the idempotency key
      assertEquals("pipeline-b222", plan.processGroupName());

      String snapshot = plan.snapshotJson();
      // non-sensitive slots are bound
      assertTrue(snapshot.contains("tcp://mosquitto:1883"));
      assertTrue(snapshot.contains("sensors/+/temp"));
      assertTrue(snapshot.contains("sensor_observations"));
      // compiled RecordPath mapping is present (copied field + a toDateTime conversion). The
      // date-only op renders the same call wrapped in format(), so a substring match would accept
      // either — the full property value is what tells the two apart.
      assertTrue(snapshot.contains("station_id"));
      assertTrue(snapshot.contains("\"toDate(/ts, 'yyyy-MM-dd')\""));

      // SECURITY INVARIANT: the plaintext secret never appears in the uploaded snapshot
      assertFalse(snapshot.contains(SECRET));
      // ...but is available for the post-upload sensitive-property push
      assertEquals(SECRET, plan.sensitivePropsByComponent().get("ConsumeMQTT").get("Password"));
    }
  }

  @Test
  void sqlSourceProbeReceivesTheDecryptedPassword() throws Exception {
    // The probe must connect with the real password, not the ENC(...) ciphertext: binding the raw
    // token would make the probe fail to authenticate (or, worse, mask a bad credential). Capture
    // what the probe is handed and assert it is the decrypted secret.
    byte[] key = stretchedKey();
    String enc =
        "ENC("
            + CredentialEncryptor.encrypt(
                SECRET, key, CredentialEncryptor.DATASOURCE_CREDENTIAL_CONTEXT)
            + ")";
    Datasource source = sqlSourceBasic();
    source.handleUnknownProperty("password", enc);

    String[] probedPassword = {null};
    SqlSourceProbe capturingProbe = (jdbcUrl, user, password) -> probedPassword[0] = password;

    try (CredentialResolver resolver = new CredentialResolver(key)) {
      FlowDeploymentPlanner probing = planner(resolver, capturingProbe);

      probing.plan(req("p-sql-probe", graphWithMapping(), source, postgisSinkWithPk()));
    }

    assertEquals(SECRET, probedPassword[0], "probe must receive the decrypted password");
  }

  @Test
  void postgisSinkWithoutPlatformConnectionIsRejected() throws Exception {
    FlowDeploymentPlanner noDbPlanner =
        NifiTestFixtures.planner(
            new CredentialResolver(stretchedKey()),
            SqlSourceProbe.NO_OP,
            null,
            "http://frost:8080/FROST-Server/v1.1");
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                noDbPlanner.plan(
                    req("p-nodb", graphWithMapping(), mqttSource(null), postgisSink())));
    assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
  }

  @Test
  void typedConversionPassesThroughWhenNoSinkSchema() throws Exception {
    // toInt/toFloat are transparent in the adapter — coercion happens at the sink
    // (PutDatabaseRecord
    // against the DB columns). A FROST sink without a data structure is therefore NOT rejected.
    Map<String, Object> graph =
        map(
            """
            { "nodes": [
                { "id": "n-src", "kind": "source", "sourceRef": "%s" },
                { "id": "n-map", "kind": "mapping", "mappingRef": "%s" },
                { "id": "n-sink", "kind": "sink", "sinkRef": "%s" } ],
              "edges": [
                { "id": "e1", "source": "n-src", "target": "n-map" },
                { "id": "e2", "source": "n-map", "target": "n-sink" } ] }
            """
                .formatted(
                    NifiTestFixtures.SRC_REF,
                    NifiTestFixtures.MAP_TOINT,
                    NifiTestFixtures.SINK_REF));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver).plan(req("p-typed", graph, mqttSource(null), postgisSink()));
      // the conversion is rendered as a transparent record-path copy, no schema involved
      assertTrue(plan.snapshotJson().contains("/n"));
    }
  }

  @Test
  void frostSinkWithoutBaseUrlIsRejected() throws Exception {
    // A null FROST base URL must fail fast — otherwise the flow would deploy and silently POST
    // observations to a bogus/empty URL.
    FlowDeploymentPlanner noFrostPlanner =
        NifiTestFixtures.planner(
            new CredentialResolver(stretchedKey()),
            SqlSourceProbe.NO_OP,
            new PlatformSinkConfig("jdbc:postgresql://db:5432/civitas", "nifi", "db-secret"),
            null);
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                noFrostPlanner.plan(
                    req(
                        "p-nofrost",
                        graphWithoutMapping(),
                        mqttSource(null),
                        new FrostSinkSpec("1", SinkPort.THING_TREE, null))));
    assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
  }

  // Note: rejection of a POSTGIS sink without a table name happens at SinkSpec construction
  // (the type rejects the invalid state) — see PipelineDeploymentRequestTest.

  @Test
  void mixedConstAndCopyMappingIsAccepted() throws Exception {
    // A const is rendered as a RecordPath literal, so it shares one UpdateRecord with a copy — the
    // combination is valid, not a "mixed strategy" conflict.
    Map<String, Object> graph =
        map(
            """
            { "nodes": [
                { "id": "n-src", "kind": "source", "sourceRef": "%s" },
                { "id": "n-map", "kind": "mapping", "mappingRef": "%s" },
                { "id": "n-sink", "kind": "sink", "sinkRef": "%s" } ],
              "edges": [
                { "id": "e1", "source": "n-src", "target": "n-map" },
                { "id": "e2", "source": "n-map", "target": "n-sink" } ] }
            """
                .formatted(
                    NifiTestFixtures.SRC_REF,
                    NifiTestFixtures.MAP_MIXED,
                    NifiTestFixtures.SINK_REF));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver).plan(req("p-mixed", graph, mqttSource(null), postgisSink()));
      String snapshot = plan.snapshotJson();
      // both fields are bound: the copy as a record-path, the const as a literal-value — across the
      // two strategy-grouped UpdateRecord processors
      assertTrue(snapshot.contains("/station_id"));
      assertTrue(snapshot.contains("celsius"));
    }
  }

  @Test
  void unbuildableGraphTopologyIsRejectedAsTemplateError() throws Exception {
    // The graph is the authoritative data-flow description: a second sink node wired into the
    // flow is rejected at plan time (FlowPath), surfaced as a template error with the
    // node-anchored message the editor mirrors.
    Map<String, Object> graph =
        map(
            """
            { "nodes": [
                { "id": "n-src", "kind": "source", "sourceRef": "%s" },
                { "id": "n-geo", "kind": "sink", "sinkRef": "%s" },
                { "id": "n-map", "kind": "mapping", "mappingRef": "%s" },
                { "id": "n-frost", "kind": "sink", "sinkRef": "%s" } ],
              "edges": [
                { "id": "e1", "source": "n-src", "target": "n-map" },
                { "id": "e2", "source": "n-map", "target": "n-frost" },
                { "id": "e3", "source": "n-frost", "target": "n-geo" } ] }
            """
                .formatted(
                    NifiTestFixtures.SRC_REF,
                    NifiTestFixtures.SINK_REF,
                    NifiTestFixtures.MAP_CRON,
                    NifiTestFixtures.SINK_REF));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () -> planner(resolver).plan(req("p-real", graph, mqttSource(null), postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
      assertTrue(
          ex.getMessage().contains("pipeline graph has 2 datasink nodes; exactly one is"),
          ex.getMessage());
    }
  }

  @Test
  void cronSchedulesSqlSourceAndKeepsSecretOut() throws Exception {
    // a cron node drives the SQL source's NiFi schedule; the SQL config binds onto the query
    // processor; the DB password is pushed separately, never in the snapshot
    byte[] key = stretchedKey();
    String enc =
        "ENC("
            + CredentialEncryptor.encrypt(
                SECRET, key, CredentialEncryptor.DATASOURCE_CREDENTIAL_CONTEXT)
            + ")";
    try (CredentialResolver resolver = new CredentialResolver(key)) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(
                  req(
                      "p-sql-cron",
                      graphWithCron("0 0 6 * * ?"),
                      sqlSource(enc),
                      postgisSinkWithPk()));

      String snapshot = plan.snapshotJson();
      assertTrue(snapshot.contains("\"Table Name\":\"events\""), "table bound onto the query");
      // pin the schedule to the SQL source processor (not just "appears somewhere in the snapshot")
      var sourceProc = processorOfType(snapshot, "QueryDatabaseTableRecord");
      assertEquals(
          "CRON_DRIVEN",
          sourceProc.path("schedulingStrategy").asText(),
          "source is cron-scheduled");
      assertEquals(
          "0 0 6 * * ?",
          sourceProc.path("schedulingPeriod").asText(),
          "cron expression bound to the source processor schedule");
      // jdbc URL derived from the dsn (userinfo stripped)
      assertTrue(snapshot.contains("jdbc:postgresql://srcdb:5432/in"), "dsn → jdbc url");

      // SECURITY INVARIANT: the plaintext secret never appears in the snapshot, but is pushed
      assertFalse(snapshot.contains(SECRET));
      assertEquals(
          SECRET, plan.sensitivePropsByComponent().get("SourceConnectionPool").get("Password"));
    }
  }

  @Test
  void sevenFieldYearQualifiedCronIsRejected() throws Exception {
    // NiFi 2.x replaced Quartz with Spring's cron parser, which dropped the optional 7th (year)
    // field. A year-qualified expression must fail the plan here rather than be accepted and then
    // rejected inside NiFi at deploy as an opaque saga failure.
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(
                          req(
                              "p-cron7",
                              graphWithCron("0 0 6 * * ? 2026"),
                              sqlSource(null),
                              postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void sqlSourceToPostgisWithoutPrimaryKeyIsRejected() throws Exception {
    // any SQL source re-reads the whole table on a recurring schedule (even with no explicit cron,
    // via the fragment's 5-min default); without a target PK the PostGIS write would
    // INSERT-duplicate
    // every run — fail the plan. Both the no-cron and the cron graph must be rejected.
    for (Map<String, Object> graph : List.of(graphWithMapping(), graphWithCron("0 0 6 * * ?"))) {
      try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
        FatalAdapterException ex =
            assertThrows(
                FatalAdapterException.class,
                () ->
                    planner(resolver)
                        .plan(req("p-sql-nopk", graph, sqlSource(null), postgisSink())));
        assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
      }
    }
  }

  @Test
  void invalidCronExpressionIsRejected() throws Exception {
    // a 5-field (non-NiFi/Quartz) expression must fail the plan, not reach the remote NiFi
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(
                          req(
                              "p-bad-cron",
                              graphWithCron("0 0 * * *"),
                              sqlSource(null),
                              postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void cronOnMqttSourceIsRejected() throws Exception {
    // ConsumeMQTT is push-based — a cron schedule there is rejected rather than misleadingly
    // applied
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(
                          req(
                              "p-mqtt-cron",
                              graphWithCron("0 0 6 * * ?"),
                              mqttSource(null),
                              postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void unwiredMappingsAlongsideAValidPathAreRejected() throws Exception {
    // chained mappings on the path are supported (NifiFlowBuilderTest pins the chained ids); a
    // mapping
    // that exists on the canvas but is not wired into the path would silently not be applied —
    // the derivation rejects it with the unwired-node message
    Map<String, Object> graph =
        map(
            """
            { "nodes": [
                { "id": "n-src", "kind": "source", "sourceRef": "%1$s" },
                { "id": "n-sink", "kind": "sink", "sinkRef": "%2$s" },
                { "id": "n-map1", "kind": "mapping", "mappingRef": "%3$s" },
                { "id": "n-map2", "kind": "mapping", "mappingRef": "%3$s" } ],
              "edges": [ { "id": "e1", "source": "n-src", "target": "n-sink" } ] }
            """
                .formatted(
                    NifiTestFixtures.SRC_REF,
                    NifiTestFixtures.SINK_REF,
                    NifiTestFixtures.MAP_CRON));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () -> planner(resolver).plan(req("p-2map", graph, mqttSource(null), postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
      assertTrue(
          ex.getMessage().contains("not wired into the flow"),
          "the error names the unwired-mapping condition");
    }
  }

  @Test
  void multipleMqttTopicsAreRejected() throws Exception {
    // one ConsumeMQTT subscribes to a single topic filter; a list of distinct topics must fail
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("topics", List.of("a/+", "b/+"));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req("p-2topic", graphWithMapping(), source, postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void mqttTlsEnabledBuildsSslContextServiceAndNormalizesMqtts() throws Exception {
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("tls", Map.of("enabled", true));
    source.handleUnknownProperty("urls", List.of("MQTTS://Broker.Example:8883"));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(req("p-tls", graphWithMapping(), source, postgisSink()))
              .snapshotJson();
      JsonNode flow = mapper.readTree(snapshot).path("flowContents");
      JsonNode mqtt = processorOfType(snapshot, "ConsumeMQTT");
      assertEquals(
          "ssl://Broker.Example:8883", mqtt.path("properties").path("Broker URI").asText());
      String sslContextId = mqtt.path("properties").path("SSL Context Service").asText();
      long matchingServices =
          StreamSupport.stream(flow.path("controllerServices").spliterator(), false)
              .filter(service ->
                  "org.apache.nifi.ssl.StandardSSLContextService"
                      .equals(service.path("type").asText()))
              .peek(service -> assertEquals(sslContextId, service.path("identifier").asText()))
              .count();
      assertEquals(1, matchingServices);
    }
  }

  @Test
  void mqttTlsBindsTheConfiguredTruststoreInsteadOfTheNodeOne() throws Exception {
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("tls", Map.of("enabled", true));
    source.handleUnknownProperty("urls", List.of("ssl://broker.example:8883"));
    MqttTruststoreConfig dedicated =
        new MqttTruststoreConfig(
            "/opt/mqtt-tls/truststore.p12",
            "PKCS12",
            "",
            "MQTT_TRUSTSTORE_PASSWORD",
            "MQTT Broker CAs");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          NifiTestFixtures.planner(resolver, dedicated)
              .plan(req("p-tls-dedicated", graphWithMapping(), source, postgisSink()))
              .snapshotJson();
      JsonNode root = mapper.readTree(snapshot);
      JsonNode sslContext =
          StreamSupport.stream(
                  root.path("flowContents").path("controllerServices").spliterator(), false)
              .filter(service ->
                  "org.apache.nifi.ssl.StandardSSLContextService"
                      .equals(service.path("type").asText()))
              .findFirst()
              .orElseThrow();
      assertEquals(
          "/opt/mqtt-tls/truststore.p12",
          sslContext.path("properties").path("Truststore Filename").asText());
      assertEquals(
          "#{MQTT_TRUSTSTORE_PASSWORD}",
          sslContext.path("properties").path("Truststore Password").asText());
      assertEquals(
          "MQTT Broker CAs", root.path("flowContents").path("parameterContextName").asText());
      assertEquals(
          "MQTT_TRUSTSTORE_PASSWORD",
          root.path("parameterContexts")
              .path("MQTT Broker CAs")
              .path("parameters")
              .path(0)
              .path("name")
              .asText());
    }
  }

  @Test
  void mqttTlsWithoutAConfiguredTruststoreIsRejected() throws Exception {
    // Deploying a TLS source with no trust anchor would either leave the service invalid or fall
    // back to a plaintext connection; neither may pass silently.
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("tls", Map.of("enabled", true));
    source.handleUnknownProperty("urls", List.of("ssl://broker.example:8883"));
    MqttTruststoreConfig unset = new MqttTruststoreConfig("", "PKCS12", "", "", "");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  NifiTestFixtures.planner(resolver, unset)
                      .plan(req("p-tls-no-store", graphWithMapping(), source, postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
      assertTrue(ex.getInternalMessage().contains("nifi.mqtt.truststore.path"));
    }
  }

  @Test
  void mqttPlaintextSchemeIsNormalizedToTcp() throws Exception {
    // brokers advertise mqtt://, but NiFi's ConsumeMQTT (Paho) only accepts tcp://; no SSL Context
    // Service is built for a plaintext source
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("urls", List.of("MQTT://Broker.Example:1883?q=1"));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(req("p-mqtt-plain", graphWithMapping(), source, postgisSink()))
              .snapshotJson();
      JsonNode mqtt = processorOfType(snapshot, "ConsumeMQTT");
      assertEquals(
          "tcp://Broker.Example:1883?q=1", mqtt.path("properties").path("Broker URI").asText());
      assertTrue(mqtt.path("properties").path("SSL Context Service").isNull());
    }
  }

  // A planner that handed the stage a constant would give every pipeline of one graph the same id.
  @Test
  void mqttClientIdDependsOnThePipelineId() throws Exception {
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      assertNotEquals(
          consumeMqttClientId(resolver, "p-one"), consumeMqttClientId(resolver, "p-two"));
    }
  }

  // A planner key that varied per deploy would open a new broker session on every redeploy.
  @Test
  void mqttClientIdIsTheSameOnEveryDeploy() throws Exception {
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      assertEquals(consumeMqttClientId(resolver, "p-one"), consumeMqttClientId(resolver, "p-one"));
    }
  }

  private String consumeMqttClientId(CredentialResolver resolver, String pipelineId)
      throws Exception {
    String snapshot =
        planner(resolver)
            .plan(req(pipelineId, graphWithMapping(), mqttSource(null), postgisSink()))
            .snapshotJson();
    return processorOfType(snapshot, "ConsumeMQTT").path("properties").path("Client ID").asText();
  }

  @Test
  void connectTimeoutAndKeepaliveAreBoundAsSeconds() throws Exception {
    // portal sends durations like "5s"/"30s"; NiFi's Connection Timeout / Keep Alive want plain
    // integer seconds, so they must be normalized and actually set (not silently ignored)
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("connect_timeout", "5s");
    source.handleUnknownProperty("keepalive", "30s");
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(req("p-to", graphWithMapping(), source, postgisSink()))
              .snapshotJson();
      assertTrue(snapshot.contains("\"Connection Timeout\":\"5\""));
      assertTrue(snapshot.contains("\"Keep Alive\":\"30\""));
    }
  }

  @Test
  void mqttProtocolVersionIsBoundToTheNifiSpecificationValue() throws Exception {
    for (Map.Entry<String, String> version : Map.of("3", "0", "5", "5").entrySet()) {
      Datasource source = mqttSource(null);
      source.handleUnknownProperty("protocol_version", version.getKey());
      try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
        String snapshot =
            planner(resolver)
                .plan(req("p-mqtt-v" + version.getKey(), graphWithMapping(), source, postgisSink()))
                .snapshotJson();
        JsonNode mqtt = processorOfType(snapshot, "ConsumeMQTT");
        assertEquals(
            version.getValue(),
            mqtt.path("properties").path("MQTT Specification Version").asText());
      }
    }
  }

  @Test
  void legacyMqttSourceWithoutProtocolVersionUsesV3Auto() throws Exception {
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(req("p-mqtt-legacy", graphWithMapping(), mqttSource(null), postgisSink()))
              .snapshotJson();
      JsonNode mqtt = processorOfType(snapshot, "ConsumeMQTT");
      assertEquals("0", mqtt.path("properties").path("MQTT Specification Version").asText());
    }
  }

  @Test
  void unsupportedMqttProtocolVersionIsRejected() throws Exception {
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("protocol_version", "4");
    assertPlanRejected(source, "p-mqtt-version-invalid");
  }

  @Test
  void blankTopicElementIsRejected() throws Exception {
    // after trimming, a blank-only topic list is empty → treated as missing, not a blank filter
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("topics", List.of("  "));
    assertPlanRejected(source, "p-blanktopic");
  }

  @Test
  void invalidConnectTimeoutIsRejected() throws Exception {
    // a non-blank but non-parseable duration must fail loudly, not silently fall back to NiFi's
    // default
    Datasource source = mqttSource(null);
    source.handleUnknownProperty("connect_timeout", "soon");
    assertPlanRejected(source, "p-badto");
  }

  @Test
  void validMqttSchemeCombinationsAreAccepted() throws Exception {
    for (String url : List.of("tcp://broker:1883", "ws://broker:8080/mqtt", "mqtt://broker:1883")) {
      Datasource source = mqttSource(null);
      source.handleUnknownProperty("urls", List.of(url));
      try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
        planner(resolver)
            .plan(req("p-plain-" + url.substring(0, 2), graphWithMapping(), source, postgisSink()));
      }
    }
    for (String url : List.of("ssl://broker:8883", "mqtts://broker:8883", "wss://broker/mqtt")) {
      Datasource source = mqttSource(null);
      source.handleUnknownProperty("tls", Map.of("enabled", true));
      source.handleUnknownProperty("urls", List.of(url));
      try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
        planner(resolver)
            .plan(req("p-tls-" + url.substring(0, 2), graphWithMapping(), source, postgisSink()));
      }
    }
  }

  @Test
  void invalidMqttSchemeCombinationsAreRejected() throws Exception {
    for (Map.Entry<String, Boolean> combination :
        Map.of(
                "tcp://broker:1883", true,
                "ws://broker/mqtt", true,
                "mqtt://broker:1883", true,
                "ssl://broker:8883", false,
                "mqtts://broker:8883", false,
                "wss://broker/mqtt", false,
                "https://broker/mqtt", true)
            .entrySet()) {
      Datasource source = mqttSource(null);
      source.handleUnknownProperty("tls", Map.of("enabled", combination.getValue()));
      source.handleUnknownProperty("urls", List.of(combination.getKey()));
      assertPlanRejected(source, "p-invalid-scheme");
    }
  }

  @Test
  void everyMqttBrokerInAListIsValidated() throws Exception {
    Datasource secure = mqttSource(null);
    secure.handleUnknownProperty("tls", Map.of("enabled", true));
    secure.handleUnknownProperty("urls", List.of("ssl://one:8883", "mqtts://two:8883"));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(req("p-secure-list", graphWithMapping(), secure, postgisSink()))
              .snapshotJson();
      assertEquals(
          "ssl://one:8883,ssl://two:8883",
          processorOfType(snapshot, "ConsumeMQTT").path("properties").path("Broker URI").asText());
    }

    Datasource plain = mqttSource(null);
    plain.handleUnknownProperty("urls", List.of("tcp://one:1883", "mqtt://two:1883"));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(req("p-plain-list", graphWithMapping(), plain, postgisSink()))
              .snapshotJson();
      assertEquals(
          "tcp://one:1883,tcp://two:1883",
          processorOfType(snapshot, "ConsumeMQTT").path("properties").path("Broker URI").asText());
    }

    Datasource mixed = mqttSource(null);
    mixed.handleUnknownProperty("urls", List.of("tcp://one:1883", "ssl://two:8883"));
    assertPlanRejected(mixed, "p-mixed-schemes");
  }

  @Test
  void mqttBrokerListMixingTransportsIsRejected() throws Exception {
    // ConsumeMQTT's customValidate compares every URI's scheme to the first, so a websocket entry
    // alongside a TCP one deploys an INVALID processor that never runs
    Datasource secure = mqttSource(null);
    secure.handleUnknownProperty("tls", Map.of("enabled", true));
    secure.handleUnknownProperty("urls", List.of("ssl://one:8883", "wss://two:8884/mqtt"));
    assertPlanRejected(secure, "p-tls-mixed-transport");

    // the mqtt/mqtts aliases normalize onto tcp/ssl, so the check must run after normalization
    Datasource aliased = mqttSource(null);
    aliased.handleUnknownProperty("urls", List.of("mqtt://one:1883", "ws://two:8080/mqtt"));
    assertPlanRejected(aliased, "p-plain-mixed-transport");
  }

  @Test
  void mqttTcpTransportRejectsAPath() throws Exception {
    // Paho's TCP/SSL network modules require an empty URI path; NiFi does not validate it, so such
    // a broker deploys clean and silently never ingests
    Datasource secure = mqttSource(null);
    secure.handleUnknownProperty("tls", Map.of("enabled", true));
    secure.handleUnknownProperty("urls", List.of("ssl://broker:8883/mqtt"));
    assertPlanRejected(secure, "p-tls-path");

    Datasource plain = mqttSource(null);
    plain.handleUnknownProperty("urls", List.of("mqtt://broker:1883/mqtt"));
    assertPlanRejected(plain, "p-plain-path");
  }

  @Test
  void mappingNodeWithoutConfigIsRejected() throws Exception {
    // a wired mapping node with no mappingRef is a corrupted payload — it must not deploy
    // untransformed
    Map<String, Object> graph =
        map(
            """
            { "nodes": [
                { "id": "n-src", "kind": "source", "sourceRef": "%s" },
                { "id": "n-map", "kind": "mapping" },
                { "id": "n-frost", "kind": "sink", "sinkRef": "%s" } ],
              "edges": [
                { "id": "e1", "source": "n-src", "target": "n-map" },
                { "id": "e2", "source": "n-map", "target": "n-frost" } ] }
            """
                .formatted(NifiTestFixtures.SRC_REF, NifiTestFixtures.SINK_REF));
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () -> planner(resolver).plan(req("p-nocfg", graph, mqttSource(null), postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  private void assertPlanRejected(Datasource source, String pipelineId) throws Exception {
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(req(pipelineId, graphWithMapping(), source, postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void geoPointMappingOnPostgisSinkCompilesToWkt() throws Exception {
    // Positive path: geometryEncoding(POSTGIS)=WKT propagates through plan(); the deployed snapshot
    // carries the WKT concat that the geometry column parses on insert.
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      String snapshot =
          planner(resolver)
              .plan(req("p-pg-geo", graphWithGeoPoint(), mqttSource(null), postgisSink()))
              .snapshotJson();
      assertTrue(snapshot.contains("concat('POINT(', /lon, ' ', /lat, ')')"));
    }
  }

  @Test
  void unsupportedSourceSinkCombinationIsRejected() throws Exception {
    Datasource source = new Datasource();
    source.setId("x");
    source.setType("kafka"); // no curated template

    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () -> planner(resolver).plan(req("p1", graphWithMapping(), source, postgisSink())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  @Test
  void corruptGraphIsRejectedAsFatalTemplateError() throws Exception {
    // The graph-integrity failure (here an edge to an unknown node) surfaces from parse() as an
    // IllegalStateException; the planner must re-wrap it into a typed FatalAdapterException rather
    // than let an unchecked exception escape the saga.
    Map<String, Object> ghostEdgeGraph =
        map(
            """
            { "nodes": [ { "id": "n-start", "kind": "start" } ],
              "edges": [ { "id": "e1", "source": "n-start", "target": "n-missing" } ] }
            """);
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner(resolver)
                      .plan(
                          req("p-corrupt", ghostEdgeGraph, sqlSourceBasic(), postgisSinkWithPk())));
      assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    }
  }

  // ─── NGSI-LD ────────────────────────────────────────────────────────────────

  @Test
  void mappedMqttIntoNgsiLdPlansTheEntityProcessor() throws Exception {
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      DeploymentPlan plan =
          planner(resolver)
              .plan(req("p-ngsi-ld", graphWithMapping(), mqttSource(null), ngsiLdSink()));

      JsonNode put = processorOfType(plan.snapshotJson(), ".PutNgsiLdEntity");
      assertEquals(
          "http://civitas-scorpio:9090", put.path("properties").path("Broker URL").asText());
      assertEquals(
          NifiTestFixtures.NGSI_DATASET, put.path("properties").path("Dataset ID").asText());
      assertTrue(put.path("properties").path("NGSI-LD Tenant").isMissingNode());
      assertEquals(
          "http://portal-backend:8080/v1/contexts/"
              + NifiTestFixtures.NGSI_DATASET
              + "/"
              + NifiTestFixtures.NGSI_ELEMENT
              + ":WeatherObserved",
          put.path("properties").path("Context URL").asText());
      assertEquals(
          "{\"temperature\":\"Property\",\"location\":\"GeoProperty\"}",
          put.path("properties").path("Attribute Types").asText());
      assertEquals("id", put.path("properties").path("Entity Id Field").asText());
      // The entity gets the mapped fields only, so an unmapped source field is no attribute the
      // processor rejects (H-12, AC-6).
      assertEquals(BASIC_PROJECTION, projectionFeeding(plan.snapshotJson(), ".SplitJson"));
    }
  }

  @Test
  void withNgsiLdSwitchedOffOnlyNgsiLdPipelinesFail() throws Exception {
    NgsiLdPlatformConfig off = new NgsiLdPlatformConfig(null, null);
    try (CredentialResolver resolver = new CredentialResolver(stretchedKey())) {
      FlowDeploymentPlanner planner = planner(resolver, off);

      FatalAdapterException ex =
          assertThrows(
              FatalAdapterException.class,
              () ->
                  planner.plan(
                      req("p-ngsi-off", graphWithMapping(), mqttSource(null), ngsiLdSink())));
      assertTrue(ex.getMessage().contains("nifi.ngsild.broker.url"), ex.getMessage());
      // Other pipelines deploy as before.
      planner.plan(req("p-postgis", graphWithMapping(), mqttSource(null), postgisSink()));
    }
  }
}
