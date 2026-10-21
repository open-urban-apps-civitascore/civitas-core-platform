package de.civitascore.portal.service;

import de.civitascore.configadapter.model.dataset.CoreUrn;
import de.civitascore.configadapter.model.dataset.NgsiLdCoreTerms;
import de.civitascore.portal.configuration.NgsiLdProperties;
import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.model.datasink.FrostSinkPort;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.security.ScopeAccessAuthorizer;
import de.civitascore.portal.service.removal.DataSinkChange;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.removal.RemovalNotConfirmedException;
import de.civitascore.portal.service.removal.UnconfirmedRemoval;
import de.civitascore.portal.service.validation.NotificationAllowlistPattern;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for managing {@link DataSink} entities. A DataSink belongs directly to a {@link DataSet};
 * its {@link de.civitascore.portal.model.entity.Pipeline Pipeline} link is optional and managed by
 * {@link PipelineService} when a Pipeline declares the DataSink in its {@code dataSinkIds}. The
 * type-specific configuration document lives in the Model Forge registry, pinned by the sink's
 * {@code configurationUrn}.
 *
 * <p>Only {@link DataSinkState#ACTIVE} sinks are visible: a sink pending unprovision is not found.
 */
@Slf4j
@Service
public class DataSinkService extends DataSetOwnedService<DataSink, DataSinkInputDTO> {

  /**
   * ASCII-only keeps Java's {@code equalsIgnoreCase} in the uniqueness check from disagreeing with
   * Postgres' own case folding about which two names denote one table.
   */
  private static final Pattern TABLE_NAME_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

  /**
   * PostgreSQL truncates a longer identifier instead of rejecting it, which would silently detach
   * the sink from the table it names.
   */
  private static final int MAX_TABLE_NAME_LENGTH = 63;

  /** An NGSI-LD entity type is a short term that is part of every entity ID. */
  private static final Pattern ENTITY_TYPE_PATTERN = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,62}");

  private static final int MAX_ALLOWLIST_PATTERNS = NotificationAllowlistPattern.MAX_PATTERNS;

  private static final String ENTITY_TYPE = "entityType";
  private static final String NOTIFICATION_ALLOWLIST = "notificationAllowlist";

  private final DataSinkRepository dataSinkRepository;
  private final DataSinkMapper dataSinkMapper;
  private final DataSetRepository dataSetRepository;
  private final DataStructureVersionRepository dataStructureVersionRepository;
  private final ModelRegistryGateway modelRegistryGateway;
  private final ScopeAccessAuthorizer scopeAccessAuthorizer;
  private final NgsiLdProperties ngsiLdProperties;
  private final DataSinkRemovalService dataSinkRemovalService;
  private final DataSinkTableNames dataSinkTableNames;

  public DataSinkService(
      DataSinkRepository dataSinkRepository,
      DataSinkMapper dataSinkMapper,
      DataSetRepository dataSetRepository,
      DataStructureVersionRepository dataStructureVersionRepository,
      ModelRegistryGateway modelRegistryGateway,
      ScopeAccessAuthorizer scopeAccessAuthorizer,
      DataSetMutationGuard dataSetMutationGuard,
      NgsiLdProperties ngsiLdProperties,
      DataSinkRemovalService dataSinkRemovalService,
      DataSinkTableNames dataSinkTableNames) {
    super(dataSetMutationGuard);
    this.dataSinkRepository = dataSinkRepository;
    this.dataSinkMapper = dataSinkMapper;
    this.dataSetRepository = dataSetRepository;
    this.dataStructureVersionRepository = dataStructureVersionRepository;
    this.modelRegistryGateway = modelRegistryGateway;
    this.scopeAccessAuthorizer = scopeAccessAuthorizer;
    this.ngsiLdProperties = ngsiLdProperties;
    this.dataSinkRemovalService = dataSinkRemovalService;
    this.dataSinkTableNames = dataSinkTableNames;
  }

  /**
   * A new NGSI_LD sink needs the NGSI-LD feature. Existing NGSI_LD sinks stay readable and editable
   * when the feature is off.
   */
  @Override
  protected DataSinkInputDTO preProcessCreateInput(DataSinkInputDTO input) {
    if (input.getDataSinkType() == DataSinkType.NGSI_LD && !ngsiLdProperties.enabled()) {
      throw new InvalidInputException(
          "DataSink",
          "dataSinkType",
          "NGSI-LD is not enabled on this platform; an NGSI_LD data sink cannot be created");
    }
    return super.preProcessCreateInput(input);
  }

  @Override
  protected DataSinkRepository getRepository() {
    return dataSinkRepository;
  }

  @Override
  protected DataSinkMapper getMapper() {
    return dataSinkMapper;
  }

  @Override
  protected String getEntityName() {
    return DataSink.class.getSimpleName();
  }

  @Override
  public Optional<DataSink> findById(UUID id) {
    return dataSinkRepository.findByIdWithRelations(id).filter(DataSink::isActive);
  }

  @Override
  protected Specification<DataSink> preProcessQuery(
      Specification<DataSink> spec, Pageable pageable) {
    Specification<DataSink> active =
        (root, query, cb) -> cb.equal(root.get("state"), DataSinkState.ACTIVE);
    return super.preProcessQuery(spec == null ? active : spec.and(active), pageable);
  }

  /**
   * Rejects attempts to change the immutable {@code dataSinkType} of an existing DataSink. Runs for
   * both PUT and PATCH; a PATCH that omits {@code dataSinkType} carries the entity's current type
   * forward via the assembler and passes this check.
   *
   * @throws InvalidInputException if the incoming type differs from the persisted type
   */
  @Override
  protected DataSinkInputDTO preProcessUpdateInput(
      DataSinkInputDTO input, DataSink existingEntity) {
    DataSinkInputDTO guarded = super.preProcessUpdateInput(input, existingEntity);
    if (guarded.getDataSinkType() != null
        && guarded.getDataSinkType() != existingEntity.getDataSinkType()) {
      throw new InvalidInputException(
          getEntityName(), existingEntity.getId(), "dataSinkType cannot be changed after creation");
    }
    guardProvisionedStorageChange(guarded, existingEntity);
    return guarded;
  }

  /**
   * A release only creates a sink's storage and never replaces it. A changed {@code tableName} or
   * {@code element} on a provisioned POSTGIS sink would therefore leave its table behind, so such a
   * change is refused outright. On a provisioned FROST sink it requires {@code
   * confirmDataLoss=true}. On a provisioned NGSI_LD sink only a changed {@code entityType} requires
   * it: the entities stay in the broker, so a changed {@code element} alone loses no data. The
   * current configuration is read back from the Model Forge registry; comparing the versioned
   * {@code element} URN is enough because its content is immutable.
   */
  private void guardProvisionedStorageChange(DataSinkInputDTO input, DataSink existingEntity) {
    boolean postgis = existingEntity.getDataSinkType() == DataSinkType.POSTGIS;
    if (!existingEntity.isProvisioned() || (!postgis && input.isConfirmDataLoss())) {
      return;
    }

    Map<String, Object> incoming = input.getConfiguration();
    if (incoming == null) {
      return;
    }
    Map<String, Object> current =
        existingEntity.getConfigurationUrn() == null
            ? null
            : modelRegistryGateway
                .fetchPayload(existingEntity.getConfigurationUrn())
                .map(ModelRegistryGateway.RegistryDocument::content)
                .orElse(null);

    boolean ngsiLd = existingEntity.getDataSinkType() == DataSinkType.NGSI_LD;
    boolean storageChange =
        ngsiLd
            ? fieldChanged(incoming, current, ENTITY_TYPE)
            : fieldChanged(incoming, current, "tableName")
                || fieldChanged(incoming, current, "element");
    if (!storageChange) {
      return;
    }
    if (postgis) {
      throw new ResourceInUseException(
          getEntityName(),
          existingEntity.getId(),
          "DataSink is provisioned; its table name and data structure can no longer change."
              + " Create a new DataSink and attach it to the Pipeline instead");
    }
    // An NGSI_LD sink has no table: the next release deletes the entities of the old type.
    String effect =
        ngsiLd
            ? "The entities of the old type are deleted at the next release"
            : "This change rebuilds the sink's table and discards all stored data";
    throw new RemovalNotConfirmedException(
        existingEntity.getDataSet().getId(),
        UnconfirmedRemoval.storedDataOf(existingEntity),
        effect + "; set confirmDataLoss=true to proceed");
  }

  private static boolean fieldChanged(
      Map<String, Object> incoming, Map<String, Object> current, String key) {
    Object newValue = incoming.get(key);
    Object oldValue = current == null ? null : current.get(key);
    return !Objects.equals(String.valueOf(newValue), String.valueOf(oldValue));
  }

  /**
   * Resolves the parent dataset, validates the type-specific configuration and stores it in the
   * Model Forge registry, mirroring the assigned pin onto the shell.
   *
   * @throws ResourceNotFoundException if the dataset is not found
   * @throws InvalidInputException if the configuration is invalid for the given type
   */
  @Override
  protected DataSink postConvertToEntity(DataSink entity, DataSinkInputDTO input) {
    DataSet dataSet =
        Optional.ofNullable(input.getDataSetId())
            .flatMap(dataSetRepository::findById)
            .orElseThrow(() ->
                new ResourceNotFoundException(DataSet.class.getSimpleName(), input.getDataSetId()));
    entity.setDataSet(dataSet);

    validateConfiguration(input.getDataSinkType(), input.getConfiguration());
    if (entity.getId() != null) {
      storeConfigurationInRegistry(entity, input);
    }

    return super.postConvertToEntity(entity, input);
  }

  @Override
  protected DataSink preSave(DataSink entity) {
    validateUniquePostgisTableName(entity, false);
    validateUniqueNgsiLdEntityType(entity);
    return super.preSave(entity);
  }

  /**
   * Stores the configuration of a new sink and checks its table name, which {@link #preSave} could
   * not: the name lives in the stored configuration.
   */
  @Override
  protected DataSink postCreate(DataSink saved, DataSinkInputDTO input) {
    storeConfigurationInRegistry(saved, input);
    validateUniquePostgisTableName(saved, true);
    validateUniqueNgsiLdEntityType(saved);
    return super.postCreate(saved, input);
  }

  /**
   * The dataset's POSTGIS sinks share one schema, so one {@code tableName} is one physical table.
   */
  private void validateUniquePostgisTableName(DataSink entity, boolean created) {
    if (entity.getDataSinkType() != DataSinkType.POSTGIS) {
      return;
    }
    String tableName = dataSinkTableNames.of(entity);
    if (tableName == null) {
      return;
    }

    dataSinkRepository.findByDataSetId(entity.getDataSet().getId()).stream()
        .filter(sibling -> !Objects.equals(sibling.getId(), entity.getId()))
        .filter(sibling -> sibling.getDataSinkType() == DataSinkType.POSTGIS)
        .filter(sibling -> tableName.equalsIgnoreCase(dataSinkTableNames.of(sibling)))
        .findFirst()
        .ifPresent(sibling -> {
          throw new UniqueConstraintViolationException(
              duplicateTableNameMessage(sibling, created, tableName));
        });
  }

  /**
   * An update carries the stored {@code tableName} forward when the request does not mention it, so
   * a sink that already collides is rejected by a request that changed nothing about its name. That
   * reads as a bug in the request unless the message points at the stored value.
   */
  private static String duplicateTableNameMessage(
      DataSink sibling, boolean created, String tableName) {
    if (sibling.getState() == DataSinkState.PENDING_UNPROVISION) {
      return "A removed POSTGIS DataSink of this dataset keeps tableName '%s' until the next"
              .formatted(tableName)
          + " release drops its table; choose another tableName or release the dataset first";
    }
    if (created) {
      return "Another POSTGIS DataSink of this dataset already uses tableName '%s';"
              .formatted(tableName)
          + " they would share one physical table";
    }
    return "This DataSink's tableName '%s' is already used by another POSTGIS DataSink of this"
            .formatted(tableName)
        + " dataset; rename it to change this sink";
  }

  /** A text field of the sink's registry-stored configuration; null when there is none. */
  private String storedStringOf(DataSink sink, String key) {
    if (sink.getConfigurationUrn() == null) {
      return null;
    }
    return modelRegistryGateway
        .fetchPayload(sink.getConfigurationUrn())
        .map(ModelRegistryGateway.RegistryDocument::content)
        .map(content -> content.get(key))
        .filter(String.class::isInstance)
        .map(String.class::cast)
        .orElse(null);
  }

  /**
   * The entity IDs of a dataset carry the dataset and the entity type, so an entity type names one
   * set of entities of the dataset. Two sinks with one entity type would write into the same
   * entities.
   */
  private void validateUniqueNgsiLdEntityType(DataSink entity) {
    if (entity.getDataSinkType() != DataSinkType.NGSI_LD) {
      return;
    }
    String entityType = storedStringOf(entity, ENTITY_TYPE);
    if (entityType == null) {
      return;
    }

    dataSinkRepository.findByDataSetId(entity.getDataSet().getId()).stream()
        .filter(sibling -> !Objects.equals(sibling.getId(), entity.getId()))
        .filter(sibling -> sibling.getDataSinkType() == DataSinkType.NGSI_LD)
        .filter(sibling -> entityType.equals(storedStringOf(sibling, ENTITY_TYPE)))
        .findFirst()
        .ifPresent(
            _ -> {
              throw new UniqueConstraintViolationException(
                  "Another NGSI_LD DataSink of this dataset already uses entityType '%s'"
                      .formatted(entityType));
            });
  }

  /**
   * Stores the validated configuration in the Model Forge registry (kind {@code DATA_SINK}) and
   * mirrors the assigned pin onto the shell. Every DataSink — including a passthrough FROST sink
   * whose only content is its {@code connectionType} — is a first-class CORE DataSink artifact that
   * pipelines reference by {@code sinkRef}, so it always owns a {@code configurationUrn}. A {@code
   * null} configuration (a metadata-only update that does not touch the config) keeps the existing
   * pin untouched; an empty configuration still stores the stamped {@code connectionType} (all a
   * FROST sink needs). The {@code element} URN soft reference is preserved verbatim inside the
   * stored payload, where Model Forge records it as a {@code datasink-element} dependency edge onto
   * the referenced model.
   *
   * @param entity the data sink entity
   * @param input the input DTO carrying the configuration
   */
  private void storeConfigurationInRegistry(DataSink entity, DataSinkInputDTO input) {
    Map<String, Object> configuration = input.getConfiguration();
    DataSinkType type = input.getDataSinkType();
    // No configuration and no type to identify the sink → nothing to store (clear the pin). A null
    // configuration with a known type is a metadata-only update: keep the existing pin.
    if (type == null) {
      entity.setConfigurationUrn(null);
      return;
    }
    if (configuration == null) {
      return;
    }
    // The host supplies only content: the connectionType (from the sink type) plus any
    // type-specific
    // fields. Model Forge owns the artifact's self-description — it stamps $schema and id on every
    // write (see EmbeddedModelForgeOperations.saveArtifact) so the stored payload satisfies
    // datasink.schema.json. isUnchanged's comparable() ignores those stamps, so re-versions only
    // mint when a real field changed.
    Map<String, Object> payload = new LinkedHashMap<>(configuration);
    payload.put("connectionType", type.name().toLowerCase(Locale.ROOT));
    if (entity.getConfigurationUrn() != null
        && modelRegistryGateway.isUnchanged(entity.getConfigurationUrn(), payload, null)) {
      // Unchanged configuration keeps the existing pin — no new registry version.
      return;
    }
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storePayload(
            PayloadKind.DATA_SINK,
            Optional.ofNullable(entity.getConfigurationLogicalUrn()),
            entity.getId(),
            deriveArtifactName(input, configuration),
            payload,
            null);
    if (entity.getConfigurationLogicalUrn() == null) {
      entity.setConfigurationLogicalUrn(pin.logicalUrn());
    }
    entity.setConfigurationUrn(pin.versionedUrn());
  }

  /**
   * Derives a readable registry display name for the sink configuration: the POSTGIS table name
   * when present, otherwise the sink type.
   */
  private static String deriveArtifactName(DataSinkInputDTO input, Map<String, Object> config) {
    if (config.get("tableName") instanceof String tableName && !tableName.isBlank()) {
      return tableName;
    }
    return input.getDataSinkType() != null
        ? input.getDataSinkType().name().toLowerCase() + "-sink"
        : "datasink";
  }

  /** Does not confirm data loss; see {@link #deleteById(UUID, boolean)}. */
  @Override
  @Transactional
  public void deleteById(UUID id) {
    deleteById(id, false);
  }

  /**
   * {@link #deleteById(UUID, boolean)} for an entity of the dataset in the path.
   *
   * @throws ResourceNotFoundException if the entity does not exist or belongs to another dataset
   */
  @Transactional
  public void delete(UUID dataSetId, UUID id, boolean confirmDataLoss) {
    findOwned(dataSetId, id);
    deleteById(id, confirmDataLoss);
  }

  /**
   * Deletes the DataSink with its Layers, and with the APIs it is the last backing DataSink of (see
   * {@link DataSinkRemovalService}). A provisioned DataSink stays as PENDING_UNPROVISION until the
   * next release removes its storage.
   *
   * @param confirmDataLoss whether the caller accepts that stored data goes
   * @throws ResourceInUseException if a Pipeline still links the DataSink
   * @throws RemovalNotConfirmedException if the delete removes stored data and {@code
   *     confirmDataLoss} is not set
   */
  @Transactional
  public void deleteById(UUID id, boolean confirmDataLoss) {
    DataSink sink = preProcessDelete(id);
    dataSinkRemovalService.apply(
        dataSinkRemovalService.prepare(DataSinkChange.deleteDataSink(sink), confirmDataLoss));
  }

  private void validateConfiguration(DataSinkType type, Map<String, Object> config) {
    switch (type) {
      case FROST -> validateFrostConfiguration(config);
      case POSTGIS -> validatePostgisConfiguration(config);
      case NGSI_LD -> validateNgsiLdConfiguration(config);
    }
  }

  /** The keys an NGSI_LD configuration may carry. */
  private static final Set<String> NGSI_LD_CONFIGURATION_KEYS =
      Set.of("element", ENTITY_TYPE, NOTIFICATION_ALLOWLIST);

  /**
   * An NGSI_LD configuration names the data structure of the entities and their entity type, and
   * can carry the notification allowlist.
   */
  private void validateNgsiLdConfiguration(Map<String, Object> config) {
    if (config == null) {
      throw new InvalidInputException(
          "DataSink", "configuration", "NGSI-LD sinks require a non-null configuration");
    }
    if (!NGSI_LD_CONFIGURATION_KEYS.containsAll(config.keySet())) {
      throw new InvalidInputException(
          "DataSink",
          "configuration",
          "NGSI-LD sinks accept only the keys " + NGSI_LD_CONFIGURATION_KEYS);
    }
    if (!(config.get(ENTITY_TYPE) instanceof String entityType)
        || !ENTITY_TYPE_PATTERN.matcher(entityType).matches()) {
      throw new InvalidInputException(
          "DataSink",
          "configuration.entityType",
          "entityType is required, must start with a letter and contain only letters, digits and"
              + " underscores, at most 63 characters");
    }
    if (NgsiLdCoreTerms.isCoreTerm(entityType)) {
      // W-4: the NGSI-LD core context defines the name and would give the type its own IRI.
      throw new InvalidInputException(
          "DataSink",
          "configuration.entityType",
          "entityType '%s' is a term of the NGSI-LD core context; choose another name"
              .formatted(entityType));
    }
    if (config.get("element") == null) {
      throw new InvalidInputException(
          "DataSink", "configuration.element", "element is required for NGSI-LD sinks");
    }
    requireExistingElement(config.get("element"));
    if (config.containsKey(NOTIFICATION_ALLOWLIST)) {
      validateNotificationAllowlist(config.get(NOTIFICATION_ALLOWLIST));
    }
  }

  private static void validateNotificationAllowlist(Object allowlist) {
    if (allowlist == null) {
      return;
    }
    if (!(allowlist instanceof List<?> patterns) || patterns.size() > MAX_ALLOWLIST_PATTERNS) {
      throw new InvalidInputException(
          "DataSink",
          "configuration.notificationAllowlist",
          "notificationAllowlist must be a list of at most "
              + MAX_ALLOWLIST_PATTERNS
              + " URL patterns");
    }
    for (int i = 0; i < patterns.size(); i++) {
      Optional<String> problem =
          patterns.get(i) instanceof String pattern
              ? NotificationAllowlistPattern.problemOf(pattern)
              : Optional.of("must be a string");
      if (problem.isPresent()) {
        String field = "notificationAllowlist[" + i + "]";
        throw new InvalidInputException(
            "DataSink", "configuration." + field, field + " " + problem.get());
      }
    }
  }

  /** The keys a FROST configuration may carry. */
  private static final Set<String> FROST_CONFIGURATION_KEYS = Set.of("port", "element");

  /**
   * A FROST configuration holds the port the sink writes through and, when a Mapping feeds it, the
   * element URN of that Mapping's target structure. Any other key would silently be dropped by the
   * deploy engine.
   *
   * <p>An empty configuration stays valid: the editor creates the node before the modeller picks a
   * port. What a missing port costs is decided at publish time — a Dataset does not release without
   * one.
   */
  private void validateFrostConfiguration(Map<String, Object> config) {
    if (config == null || config.isEmpty()) {
      return;
    }
    if (!FROST_CONFIGURATION_KEYS.containsAll(config.keySet())) {
      throw new InvalidInputException(
          "DataSink",
          "configuration",
          "FROST sinks accept only a port and an optional element URN");
    }
    if (config.containsKey("port")) {
      requireKnownPort(config.get("port"));
    }
    if (config.containsKey("element")) {
      requireExistingElement(config.get("element"));
    }
  }

  /**
   * The port names the closed set. An unknown one must not reach the deploy engine, where it
   * becomes a processor property.
   */
  private void requireKnownPort(Object port) {
    if (!(port instanceof String label)) {
      throw new InvalidInputException(
          "DataSink", "configuration.port", "The port must be one of: " + FrostSinkPort.labels());
    }
    try {
      FrostSinkPort.of(label);
    } catch (IllegalArgumentException e) {
      throw new InvalidInputException(
          "DataSink",
          "configuration.port",
          "Unknown port '" + label + "'. It must be one of: " + FrostSinkPort.labels());
    }
  }

  private void validatePostgisConfiguration(Map<String, Object> config) {
    if (config == null) {
      throw new InvalidInputException(
          "DataSink", "configuration", "POSTGIS sinks require a non-null configuration");
    }

    Object tableNameRaw = config.get("tableName");
    if (!(tableNameRaw instanceof String tableName) || tableName.isBlank()) {
      throw new InvalidInputException(
          "DataSink", "configuration.tableName", "tableName is required for POSTGIS sinks");
    }
    if (!TABLE_NAME_PATTERN.matcher(tableName).matches()) {
      throw new InvalidInputException(
          "DataSink",
          "configuration.tableName",
          "tableName must start with a letter or underscore and contain only letters, digits and"
              + " underscores");
    }
    if (tableName.length() > MAX_TABLE_NAME_LENGTH) {
      throw new InvalidInputException(
          "DataSink",
          "configuration.tableName",
          "tableName must be at most " + MAX_TABLE_NAME_LENGTH + " characters");
    }

    Object elementRaw = config.get("element");
    if (elementRaw == null) {
      throw new InvalidInputException(
          "DataSink", "configuration.element", "element is required for POSTGIS sinks");
    }
    requireExistingElement(elementRaw);
  }

  /**
   * Validates the {@code element} soft reference: it must be a CORE URN pinned to a SemVer version,
   * the form the deployment accepts ({@link CoreUrn}), and resolve to an existing model (Element)
   * in the registry. Model Forge tracks this URN as a {@code datasink-element} dependency edge when
   * the configuration is stored, which is what the in-use guard on {@code DataStructureVersion}
   * queries.
   */
  private void requireExistingElement(Object elementRaw) {
    if (!(elementRaw instanceof String urn) || !CoreUrn.isValid(urn)) {
      throw new InvalidInputException(
          "DataSink", "configuration.element", "element must be a CORE URN pinned to a version");
    }
    if (modelRegistryGateway.fetchModel(urn).isEmpty()) {
      throw referencedStructureNotAvailable();
    }
    authorizeReferencedStructure(urn);
  }

  /**
   * Authorizes the caller against the DataStructure that owns the referenced {@code element} URN.
   *
   * <p>The sink's {@code element} is a versioned CORE {@code :element:} or {@code :datastructure:}
   * URN (the mapping's target structure). Its UUID is the id of the owning portal DataStructure,
   * which must hold at least one version. The DataStructure is DATASTRUCTURE-scoped, which the
   * DATASET-typed route header cannot cover — so DataSinkService authorizes the reference here,
   * because DataSinkController applies no scope filter. A URN that resolves to no known
   * DataStructure and an unauthorized one must yield the SAME outward failure, otherwise the
   * difference is an existence oracle over structure URNs; both raise the identical "not available"
   * 400 and the real denial is logged by {@link ScopeAccessAuthorizer} for audit.
   */
  private void authorizeReferencedStructure(String elementUrn) {
    UUID dataStructureId =
        modelRegistryGateway
            .modelIdOf(elementUrn)
            .filter(dataStructureVersionRepository::existsByDataStructure_Id)
            .orElseThrow(this::referencedStructureNotAvailable);
    try {
      scopeAccessAuthorizer.authorizeReferences(ScopeType.DATASTRUCTURE, Set.of(dataStructureId));
    } catch (AccessDeniedException e) {
      throw referencedStructureNotAvailable();
    }
  }

  private InvalidInputException referencedStructureNotAvailable() {
    return new InvalidInputException(
        "DataSink", "configuration.element", "Referenced DataStructure is not available");
  }
}
