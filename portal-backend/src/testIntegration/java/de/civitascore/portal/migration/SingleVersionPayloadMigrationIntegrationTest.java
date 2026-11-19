package de.civitascore.portal.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.portal.util.TestContainerImages;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Standalone instead of a Spring context, because Spring Boot would migrate straight to the newest
 * version before the multi-version rows exist.
 */
class SingleVersionPayloadMigrationIntegrationTest {

  private static final String PIPELINE =
      "urn:core:platform:civitas:pipeline:common:53000000-0000-4000-8000-000000000001";
  private static final String SINK =
      "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001";
  private static final String SOURCE =
      "urn:core:platform:civitas:datasource:common:52000000-0000-4000-8000-000000000001";
  private static final String MAPPING =
      "urn:core:platform:civitas:mapping:common:54000000-0000-4000-8000-000000000001";
  private static final String MANIFEST =
      "urn:core:platform:civitas:dataset:common:50000000-0000-4000-8000-000000000001";
  private static final String LEGACY_MANIFEST =
      "urn:core:platform:civitas:dataset:common:50000000-0000-4000-8000-000000000002";
  private static final String SINGLE_SINK =
      "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002";
  private static final String STRUCTURE =
      "urn:core:platform:civitas:datastructure:common:55000000-0000-4000-8000-000000000001";
  private static final String KEPT_PIPELINE_VERSION = "b5000000-0000-4000-8000-000000000013";
  private static final String KEPT_SINK_VERSION = "b5000000-0000-4000-8000-000000000022";
  private static final String KEPT_SOURCE_VERSION = "b5000000-0000-4000-8000-000000000032";
  private static final String KEPT_MAPPING_VERSION = "b5000000-0000-4000-8000-000000000042";
  private static final List<String> MIGRATIONS =
      List.of(
          "db/model-forge/migration/V3__single_version_payload_artifacts.sql",
          "db/migration/V1_2_31__single_version_payload_artifacts.sql");

  private static PostgreSQLContainer postgres;
  private static JdbcClient jdbc;
  private static List<Map<String, Object>> highWaterBefore;

  @BeforeAll
  static void migrateMultiVersionRows() {
    postgres = new PostgreSQLContainer(TestContainerImages.POSTGRES);
    postgres.start();
    DriverManagerDataSource dataSource = dataSource("test");
    jdbc = JdbcClient.create(dataSource);
    prepare(dataSource, "migration/multi-version-payloads.sql");
    highWaterBefore = highWater(jdbc);

    registryFlyway(dataSource).load().migrate();
    portalFlyway(dataSource).load().migrate();
  }

  @AfterAll
  static void stopPostgres() {
    postgres.stop();
  }

  @Test
  void migrate_keepsOnlyTheCurrentVersionOfEachPayloadArtifactAs100() {
    for (String artifact : List.of(PIPELINE, SINK, SOURCE, MAPPING, MANIFEST, LEGACY_MANIFEST)) {
      assertThat(versionsOf(artifact)).as(artifact).containsExactly("1.0.0");
      assertThat(currentVersionOf(artifact)).as(artifact).isEqualTo("1.0.0");
    }
    assertThat(versionIdOf(PIPELINE)).isEqualTo(KEPT_PIPELINE_VERSION);
    assertThat(contentOf(KEPT_PIPELINE_VERSION)).contains("Flow v3");
    assertThat(contentOf(KEPT_SINK_VERSION)).contains("Archive v2");
  }

  @Test
  void migrate_leavesDataStructuresAndElementsAlone() {
    assertThat(versionsOf(STRUCTURE)).containsExactly("1.0.0", "2.0.0");
    assertThat(currentVersionOf(STRUCTURE)).isEqualTo("2.0.0");
    assertThat(contentOf(KEPT_MAPPING_VERSION)).contains(STRUCTURE + ":1.0.0");
    assertThat(highWater(jdbc)).isEqualTo(highWaterBefore);
  }

  @Test
  void migrate_namesTheKeptVersionInEveryStoredPinOfAWholeVersionToken() {
    String pipeline = contentOf(KEPT_PIPELINE_VERSION);

    assertThat(pipeline)
        .contains(SOURCE + ":latest")
        .contains(SOURCE + ":1.0.0\"")
        .contains(MAPPING + ":1.0.0\"")
        .contains(SINK + ":1.0.0\"")
        .contains(SINK + ":1.0.0#/tableName")
        .doesNotContain("1.2.0-beta")
        .doesNotContain(SINK + ":1.1.0");
  }

  @Test
  void migrate_linksEveryPinnedReferenceToTheKeptVersion() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT target_urn, target_version_id::text AS target_version_id
                    FROM model_forge.artifact_reference
                    WHERE from_version_id = CAST(:pipeline AS uuid)
                    ORDER BY sort_order
                    """)
                .param("pipeline", KEPT_PIPELINE_VERSION)
                .query()
                .listOfRows())
        .extracting(row -> row.get("target_urn"), row -> row.get("target_version_id"))
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(SOURCE + ":latest", null),
            org.assertj.core.groups.Tuple.tuple(SOURCE + ":1.0.0", KEPT_SOURCE_VERSION),
            org.assertj.core.groups.Tuple.tuple(MAPPING + ":1.0.0", KEPT_MAPPING_VERSION),
            org.assertj.core.groups.Tuple.tuple(SINK + ":1.0.0", KEPT_SINK_VERSION));
  }

  @Test
  void migrate_rehashesRewrittenContentAndDropsItsGeneratedRepresentations() {
    assertThat(
            jdbc.sql(
                    """
                    SELECT content_hash = encode(sha256(convert_to(content_jsonb::text, 'UTF8')), 'hex')
                    FROM model_forge.artifact_representation
                    WHERE version_id = CAST(:pipeline AS uuid) AND generation = 'stored'
                    """)
                .param("pipeline", KEPT_PIPELINE_VERSION)
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(
            jdbc.sql(
                    """
                    SELECT count(*) FROM model_forge.artifact_representation
                    WHERE version_id = CAST(:pipeline AS uuid) AND generation = 'generated'
                    """)
                .param("pipeline", KEPT_PIPELINE_VERSION)
                .query(Long.class)
                .single())
        .isZero();
    assertThat(hashOfOnlyVersion(SINGLE_SINK)).isEqualTo("fixture");
  }

  @Test
  void migrate_pinsThePortalRowsToTheKeptVersion() {
    assertThat(jdbc.sql("SELECT model_urn FROM pipelines").query(String.class).single())
        .isEqualTo(PIPELINE + ":1.0.0");
    assertThat(jdbc.sql("SELECT configuration_urn FROM data_sinks").query(String.class).single())
        .isEqualTo(SINK + ":1.0.0");
    assertThat(jdbc.sql("SELECT configuration_urn FROM data_sources").query(String.class).single())
        .isEqualTo(SOURCE + ":1.0.0");
  }

  @Test
  void migrate_runAgain_changesNothing() throws IOException, SQLException {
    var before = registryState();

    try (Connection connection = dataSource("test").getConnection();
        var statement = connection.createStatement()) {
      for (String migration : MIGRATIONS) {
        statement.execute(
            new ClassPathResource(migration).getContentAsString(StandardCharsets.UTF_8));
      }
    }

    assertThat(registryState()).isEqualTo(before);
  }

  @Test
  void migrate_refusesAPayloadArtifactWithoutItsCurrentVersion() {
    assertRefused(
        "missing_current",
        "The Model Forge artifact "
            + SINK
            + " of a single-version kind has no stored current version",
        """
        UPDATE model_forge.artifact SET current_version = '9.0.0'
        WHERE logical_urn = '%s'
        """
            .formatted(SINK));
  }

  @Test
  void migrate_refusesAPinUsedAsAJsonKey() {
    assertRefused(
        "pin_as_key",
        "A representation of " + MANIFEST + ":1.0.0 uses a pinned URN",
        """
        UPDATE model_forge.artifact_representation
        SET content_jsonb = '{"%s:1.1.0": true}'
        WHERE id = 'c5000000-0000-4000-8000-000000000051'
        """
            .formatted(SINK));
  }

  @Test
  void migrate_refusesATextRepresentationThatPinsAPayloadArtifact() {
    assertRefused(
        "pin_in_text",
        "pins an artifact of a single-version kind",
        """
        UPDATE model_forge.artifact_representation
        SET content_text = '<xs:import namespace="%s:1.1.0"/>'
        WHERE id = 'c5000000-0000-4000-8000-000000000091'
        """
            .formatted(SINK));
  }

  /** Rows a migration that stopped part way would leave half-rewritten. */
  private void assertRefused(String database, String reason, String corruption) {
    jdbc.sql("CREATE DATABASE " + database).update();
    DriverManagerDataSource dataSource = dataSource(database);
    prepare(dataSource, "migration/multi-version-payloads.sql");
    JdbcClient.create(dataSource).sql(corruption).update();

    assertThatThrownBy(() -> registryFlyway(dataSource).load().migrate())
        .isInstanceOf(FlywayException.class)
        .hasMessageContaining(reason);
    assertThat(
            JdbcClient.create(dataSource)
                .sql(
                    """
                    SELECT count(*) FROM model_forge.artifact_version
                    WHERE artifact_id = 'a5000000-0000-4000-8000-000000000001'
                    """)
                .query(Long.class)
                .single())
        .as("a refused migration deletes no version")
        .isEqualTo(3);
  }

  /** Portal at V1_2_30 and Model Forge at V2, the state the migrations start from, plus rows. */
  private static void prepare(DriverManagerDataSource dataSource, String fixture) {
    portalFlyway(dataSource).target(MigrationVersion.fromVersion("1.2.30")).load().migrate();
    registryFlyway(dataSource).target(MigrationVersion.fromVersion("2")).load().migrate();
    try (Connection connection = dataSource.getConnection()) {
      ScriptUtils.executeSqlScript(connection, new ClassPathResource(fixture));
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private static DriverManagerDataSource dataSource(String database) {
    String url = postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1");
    return new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
  }

  private static org.flywaydb.core.api.configuration.FluentConfiguration portalFlyway(
      DriverManagerDataSource dataSource) {
    return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
  }

  private static org.flywaydb.core.api.configuration.FluentConfiguration registryFlyway(
      DriverManagerDataSource dataSource) {
    return Flyway.configure()
        .dataSource(dataSource)
        .schemas("model_forge")
        .table("model_forge_schema_history")
        .locations("classpath:db/model-forge/migration");
  }

  private static List<Map<String, Object>> highWater(JdbcClient client) {
    return client
        .sql("SELECT logical_urn, version FROM model_forge.version_high_water ORDER BY logical_urn")
        .query()
        .listOfRows();
  }

  private static List<String> versionsOf(String logicalUrn) {
    return jdbc.sql(
            """
            SELECT v.version FROM model_forge.artifact_version v
              JOIN model_forge.artifact a ON a.id = v.artifact_id
            WHERE a.logical_urn = :urn ORDER BY v.version
            """)
        .param("urn", logicalUrn)
        .query(String.class)
        .list();
  }

  private static String versionIdOf(String logicalUrn) {
    return jdbc.sql(
            """
            SELECT v.id::text FROM model_forge.artifact_version v
              JOIN model_forge.artifact a ON a.id = v.artifact_id
            WHERE a.logical_urn = :urn
            """)
        .param("urn", logicalUrn)
        .query(String.class)
        .single();
  }

  private static String currentVersionOf(String logicalUrn) {
    return jdbc.sql("SELECT current_version FROM model_forge.artifact WHERE logical_urn = :urn")
        .param("urn", logicalUrn)
        .query(String.class)
        .single();
  }

  private static String contentOf(String versionId) {
    return jdbc.sql(
            """
            SELECT content_jsonb::text FROM model_forge.artifact_representation
            WHERE version_id = CAST(:version AS uuid) AND generation = 'stored'
            """)
        .param("version", versionId)
        .query(String.class)
        .single();
  }

  private static String hashOfOnlyVersion(String logicalUrn) {
    return jdbc.sql(
            """
            SELECT r.content_hash FROM model_forge.artifact_representation r
              JOIN model_forge.artifact_version v ON v.id = r.version_id
              JOIN model_forge.artifact a ON a.id = v.artifact_id
            WHERE a.logical_urn = :urn
            """)
        .param("urn", logicalUrn)
        .query(String.class)
        .single();
  }

  private static List<List<Map<String, Object>>> registryState() {
    return List.of(
        jdbc.sql("SELECT * FROM model_forge.artifact ORDER BY id").query().listOfRows(),
        jdbc.sql("SELECT * FROM model_forge.artifact_version ORDER BY id").query().listOfRows(),
        jdbc.sql("SELECT * FROM model_forge.artifact_representation ORDER BY id")
            .query()
            .listOfRows(),
        jdbc.sql("SELECT * FROM model_forge.artifact_reference ORDER BY id").query().listOfRows(),
        jdbc.sql("SELECT id, model_urn FROM pipelines ORDER BY id").query().listOfRows());
  }
}
