package de.civitascore.portal.migration;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.modelforge.spring.boot.ModelForgeAutoConfiguration;
import de.civitascore.portal.util.TestContainerImages;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A database released before Model Forge kept its retained numbers: the registry seeds them from
 * the versions that V1_2_31 then collapses, so its migrations must run before the portal's. Spring
 * Boot orders every Flyway bean, the registry's included, before the portal's Flyway initializer.
 */
class RegistryMigratesFirstIntegrationTest {

  private static final String PIPELINE =
      "urn:core:platform:civitas:pipeline:common:53000000-0000-4000-8000-000000000001";

  private static PostgreSQLContainer postgres;
  private static JdbcClient jdbc;

  @BeforeAll
  static void prepareAReleasedDatabase() {
    postgres = new PostgreSQLContainer(TestContainerImages.POSTGRES);
    postgres.start();
    var dataSource =
        new DriverManagerDataSource(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    jdbc = JdbcClient.create(dataSource);
    Flyway.configure()
        .dataSource(dataSource)
        .locations("classpath:db/migration")
        .target(MigrationVersion.fromVersion("1.2.30"))
        .load()
        .migrate();
    Flyway.configure()
        .dataSource(dataSource)
        .schemas("model_forge")
        .table("model_forge_schema_history")
        .locations("classpath:db/model-forge/migration")
        .target(MigrationVersion.fromVersion("1"))
        .load()
        .migrate();
    jdbc.sql(
            """
            INSERT INTO model_forge.artifact
                (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
            VALUES ('a6000000-0000-4000-8000-000000000001', :pipeline, 'pipeline', 'Flow', '1.3.0',
                    now(), now())
            """)
        .param("pipeline", PIPELINE)
        .update();
    jdbc.sql(
            """
            INSERT INTO model_forge.artifact_version
                (id, artifact_id, version, primary_format, created_at)
            VALUES ('b6000000-0000-4000-8000-000000000001', 'a6000000-0000-4000-8000-000000000001',
                    '1.0.0', 'core-json', now()),
                   ('b6000000-0000-4000-8000-000000000002', 'a6000000-0000-4000-8000-000000000001',
                    '1.3.0', 'core-json', now())
            """)
        .update();
    jdbc.sql(
            """
            INSERT INTO model_forge.artifact_representation
                (id, version_id, format, content_type, content_jsonb, content_hash, created_at)
            VALUES ('c6000000-0000-4000-8000-000000000001', 'b6000000-0000-4000-8000-000000000001',
                    'core-json', 'application/json', '{"nodes": [], "edges": []}', 'fixture', now()),
                   ('c6000000-0000-4000-8000-000000000002', 'b6000000-0000-4000-8000-000000000002',
                    'core-json', 'application/json', '{"nodes": [], "edges": []}', 'fixture', now())
            """)
        .update();
  }

  @AfterAll
  static void stopPostgres() {
    postgres.stop();
  }

  /**
   * In the application, the entity manager factory waits for the portal's Flyway and a scanned
   * component needs it before any auto-configured bean exists; this stands in for both.
   */
  @Configuration(proxyBeanMethods = false)
  static class PortalComponent {

    @Bean
    @DependsOn("flywayInitializer")
    Object portalComponent() {
      return new Object();
    }
  }

  @Test
  void startup_migratesTheRegistryFirst_soTheCollapseKeepsTheRetainedNumber() {
    new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                DataSourceAutoConfiguration.class,
                DataSourceTransactionManagerAutoConfiguration.class,
                JdbcClientAutoConfiguration.class,
                FlywayAutoConfiguration.class,
                ModelForgeAutoConfiguration.class))
        .withUserConfiguration(PortalComponent.class)
        .withPropertyValues(
            "spring.datasource.url=" + postgres.getJdbcUrl(),
            "spring.datasource.username=" + postgres.getUsername(),
            "spring.datasource.password=" + postgres.getPassword())
        .run(context -> assertThat(context).hasNotFailed());

    assertThat(
            jdbc.sql("SELECT version FROM model_forge.version_high_water WHERE logical_urn = :urn")
                .param("urn", PIPELINE)
                .query(String.class)
                .single())
        .isEqualTo("1.3.0");
    assertThat(
            jdbc.sql(
                    """
                    SELECT v.version FROM model_forge.artifact_version v
                      JOIN model_forge.artifact a ON a.id = v.artifact_id
                    WHERE a.logical_urn = :urn
                    """)
                .param("urn", PIPELINE)
                .query(String.class)
                .list())
        .containsExactly("1.0.0");
  }
}
