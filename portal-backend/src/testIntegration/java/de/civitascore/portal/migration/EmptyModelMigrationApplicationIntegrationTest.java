package de.civitascore.portal.migration;

import static org.assertj.core.api.Assertions.assertThat;

import db.migration.V1_2_36__empty_model_for_versions_without_one;
import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.input.DataStructureVersionCreateInputDTO;
import de.civitascore.portal.model.output.DataStructureOutputDTO;
import de.civitascore.portal.model.output.DataStructureVersionOutputDTO;
import de.civitascore.portal.modelregistry.VersionBump;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class EmptyModelMigrationApplicationIntegrationTest extends BaseKeycloakIntegrationTest {

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataSource dataSource;
  @Autowired private JdbcClient jdbc;

  @Autowired
  @Qualifier("flyway") private Flyway flyway;

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  @Test
  void modelForgeMigratesItsSchemaBeforeThePortalMigrationsRun() {
    LocalDateTime modelForgeDone =
        jdbc.sql("SELECT max(installed_on) FROM model_forge.model_forge_schema_history")
            .query(LocalDateTime.class)
            .single();
    LocalDateTime portalStarted =
        jdbc.sql("SELECT installed_on FROM flyway_schema_history WHERE version = '1.2.32'")
            .query(LocalDateTime.class)
            .single();

    assertThat(modelForgeDone).isBeforeOrEqualTo(portalStarted);
  }

  @Test
  void theUrnPrefixPlaceholderNamesTheModelsTheRegistryCreates() {
    DataStructureOutputDTO structure = createDataStructure();
    String prefix =
        flyway
            .getConfiguration()
            .getPlaceholders()
            .get(V1_2_36__empty_model_for_versions_without_one.URN_PREFIX_PLACEHOLDER);

    assertThat(version(structure.getId(), structure.getDataStructureVersions().getFirst().getId()))
        .extracting(DataStructureVersionOutputDTO::getModelUrn)
        .isEqualTo(prefix + ":" + structure.getId() + ":1.0.0");
  }

  @Test
  void aMigratedVersionReadsBackLikeACreatedOneAndTheNextCreateCountsAboveIt() throws SQLException {
    DataStructureOutputDTO structure = createDataStructure();
    DataStructureVersionOutputDTO created =
        version(structure.getId(), structure.getDataStructureVersions().getFirst().getId());
    UUID legacy = legacyVersion(structure.getId(), "1.1.0");

    try (Connection connection = dataSource.getConnection()) {
      new V1_2_36__empty_model_for_versions_without_one().migrate(contextOf(connection));
    }

    DataStructureVersionOutputDTO migrated = version(structure.getId(), legacy);
    assertThat(migrated.getVersion()).isEqualTo("2.0.0");
    assertThat(migrated.getModelUrn()).isEqualTo(created.getModelUrn().replace(":1.0.0", ":2.0.0"));
    assertThat(migrated.getModel()).isEqualTo(created.getModel());
    assertThat(representation(migrated.getModelUrn()))
        .isEqualTo(representation(created.getModelUrn()));
    assertThat(createVersion(structure.getId()).getVersion()).isEqualTo("3.0.0");
  }

  @Test
  void aMigratedVersionOfAModelStoredAsElementStoresTheRowsACreatedOneStores() throws SQLException {
    DataStructure structure = portalData.dataStructure();
    DataStructureVersion stored =
        portalData.attachModel(
            portalData.dataStructureVersion(structure),
            portalData.dataStructureVersionModel("Root"));
    DataStructureVersionOutputDTO created = createVersion(structure.getId());
    UUID legacy = legacyVersion(structure.getId(), "2.1.0");

    try (Connection connection = dataSource.getConnection()) {
      new V1_2_36__empty_model_for_versions_without_one().migrate(contextOf(connection));
    }

    DataStructureVersionOutputDTO migrated = version(structure.getId(), legacy);
    assertThat(stored.getModelUrn()).contains(":element:");
    assertThat(migrated.getModelUrn()).isEqualTo(created.getModelUrn().replace(":2.0.0", ":3.0.0"));
    assertThat(representation(migrated.getModelUrn()))
        .isEqualTo(representation(created.getModelUrn()));
  }

  private UUID legacyVersion(UUID dataStructureId, String number) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO data_structure_versions
              (id, created_at, data_structure_version_status, data_structure_version_source,
               version, data_structure_id)
            VALUES (:id, now(), 'AVAILABLE', 'OWN', :version, :dataStructure)
            """)
        .param("id", id)
        .param("version", number)
        .param("dataStructure", dataStructureId)
        .update();
    return id;
  }

  private Context contextOf(Connection connection) {
    return new Context() {
      @Override
      public Configuration getConfiguration() {
        return flyway.getConfiguration();
      }

      @Override
      public Connection getConnection() {
        return connection;
      }
    };
  }

  private Map<String, Object> representation(String modelUrn) {
    return jdbc.sql(
            """
            SELECT r.format, r.content_type, r.content_jsonb::text AS content, r.content_hash,
              r.generation, v.primary_format
            FROM model_forge.artifact_representation r
              JOIN model_forge.artifact_version v ON v.id = r.version_id
              JOIN model_forge.artifact a ON a.id = v.artifact_id
            WHERE a.logical_urn || ':' || v.version = :urn
            """)
        .param("urn", modelUrn)
        .query()
        .singleRow();
  }

  private DataStructureOutputDTO createDataStructure() {
    ResponseEntity<DataStructureOutputDTO> response =
        send(
            "/datastructures",
            HttpMethod.POST,
            new HttpEntity<>(
                Map.of("name", "Legacy " + UUID.randomUUID(), "description", "Legacy"),
                authHeaders()),
            DataStructureOutputDTO.class);
    assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
    return response.getBody();
  }

  private DataStructureVersionOutputDTO createVersion(UUID dataStructureId) {
    DataStructureVersionCreateInputDTO input = new DataStructureVersionCreateInputDTO();
    input.setVersionIncrement(VersionBump.MAJOR);
    ResponseEntity<DataStructureVersionOutputDTO> response =
        send(
            "/datastructures/" + dataStructureId + "/versions",
            HttpMethod.POST,
            new HttpEntity<>(input, authHeaders()),
            DataStructureVersionOutputDTO.class);
    assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
    return response.getBody();
  }

  private DataStructureVersionOutputDTO version(UUID dataStructureId, UUID versionId) {
    ResponseEntity<DataStructureVersionOutputDTO> response =
        send(
            "/datastructures/" + dataStructureId + "/versions/" + versionId,
            HttpMethod.GET,
            new HttpEntity<>(authHeaders()),
            DataStructureVersionOutputDTO.class);
    assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.OK);
    return response.getBody();
  }

  private HttpHeaders authHeaders() {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(getValidAccessToken());
    headers.setContentType(MediaType.APPLICATION_JSON);
    return headers;
  }
}
