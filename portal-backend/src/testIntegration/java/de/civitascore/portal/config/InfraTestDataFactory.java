package de.civitascore.portal.config;

import de.civitascore.configadapter.crypto.CredentialEncryptor;
import de.civitascore.configadapter.crypto.CryptoKeyLoader;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.ConnectorType;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.repository.DataSinkRepository;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test helper for creating and cleaning up saga / infrastructure integration test entities.
 *
 * <p>Delegates common entity creation (DataSet, DataSource, Group, Role, Assignment, Pipeline) to
 * {@link PortalTestDataFactory} and keeps saga-specific concerns: pipeline JSON loading and
 * encrypted credentials.
 *
 * <p>Registered as a Spring {@code @TestComponent} so it can be injected via {@code @Autowired} in
 * any integration test that extends {@link BaseKeycloakIntegrationTest}.
 */
@TestComponent
public class InfraTestDataFactory {

  /**
   * Must match application-test-integration.yml ({@code civitas.master-key}). Package-visible so
   * integration helpers can pass it to the config-adapter via adapter config.
   */
  static final String TEST_MASTER_KEY_HEX =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

  private static final byte[] TEST_STRETCHED_KEY;

  static {
    try {
      TEST_STRETCHED_KEY =
          CryptoKeyLoader.stretchMasterKey(CryptoKeyLoader.hexStringToBytes(TEST_MASTER_KEY_HEX));
    } catch (GeneralSecurityException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataSinkRepository dataSinkRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private final ObjectMapper objectMapper = new JsonMapper();

  /**
   * Creates a saga-test dataset with a single seeded {@link NamedApi} (slug {@code traffic},
   * standard {@code STA}) and the FROST sink that backs it. Required so saga publisher / result
   * handler logic touching the per-slug {@code routeIds} map has at least one entry to project, and
   * so the release passes the check that an STA named API has a FROST sink behind it.
   */
  public DataSet createDataSet(String name) {
    DataSet dataSet =
        portalData.dataSet(b ->
            b.name(name + " " + System.nanoTime())
                .description("Integration test dataset")
                .openDataAccess(true));
    NamedApi defaultApi = new NamedApi();
    defaultApi.setName("Traffic Sensor Readings");
    defaultApi.setSlug("traffic");
    defaultApi.setStandard(ApiStandard.STA);
    defaultApi.setVersion("1.1");
    dataSet.setNamedApis(Set.of(defaultApi));
    DataSet saved = portalData.saveDataSet(dataSet);
    portalData.dataSink(saved);
    return saved;
  }

  public DataSource createMqttDataSource() {
    DataSource dataSource =
        portalData.dataSource(b ->
            b.name("mqtt-datasource-" + System.nanoTime())
                .description("MQTT datasource for saga test")
                .connectorType(ConnectorType.MQTT)
                .dataSourceStatus(DataSourceStatus.AVAILABLE));
    return portalData.attachSourceConfiguration(
        dataSource,
        Map.of("urls", List.of("mqtt://mqtt-broker:1883"), "topics", List.of("sensors/e2e")));
  }

  public DataSource createSqlDataSource() {
    Map<String, Object> config = new LinkedHashMap<>();
    config.put("driver", "postgres");
    config.put("dsn", "postgresql://datasource-db:5432/testdb");
    config.put("table", "sensors");
    config.put("columns", List.of("sensor_name", "sensor_description"));
    config.put("user", "testuser");
    config.put("password", encryptCredential("testpass"));

    DataSource dataSource =
        portalData.dataSource(b ->
            b.name("sql-datasource-" + System.nanoTime())
                .description("PostgreSQL datasource for saga test")
                .connectorType(ConnectorType.SQL)
                .dataSourceStatus(DataSourceStatus.AVAILABLE));
    return portalData.attachSourceConfiguration(dataSource, config);
  }

  /**
   * Creates a pipeline whose model is a fixed Start → Mapping → End document without refs. The
   * {@code dataSource} parameter is linked as an entity relation only.
   */
  public Pipeline createMappingPipeline(DataSet dataSet, DataSource dataSource, String nameSuffix) {
    Pipeline pipeline =
        portalData.pipeline(
            dataSet,
            b ->
                b.name("pipeline-" + nameSuffix + "-" + System.nanoTime())
                    .description("Mapping pipeline")
                    .dataSources(Set.of(dataSource)));
    return portalData.attachPipelineDefinition(
        pipeline, loadPipelineConfig("pipelines/mapping-pipeline-config.json"), null);
  }

  /**
   * Creates a mapping pipeline that writes into the POSTGIS storage of the dataset, and adds a
   * table whose released data-structure version carries the given JSON Schema {@code model}. The
   * dataset has one POSTGIS storage, so geo pipelines of one dataset share it. The saga publisher
   * reads this persisted model and ships it on the table payload at release.
   */
  public Pipeline createGeoPipeline(
      DataSet dataSet, DataSource dataSource, String tableName, Map<String, Object> model) {
    Pipeline pipeline = createMappingPipeline(dataSet, dataSource, "geo");
    var dataStructure = portalData.dataStructure();
    var version =
        portalData.dataStructureVersion(
            dataStructure,
            builder -> builder.dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE));
    portalData.attachModel(version, model);
    DataSink sink =
        postgisStorageOf(dataSet)
            .orElseGet(() ->
                portalData.dataSink(dataSet, null, s -> s.setDataSinkType(DataSinkType.POSTGIS)));
    sink.getPipelines().add(pipeline);
    portalData.table(sink, tableName, version.getModelUrn());
    return pipeline;
  }

  /**
   * The active POSTGIS storage of the dataset with its collections loaded, so that a save of it
   * keeps its tables and Pipelines.
   */
  private Optional<DataSink> postgisStorageOf(DataSet dataSet) {
    return transactionTemplate.execute(_ ->
        dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE).stream()
            .filter(sink -> sink.getDataSinkType() == DataSinkType.POSTGIS)
            .findFirst()
            .map(sink -> {
              Hibernate.initialize(sink.getPipelines());
              Hibernate.initialize(sink.getTables());
              Hibernate.initialize(sink.getEntityTypes());
              return sink;
            }));
  }

  /** Creates a Group, Role (DATA type), and Assignment scoped to the given DataSet. */
  public void seedGroupAndAssignment(DataSet dataSet) {
    var group = portalData.group(b -> b.description("Test group for saga"));
    var role = portalData.role(b -> b.description("Test role for saga"));
    portalData.assignment(group, role, dataSet);
  }

  /** Deletes all test entities in the correct order (respecting FK constraints). */
  public void cleanAll() {
    portalData.cleanAll();
  }

  /**
   * Loads a pipeline configuration from a JSON file in the classpath.
   *
   * @param resourcePath the path to the JSON file relative to src/testIntegration/resources
   * @return the parsed pipeline model as a mutable Map
   */
  @SuppressWarnings("unchecked")
  private Map<String, Object> loadPipelineConfig(String resourcePath) {
    try (InputStream is = getClass().getClassLoader().getResourceAsStream(resourcePath)) {
      if (is == null) {
        throw new IllegalArgumentException("Pipeline config not found: " + resourcePath);
      }
      return objectMapper.readValue(is, Map.class);
    } catch (JacksonException | IOException e) {
      throw new RuntimeException("Failed to load pipeline config from " + resourcePath, e);
    }
  }

  /**
   * Encrypts a credential value using the test master key, matching what portal-backend's {@code
   * EncryptionConfig} does in production. This ensures saga tests exercise the real
   * encryption/decryption path through the config-adapter.
   */
  private static String encryptCredential(String plaintext) {
    try {
      return "ENC("
          + CredentialEncryptor.encrypt(
              plaintext, TEST_STRETCHED_KEY, CredentialEncryptor.DATASOURCE_CREDENTIAL_CONTEXT)
          + ")";
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Test credential encryption failed", e);
    }
  }
}
