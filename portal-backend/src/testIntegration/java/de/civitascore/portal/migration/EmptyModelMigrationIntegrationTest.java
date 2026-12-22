package de.civitascore.portal.migration;

import static org.assertj.core.api.Assertions.assertThat;

import db.migration.V1_2_36__empty_model_for_versions_without_one;
import de.civitascore.portal.util.TestContainerImages;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Standalone instead of a Spring context, because Spring Boot would migrate straight to the newest
 * version before the versions without a model exist.
 */
class EmptyModelMigrationIntegrationTest {

  private static final String PREFIX = "urn:core:platform:civitas:datastructure:common";
  private static final UUID TYPED = UUID.fromString("10000000-0000-4000-8000-000000000001");
  private static final UUID UNSTORED = UUID.fromString("10000000-0000-4000-8000-000000000002");
  private static final UUID AS_ELEMENT = UUID.fromString("10000000-0000-4000-8000-000000000003");
  private static final String TYPED_URN = PREFIX + ":" + TYPED;
  private static final String ELEMENT_URN =
      "urn:core:platform:civitas:element:common:" + AS_ELEMENT;
  private static final String UNSTORED_URN = PREFIX + ":" + UNSTORED;

  private static PostgreSQLContainer postgres;
  private static DriverManagerDataSource dataSource;
  private static JdbcClient jdbc;

  @BeforeAll
  static void migrateVersionsWithoutModel() {
    postgres = new PostgreSQLContainer(TestContainerImages.POSTGRES);
    postgres.start();
    dataSource =
        new DriverManagerDataSource(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    jdbc = JdbcClient.create(dataSource);

    portalFlyway().target(MigrationVersion.fromVersion("1.2.31")).load().migrate();
    Flyway.configure()
        .dataSource(dataSource)
        .schemas("model_forge")
        .table("model_forge_schema_history")
        .locations("classpath:db/model-forge/migration")
        .load()
        .migrate();

    dataStructure(TYPED, "Typed", TYPED_URN);
    UUID typedModel = artifact(TYPED_URN, "datastructure", "core-json");
    version(TYPED, "1.0.0", TYPED_URN + ":1.0.0", 1);
    version(TYPED, "1.1.0", null, 2);
    version(TYPED, "2.0.0", null, 3);

    dataStructure(UNSTORED, "Unstored", null);
    version(UNSTORED, "0.9.0", null, 1);
    version(UNSTORED, null, null, 2);
    reference(typedModel, UNSTORED_URN);
    reference(typedModel, UNSTORED_URN + ":2.0.0");

    dataStructure(AS_ELEMENT, "Element", ELEMENT_URN);
    artifact(ELEMENT_URN, "element", "jsonschema");
    version(AS_ELEMENT, "1.0.0", ELEMENT_URN + ":1.0.0", 1);
    version(AS_ELEMENT, "1.5.0", null, 2);

    portalFlyway().load().migrate();
  }

  @AfterAll
  static void stopPostgres() {
    postgres.stop();
  }

  @Test
  void migrate_numbersTypedVersionsWithoutModelAboveTheStoredOnesInCreationOrder() {
    assertThat(versionsOf(TYPED))
        .containsExactly(
            List.of("1.0.0", TYPED_URN + ":1.0.0"),
            List.of("2.0.0", TYPED_URN + ":2.0.0"),
            List.of("3.0.0", TYPED_URN + ":3.0.0"));
    assertThat(registryVersionsOf(TYPED_URN)).containsExactly("1.0.0", "2.0.0", "3.0.0");
    assertThat(currentVersionOf(TYPED_URN)).isEqualTo("3.0.0");
  }

  @Test
  void migrate_startsTheModelOfADataStructureWithoutOneAt1() {
    String logicalUrn = PREFIX + ":" + UNSTORED;

    assertThat(versionsOf(UNSTORED))
        .containsExactly(
            List.of("1.0.0", logicalUrn + ":1.0.0"), List.of("2.0.0", logicalUrn + ":2.0.0"));
    assertThat(
            jdbc.sql("SELECT model_logical_urn FROM data_structures WHERE id = :id")
                .param("id", UNSTORED)
                .query(String.class)
                .single())
        .isEqualTo(logicalUrn);
    assertThat(
            jdbc.sql(
                    """
                    SELECT artifact_type || ' ' || name FROM model_forge.artifact
                    WHERE logical_urn = :urn
                    """)
                .param("urn", logicalUrn)
                .query(String.class)
                .single())
        .isEqualTo("datastructure Unstored");
  }

  @Test
  void migrate_storesAnEmptyGroupingTitledByTheDataStructure() {
    String logicalUrn = PREFIX + ":" + UNSTORED;

    assertThat(representation(logicalUrn, "1.0.0"))
        .containsEntry("format", "core-json")
        .containsEntry("content_type", "application/json")
        .containsEntry(
            "content",
            "{\"$id\": \""
                + logicalUrn
                + "\", \"$defs\": {}, \"title\": \"Unstored\", \"$schema\":"
                + " \"https://json-schema.org/draft/2020-12/schema\"}");
  }

  @Test
  void migrate_resolvesReferencesToTheNewModelAndItsPinnedVersion() {
    UUID artifactId =
        jdbc.sql("SELECT id FROM model_forge.artifact WHERE logical_urn = :urn")
            .param("urn", UNSTORED_URN)
            .query(UUID.class)
            .single();
    UUID versionId =
        jdbc.sql(
                "SELECT id FROM model_forge.artifact_version"
                    + " WHERE artifact_id = :artifact AND version = '2.0.0'")
            .param("artifact", artifactId)
            .query(UUID.class)
            .single();

    assertThat(referenceTargets(UNSTORED_URN)).containsExactly(artifactId, null);
    assertThat(referenceTargets(UNSTORED_URN + ":2.0.0")).containsExactly(artifactId, versionId);
  }

  @Test
  void migrate_addsAnEmptyElementVersionToAModelStoredAsElement() {
    assertThat(versionsOf(AS_ELEMENT))
        .containsExactly(
            List.of("1.0.0", ELEMENT_URN + ":1.0.0"), List.of("2.0.0", ELEMENT_URN + ":2.0.0"));
    assertThat(representation(ELEMENT_URN, "2.0.0"))
        .containsEntry("format", "jsonschema")
        .containsEntry("content", "{\"$id\": \"" + ELEMENT_URN + "\"}");
  }

  private static FluentConfiguration portalFlyway() {
    return Flyway.configure()
        .dataSource(dataSource)
        .locations("classpath:db/migration")
        .placeholders(
            Map.of(V1_2_36__empty_model_for_versions_without_one.URN_PREFIX_PLACEHOLDER, PREFIX));
  }

  private static void dataStructure(UUID id, String name, String modelLogicalUrn) {
    jdbc.sql(
            """
            INSERT INTO data_structures (id, name, created_at, model_logical_urn)
            VALUES (:id, :name, now(), :urn)
            """)
        .param("id", id)
        .param("name", name)
        .param("urn", modelLogicalUrn)
        .update();
  }

  private static void version(UUID dataStructure, String version, String modelUrn, int minute) {
    jdbc.sql(
            """
            INSERT INTO data_structure_versions
              (id, created_at, data_structure_version_status, data_structure_version_source,
               version, data_structure_id, model_urn)
            VALUES (:id, timestamp '2026-01-01 00:00' + make_interval(mins => :minute),
              'AVAILABLE', 'OWN', :version, :dataStructure, :modelUrn)
            """)
        .param("id", UUID.randomUUID())
        .param("minute", minute)
        .param("version", version)
        .param("dataStructure", dataStructure)
        .param("modelUrn", modelUrn)
        .update();
  }

  /** A registry artifact holding version 1.0.0; returns the id of that version. */
  private static UUID artifact(String logicalUrn, String type, String format) {
    UUID artifactId = UUID.randomUUID();
    UUID versionId = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO model_forge.artifact
              (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
            VALUES (:id, :urn, :type, 'Stored', '1.0.0', now(), now())
            """)
        .param("id", artifactId)
        .param("urn", logicalUrn)
        .param("type", type)
        .update();
    jdbc.sql(
            """
            INSERT INTO model_forge.artifact_version
              (id, artifact_id, version, primary_format, created_at)
            VALUES (:id, :artifact, '1.0.0', :format, now())
            """)
        .param("id", versionId)
        .param("artifact", artifactId)
        .param("format", format)
        .update();
    return versionId;
  }

  private static void reference(UUID fromVersion, String targetUrn) {
    jdbc.sql(
            """
            INSERT INTO model_forge.artifact_reference
              (id, from_version_id, target_urn, reference_type, created_at)
            VALUES (gen_random_uuid(), :version, :target, 'datastructure-ref', now())
            """)
        .param("version", fromVersion)
        .param("target", targetUrn)
        .update();
  }

  private static List<UUID> referenceTargets(String targetUrn) {
    return jdbc.sql(
            """
            SELECT target_artifact_id, target_version_id FROM model_forge.artifact_reference
            WHERE target_urn = :urn
            """)
        .param("urn", targetUrn)
        .query((rs, row) -> Arrays.asList(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
        .single();
  }

  private static List<List<String>> versionsOf(UUID dataStructure) {
    return jdbc.sql(
            """
            SELECT version, model_urn FROM data_structure_versions
            WHERE data_structure_id = :id ORDER BY created_at
            """)
        .param("id", dataStructure)
        .query((rs, row) -> List.of(rs.getString(1), rs.getString(2)))
        .list();
  }

  private static List<String> registryVersionsOf(String logicalUrn) {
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

  private static String currentVersionOf(String logicalUrn) {
    return jdbc.sql("SELECT current_version FROM model_forge.artifact WHERE logical_urn = :urn")
        .param("urn", logicalUrn)
        .query(String.class)
        .single();
  }

  private static Map<String, Object> representation(String logicalUrn, String version) {
    return jdbc.sql(
            """
            SELECT r.format, r.content_type, r.content_jsonb::text AS content
            FROM model_forge.artifact_representation r
              JOIN model_forge.artifact_version v ON v.id = r.version_id
              JOIN model_forge.artifact a ON a.id = v.artifact_id
            WHERE a.logical_urn = :urn AND v.version = :version
            """)
        .param("urn", logicalUrn)
        .param("version", version)
        .query()
        .singleRow();
  }
}
