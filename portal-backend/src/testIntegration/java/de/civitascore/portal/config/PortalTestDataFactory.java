package de.civitascore.portal.config;

import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.embedded.RoleDefault;
import de.civitascore.portal.model.embedded.RoleType;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Group;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Permission;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.entity.Role;
import de.civitascore.portal.model.entity.Style;
import de.civitascore.portal.model.entity.User;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.modelregistry.VersionBump;
import de.civitascore.portal.repository.AssignmentRepository;
import de.civitascore.portal.repository.DataPoolRepository;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.DataSourceRepository;
import de.civitascore.portal.repository.DataStructureRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.repository.GroupRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.repository.PermissionRepository;
import de.civitascore.portal.repository.PipelineRepository;
import de.civitascore.portal.repository.RoleRepository;
import de.civitascore.portal.repository.StyleRepository;
import de.civitascore.portal.repository.UserRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;

/**
 * General-purpose test data factory for portal integration tests.
 *
 * <p>Each entity has a no-arg method returning a persisted entity with sensible defaults, and an
 * overload accepting a {@link Consumer} to customize the Lombok builder before persistence.
 *
 * <p>Entities with required parent references ({@link Pipeline}, {@link DataStructureVersion}) take
 * the parent as an explicit first parameter. {@link Assignment} uses dedicated overloads per scope
 * type.
 */
@TestComponent
public class PortalTestDataFactory {

  private static final AtomicLong SEQ = new AtomicLong();

  @Autowired private UserRepository userRepository;
  @Autowired private GroupRepository groupRepository;
  @Autowired private RoleRepository roleRepository;
  @Autowired private PermissionRepository permissionRepository;
  @Autowired private AssignmentRepository assignmentRepository;
  @Autowired private DataSetRepository dataSetRepository;
  @Autowired private DataSinkRepository dataSinkRepository;
  @Autowired private DataSinkTableRepository dataSinkTableRepository;
  @Autowired private DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
  @Autowired private DataSourceRepository dataSourceRepository;
  @Autowired private DataStructureRepository dataStructureRepository;
  @Autowired private DataStructureVersionRepository dataStructureVersionRepository;
  @Autowired private LayerRepository layerRepository;
  @Autowired private PipelineRepository pipelineRepository;
  @Autowired private StyleRepository styleRepository;
  @Autowired private DataPoolRepository dataPoolRepository;
  @Autowired private ModelRegistryGateway modelRegistryGateway;

  private static long nextSeq() {
    return SEQ.incrementAndGet();
  }

  // ---------------------------------------------------------------------------
  // Model Forge registry content (models and payloads live in the registry, not
  // in host columns — the attach* helpers store the content and mirror the pin)
  // ---------------------------------------------------------------------------

  /**
   * Stores the given JSON Schema as the version's model in the Model Forge registry and mirrors the
   * assigned pin (URN + version) onto the persisted shell — what the service layer does on
   * create/update.
   */
  public DataStructureVersion attachModel(DataStructureVersion version, Map<String, Object> model) {
    return attachModel(version, model, null);
  }

  /** Variant of {@link #attachModel(DataStructureVersion, Map)} carrying UI styles. */
  public DataStructureVersion attachModel(
      DataStructureVersion version, Map<String, Object> model, Map<String, Object> styles) {
    DataStructure parent = version.getDataStructure();
    if (version.getModelUrn() != null) {
      modelRegistryGateway.overwriteModel(
          version.getModelUrn(), parent.getId(), parent.getName(), model, styles);
      return version;
    }
    // A version's first model starts its own major line; the builder's placeholder version is not
    // one the registry holds.
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storeModel(
            Optional.ofNullable(parent.getModelLogicalUrn()),
            parent.getId(),
            parent.getName(),
            model,
            styles,
            VersionBump.MAJOR,
            null);
    if (parent.getModelLogicalUrn() == null) {
      parent.setModelLogicalUrn(pin.logicalUrn());
      dataStructureRepository.save(parent);
    }
    version.setModelUrn(pin.versionedUrn());
    version.setVersion(pin.version());
    return dataStructureVersionRepository.save(version);
  }

  /**
   * Stores the pipeline definition (plus optional React Flow layout) in the registry and mirrors
   * the assigned pin onto the persisted shell.
   */
  public Pipeline attachPipelineDefinition(
      Pipeline pipeline, Map<String, Object> model, Map<String, Object> styles) {
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storePayload(
            PayloadKind.PIPELINE,
            Optional.ofNullable(pipeline.getModelLogicalUrn()),
            pipeline.getId(),
            pipeline.getName(),
            model,
            styles);
    if (pipeline.getModelLogicalUrn() == null) {
      pipeline.setModelLogicalUrn(pin.logicalUrn());
    }
    pipeline.setModelUrn(pin.versionedUrn());
    return pipelineRepository.save(pipeline);
  }

  /**
   * Stores the sink configuration in the registry and mirrors the assigned pin onto the persisted
   * shell. For a POSTGIS storage the configuration lists its {@code tables}; see {@link #table}.
   */
  public DataSink attachSinkConfiguration(DataSink sink, Map<String, Object> configuration) {
    // Mirror DataSinkService: the stored CORE payload carries connectionType (derived from the sink
    // type); Model Forge stamps $schema + id on write and validates against datasink.schema.json.
    Map<String, Object> payload = new LinkedHashMap<>(configuration);
    if (sink.getDataSinkType() != null) {
      payload.put("connectionType", sink.getDataSinkType().name().toLowerCase(Locale.ROOT));
    }
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storePayload(
            PayloadKind.DATA_SINK,
            Optional.ofNullable(sink.getConfigurationLogicalUrn()),
            sink.getId(),
            "datasink",
            payload,
            null);
    if (sink.getConfigurationLogicalUrn() == null) {
      sink.setConfigurationLogicalUrn(pin.logicalUrn());
    }
    sink.setConfigurationUrn(pin.versionedUrn());
    return dataSinkRepository.save(sink);
  }

  /**
   * Stores the connector configuration in the registry and mirrors the assigned pin onto the
   * persisted shell.
   */
  public DataSource attachSourceConfiguration(
      DataSource dataSource, Map<String, Object> configuration) {
    // Raw on purpose: callers store documents as an earlier release or the registry holds them
    // (ciphertext, extra keys), which ConnectorJson.writeDocument would encrypt again or reject.
    // Only the connectionType stamping copies writeDocument.
    Map<String, Object> payload = new LinkedHashMap<>(configuration);
    if (dataSource.getConnectorType() != null) {
      payload.put("connectionType", dataSource.getConnectorType().name().toLowerCase(Locale.ROOT));
    }
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storePayload(
            PayloadKind.DATA_SOURCE,
            Optional.ofNullable(dataSource.getConfigurationLogicalUrn()),
            dataSource.getId(),
            dataSource.getName() != null ? dataSource.getName() : "datasource",
            payload,
            null);
    if (dataSource.getConfigurationLogicalUrn() == null) {
      dataSource.setConfigurationLogicalUrn(pin.logicalUrn());
    }
    dataSource.setConfigurationUrn(pin.versionedUrn());
    return dataSourceRepository.save(dataSource);
  }

  // ---------------------------------------------------------------------------
  // User
  // ---------------------------------------------------------------------------

  public User user() {
    return user(b -> {});
  }

  public User user(Consumer<User.UserBuilder<?, ?>> customizer) {
    long seq = nextSeq();
    var builder =
        User.builder()
            .firstName("First" + seq)
            .lastName("Last" + seq)
            .email("user-" + seq + "@test.local");
    customizer.accept(builder);
    return userRepository.save(builder.build());
  }

  // ---------------------------------------------------------------------------
  // Group
  // ---------------------------------------------------------------------------

  public Group group() {
    return group(b -> {});
  }

  public Group group(Consumer<Group.GroupBuilder<?, ?>> customizer) {
    var builder = Group.builder().name("group-" + nextSeq());
    customizer.accept(builder);
    return groupRepository.save(builder.build());
  }

  /** Creates a group whose member is the user with the given external id, created if missing. */
  public Group groupOf(String externalId) {
    User member =
        userRepository
            .findByExternalId(externalId)
            .orElseGet(() -> user(b -> b.externalId(externalId)));
    return group(b -> b.members(new HashSet<>(Set.of(member))));
  }

  // ---------------------------------------------------------------------------
  // Role
  // ---------------------------------------------------------------------------

  public Role role() {
    return role(b -> {});
  }

  public Role role(Consumer<Role.RoleBuilder<?, ?>> customizer) {
    var builder = Role.builder().name("role-" + nextSeq()).roleType(RoleType.DATA);
    customizer.accept(builder);
    return roleRepository.save(builder.build());
  }

  /**
   * Creates a role with the type and permissions of a default role. A fresh copy, because {@link
   * #cleanAll()} deletes the seeded roles.
   */
  public Role role(RoleDefault template) {
    Set<Permission> permissions =
        template.getPermissions().stream()
            .map(name -> permissionRepository.findByName(name.name()).orElseThrow())
            .collect(Collectors.toSet());
    return role(b -> b.roleType(template.getRoleType()).permissions(permissions));
  }

  // ---------------------------------------------------------------------------
  // Assignment
  // ---------------------------------------------------------------------------

  /** Creates a tenant-scoped assignment (no scope entity). */
  public Assignment assignment(Group group, Role role) {
    Assignment a = Assignment.builder().group(group).role(role).scopeType(ScopeType.TENANT).build();
    return assignmentRepository.save(a);
  }

  /** Creates an unscoped assignment, the only kind a SYSTEM role may have. */
  public Assignment unscopedAssignment(Group group, Role role) {
    return assignmentRepository.save(Assignment.builder().group(group).role(role).build());
  }

  public Assignment assignment(Group group, Role role, DataSet scope) {
    Assignment a = Assignment.builder().group(group).role(role).build();
    a.setScope(scope);
    return assignmentRepository.save(a);
  }

  public Assignment assignment(Group group, Role role, DataSource scope) {
    Assignment a = Assignment.builder().group(group).role(role).build();
    a.setScope(scope);
    return assignmentRepository.save(a);
  }

  public Assignment assignment(Group group, Role role, DataStructure scope) {
    Assignment a = Assignment.builder().group(group).role(role).build();
    a.setScope(scope);
    return assignmentRepository.save(a);
  }

  public Assignment assignment(Group group, Role role, DataPool scope) {
    Assignment a = Assignment.builder().group(group).role(role).build();
    a.setScope(scope);
    return assignmentRepository.save(a);
  }

  // ---------------------------------------------------------------------------
  // DataSet
  // ---------------------------------------------------------------------------

  public DataSet dataSet() {
    return dataSet(b -> {});
  }

  public DataSet dataSet(Consumer<DataSet.DataSetBuilder<?, ?>> customizer) {
    var builder =
        DataSet.builder()
            .name("dataset-" + nextSeq())
            .description("test dataset")
            .dataSetStatus(DataSetStatus.DRAFT)
            .openDataAccess(false);
    customizer.accept(builder);
    DataSet dataSet = dataSetRepository.save(builder.build());
    ModelRegistryGateway.ModelPin manifest =
        modelRegistryGateway.createDataSetManifest(
            dataSet.getId(), dataSet.getName(), dataSet.getStaticName());
    dataSet.setManifestLogicalUrn(manifest.logicalUrn());
    return dataSetRepository.save(dataSet);
  }

  /** A dataset whose manifest the registry holds, so Mappings can be stored under it. */
  public DataSet dataSetWithManifest() {
    DataSet dataSet = dataSet();
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.createDataSetManifest(
            dataSet.getId(), dataSet.getName(), dataSet.getStaticName());
    dataSet.setManifestLogicalUrn(pin.logicalUrn());
    return dataSetRepository.save(dataSet);
  }

  /** Re-saves an existing dataset (e.g. after wiring child collections post-build). */
  public DataSet saveDataSet(DataSet dataSet) {
    return dataSetRepository.save(dataSet);
  }

  // ---------------------------------------------------------------------------
  // DataSource
  // ---------------------------------------------------------------------------

  public DataSource dataSource() {
    return dataSource(b -> {});
  }

  public DataSource dataSource(Consumer<DataSource.DataSourceBuilder<?, ?>> customizer) {
    var builder =
        DataSource.builder()
            .name("datasource-" + nextSeq())
            .description("test data source")
            .dataSourceStatus(DataSourceStatus.DRAFT);
    customizer.accept(builder);
    return dataSourceRepository.save(builder.build());
  }

  // ---------------------------------------------------------------------------
  // DataStructure
  // ---------------------------------------------------------------------------

  public DataStructure dataStructure() {
    return dataStructure(b -> {});
  }

  public DataStructure dataStructure(
      Consumer<DataStructure.DataStructureBuilder<?, ?>> customizer) {
    var builder =
        DataStructure.builder()
            .name("datastructure-" + nextSeq())
            .description("test data structure");
    customizer.accept(builder);
    return dataStructureRepository.save(builder.build());
  }

  // ---------------------------------------------------------------------------
  // DataStructureVersion (required parent: DataStructure)
  // ---------------------------------------------------------------------------

  public DataStructureVersion dataStructureVersion(DataStructure dataStructure) {
    return dataStructureVersion(dataStructure, b -> {});
  }

  public DataStructureVersion dataStructureVersion(
      DataStructure dataStructure,
      Consumer<DataStructureVersion.DataStructureVersionBuilder<?, ?>> customizer) {
    long seq = nextSeq();
    var builder =
        DataStructureVersion.builder()
            .version("1.0." + seq)
            .dataStructureVersionStatus(DataStructureVersionStatus.DRAFT)
            .dataStructure(dataStructure);
    customizer.accept(builder);
    return dataStructureVersionRepository.save(builder.build());
  }

  /** A minimal, well-formed JSON Schema document suitable for a data structure version's model. */
  public Map<String, Object> dataStructureVersionModel(String title) {
    Map<String, Object> schema = new HashMap<>();
    schema.put("title", title);
    schema.put("type", "object");
    return schema;
  }

  // ---------------------------------------------------------------------------
  // Pipeline (required parent: DataSet)
  // ---------------------------------------------------------------------------

  public Pipeline pipeline(DataSet dataSet) {
    return pipeline(dataSet, b -> {});
  }

  public Pipeline pipeline(DataSet dataSet, Consumer<Pipeline.PipelineBuilder<?, ?>> customizer) {
    var builder = Pipeline.builder().name("pipeline-" + nextSeq()).dataSet(dataSet);
    customizer.accept(builder);
    Pipeline saved = pipelineRepository.save(builder.build());
    dataSet.getPipelines().add(saved);
    dataSetRepository.save(dataSet);
    return saved;
  }

  // ---------------------------------------------------------------------------
  // DataSink (required parents: DataSet, Pipeline)
  // ---------------------------------------------------------------------------

  public DataSink dataSink(DataSet dataSet, Pipeline pipeline) {
    return dataSink(dataSet, pipeline, sink -> {});
  }

  public DataSink dataSink(DataSet dataSet, Pipeline pipeline, Consumer<DataSink> customizer) {
    DataSink sink = new DataSink();
    sink.setDataSet(dataSet);
    if (pipeline != null) {
      sink.getPipelines().add(pipeline);
    }
    sink.setName("Sensordaten-Speicher");
    sink.setDataSinkType(DataSinkType.FROST);
    customizer.accept(sink);
    return dataSinkRepository.save(sink);
  }

  public DataSink dataSink(DataSet dataSet) {
    DataSink sink = new DataSink();
    sink.setDataSet(dataSet);
    sink.setName("Sensordaten-Speicher");
    sink.setDataSinkType(DataSinkType.FROST);
    return dataSinkRepository.save(sink);
  }

  // ---------------------------------------------------------------------------
  // DataSinkTable (required parent: a POSTGIS DataSink)
  // ---------------------------------------------------------------------------

  /**
   * Adds a table to a POSTGIS storage: the row, and the entry with the row's id in the storage
   * definition in the registry that names its Data structure version.
   */
  public DataSinkTable table(DataSink sink, String name, String element) {
    DataSinkTable table = new DataSinkTable();
    table.setDataSet(sink.getDataSet());
    table.setDataSink(sink);
    table.setName(name);
    DataSinkTable saved = dataSinkTableRepository.save(table);
    // Add the row to the collection, or a later save of the storage removes it as an orphan.
    sink.getTables().add(saved);
    List<Map<String, Object>> tables = new ArrayList<>();
    if (sink.getConfigurationUrn() != null) {
      modelRegistryGateway
          .fetchPayload(sink.getConfigurationUrn())
          .map(ModelRegistryGateway.RegistryDocument::content)
          .map(content -> content.get("tables"))
          .filter(List.class::isInstance)
          .ifPresent(existing ->
              ((List<?>) existing)
                  .forEach(entry -> tables.add(Map.copyOf((Map<String, Object>) entry))));
    }
    tables.add(Map.of("id", saved.getId().toString(), "name", name, "element", element));
    attachSinkConfiguration(sink, Map.of("tables", tables));
    return saved;
  }

  // ---------------------------------------------------------------------------
  // DataSinkEntityType (required parent: an NGSI_LD DataSink)
  // ---------------------------------------------------------------------------

  /**
   * Adds an entity type to an NGSI_LD storage: the row, and the entry in the storage definition in
   * the registry that names its Data structure version.
   */
  public DataSinkEntityType entityType(DataSink sink, String entityType, String element) {
    DataSinkEntityType type = new DataSinkEntityType();
    type.setDataSet(sink.getDataSet());
    type.setDataSink(sink);
    type.setEntityType(entityType);
    DataSinkEntityType saved = dataSinkEntityTypeRepository.save(type);
    // Add the row to the collection, or a later save of the storage removes it as an orphan.
    sink.getEntityTypes().add(saved);
    List<Map<String, Object>> entityTypes = new ArrayList<>();
    if (sink.getConfigurationUrn() != null) {
      modelRegistryGateway
          .fetchPayload(sink.getConfigurationUrn())
          .map(ModelRegistryGateway.RegistryDocument::content)
          .map(content -> content.get("entityTypes"))
          .filter(List.class::isInstance)
          .ifPresent(existing ->
              ((List<?>) existing)
                  .forEach(entry -> entityTypes.add(Map.copyOf((Map<String, Object>) entry))));
    }
    entityTypes.add(
        Map.of("id", saved.getId().toString(), "entityType", entityType, "element", element));
    attachSinkConfiguration(sink, Map.of("entityTypes", entityTypes));
    return saved;
  }

  // ---------------------------------------------------------------------------
  // Style (required parent: DataSet)
  // ---------------------------------------------------------------------------

  public Style style(DataSet dataSet) {
    long seq = nextSeq();
    Style style = new Style();
    style.setDataSet(dataSet);
    style.setName("style-" + seq);
    style.setSldContent("<StyledLayerDescriptor/>");
    return styleRepository.save(style);
  }

  // ---------------------------------------------------------------------------
  // Layer (required parents: DataSet, DataSinkTable)
  // ---------------------------------------------------------------------------

  public Layer layer(DataSet dataSet, DataSinkTable table) {
    return layer(dataSet, table, null);
  }

  public Layer layer(DataSet dataSet, DataSinkTable table, NamedApi namedApi) {
    long seq = nextSeq();
    Layer layer = new Layer();
    layer.setDataSet(dataSet);
    layer.setTable(table);
    layer.setNamedApi(namedApi);
    layer.setLayerName("layer-" + seq);
    return layerRepository.save(layer);
  }

  // ---------------------------------------------------------------------------
  // NamedApi (required parent: DataSet)
  // ---------------------------------------------------------------------------

  /**
   * Adds an API of the given standard to the dataset, bypassing the rules of a dataset update. The
   * given dataset holds the persisted APIs afterwards, so it can be saved again.
   */
  public NamedApi namedApi(DataSet dataSet, ApiStandard standard) {
    String slug = standard.name().toLowerCase(Locale.ROOT) + "-" + nextSeq();
    dataSet
        .getNamedApis()
        .add(NamedApi.builder().name(slug).slug(slug).standard(standard).dataSet(dataSet).build());
    DataSet saved = dataSetRepository.save(dataSet);
    dataSet.setNamedApis(saved.getNamedApis());
    return saved.getNamedApis().stream()
        .filter(api -> api.getSlug().equals(slug))
        .findFirst()
        .orElseThrow();
  }

  // ---------------------------------------------------------------------------
  // DataPool
  // ---------------------------------------------------------------------------

  public DataPool dataPool() {
    return dataPool(b -> {});
  }

  public DataPool dataPool(Consumer<DataPool.DataPoolBuilder<?, ?>> customizer) {
    var builder = DataPool.builder().name("datapool-" + nextSeq());
    customizer.accept(builder);
    return dataPoolRepository.save(builder.build());
  }

  // ---------------------------------------------------------------------------
  // cleanAll — deletes all entities in FK-safe order
  // ---------------------------------------------------------------------------

  /**
   * Deletes all test entities in the correct order (respecting FK and join-table constraints).
   *
   * <p>ManyToMany join tables are owned by: Pipeline (pipeline_data_sources), Group
   * (group_members), Role (role_permissions). The owning side must be deleted before the inverse
   * side.
   */
  public void cleanAll() {
    assignmentRepository.deleteAll();
    layerRepository.deleteAll();
    styleRepository.deleteAll();
    dataSinkRepository.deleteAll();
    pipelineRepository.deleteAll();
    dataSetRepository.deleteAll();
    dataSourceRepository.deleteAll();
    dataStructureVersionRepository.deleteAll();
    dataStructureRepository.deleteAll();
    dataPoolRepository.deleteAll();
    groupRepository.deleteAll();
    roleRepository.deleteAll();
    userRepository.deleteAll();
  }
}
