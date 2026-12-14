package de.civitascore.portal.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.civitascore.portal.util.TestContainerImages;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.groups.Tuple;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Standalone instead of a Spring context, because Spring Boot would migrate straight to the newest
 * version before the rows of several sinks per type exist.
 */
class MergeDataSinksMigrationIntegrationTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String DATASINK = "urn:core:platform:civitas:datasink:common:";
  private static final String ELEMENT = "urn:core:platform:civitas:element:common:";
  private static final String WEATHER = ELEMENT + "70000000-0000-4000-8000-000000000001:1.0.0";
  private static final String PARKING = ELEMENT + "70000000-0000-4000-8000-000000000002:1.0.0";

  private static final String DATASET_A = "50000000-0000-4000-8000-000000000001";
  private static final String DATASET_B = "60000000-0000-4000-8000-000000000001";
  private static final String POSTGIS_SINK = "51000000-0000-4000-8000-000000000001";
  private static final String MERGED_POSTGIS_SINK = "51000000-0000-4000-8000-000000000002";
  private static final String PENDING_POSTGIS_SINK = "51000000-0000-4000-8000-000000000003";
  private static final String FROST_SINK = "51000000-0000-4000-8000-000000000004";
  private static final String NGSI_LD_SINK = "51000000-0000-4000-8000-000000000006";
  private static final String ROADS_SINK = "61000000-0000-4000-8000-000000000001";
  private static final String DATASET_C = "90000000-0000-4000-8000-000000000001";
  private static final String WAITING_FROST_SINK = "91000000-0000-4000-8000-000000000001";
  private static final String ACTIVE_FROST_SINK = "91000000-0000-4000-8000-000000000002";
  private static final String LOST_POSTGIS_SINK = "91000000-0000-4000-8000-000000000003";
  private static final String LOST_PIPELINE_VERSION = "b5000000-0000-4000-8000-000000000001";
  private static final String FOREIGN_PIPELINE_VERSION = "b6000000-0000-4000-8000-000000000001";
  private static final String POSTGIS_STORAGE = DATASINK + POSTGIS_SINK;
  private static final String FROST_STORAGE = DATASINK + FROST_SINK;
  private static final String NGSI_LD_STORAGE = DATASINK + NGSI_LD_SINK;

  private static final String WEATHER_PIPELINE = "52000000-0000-4000-8000-000000000001";
  private static final String PARKING_PIPELINE = "52000000-0000-4000-8000-000000000002";
  private static final String WEATHER_PIPELINE_VERSION = "b3000000-0000-4000-8000-000000000001";
  private static final String PARKING_PIPELINE_VERSION = "b3000000-0000-4000-8000-000000000002";
  private static final String MANIFEST_VERSION = "b4000000-0000-4000-8000-000000000001";
  private static final String POSTGIS_ARTIFACT = "a2000000-0000-4000-8000-000000000001";
  private static final String FROST_ARTIFACT = "a2000000-0000-4000-8000-000000000004";
  private static final String NGSI_LD_ARTIFACT = "a2000000-0000-4000-8000-000000000006";

  private static PostgreSQLContainer postgres;
  private static DriverManagerDataSource dataSource;
  private static JdbcClient jdbc;

  @BeforeAll
  static void migrateSeveralSinksPerType() {
    postgres = new PostgreSQLContainer(TestContainerImages.POSTGRES);
    postgres.start();
    dataSource =
        new DriverManagerDataSource(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    jdbc = JdbcClient.create(dataSource);

    portalFlyway().target(MigrationVersion.fromVersion("1.2.43")).load().migrate();
    Flyway.configure()
        .dataSource(dataSource)
        .schemas("model_forge")
        .table("model_forge_schema_history")
        .locations("classpath:db/model-forge/migration")
        .load()
        .migrate();
    try (Connection connection = dataSource.getConnection()) {
      ScriptUtils.executeSqlScript(
          connection, new ClassPathResource("migration/data-sinks-per-type.sql"));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }

    portalFlyway().target(MigrationVersion.fromVersion("1.2.47")).load().migrate();
  }

  @AfterAll
  static void stopPostgres() {
    postgres.stop();
  }

  @Test
  void migrate_keepsTheOldestActiveSinkPerDatasetAndType() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT dataset_id::text AS dataset, data_sink_type AS type, id::text AS id,
                           provisioned
                    FROM data_sinks ORDER BY dataset_id, data_sink_type
                    """)
                .query()
                .listOfRows())
        .extracting(row -> tuple(row.get("dataset"), row.get("type"), row.get("id")))
        .containsExactly(
            tuple(DATASET_A, "FROST", FROST_SINK),
            tuple(DATASET_A, "NGSI_LD", NGSI_LD_SINK),
            tuple(DATASET_A, "POSTGIS", POSTGIS_SINK),
            tuple(DATASET_B, "POSTGIS", ROADS_SINK),
            tuple(DATASET_C, "FROST", ACTIVE_FROST_SINK),
            tuple(DATASET_C, "POSTGIS", LOST_POSTGIS_SINK),
            tuple(
                "a0000000-0000-4000-8000-000000000001",
                "NGSI_LD",
                "ab000000-0000-4000-8000-000000000001"));
  }

  @Test
  void migrate_namesEachStorageByItsType() {
    assertThat(
            jdbc.sql("SELECT DISTINCT data_sink_type AS type, name FROM data_sinks")
                .query()
                .listOfRows())
        .extracting(row -> tuple(row.get("type"), row.get("name")))
        .containsExactlyInAnyOrder(
            tuple("POSTGIS", "Geodaten-Speicher"),
            tuple("FROST", "Sensordaten-Speicher"),
            tuple("NGSI_LD", "NGSI-LD-Speicher"));
  }

  @Test
  void migrate_marksTheStorageProvisionedWhenAMergedSinkWas() {
    assertThat(provisioned(FROST_SINK)).isTrue();
    assertThat(provisioned(NGSI_LD_SINK)).isTrue();
  }

  @Test
  void migrate_turnsEveryPostgisSinkIntoATableOfTheStorage() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT name, state, provisioned, data_sink_id::text AS sink
                    FROM data_sink_tables WHERE dataset_id = :dataset::uuid ORDER BY name
                    """)
                .param("dataset", DATASET_A)
                .query()
                .listOfRows())
        .extracting(row ->
            tuple(row.get("name"), row.get("state"), row.get("provisioned"), row.get("sink")))
        .containsExactly(
            tuple("t0", "PENDING_UNPROVISION", true, POSTGIS_SINK),
            tuple("t1", "ACTIVE", true, POSTGIS_SINK),
            tuple("t2", "ACTIVE", false, POSTGIS_SINK));
  }

  @Test
  void migrate_movesEachLayerToTheTableOfItsSink() {
    assertThat(tableOfLayer("53000000-0000-4000-8000-000000000001")).isEqualTo("t1");
    assertThat(tableOfLayer("53000000-0000-4000-8000-000000000002")).isEqualTo("t2");
  }

  @Test
  void migrate_listsTheActiveTablesSortedInThePostgisDefinition() {
    JsonNode definition = definitionOf(POSTGIS_STORAGE);

    assertThat(definition.get("connectionType").asString()).isEqualTo("postgis");
    assertThat(definition.get("$schema").asString())
        .isEqualTo("https://civitasconnect.digital/core/datasink/v1");
    assertThat(definition.get("tables"))
        .extracting(table ->
            tuple(
                table.get("id").asString(),
                table.get("name").asString(),
                table.get("element").asString()))
        .containsExactly(
            tuple(tableIdOf("t1"), "t1", WEATHER), tuple(tableIdOf("t2"), "t2", PARKING));
    assertThat(definition.propertyNames()).containsOnly("$schema", "connectionType", "tables");
  }

  @Test
  void migrate_recordsOneElementEdgePerTableNamedByTheTable() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT f.reference_name, f.target_urn, f.target_version_id::text AS version
                    FROM model_forge.artifact_reference f
                      JOIN model_forge.artifact_version v ON v.id = f.from_version_id
                    WHERE v.artifact_id = :artifact::uuid AND f.reference_type = 'datasink-element'
                    ORDER BY f.sort_order
                    """)
                .param("artifact", POSTGIS_ARTIFACT)
                .query()
                .listOfRows())
        .extracting(
            row -> tuple(row.get("reference_name"), row.get("target_urn"), row.get("version")))
        .containsExactly(
            tuple("t1", WEATHER, "b1000000-0000-4000-8000-000000000001"),
            tuple("t2", PARKING, "b1000000-0000-4000-8000-000000000002"));
  }

  @Test
  void migrate_keepsOnlyTheTypeInTheFrostDefinition() {
    assertThat(definitionOf(FROST_STORAGE).toString()).isEqualTo("{\"connectionType\":\"frost\"}");
  }

  @Test
  void migrate_turnsTheEntityTypeOfEachNgsiLdSinkIntoAnEntityTypeOfTheStorage() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT entity_type, provisioned, data_sink_id::text AS sink
                    FROM data_sink_entity_types WHERE dataset_id = :dataset::uuid
                    ORDER BY entity_type
                    """)
                .param("dataset", DATASET_A)
                .query()
                .listOfRows())
        .extracting(row -> tuple(row.get("entity_type"), row.get("provisioned"), row.get("sink")))
        .containsExactly(
            tuple("ParkingSpot", false, NGSI_LD_SINK),
            tuple("WeatherObserved", true, NGSI_LD_SINK));
  }

  @Test
  void migrate_listsTheEntityTypesSortedInTheNgsiLdDefinition() {
    JsonNode definition = definitionOf(NGSI_LD_STORAGE);

    assertThat(definition.get("connectionType").asString()).isEqualTo("ngsi_ld");
    assertThat(definition.get("entityTypes"))
        .extracting(
            type -> tuple(type.get("entityType").asString(), type.get("element").asString()))
        .containsExactly(tuple("ParkingSpot", PARKING), tuple("WeatherObserved", WEATHER));
    assertThat(definition.propertyNames()).containsOnly("connectionType", "entityTypes");
  }

  @Test
  void migrate_recordsOneElementEdgePerEntityTypeNamedByTheEntityType() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT f.reference_name, f.target_urn, f.target_version_id::text AS version
                    FROM model_forge.artifact_reference f
                      JOIN model_forge.artifact_version v ON v.id = f.from_version_id
                    WHERE v.artifact_id = :artifact::uuid AND f.reference_type = 'datasink-element'
                    ORDER BY f.sort_order
                    """)
                .param("artifact", NGSI_LD_ARTIFACT)
                .query()
                .listOfRows())
        .extracting(
            row -> tuple(row.get("reference_name"), row.get("target_urn"), row.get("version")))
        .containsExactly(
            tuple("ParkingSpot", PARKING, "b1000000-0000-4000-8000-000000000002"),
            tuple("WeatherObserved", WEATHER, "b1000000-0000-4000-8000-000000000001"));
  }

  @Test
  void migrate_mergesAWaitingFrostSinkIntoTheActiveOneAndRemovesFrostLayers() {
    assertThat(provisioned(ACTIVE_FROST_SINK)).isTrue();
    assertThat(
            jdbc.sql("SELECT count(*) FROM data_sinks WHERE id = :id::uuid")
                .param("id", WAITING_FROST_SINK)
                .query(Long.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql("SELECT count(*) FROM layer_alternative_styles WHERE layer_id = :id::uuid")
                .param("id", "93000000-0000-4000-8000-000000000001")
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void migrate_givesAPostgisSinkWithoutReadableConfigurationNoTableAndNoSelection() {
    assertThat(
            jdbc.sql("SELECT count(*) FROM data_sink_tables WHERE dataset_id = :dataset::uuid")
                .param("dataset", DATASET_C)
                .query(Long.class)
                .single())
        .isZero();
    assertThat(
            jdbc.sql("SELECT count(*) FROM layers WHERE dataset_id = :dataset::uuid")
                .param("dataset", DATASET_C)
                .query(Long.class)
                .single())
        .isZero();
    assertThat(node(LOST_PIPELINE_VERSION, "toLost"))
        .isEqualTo(
            Map.of(
                "sinkRef",
                "urn:core:platform:civitas:datasink:common:" + LOST_POSTGIS_SINK + ":latest"));
  }

  @Test
  void migrate_mergesNgsiLdSinksThatAllWaitForRemovalIntoAWaitingStorageWithoutEntityTypes() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT state, provisioned FROM data_sinks
                    WHERE dataset_id = 'a0000000-0000-4000-8000-000000000001'::uuid
                    """)
                .query()
                .listOfRows())
        .extracting(row -> tuple(row.get("state"), row.get("provisioned")))
        .containsExactly(tuple("PENDING_UNPROVISION", true));
    assertThat(
            jdbc.sql(
                    """
                    SELECT count(*) FROM data_sink_entity_types
                    WHERE dataset_id = 'a0000000-0000-4000-8000-000000000001'::uuid
                    """)
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void migrate_pointsANodeOfARemovedSinkAtTheStorageAndDeletesTheDefinitionItKept() {
    assertThat(node(WEATHER_PIPELINE_VERSION, "toT0"))
        .isEqualTo(Map.of("sinkRef", POSTGIS_STORAGE + ":latest", "tableId", tableIdOf("t0")));
    assertThat(
            jdbc.sql("SELECT count(*) FROM model_forge.artifact WHERE logical_urn = :urn")
                .param(
                    "urn",
                    "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000003")
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void migrate_pointsEachSinkNodeAtItsStorageWithWhatItsSinkHeld() {
    assertThat(node(WEATHER_PIPELINE_VERSION, "toT1"))
        .isEqualTo(Map.of("sinkRef", POSTGIS_STORAGE + ":latest", "tableId", tableIdOf("t1")));
    assertThat(node(WEATHER_PIPELINE_VERSION, "toT2"))
        .isEqualTo(Map.of("sinkRef", POSTGIS_STORAGE + ":latest", "tableId", tableIdOf("t2")));
    assertThat(node(PARKING_PIPELINE_VERSION, "toT2"))
        .isEqualTo(Map.of("sinkRef", POSTGIS_STORAGE + ":latest", "tableId", tableIdOf("t2")));
    assertThat(node(PARKING_PIPELINE_VERSION, "toThings"))
        .isEqualTo(Map.of("sinkRef", FROST_STORAGE + ":latest", "port", "Things"));
    assertThat(node(WEATHER_PIPELINE_VERSION, "toObs"))
        .isEqualTo(
            Map.of(
                "sinkRef", FROST_STORAGE + ":latest", "port", "Observations", "element", WEATHER));
    assertThat(node(WEATHER_PIPELINE_VERSION, "toWeather"))
        .isEqualTo(
            Map.of(
                "sinkRef",
                NGSI_LD_STORAGE + ":latest",
                "entityTypeId",
                entityTypeIdOf("WeatherObserved")));
    assertThat(node(PARKING_PIPELINE_VERSION, "toParking"))
        .isEqualTo(
            Map.of(
                "sinkRef",
                NGSI_LD_STORAGE + ":latest",
                "entityTypeId",
                entityTypeIdOf("ParkingSpot")));
  }

  @Test
  void migrate_derivesTheSinkNodeEdgesAgainAndKeepsTheOthers() {
    assertThat(edgesOf(WEATHER_PIPELINE_VERSION))
        .containsExactly(
            tuple(
                "pipeline-node",
                "source",
                "urn:core:platform:civitas:datasource:common:"
                    + "80000000-0000-4000-8000-000000000001:latest",
                null),
            tuple("pipeline-node", "sink", POSTGIS_STORAGE + ":latest", POSTGIS_ARTIFACT),
            tuple("pipeline-node", "sink", POSTGIS_STORAGE + ":latest", POSTGIS_ARTIFACT),
            tuple("pipeline-node", "sink", POSTGIS_STORAGE + ":latest", POSTGIS_ARTIFACT),
            tuple("pipeline-node", "sink", FROST_STORAGE + ":latest", FROST_ARTIFACT),
            tuple("sink-node-element", "toObs", WEATHER, "a1000000-0000-4000-8000-000000000001"),
            tuple("pipeline-node", "sink", NGSI_LD_STORAGE + ":latest", NGSI_LD_ARTIFACT));
    assertThat(edgesOf(PARKING_PIPELINE_VERSION))
        .containsExactly(
            tuple("pipeline-node", "sink", FROST_STORAGE + ":latest", FROST_ARTIFACT),
            tuple("pipeline-node", "sink", NGSI_LD_STORAGE + ":latest", NGSI_LD_ARTIFACT),
            tuple("pipeline-node", "sink", POSTGIS_STORAGE + ":latest", POSTGIS_ARTIFACT));
  }

  @Test
  void migrate_linksEachPipelineToTheStoragesOfItsMergedSinks() {
    assertThat(linkedSinks(WEATHER_PIPELINE))
        .containsExactlyInAnyOrder(POSTGIS_SINK, FROST_SINK, NGSI_LD_SINK);
    assertThat(linkedSinks(PARKING_PIPELINE))
        .containsExactlyInAnyOrder(POSTGIS_SINK, FROST_SINK, NGSI_LD_SINK);
  }

  @Test
  void migrate_deletesTheConfigurationsOfMergedSinks() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT logical_urn FROM model_forge.artifact
                    WHERE artifact_type = 'datasink' ORDER BY logical_urn
                    """)
                .query(String.class)
                .list())
        .containsExactly(
            POSTGIS_STORAGE,
            FROST_STORAGE,
            NGSI_LD_STORAGE,
            DATASINK + "51000000-0000-4000-8000-000000000008");
  }

  @Test
  void migrate_namesEachStorageOnceInTheManifest() {
    // The registry names a DataSet member without a version.
    List<String> pins = List.of(POSTGIS_STORAGE, FROST_STORAGE, NGSI_LD_STORAGE);

    assertThat(contentOf(MANIFEST_VERSION).get("dataSinkRefs"))
        .extracting(JsonNode::asString)
        .containsExactlyElementsOf(pins);
    assertThat(
            jdbc.sql(
                    """
                    SELECT target_urn FROM model_forge.artifact_reference
                    WHERE from_version_id = :id::uuid AND reference_type = 'dataset-ref'
                      AND reference_name = 'datasink'
                    ORDER BY sort_order
                    """)
                .param("id", MANIFEST_VERSION)
                .query(String.class)
                .list())
        .containsExactlyElementsOf(pins);
    assertThat(contentOf(MANIFEST_VERSION).get("pipelineRefs")).hasSize(1);
  }

  @Test
  void migrate_rehashesEveryRewrittenDocument() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT count(*) FROM model_forge.artifact_representation
                    WHERE content_hash
                        <> encode(sha256(convert_to(content_jsonb::text, 'UTF8')), 'hex')
                      AND version_id NOT IN ('b1000000-0000-4000-8000-000000000001',
                                             'b1000000-0000-4000-8000-000000000002',
                                             'b6000000-0000-4000-8000-000000000001')
                    """)
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void migrate_turnsTheSinkOfAnotherDatasetIntoAStorageWithOneTable() {
    assertThat(provisioned(ROADS_SINK)).isTrue();
    assertThat(
            jdbc.sql(
                    """
                    SELECT name, state, provisioned, data_sink_id::text AS sink
                    FROM data_sink_tables WHERE dataset_id = :dataset::uuid
                    """)
                .param("dataset", DATASET_B)
                .query()
                .listOfRows())
        .extracting(row ->
            tuple(row.get("name"), row.get("state"), row.get("provisioned"), row.get("sink")))
        .containsExactly(tuple("roads", "ACTIVE", true, ROADS_SINK));
    assertThat(tableOfLayer("63000000-0000-4000-8000-000000000001")).isEqualTo("roads");
    assertThat(definitionOf(DATASINK + "51000000-0000-4000-8000-000000000008"))
        .isEqualTo(
            JSON.readTree(
                "{\"connectionType\":\"postgis\",\"tables\":[{\"id\":\""
                    + tableIdOf(DATASET_B, "roads")
                    + "\",\"name\":\"roads\",\"element\":\""
                    + WEATHER
                    + "\"}]}"));
  }

  @Test
  void migrate_leavesASinkNodeOfAPipelineOfAnotherDatasetUnchanged() {
    assertThat(node(FOREIGN_PIPELINE_VERSION, "toForeign"))
        .isEqualTo(Map.of("sinkRef", DATASINK + MERGED_POSTGIS_SINK + ":1.0.0"));
  }

  @Test
  void migrate_deletesTheMergedSinkRows() {
    assertThat(
            jdbc.sql("SELECT count(*) FROM data_sinks WHERE id::text IN (:ids)")
                .param("ids", List.of(MERGED_POSTGIS_SINK, PENDING_POSTGIS_SINK))
                .query(Long.class)
                .single())
        .isZero();
  }

  private static FluentConfiguration portalFlyway() {
    return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
  }

  private static boolean provisioned(String sinkId) {
    return jdbc.sql("SELECT provisioned FROM data_sinks WHERE id = :id::uuid")
        .param("id", sinkId)
        .query(Boolean.class)
        .single();
  }

  private static String entityTypeIdOf(String entityType) {
    return jdbc.sql(
            "SELECT id::text FROM data_sink_entity_types"
                + " WHERE dataset_id = :dataset::uuid AND entity_type = :type")
        .param("dataset", DATASET_A)
        .param("type", entityType)
        .query(String.class)
        .single();
  }

  private static String tableIdOf(String name) {
    return tableIdOf(DATASET_A, name);
  }

  private static String tableIdOf(String dataSet, String name) {
    return jdbc.sql(
            "SELECT id::text FROM data_sink_tables WHERE dataset_id = :dataset::uuid AND name = :name")
        .param("dataset", dataSet)
        .param("name", name)
        .query(String.class)
        .single();
  }

  private static String tableOfLayer(String layerId) {
    return jdbc.sql(
            """
            SELECT t.name FROM layers l JOIN data_sink_tables t ON t.id = l.data_sink_table_id
            WHERE l.id = :id::uuid
            """)
        .param("id", layerId)
        .query(String.class)
        .single();
  }

  private static JsonNode definitionOf(String logicalUrn) {
    return JSON.readTree(
        jdbc.sql(
                """
                SELECT r.content_jsonb::text
                FROM model_forge.artifact a
                  JOIN model_forge.artifact_version v ON v.artifact_id = a.id
                  JOIN model_forge.artifact_representation r ON r.version_id = v.id
                WHERE a.logical_urn = :urn
                """)
            .param("urn", logicalUrn)
            .query(String.class)
            .single());
  }

  private static JsonNode contentOf(String versionId) {
    return JSON.readTree(
        jdbc.sql(
                "SELECT content_jsonb::text FROM model_forge.artifact_representation"
                    + " WHERE version_id = :id::uuid")
            .param("id", versionId)
            .query(String.class)
            .single());
  }

  /** The fields of a sink node besides its id and kind. */
  private static Map<String, String> node(String versionId, String nodeId) {
    for (JsonNode node : contentOf(versionId).get("nodes")) {
      if (nodeId.equals(node.get("id").asString())) {
        Map<String, String> fields = new LinkedHashMap<>();
        node.properties().forEach(field -> fields.put(field.getKey(), field.getValue().asString()));
        fields.remove("id");
        fields.remove("kind");
        return fields;
      }
    }
    throw new AssertionError("No node " + nodeId);
  }

  private static List<Tuple> edgesOf(String versionId) {
    return jdbc
        .sql(
            """
            SELECT reference_type, reference_name, target_urn,
                   target_artifact_id::text AS artifact
            FROM model_forge.artifact_reference
            WHERE from_version_id = :id::uuid
            ORDER BY sort_order
            """)
        .param("id", versionId)
        .query()
        .listOfRows()
        .stream()
        .map(row ->
            tuple(
                row.get("reference_type"),
                row.get("reference_name"),
                row.get("target_urn"),
                row.get("artifact")))
        .toList();
  }

  private static List<String> linkedSinks(String pipelineId) {
    return jdbc.sql(
            "SELECT data_sink_id::text FROM pipeline_data_sinks WHERE pipeline_id = :id::uuid")
        .param("id", pipelineId)
        .query(String.class)
        .list();
  }
}
