package de.civitascore.portal.service;

import de.civitascore.portal.configuration.NgsiLdProperties;
import de.civitascore.portal.mapper.DataSetMapper;
import de.civitascore.portal.messaging.saga.DataSetSagaPublisher;
import de.civitascore.portal.messaging.saga.SagaResultPayload;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.embedded.ReleasableStatus;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.input.DataSetInputDTO;
import de.civitascore.portal.model.input.DataSetMetaInputDTO;
import de.civitascore.portal.model.input.DataSetMoveInputDTO;
import de.civitascore.portal.model.input.NamedApiInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataPoolRepository;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.repository.specification.ScopeFilteringSpecification;
import de.civitascore.portal.security.AllowedScopes;
import de.civitascore.portal.security.AssignmentChangeAuthorizer;
import de.civitascore.portal.security.RequestFactPointers;
import de.civitascore.portal.security.RequestFactsVerifier;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.validation.DataSourceDatapoolScopeValidator;
import de.civitascore.portal.service.validation.NotificationAllowlistPattern;
import de.civitascore.portal.service.validation.PipelineClosureValidator;
import de.civitascore.portal.util.DataSetNotEditableException;
import de.civitascore.portal.util.DataSetPoolChangedException;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.SagaInFlightException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.owasp.encoder.Encode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for managing {@link DataSet} entities through their full lifecycle: DRAFT, READY, and
 * AVAILABLE. Orchestrates staging (DRAFT → READY: validating pipeline configuration), releasing
 * (READY → AVAILABLE: triggering infrastructure provisioning via sagas), and the corresponding
 * reverse operations (unstage, unrelease). Handles saga completion and failure callbacks to
 * reconcile dataset state.
 */
@Slf4j
@Service
public class DataSetService
    extends ReleasableDataEntityService<DataSet, DataSetInputDTO, DataSetMetaInputDTO> {

  // Stable identifiers for drift events emitted by applyInfrastructureResult.
  private static final String DRIFT_ORPHAN_SLUGS = "orphan-slugs";
  private static final String DRIFT_UNPROVISIONED_SLUGS = "unprovisioned-slugs";
  private static final String DRIFT_REPLACED_ROUTEID = "replaced-routeid";
  private static final String DRIFT_UNEXPECTED_ROUTEIDS = "unexpected-routeids";
  private static final String DRIFT_UNKNOWN_DASHBOARD = "unknown-dashboard";
  private static final String DRIFT_FOREIGN_DASHBOARD = "foreign-dashboard";

  private final DataSetRepository dataSetRepository;
  private final DataSinkRepository dataSinkRepository;
  private final LayerRepository layerRepository;
  private final DataSetMapper dataSetMapper;
  private final DataPoolRepository dataPoolRepository;
  private final DashboardRepository dashboardRepository;

  private final AssignmentFactory assignmentFactory;
  private final AssignmentChangeAuthorizer assignmentChangeAuthorizer;

  private final DataSetSagaPublisher sagaPublisher;

  private final PipelineRuntimeStatusService pipelineRuntimeStatusService;

  private final ObjectProvider<AllowedScopes> allowedScopesProvider;

  private final RequestFactsVerifier requestFactsVerifier;
  private final AuditorAware<UUID> auditorAware;

  private final DataSourceDatapoolScopeValidator datapoolScopeValidator;
  private final ModelRegistryGateway modelRegistryGateway;
  private final PipelineClosureValidator pipelineClosureValidator;

  private final DataSetMutationGuard dataSetMutationGuard;
  private final NgsiLdProperties ngsiLdProperties;
  private final DataSinkRemovalService dataSinkRemovalService;
  private final DashboardAccessSyncService dashboardAccessSyncService;
  private final DashboardCleanupService dashboardCleanupService;

  public DataSetService(
      DataSetRepository dataSetRepository,
      DataSinkRepository dataSinkRepository,
      LayerRepository layerRepository,
      DataSetMapper dataSetMapper,
      DataPoolRepository dataPoolRepository,
      DashboardRepository dashboardRepository,
      AssignmentFactory assignmentFactory,
      AssignmentChangeAuthorizer assignmentChangeAuthorizer,
      DataSetSagaPublisher sagaPublisher,
      PipelineRuntimeStatusService pipelineRuntimeStatusService,
      ObjectProvider<AllowedScopes> allowedScopesProvider,
      RequestFactsVerifier requestFactsVerifier,
      AuditorAware<UUID> auditorAware,
      DataSourceDatapoolScopeValidator datapoolScopeValidator,
      ModelRegistryGateway modelRegistryGateway,
      DataSetMutationGuard dataSetMutationGuard,
      PipelineClosureValidator pipelineClosureValidator,
      NgsiLdProperties ngsiLdProperties,
      DataSinkRemovalService dataSinkRemovalService,
      DashboardAccessSyncService dashboardAccessSyncService,
      DashboardCleanupService dashboardCleanupService) {
    this.dataSetRepository = dataSetRepository;
    this.dataSinkRepository = dataSinkRepository;
    this.layerRepository = layerRepository;
    this.dataSetMapper = dataSetMapper;
    this.dataPoolRepository = dataPoolRepository;
    this.dashboardRepository = dashboardRepository;
    this.assignmentFactory = assignmentFactory;
    this.assignmentChangeAuthorizer = assignmentChangeAuthorizer;
    this.sagaPublisher = sagaPublisher;
    this.pipelineRuntimeStatusService = pipelineRuntimeStatusService;
    this.allowedScopesProvider = allowedScopesProvider;
    this.requestFactsVerifier = requestFactsVerifier;
    this.auditorAware = auditorAware;
    this.datapoolScopeValidator = datapoolScopeValidator;
    this.modelRegistryGateway = modelRegistryGateway;
    this.dataSetMutationGuard = dataSetMutationGuard;
    this.pipelineClosureValidator = pipelineClosureValidator;
    this.ngsiLdProperties = ngsiLdProperties;
    this.dataSinkRemovalService = dataSinkRemovalService;
    this.dashboardAccessSyncService = dashboardAccessSyncService;
    this.dashboardCleanupService = dashboardCleanupService;
  }

  /** OPA decided on the body's pool; the dataset is created in exactly that pool. */
  @Override
  protected DataSetInputDTO preProcessCreateInput(DataSetInputDTO input) {
    requestFactsVerifier.requireUuid(RequestFactPointers.DATAPOOL_ID, input.getDatapoolId());
    return super.preProcessCreateInput(input);
  }

  /**
   * Re-asserts the DataSource→DataPool scope rule for every DataSource across the dataset's
   * existing pipelines against {@code dataPool}. The rule is enforced at pipeline-write time
   * against the pool the dataset had then. A move checks the target pool, and staging and release
   * check the current one, so a dataset is never released with an out-of-scope DataSource.
   *
   * @param dataSet the dataset whose pipelines' DataSources are checked
   * @param dataPool the pool to check them against, {@code null} for none
   * @throws de.civitascore.portal.util.DataSourceScopeViolationException if any is out of scope
   */
  private void revalidatePipelineDataSourcesAgainstPool(DataSet dataSet, DataPool dataPool) {
    Set<DataSource> dataSources =
        dataSet.getPipelines().stream()
            .flatMap(p -> p.getDataSources() == null ? Stream.empty() : p.getDataSources().stream())
            .collect(Collectors.toSet());
    if (!dataSources.isEmpty()) {
      datapoolScopeValidator.validate(dataSources, dataPool);
    }
  }

  @Override
  protected DataSetRepository getRepository() {
    return dataSetRepository;
  }

  @Override
  protected DataSetMapper getMapper() {
    return dataSetMapper;
  }

  @Override
  protected String getEntityName() {
    return DataSet.class.getSimpleName();
  }

  @Override
  protected AssignmentFactory getAssignmentFactory() {
    return assignmentFactory;
  }

  @Override
  protected AssignmentChangeAuthorizer getAssignmentChangeAuthorizer() {
    return assignmentChangeAuthorizer;
  }

  @Override
  protected ObjectProvider<AllowedScopes> getAllowedScopes() {
    return allowedScopesProvider;
  }

  @Override
  protected Specification<DataSet> scopeSpecification(AllowedScopes scopes) {
    return ScopeFilteringSpecification.dataSetByScopeOrPool(
        scopes.getScopeIds(), scopes.getPoolIds());
  }

  @Override
  protected ReleasableStatus getEntityStatus(DataSet entity) {
    return entity.getDataSetStatus();
  }

  @Override
  protected void setEntityStatus(DataSet entity, ReleasableStatus status) {
    entity.setDataSetStatus((DataSetStatus) status);
  }

  @Override
  protected ReleasableStatus getDraftStatus() {
    return DataSetStatus.DRAFT;
  }

  @Override
  protected ReleasableStatus getAvailableStatus() {
    return DataSetStatus.AVAILABLE;
  }

  /**
   * Reconciles the entity's {@code namedApis} collection with the incoming input. A {@code null}
   * input list means "field omitted from the patch body" — leave the entity untouched. An empty
   * list clears the collection. A non-empty list is the new source of truth: entries are matched by
   * slug; existing rows are updated in place (preserving {@code id} and {@code routeId}, both of
   * which are server-managed), entries with new slugs are added, and entries whose slug is absent
   * from the input are removed (orphan removal).
   *
   * <p>The in-place update avoids the orphan-removal + unique-constraint flush-order foot-gun: a
   * DELETE+INSERT of a row with the same {@code (dataset_id, slug)} pair in the same flush would
   * violate {@code uk_named_api_dataset_slug}.
   */
  @Override
  protected DataSet postConvertToEntity(DataSet entity, DataSetInputDTO input) {
    // Sets the pool on create.
    if (input.getDatapoolId() != null && !input.getDatapoolId().equals(poolIdOf(entity))) {
      entity.setDataPool(findDataPool(input.getDatapoolId()));
    }

    List<NamedApiInputDTO> incoming = input.getNamedApis();
    if (incoming != null) {
      // Validate slug uniqueness up front (before touching the entity): two NamedApi rows with the
      // same slug would otherwise hit the DB unique constraint as an opaque 500, and the slug is
      // the
      // per-named-API route key, so duplicates are ambiguous downstream. Fail with a business 400.
      Set<String> incomingSlugs = new HashSet<>();
      for (NamedApiInputDTO dto : incoming) {
        if (!incomingSlugs.add(dto.getSlug())) {
          throw new InvalidInputException(
              "namedApis",
              entity.getId(),
              "Duplicate named-API slug '"
                  + dto.getSlug()
                  + "' — named-API slugs must be unique within a dataset");
        }
      }
      requireApiCardinality(entity, incoming);
      rejectSubscriptionsOnOtherStandards(entity, incoming);
      rejectWritesOnOtherStandards(entity, incoming);
      validateNotificationAllowlists(entity, incoming);
      Map<String, NamedApi> existingBySlug = new HashMap<>();
      for (NamedApi api : entity.getNamedApis()) {
        existingBySlug.put(api.getSlug(), api);
      }
      rejectNewNgsiLdApiWhenDisabled(entity, incoming, existingBySlug);
      for (NamedApiInputDTO dto : incoming) {
        NamedApi existing = existingBySlug.get(dto.getSlug());
        if (existing == null || existing.getStandard() != dto.getStandard()) {
          requireBackingDataSink(entity, dto.getStandard());
        }
      }
      for (NamedApiInputDTO dto : incoming) {
        NamedApi api = existingBySlug.get(dto.getSlug());
        if (api == null) {
          api = dataSetMapper.toNamedApiEntity(dto);
          api.setNotificationAllowlist(notificationAllowlistOf(dto));
          api.setDataSet(entity);
          entity.getNamedApis().add(api);
        } else {
          api.setName(dto.getName());
          api.setStandard(dto.getStandard());
          api.setVersion(dto.getVersion());
          api.setDescription(dto.getDescription());
          api.setSubscriptionsEnabled(Boolean.TRUE.equals(dto.getSubscriptionsEnabled()));
          api.setWritesEnabled(Boolean.TRUE.equals(dto.getWritesEnabled()));
          api.setNotificationAllowlist(notificationAllowlistOf(dto));
        }
      }
      relinkLayersToPublishingApi(entity, incomingSlugs);
      entity.getNamedApis().removeIf(api -> !incomingSlugs.contains(api.getSlug()));
      cleanUpUnservedLayers(entity);
    }

    if (entity.getId() != null) {
      createManifestIfMissing(entity);
    }
    // Last, so the assignment check sees the resolved pool it inherits permissions through.
    return super.postConvertToEntity(entity, input);
  }

  @Override
  protected DataSet postCreate(DataSet saved, DataSetInputDTO input) {
    createManifestIfMissing(saved);
    return super.postCreate(saved, input);
  }

  /**
   * A DataSet is backed by a Model Forge manifest artifact its members are linked into (pipelines,
   * and transitively their sources/sinks/mappings/structures). It is created once, when no manifest
   * is pinned yet; its title mirrors the dataset name. It also carries the static name of the
   * dataset: the name of its SQL schema, generated here once from the first name. It stays the same
   * after a rename. Model Forge validates it.
   */
  private void createManifestIfMissing(DataSet entity) {
    if (entity.getManifestLogicalUrn() == null) {
      if ((entity.getStaticName() == null || entity.getStaticName().isBlank())
          && entity.getName() != null
          && !entity.getName().isBlank()) {
        entity.setStaticName(
            DataSetStaticNames.generate(entity.getName(), entity.getId(), dataSetRepository));
      }
      ModelRegistryGateway.ModelPin pin =
          modelRegistryGateway.createDataSetManifest(
              entity.getId(), entity.getName(), entity.getStaticName());
      entity.setManifestLogicalUrn(pin.logicalUrn());
    }
  }

  /**
   * Datasets from before the limit can exceed it; they can still save their APIs.
   *
   * @throws InvalidInputException if the input names more APIs of a standard than a dataset can
   *     have, and more than the dataset has now
   */
  private void requireApiCardinality(DataSet entity, List<NamedApiInputDTO> incoming) {
    Map<ApiStandard, Long> counts =
        incoming.stream()
            .collect(Collectors.groupingBy(NamedApiInputDTO::getStandard, Collectors.counting()));
    for (Map.Entry<ApiStandard, Long> entry : counts.entrySet()) {
      ApiStandard standard = entry.getKey();
      long count = entry.getValue();
      long existing =
          entity.getNamedApis().stream().filter(api -> api.getStandard() == standard).count();
      OptionalInt max = NamedApiRules.maxPerDataSet(standard);
      if (max.isPresent() && count > max.getAsInt() && count > existing) {
        throw new InvalidInputException(
            "namedApis",
            entity.getId(),
            "A dataset can expose at most %d %s named API(s); got %d"
                .formatted(max.getAsInt(), standard, count));
      }
    }
  }

  /**
   * An API whose standard is backed by DataSinks can be added only while an active DataSink of a
   * backing type exists; without one, the release would provision a route to nothing.
   *
   * @throws InvalidInputException if no such DataSink exists
   */
  private void requireBackingDataSink(DataSet entity, ApiStandard standard) {
    if (NamedApiRules.isBackedBy(standard, activeDataSinkTypesOf(entity))) {
      return;
    }
    throw new InvalidInputException(
        "namedApis",
        entity.getId(),
        "An %s named API needs an active %s data sink in the dataset; add one first"
            .formatted(standard, joined(NamedApiRules.backingDataSinkTypes(standard))));
  }

  private Set<DataSinkType> activeDataSinkTypesOf(DataSet dataSet) {
    if (dataSet.getId() == null) {
      return Set.of();
    }
    return dataSinkRepository
        .findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE)
        .stream()
        .map(DataSink::getDataSinkType)
        .collect(Collectors.toSet());
  }

  /** An NGSI_LD storage serves an API only once it has an entity type: the guard needs one. */
  private Set<DataSinkType> servableDataSinkTypesOf(DataSet dataSet) {
    return dataSinkRepository
        .findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE)
        .stream()
        .filter(sink ->
            sink.getDataSinkType() != DataSinkType.NGSI_LD || !sink.getEntityTypes().isEmpty())
        .map(DataSink::getDataSinkType)
        .collect(Collectors.toSet());
  }

  private static String joined(Set<DataSinkType> types) {
    return types.stream().map(Enum::name).sorted().collect(Collectors.joining(" or "));
  }

  /**
   * A Layer goes with the API it is linked to. Relinking every Layer to the API that publishes
   * Layers after the reconcile keeps them when that API replaces another under a new slug.
   */
  private void relinkLayersToPublishingApi(DataSet entity, Set<String> incomingSlugs) {
    if (entity.getId() == null) {
      return;
    }
    NamedApiRules.layerPublishingApi(
            entity.getNamedApis().stream()
                .filter(api -> incomingSlugs.contains(api.getSlug()))
                .toList())
        .ifPresent(target ->
            layerRepository
                .findByDataSetId(entity.getId())
                .forEach(layer -> layer.setNamedApi(target)));
  }

  /**
   * Layers are published only through an API that publishes Layers, so once none remains nothing
   * serves them. This also removes Layers that are linked to no API.
   */
  private void cleanUpUnservedLayers(DataSet entity) {
    if (entity.getId() == null) {
      return;
    }
    if (NamedApiRules.layerPublishingApi(entity.getNamedApis()).isEmpty()) {
      int removed = layerRepository.deleteByDataSetId(entity.getId());
      if (removed > 0) {
        // The response is an ordinary 200 on the dataset, so without this the layer rows are gone
        // with no record of it anywhere.
        log.info(
            "Removed {} layer(s) of dataset {}: no named API left to serve them",
            removed,
            entity.getId());
      }
    }
  }

  /**
   * Rejects updates to a dataset that is not editable. For released datasets, use
   * updateReleasedMeta instead.
   *
   * <p>Guards the public entry point rather than {@code preProcessUpdateInput}: the ready- and
   * released-metadata endpoints reach {@code super.update} through {@code updateMetaOf}, and they
   * must keep working on a non-DRAFT dataset.
   *
   * @throws InvalidInputException if {@code datapoolId} is not the dataset's current pool
   * @throws DataSetNotEditableException if the dataset is not in DRAFT
   * @throws SagaInFlightException if a saga is in flight, which a DRAFT dataset still carries while
   *     an unrelease teardown runs
   */
  @Override
  public DataSet update(UUID id, DataSetInputDTO input) {
    DataSet existing = findByIdOrThrow(id);
    requireCurrentPool(existing, input);
    dataSetMutationGuard.requireMutable(existing);
    return super.update(id, input);
  }

  /**
   * An update may repeat the dataset's current pool, so a form can send every field; only a move
   * changes the pool.
   */
  private static void requireCurrentPool(DataSet existing, DataSetMetaInputDTO input) {
    if (input.isDatapoolIdPresent() && !Objects.equals(input.getDatapoolId(), poolIdOf(existing))) {
      throw new InvalidInputException(
          "datapoolId", existing.getId(), "The data pool cannot be changed on this route");
    }
  }

  /**
   * Moves a dataset into another data pool, or out of every pool. OPA authorized leaving the stored
   * pool and entering the target pool in the body; the dataset moves only if it is still in the
   * pool read here. Not detected, as datasets have no optimistic locking: a move between OPA's
   * lookup and this read, and a concurrent edit that read the dataset before the move and writes
   * the old pool back.
   *
   * <p>Allowed in every status: the pool is a governance attribute and provisions nothing, so no
   * saga runs. Rejected while a saga is in flight, like every other metadata change.
   *
   * @throws ResourceNotFoundException if the dataset or the target pool does not exist
   * @throws DataSetPoolChangedException if the dataset's pool changed between read and write
   * @throws SagaInFlightException if a saga is in flight
   * @throws de.civitascore.portal.util.DataSourceScopeViolationException if a pipeline data source
   *     may not be used in the target pool
   */
  @Transactional
  public DataSet move(UUID id, DataSetMoveInputDTO input) {
    UUID targetPoolId = input.getDatapoolId();
    requestFactsVerifier.requirePresentUuid(RequestFactPointers.DATAPOOL_ID, targetPoolId);

    DataSet dataSet = findByIdOrThrow(id);
    UUID expectedPoolId = poolIdOf(dataSet);
    if (Objects.equals(expectedPoolId, targetPoolId)) {
      return dataSet;
    }
    requireNoSagaInFlight(dataSet);
    DataPool target = targetPoolId == null ? null : findDataPool(targetPoolId);
    revalidatePipelineDataSourcesAgainstPool(dataSet, target);

    // The UPDATE clears the persistence context, so the dataset is read again below.
    LocalDateTime now = LocalDateTime.now();
    UUID by = auditorAware.getCurrentAuditor().orElse(null);
    int moved =
        expectedPoolId == null
            ? dataSetRepository.moveFromNoPool(id, target, now, by)
            : dataSetRepository.moveFromPool(id, expectedPoolId, target, now, by);
    DataSet current = findByIdOrThrow(id);
    if (moved == 0) {
      requireNoSagaInFlight(current);
      throw poolChanged(id);
    }
    // The Data pool decides which DATAPOOL assignments give dashboard rights on this dataset.
    dashboardAccessSyncService.dataSetAccessChanged(id);
    log.info(
        "DataSet {} moved from data pool {} to {} by user {}",
        id,
        expectedPoolId,
        targetPoolId,
        by);
    return current;
  }

  private static void requireNoSagaInFlight(DataSet dataSet) {
    if (dataSet.getPendingSagaType() != null) {
      throw new SagaInFlightException(
          dataSet.getId(),
          dataSet.getPendingSagaType(),
          "Cannot move while a saga is in-flight: " + dataSet.getPendingSagaType());
    }
  }

  private static DataSetPoolChangedException poolChanged(UUID id) {
    return new DataSetPoolChangedException(
        "The data pool of DataSet " + id + " changed during the move");
  }

  private static UUID poolIdOf(DataSet dataSet) {
    return dataSet.getDataPool() == null ? null : dataSet.getDataPool().getId();
  }

  private DataPool findDataPool(UUID id) {
    return dataPoolRepository
        .findById(id)
        .orElseThrow(() -> new ResourceNotFoundException("DataPool", id));
  }

  /**
   * Updates the metadata of a released dataset. For AVAILABLE datasets with existing
   * infrastructure, triggers a saga UPDATE if no saga is currently in-flight.
   *
   * @param id the dataset ID
   * @param meta the metadata
   * @return the updated dataset
   * @throws InvalidInputException if the dataset is DRAFT
   * @throws SagaInFlightException if a saga is in-flight for this dataset
   */
  @Override
  @Transactional
  public DataSet updateReleasedMeta(UUID id, DataSetMetaInputDTO meta) {
    DataSet existingEntity = findByIdOrThrow(id);
    if (existingEntity.getDataSetStatus() == DataSetStatus.DRAFT) {
      throw new InvalidInputException(
          "dataSetStatus",
          id,
          "This endpoint requires a released dataset (READY or AVAILABLE), current status: DRAFT");
    }
    return updateMetaOf(existingEntity, meta);
  }

  @Override
  public DataSetMetaInputDTO toMetaInput(DataSet entity) {
    return dataSetMapper.toMetaInput(entity);
  }

  /**
   * Restricted to READY so it can be granted with DATASET_UPDATE alone, without DATASET_RELEASE:
   * editing a staged dataset is an update, not a release.
   */
  @Transactional
  public DataSet updateReadyMeta(UUID id, DataSetMetaInputDTO meta) {
    DataSet existingEntity = findByIdOrThrow(id);
    if (existingEntity.getDataSetStatus() != DataSetStatus.READY) {
      throw new InvalidInputException(
          "dataSetStatus",
          id,
          "This endpoint requires a READY dataset, current status: "
              + existingEntity.getDataSetStatus());
    }
    return updateMetaOf(existingEntity, meta);
  }

  private DataSet updateMetaOf(DataSet existingEntity, DataSetMetaInputDTO meta) {
    UUID id = existingEntity.getId();
    requireCurrentPool(existingEntity, meta);
    if (existingEntity.getPendingSagaType() != null) {
      throw new SagaInFlightException(
          id,
          existingEntity.getPendingSagaType(),
          "Cannot update metadata while a saga is in-flight: "
              + existingEntity.getPendingSagaType());
    }

    // The update saga below would call the broker, which is not there with NGSI-LD off.
    if (startsUpdateSaga(existingEntity)) {
      rejectNgsiLdWhenDisabled(existingEntity, "updated while released");
    }

    Set<Pipeline> previousPipelines = new HashSet<>(existingEntity.getPipelines());
    DataSet updated = super.update(id, dataSetMapper.toUpdateInput(meta));

    if (startsUpdateSaga(updated)) {
      updated.setPendingSagaType(PendingSagaType.UPDATE);
      // A change of the dataset starts the retry of a failed dashboard sync again from zero.
      updated.resetDashboardSyncRetry();
      updated = dataSetRepository.save(updated);
      sagaPublisher.publishUpdateRequested(updated, previousPipelines);
    }

    return updated;
  }

  private static boolean startsUpdateSaga(DataSet dataSet) {
    return dataSet.getDataSetStatus() == DataSetStatus.AVAILABLE
        && dataSet.isProvisioned()
        && dataSet.getPendingSagaType() == null;
  }

  /**
   * Stages a dataset by validating it has at least one pipeline with data sources and setting
   * status to READY. A dataset whose NGSI_LD API writes into an NGSI_LD sink needs no pipeline, and
   * neither does one with a removed storage or table that waits for the release to delete it.
   *
   * @param id the dataset ID
   * @return the staged dataset
   * @throws InvalidInputException if dataset has no pipelines or is not in DRAFT status
   */
  @Transactional
  public DataSet stage(UUID id) {
    DataSet dataSet =
        dataSetRepository
            .findByIdWithPipelineDataSources(id)
            .orElseThrow(() -> new ResourceNotFoundException(getEntityName(), id));

    if (dataSet.getDataSetStatus() != DataSetStatus.DRAFT) {
      throw new InvalidInputException("dataSetStatus", id, "Only DRAFT datasets can be staged");
    }
    if (StringUtils.isBlank(dataSet.getName())) {
      throw new InvalidInputException("name", id, "DataSet name must not be blank");
    }
    rejectNgsiLdWhenDisabled(dataSet, "staged or released");
    boolean noPipelines = dataSet.getPipelines() == null || dataSet.getPipelines().isEmpty();
    // Clients write the entities of an NGSI-LD storage through its API, so it needs no pipeline.
    // A release without a pipeline still deletes the storages and tables that wait for it.
    if (noPipelines && (isFedThroughNgsiLdApi(dataSet) || hasDataAwaitingRemoval(dataSet))) {
      dataSet.setDataSetStatus(DataSetStatus.READY);
      return dataSetRepository.save(dataSet);
    }
    if (noPipelines) {
      throw new InvalidInputException(
          "pipelines", id, "DataSet must contain at least one Pipeline before staging");
    }
    boolean hasDataSource =
        dataSet.getPipelines().stream()
            .anyMatch(p -> p.getDataSources() != null && !p.getDataSources().isEmpty());
    if (!hasDataSource) {
      throw new InvalidInputException(
          "pipelines", id, "DataSet must have at least one Pipeline with DataSources");
    }

    // A pipeline with no stored flow deploys nothing. NiFi rejects the empty graph at the last
    // saga step, once every other system is provisioned and has to be torn down again.
    Pipeline withoutDefinition =
        dataSet.getPipelines().stream()
            .filter(p -> StringUtils.isBlank(p.getModelUrn()))
            .findFirst()
            .orElse(null);
    if (withoutDefinition != null) {
      throw new InvalidInputException(
          "pipelines",
          id,
          "Pipeline '" + withoutDefinition.getName() + "' has no stored definition");
    }

    revalidatePipelineDataSourcesAgainstPool(dataSet, dataSet.getDataPool());
    requireApiCallOnEverySourceNode(dataSet);

    dataSet.setDataSetStatus(DataSetStatus.READY);
    return dataSetRepository.save(dataSet);
  }

  /**
   * Unstages a dataset, reverting it from READY to DRAFT.
   *
   * <p>An in-flight UNRELEASE saga is allowed: after {@link #unrelease} the dataset is already
   * READY while its route/pipeline teardown runs, and the frontend chains unrelease + unstage to go
   * AVAILABLE → DRAFT in one step. The teardown keeps running; its completion callback leaves a
   * DRAFT dataset untouched.
   *
   * @param id the dataset ID
   * @return the unstaged dataset
   * @throws InvalidInputException if dataset is not in READY status
   * @throws SagaInFlightException if any saga other than UNRELEASE is in-flight
   */
  @Transactional
  public DataSet unstage(UUID id) {
    DataSet dataSet = findByIdOrThrow(id);

    if (dataSet.getDataSetStatus() != DataSetStatus.READY) {
      throw new InvalidInputException(
          "dataSetStatus", id, "DataSet can only be unstaged from READY status");
    }

    PendingSagaType pending = dataSet.getPendingSagaType();
    if (pending != null && pending != PendingSagaType.UNRELEASE) {
      throw new SagaInFlightException(
          id, pending, "Cannot unstage while a saga is in-flight: " + pending);
    }

    dataSet.setDataSetStatus(DataSetStatus.DRAFT);
    return dataSetRepository.save(dataSet);
  }

  /**
   * Releases a dataset, transitioning it from READY to AVAILABLE. Triggers a DATASET_CREATE saga to
   * provision infrastructure (FROST, APISIX, NiFi). The Kafka publish is synchronous — if the
   * broker is unreachable the exception propagates before the transaction commits, rolling back the
   * status change and preventing the dual-write problem.
   *
   * @param id the dataset ID
   * @return the released dataset
   * @throws InvalidInputException if dataset is not in READY status, or if its map surface is only
   *     half configured
   * @throws SagaInFlightException if a saga is already in-flight
   */
  @Override
  @Transactional
  public DataSet release(UUID id) {
    DataSet dataSet =
        dataSetRepository
            .findByIdWithPipelineDataSources(id)
            .orElseThrow(() -> new ResourceNotFoundException(getEntityName(), id));

    if (dataSet.getDataSetStatus() != DataSetStatus.READY) {
      throw new InvalidInputException(
          "dataSetStatus", id, "DataSet can only be released from READY status");
    }

    if (dataSet.getPendingSagaType() != null) {
      throw new SagaInFlightException(
          id,
          dataSet.getPendingSagaType(),
          "Cannot release while a saga is in-flight: " + dataSet.getPendingSagaType());
    }

    rejectNgsiLdWhenDisabled(dataSet, "staged or released");
    revalidatePipelineDataSourcesAgainstPool(dataSet, dataSet.getDataPool());
    requireApiCallOnEverySourceNode(dataSet);
    verifyPublishedSurfacesAreServable(dataSet);
    pipelineClosureValidator.validate(
        dataSet.getPipelines(),
        dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE));

    dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSet.setPendingSagaType(PendingSagaType.CREATE);
    dataSet.resetDashboardSyncRetry();
    DataSet saved = dataSetRepository.save(dataSet);

    sagaPublisher.publishCreateRequested(saved);

    return saved;
  }

  /**
   * Rejects a Pipeline with a source node that names no API call of its HTTP/REST Data source, such
   * as one whose API call was removed. NiFi refuses it only at deploy, after every other system is
   * provisioned.
   */
  private void requireApiCallOnEverySourceNode(DataSet dataSet) {
    for (Pipeline pipeline : dataSet.getPipelines()) {
      if (!StringUtils.isBlank(pipeline.getModelUrn())
          && modelRegistryGateway.hasSourceNodeWithoutApiCall(pipeline.getModelUrn())) {
        throw new InvalidInputException(
            "pipelines",
            dataSet.getId(),
            "Pipeline '" + pipeline.getName() + "' has a source node without an API call");
      }
    }
  }

  /**
   * Rejects a release whose published surfaces would be provisioned but unreachable, or routed but
   * empty. Layers, the OWS route and the FROST project are each gated independently downstream, so
   * one without its counterpart provisions half a surface and reports success.
   *
   * <p>A sink without its named API is deliberately NOT rejected: that is the state an unrelease
   * leaves behind, and the data is meant to survive it.
   */
  private void verifyPublishedSurfacesAreServable(DataSet dataSet) {
    if (layerRepository.existsByDataSetId(dataSet.getId())
        && NamedApiRules.layerPublishingApi(dataSet.getNamedApis()).isEmpty()) {
      throw new InvalidInputException(
          "namedApis",
          dataSet.getId(),
          "DataSet has layers but no named API that publishes Layers. Add one or remove the"
              + " layers.");
    }

    Set<DataSinkType> activeTypes = servableDataSinkTypesOf(dataSet);
    for (NamedApi api : dataSet.getNamedApis()) {
      if (!NamedApiRules.isBackedBy(api.getStandard(), activeTypes)) {
        throw new InvalidInputException(
            "dataSinks",
            dataSet.getId(),
            "DataSet has an %s named API but no active %s data sink to back it. The route would"
                    .formatted(
                        api.getStandard(),
                        joined(NamedApiRules.backingDataSinkTypes(api.getStandard())))
                + " resolve to storage that is never provisioned.");
      }
    }
  }

  /**
   * Only an NGSI_LD named API has subscriptions (AC-55, AC-56). The other standards have no
   * subscription endpoint, so "Enable subscriptions" on them is an input error and not ignored.
   */
  private static void rejectSubscriptionsOnOtherStandards(
      DataSet entity, List<NamedApiInputDTO> incoming) {
    for (NamedApiInputDTO dto : incoming) {
      if (Boolean.TRUE.equals(dto.getSubscriptionsEnabled())
          && dto.getStandard() != ApiStandard.NGSI_LD) {
        throw new InvalidInputException(
            "namedApis",
            entity.getId(),
            "Named API '"
                + dto.getSlug()
                + "' has standard "
                + dto.getStandard()
                + ": only an NGSI_LD named API can have subscriptionsEnabled=true");
      }
    }
  }

  /**
   * Only an NGSI_LD named API has the switch "Enable data writes" (AC-50, AC-51). The other
   * standards do not read it, so the switch on them is an input error and not ignored.
   */
  private static void rejectWritesOnOtherStandards(
      DataSet entity, List<NamedApiInputDTO> incoming) {
    for (NamedApiInputDTO dto : incoming) {
      if (Boolean.TRUE.equals(dto.getWritesEnabled()) && dto.getStandard() != ApiStandard.NGSI_LD) {
        throw new InvalidInputException(
            "namedApis",
            entity.getId(),
            "Named API '"
                + dto.getSlug()
                + "' has standard "
                + dto.getStandard()
                + ": only an NGSI_LD named API can have writesEnabled=true");
      }
    }
  }

  /**
   * Checks the allowlist of notification targets of each named API (AC-49, R-49). Only an NGSI_LD
   * named API has subscriptions, so a non-empty allowlist on another standard is an input error and
   * not ignored. Each entry must follow the target rules of {@link NotificationAllowlistPattern},
   * the same rules as in the frontend and in the {@code ngsi-ld-guard} plugin (E5).
   */
  private static void validateNotificationAllowlists(
      DataSet entity, List<NamedApiInputDTO> incoming) {
    for (int i = 0; i < incoming.size(); i++) {
      NamedApiInputDTO dto = incoming.get(i);
      List<String> allowlist = notificationAllowlistOf(dto);
      if (allowlist.isEmpty()) {
        continue;
      }
      String field = "namedApis[" + i + "].notificationAllowlist";
      if (dto.getStandard() != ApiStandard.NGSI_LD) {
        throw new InvalidInputException(
            "namedApis",
            entity.getId(),
            "Named API '"
                + dto.getSlug()
                + "' has standard "
                + dto.getStandard()
                + ": only an NGSI_LD named API can have a notificationAllowlist");
      }
      if (allowlist.size() > NotificationAllowlistPattern.MAX_PATTERNS) {
        throw new InvalidInputException(
            "namedApis",
            entity.getId(),
            field
                + " must have at most "
                + NotificationAllowlistPattern.MAX_PATTERNS
                + " URL patterns");
      }
      for (int j = 0; j < allowlist.size(); j++) {
        Optional<String> problem = NotificationAllowlistPattern.problemOf(allowlist.get(j));
        if (problem.isPresent()) {
          throw new InvalidInputException(
              "namedApis", entity.getId(), field + "[" + j + "] " + problem.get());
        }
      }
    }
  }

  /** The allowlist of the input; absent or null is an empty allowlist (secure default). */
  private static List<String> notificationAllowlistOf(NamedApiInputDTO dto) {
    List<String> allowlist = dto.getNotificationAllowlist();
    return allowlist == null ? new ArrayList<>() : new ArrayList<>(allowlist);
  }

  /**
   * A new NGSI_LD named API needs the NGSI-LD feature. An existing one stays when the feature is
   * off, so a dataset that has it can still be read and changed.
   */
  private void rejectNewNgsiLdApiWhenDisabled(
      DataSet entity, List<NamedApiInputDTO> incoming, Map<String, NamedApi> existingBySlug) {
    if (ngsiLdProperties.enabled()) {
      return;
    }
    boolean addsNgsiLdApi =
        incoming.stream()
            .filter(dto -> dto.getStandard() == ApiStandard.NGSI_LD)
            .map(dto -> existingBySlug.get(dto.getSlug()))
            .anyMatch(
                existing -> existing == null || existing.getStandard() != ApiStandard.NGSI_LD);
    if (addsNgsiLdApi) {
      throw new InvalidInputException(
          "namedApis",
          entity.getId(),
          "NGSI-LD is not enabled on this platform; an NGSI_LD named API cannot be created");
    }
  }

  /**
   * With the NGSI-LD feature off there is no broker, so a dataset with an NGSI_LD sink, a removed
   * one that waits for the deletion of its data, or an NGSI_LD named API must not start a saga for
   * it. Unrelease and delete stay allowed (AC-45): the config adapter skips their NGSI-LD steps, so
   * the Data Owner can always clean up.
   *
   * @param action what the dataset cannot be, for the message
   */
  private void rejectNgsiLdWhenDisabled(DataSet dataSet, String action) {
    if (ngsiLdProperties.enabled()) {
      return;
    }
    if (dataSet.getNamedApis().stream().anyMatch(api -> api.getStandard() == ApiStandard.NGSI_LD)) {
      throw new InvalidInputException(
          "namedApis",
          dataSet.getId(),
          "NGSI-LD is not enabled on this platform; a DataSet with an NGSI_LD named API cannot be "
              + action);
    }
    if (hasSink(dataSet, DataSinkType.NGSI_LD)) {
      throw new InvalidInputException(
          "dataSinks",
          dataSet.getId(),
          "NGSI-LD is not enabled on this platform; a DataSet with an NGSI_LD data sink cannot be "
              + action);
    }
    if (hasRemovedNgsiLdSink(dataSet)) {
      throw new InvalidInputException(
          "dataSinks",
          dataSet.getId(),
          "NGSI-LD is not enabled on this platform; a removed NGSI_LD data sink of this DataSet"
              + " waits for the release that deletes its data, so the DataSet cannot be "
              + action);
    }
  }

  private boolean hasRemovedNgsiLdSink(DataSet dataSet) {
    return dataSinkRepository
        .findByDataSetIdAndState(dataSet.getId(), DataSinkState.PENDING_UNPROVISION)
        .stream()
        .anyMatch(sink -> sink.getDataSinkType() == DataSinkType.NGSI_LD);
  }

  private boolean hasDataAwaitingRemoval(DataSet dataSet) {
    UUID id = dataSet.getId();
    return !dataSinkRepository
            .findByDataSetIdAndState(id, DataSinkState.PENDING_UNPROVISION)
            .isEmpty()
        || dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE).stream()
            .flatMap(sink -> sink.getTables().stream())
            .anyMatch(table -> !table.isActive());
  }

  private boolean isFedThroughNgsiLdApi(DataSet dataSet) {
    return dataSet.getNamedApis().stream().anyMatch(api -> api.getStandard() == ApiStandard.NGSI_LD)
        && hasSink(dataSet, DataSinkType.NGSI_LD);
  }

  private boolean hasSink(DataSet dataSet, DataSinkType type) {
    return activeDataSinkTypesOf(dataSet).contains(type);
  }

  /**
   * Unreleases a dataset by triggering a DATASET_UNRELEASE saga that tears down only the ingest and
   * consumer-access layer (NiFi pipeline + APISIX route/upstream). The data-holding sink (PostGIS
   * table, FROST project) is deliberately left intact so a later re-release reuses it.
   *
   * <p>The status transitions to READY optimistically (mirroring {@link #release}, which sets
   * AVAILABLE up front); the UNRELEASE saga then tears the route/pipeline layer down
   * asynchronously. This lets the frontend chain unrelease + unstage into a single AVAILABLE →
   * DRAFT move without waiting for the saga. A failed teardown reverts to AVAILABLE.
   *
   * @param id the dataset ID
   * @return the dataset in READY status with a pending UNRELEASE saga
   * @throws InvalidInputException if dataset is not AVAILABLE
   * @throws SagaInFlightException if a saga is already in-flight
   */
  @Override
  @Transactional
  public DataSet unrelease(UUID id) {
    DataSet dataSet = findByIdOrThrow(id);

    if (dataSet.getDataSetStatus() != DataSetStatus.AVAILABLE) {
      throw new InvalidInputException(
          "dataSetStatus", id, "DataSet can only be unreleased from AVAILABLE status");
    }

    if (dataSet.getPendingSagaType() != null) {
      throw new SagaInFlightException(
          id,
          dataSet.getPendingSagaType(),
          "Cannot unrelease while a saga is in-flight: " + dataSet.getPendingSagaType());
    }

    dataSet.setDataSetStatus(DataSetStatus.READY);
    dataSet.setPendingSagaType(PendingSagaType.UNRELEASE);
    DataSet saved = dataSetRepository.save(dataSet);

    sagaPublisher.publishUnreleaseRequested(saved);

    return saved;
  }

  /**
   * Handles a completed saga result. Updates infrastructure fields and transitions state based on
   * the saga type that was pending.
   */
  @Transactional
  public void handleSagaCompleted(UUID datasetId, SagaResultPayload result) {
    // Lock the row before reading it. A concurrent change of dashboard rights marks the dataset
    // with a bulk update; without the lock, the save below writes back the old mark (lost update).
    dataSetRepository.lockAndReadPendingSagaType(datasetId);
    DataSet dataSet = findByIdOrThrow(datasetId);
    PendingSagaType pendingType = dataSet.getPendingSagaType();

    if (pendingType == null) {
      log.warn(
          "handleSagaCompleted: no pending saga for dataset {} (duplicate delivery?), skipping",
          datasetId);
      return;
    }

    switch (pendingType) {
      case CREATE -> {
        applyInfrastructureResult(dataSet, result);
        markProvisioned(dataSet);
        dataSinkRemovalService.deleteUnprovisioned(dataSet);
        pipelineRuntimeStatusService.markDeploymentSucceeded(deployedPipelineIds(dataSet, result));
        log.info("Saga CREATE completed for dataset {}, infrastructure provisioned", datasetId);
      }
      case UPDATE -> {
        List<String> deployedBefore = dataSet.getPipelineIds();
        applyInfrastructureResult(dataSet, result);
        retainPipelinesLeftOutOfUpdate(dataSet, deployedBefore);
        markProvisioned(dataSet);
        pipelineRuntimeStatusService.markDeploymentSucceeded(deployedPipelineIds(dataSet, result));
        log.info("Saga UPDATE completed for dataset {}", datasetId);
      }
      case UNRELEASE -> {
        dataSet.clearRouteAndPipelineInfrastructure();
        // unrelease already set READY optimistically; only flip a teardown not preceded by the
        // optimistic set (still AVAILABLE). A user move to DRAFT mid-teardown (the AVAILABLE →
        // DRAFT chain) is left untouched.
        if (dataSet.getDataSetStatus() == DataSetStatus.AVAILABLE) {
          dataSet.setDataSetStatus(DataSetStatus.READY);
        }
        log.info(
            "Saga UNRELEASE completed for dataset {}, route/pipeline torn down (sink kept)",
            datasetId);
      }
      case DASHBOARD_SYNC -> {
        applyDashboardResults(dataSet, result);
        log.info("Saga DASHBOARD_SYNC completed for dataset {}", datasetId);
      }
      case DELETE -> {
        // The optional dashboard step failed: keep what the dashboard service still holds, so
        // that a cleanup saga can remove it after the dataset is gone.
        if (result != null && Boolean.TRUE.equals(result.dashboardCleanupFailed())) {
          dashboardCleanupService.record(datasetId, sagaPublisher.externalDashboardIds(dataSet));
        }
        // Teardown succeeded, so the entity goes now; returning skips the save() below.
        // A refusal only recorded: a stranded artifact is recoverable, a dataset no later delete
        // can remove is not.
        deleteWithSinks(dataSet, false);
        log.info("Saga DELETE completed for dataset {}, entity removed", datasetId);
        return;
      }
    }

    if (syncsDashboards(pendingType)) {
      if (Boolean.TRUE.equals(result.dashboardSyncFailed())) {
        dashboardRepository
            .findByDataSetId(datasetId)
            .forEach(dashboard -> dashboard.setSyncFailed(true));
      } else if (result.dashboards() != null) {
        dashboardRepository
            .findByDataSetId(datasetId)
            .forEach(dashboard -> dashboard.setSyncFailed(false));
      }
      // The saga carried the pending dashboard deletions; only a failed dashboard sync keeps them.
      if (!Boolean.TRUE.equals(result.dashboardSyncFailed())) {
        dataSet.setDeletedDashboardIds(null);
        dashboardAccessSyncService.accessDelivered(dataSet);
      }
    }

    dataSet.setPendingSagaType(null);
    dataSetRepository.save(dataSet);
    // A change of dashboard rights that waited for this saga starts its update now.
    dashboardAccessSyncService.syncIfStale(dataSet);
    if (syncsDashboards(pendingType) && Boolean.TRUE.equals(result.dashboardSyncFailed())) {
      dashboardAccessSyncService.accessNotDelivered(dataSet, result.dashboardSyncError());
    }
  }

  /** The saga types whose saga brings the dashboards and their rights to the dashboard service. */
  private static boolean syncsDashboards(PendingSagaType pendingType) {
    return pendingType == PendingSagaType.CREATE
        || pendingType == PendingSagaType.UPDATE
        || pendingType == PendingSagaType.DASHBOARD_SYNC;
  }

  /** See {@link #handleSagaFailed(UUID, String, String, boolean, boolean)}. */
  @Transactional
  public void handleSagaFailed(
      UUID datasetId, String failedStep, String error, boolean compensated) {
    handleSagaFailed(datasetId, failedStep, error, compensated, false);
  }

  /**
   * Handles a failed saga result. Reverts state as needed based on the pending saga type. CREATE
   * failures revert to READY; DELETE failures undo the optimistic status change back to AVAILABLE
   * only if the dataset is still READY (a user-initiated move to DRAFT is preserved); UPDATE
   * failures stay AVAILABLE.
   *
   * @param datasetId the dataset ID
   * @param failedStep the saga step that failed
   * @param error the error message
   * @param compensated whether compensation was executed
   * @param dashboardSyncFailed the saga had dashboards to sync and its dashboard step did not
   *     complete; an update or dashboard sync then marks the dashboards as not synced
   */
  @Transactional
  public void handleSagaFailed(
      UUID datasetId,
      String failedStep,
      String error,
      boolean compensated,
      boolean dashboardSyncFailed) {
    // Lock the row before reading it. A concurrent change of dashboard rights marks the dataset
    // with a bulk update; without the lock, the save below writes back the old mark (lost update).
    dataSetRepository.lockAndReadPendingSagaType(datasetId);
    DataSet dataSet = findByIdOrThrow(datasetId);
    PendingSagaType pendingType = dataSet.getPendingSagaType();

    if (pendingType == null) {
      log.warn(
          "handleSagaFailed: no pending saga for dataset {} (duplicate/late delivery?), skipping",
          datasetId);
      return;
    }

    switch (pendingType) {
      case CREATE -> {
        dataSet.setDataSetStatus(DataSetStatus.READY);
        log.warn(
            "Saga CREATE failed for dataset {}: step={}, error={}, compensated={}."
                + " Reverted to READY",
            datasetId,
            Encode.forJava(failedStep),
            Encode.forJava(error),
            compensated);
      }
      case UPDATE ->
          log.warn(
              "Saga UPDATE failed for dataset {}: step={}, error={}, compensated={}."
                  + " Staying AVAILABLE",
              datasetId,
              Encode.forJava(failedStep),
              Encode.forJava(error),
              compensated);
      case DASHBOARD_SYNC ->
          log.warn(
              "Saga DASHBOARD_SYNC failed for dataset {}: step={}, error={}",
              datasetId,
              Encode.forJava(failedStep),
              Encode.forJava(error));
      case UNRELEASE -> {
        // Undo the optimistic READY only if still READY; a user move to DRAFT mid-teardown (the
        // AVAILABLE → DRAFT chain) is preserved. A failed route/pipeline teardown must not stay
        // READY — live routes may remain.
        if (dataSet.getDataSetStatus() == DataSetStatus.READY) {
          dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
        }
        logTeardownFailure(
            "Saga UNRELEASE failed for dataset {}: step={}, error={}, compensated={}."
                + " Reverted to AVAILABLE — route/pipeline teardown incomplete, stale resources"
                + " may exist",
            datasetId,
            failedStep,
            error,
            compensated);
      }
      case DELETE ->
          logTeardownFailure(
              "Saga DELETE failed for dataset {}: step={}, error={}, compensated={}."
                  + " Staying AVAILABLE — stale resources may exist",
              datasetId,
              failedStep,
              error,
              compensated);
    }

    // A failed create removes what it created in the dashboard service, and the dataset is not
    // released; its next release brings the dashboards. An update or a dashboard sync whose
    // dashboard step did not complete leaves the dashboard service on the old state.
    boolean dashboardsNotDelivered =
        dashboardSyncFailed
            && (pendingType == PendingSagaType.UPDATE
                || pendingType == PendingSagaType.DASHBOARD_SYNC);
    if (dashboardsNotDelivered) {
      dashboardRepository
          .findByDataSetId(datasetId)
          .forEach(dashboard -> dashboard.setSyncFailed(true));
    }

    dataSet.setPendingSagaType(null);
    dataSetRepository.save(dataSet);
    // A change of dashboard rights that waited for this saga starts its sync now.
    dashboardAccessSyncService.syncIfStale(dataSet);
    if (dashboardsNotDelivered) {
      dashboardAccessSyncService.accessNotDelivered(
          dataSet, failedStep == null ? error : failedStep + ": " + error);
    }
  }

  /**
   * Logs a teardown-saga failure. An uncompensated failure is confirmed leaked infrastructure, not
   * a transient — signal it at ERROR so it is not lost among ordinary warnings.
   */
  private void logTeardownFailure(
      String msg, UUID datasetId, String failedStep, String error, boolean compensated) {
    if (compensated) {
      log.warn(msg, datasetId, Encode.forJava(failedStep), Encode.forJava(error), true);
    } else {
      log.error(msg, datasetId, Encode.forJava(failedStep), Encode.forJava(error), false);
    }
  }

  /**
   * Deletes a dataset. An AVAILABLE dataset must be unreleased first — its ingest and consumer
   * access are still live, so it cannot be deleted directly. Otherwise: a dataset that was never
   * released is removed immediately, and one that still holds provisioned infrastructure from a
   * prior release goes through a DATASET_DELETE saga that tears it down; the entity is removed once
   * the saga completes (see {@link #handleSagaCompleted}).
   *
   * <p>{@code provisioned} is the discriminator: a completed CREATE saga sets it, whichever sinks
   * the dataset has.
   */
  @Override
  @Transactional
  public void deleteById(UUID id) {
    DataSet dataSet = findByIdOrThrow(id);

    if (dataSet.getDataSetStatus() == DataSetStatus.AVAILABLE) {
      throw new InvalidInputException(
          "dataSetStatus",
          id,
          "Cannot delete an AVAILABLE dataset. Unrelease it first (POST /datasets/{id}/unrelease)");
    }

    if (!dataSet.isProvisioned()) {
      deleteWithSinks(dataSet, true);
      return;
    }

    if (dataSet.getPendingSagaType() != null) {
      throw new SagaInFlightException(
          id,
          dataSet.getPendingSagaType(),
          "Cannot delete while a saga is in-flight: " + dataSet.getPendingSagaType());
    }

    dataSet.setPendingSagaType(PendingSagaType.DELETE);
    DataSet saved = dataSetRepository.save(dataSet);

    sagaPublisher.publishDeleteRequested(saved);
  }

  /**
   * Removes a dataset together with its DataSinks in every state. A sink carries an FK onto the
   * dataset; removing the sinks first clears it before the dataset delete runs.
   *
   * <p>Going through the repository bypasses the removal rules of a standalone sink delete, which
   * protect a sink whose dataset lives on; the teardown has removed its storage. Flushing keeps a
   * constraint violation inside this call rather than at commit.
   *
   * <p>The only place a dataset row is removed — a provisioned dataset keeps its row until its
   * teardown saga reports back — so the registry cleanup belongs here, not in {@code postDelete}.
   *
   * @param failOnRefusal whether a refused removal fails the whole delete or is only recorded
   */
  private void deleteWithSinks(DataSet dataSet, boolean failOnRefusal) {
    UUID datasetId = dataSet.getId();
    // Read while the rows still exist: the manifest groups a sink rather than owning it, so the
    // cascade leaves its configuration behind.
    List<DataSink> sinks = dataSinkRepository.findByDataSetId(dataSet.getId());
    List<String> sinkConfigurationUrns =
        sinks.stream()
            .map(DataSink::getConfigurationLogicalUrn)
            .filter(Objects::nonNull)
            .distinct()
            .toList();

    // The manifest only links its dashboards. The cascade does not remove their models.
    List<Dashboard> dashboards = dashboardRepository.findByDataSetId(datasetId);
    List<String> dashboardModelUrns =
        dashboards.stream()
            .map(Dashboard::getModelUrn)
            .filter(Objects::nonNull)
            .distinct()
            .toList();

    sinks.forEach(dataSinkRepository::delete);
    dashboardRepository.deleteAll(dashboards);
    dashboardRepository.flush();
    dataSetRepository.delete(dataSet);
    dataSetRepository.flush();

    // The manifest first: its dataset-ref edges carry the pipelines, and each pipeline takes the
    // mappings no other pipeline uses. The sink configurations they wrote through come last.
    if (dataSet.getManifestLogicalUrn() != null) {
      removeOwnedArtifacts(
          datasetId, List.of(dataSet.getManifestLogicalUrn()), true, failOnRefusal);
    }
    removeOwnedArtifacts(datasetId, dashboardModelUrns, false, failOnRefusal);
    removeOwnedArtifacts(datasetId, sinkConfigurationUrns, false, failOnRefusal);
  }

  /**
   * Removes registry artifacts a deleted DataSet owned, each taking the artifacts it owns with it
   * when {@code cascade} is set. The registry refuses one a second DataSet also lists; one only
   * this DataSet listed is removed and unlinked.
   *
   * <p>With {@code failOnRefusal} a refusal rolls the whole delete back, rows included, so the
   * dataset never disappears while a model it owned survives with nothing left to reach it. Without
   * it the refusal is only recorded, which is what the teardown saga needs once the infrastructure
   * is already gone.
   */
  private void removeOwnedArtifacts(
      UUID datasetId, List<String> logicalUrns, boolean cascade, boolean failOnRefusal) {
    for (String logicalUrn : logicalUrns) {
      try {
        modelRegistryGateway.deleteArtifact(logicalUrn, cascade);
      } catch (RuntimeException e) {
        if (failOnRefusal) {
          throw e;
        }
        log.error(
            "Could not remove artifact {} of deleted dataset {}, it is now stranded: {}",
            Encode.forJava(logicalUrn),
            datasetId,
            Encode.forJava(e.getMessage()));
      }
    }
  }

  /**
   * Applies infrastructure fields from the saga result payload to the dataset entity. Uses
   * PATCH-style semantics: only non-null fields in the result are applied. This is intentional
   * because partial saga results (e.g., UPDATE saga that only touches APISIX) should not null out
   * fields set by earlier steps.
   *
   * <p><b>Drift policy:</b> divergence between the saga result and the entity (orphan slugs,
   * unprovisioned slugs, replaced routeIds) is logged as drift events but does not fail the saga.
   * Throwing here would not undo the upstream APISIX/FROST mutations and would cause Kafka
   * redelivery to retry indefinitely without the orchestrator being able to compensate. Real
   * compensation (fail-saga + cleanup) is not yet implemented.
   */
  /**
   * Marks the dataset provisioned once a provisioning saga has completed, so a later delete knows
   * it must tear infrastructure down. Deliberately independent of which sinks the dataset has:
   * FROST is provisioned only for datasets carrying a FROST sink, so a project id is no longer a
   * reliable proxy. Never resets it: the flag survives an unrelease and is only dropped when the
   * row is removed on DELETE.
   *
   * <p>Each active storage the saga created, its active tables and its entity types are marked as
   * well; a POSTGIS storage without an active table is unmarked. A completed saga provisioned
   * everything it was sent, and the mutation guard keeps the sinks of an AVAILABLE dataset from
   * changing in between.
   */
  private void markProvisioned(DataSet dataSet) {
    dataSet.setProvisioned(true);
    for (DataSink sink :
        dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE)) {
      List<DataSinkTable> tables =
          sink.getTables().stream().filter(DataSinkTable::isActive).toList();
      // A storage without a table or entity type sent no entry, so the saga created nothing.
      boolean created =
          switch (sink.getDataSinkType()) {
            case POSTGIS -> !tables.isEmpty();
            case NGSI_LD -> !sink.getEntityTypes().isEmpty();
            case FROST -> true;
          };
      if (created) {
        sink.setProvisioned(true);
      } else if (sink.getDataSinkType() == DataSinkType.POSTGIS) {
        // The saga dropped the schema with the last table.
        sink.setProvisioned(false);
      }
      tables.forEach(table -> table.setProvisioned(true));
      sink.getEntityTypes().forEach(type -> type.setProvisioned(true));
      dataSinkRepository.save(sink);
    }
  }

  /**
   * The pipeline ids a completed saga reports, narrowed to those still attached to the dataset. An
   * UPDATE result also carries the ids the same saga tore down, and marking a removed pipeline as
   * successfully deployed would leave a permanently healthy status on a flow that no longer exists.
   */
  private List<String> deployedPipelineIds(DataSet dataSet, SagaResultPayload result) {
    if (result.pipelineIds() == null) {
      return List.of();
    }
    Set<String> attached = attachedPipelineIds(dataSet);
    return result.pipelineIds().stream().filter(attached::contains).toList();
  }

  /**
   * A STOPPED pipeline that the UPDATE trigger left out keeps its deployed process group; without
   * its id, an unrelease or a delete would not tear that group down.
   */
  private void retainPipelinesLeftOutOfUpdate(DataSet dataSet, List<String> deployedBefore) {
    if (deployedBefore == null) {
      return;
    }
    Set<String> attached = attachedPipelineIds(dataSet);
    Set<String> deployed =
        new LinkedHashSet<>(Objects.requireNonNullElse(dataSet.getPipelineIds(), List.of()));
    deployedBefore.stream().filter(attached::contains).forEach(deployed::add);
    dataSet.setPipelineIds(List.copyOf(deployed));
  }

  private static Set<String> attachedPipelineIds(DataSet dataSet) {
    return dataSet.getPipelines().stream()
        .map(Pipeline::getId)
        .filter(Objects::nonNull)
        .map(UUID::toString)
        .collect(Collectors.toSet());
  }

  private void applyInfrastructureResult(DataSet dataSet, SagaResultPayload result) {
    if (Boolean.TRUE.equals(result.projectDeleted())) {
      dataSet.setProjectId(null);
      dataSet.setFrostBaseUrl(null);
    }
    if (result.projectId() != null) {
      dataSet.setProjectId(result.projectId());
    }
    if (result.baseUrl() != null) {
      dataSet.setFrostBaseUrl(result.baseUrl());
    }
    if (!dataSet.getNamedApis().isEmpty()) {
      boolean resultHasRouteIds = result.routeIds() != null && !result.routeIds().isEmpty();
      Set<String> entitySlugs =
          dataSet.getNamedApis().stream().map(NamedApi::getSlug).collect(Collectors.toSet());
      Set<String> resultSlugs = resultHasRouteIds ? result.routeIds().keySet() : Set.of();

      List<String> orphanSlugs =
          resultSlugs.stream().filter(slug -> !entitySlugs.contains(slug)).toList();
      if (!orphanSlugs.isEmpty()) {
        log.error(
            "drift={} dataset={} slugs={} — saga returned routeIds for slugs not on the entity;"
                + " APISIX routes are likely leaked.",
            DRIFT_ORPHAN_SLUGS,
            dataSet.getId(),
            Encode.forJava(orphanSlugs.toString()));
      }

      List<String> unprovisionedSlugs =
          entitySlugs.stream().filter(slug -> !resultSlugs.contains(slug)).toList();
      if (!unprovisionedSlugs.isEmpty()) {
        log.error(
            "drift={} dataset={} slugs={} — saga did not return routeIds for these entity slugs;"
                + " user-facing endpoints will 404.",
            DRIFT_UNPROVISIONED_SLUGS,
            dataSet.getId(),
            Encode.forJava(unprovisionedSlugs.toString()));
      }

      if (resultHasRouteIds) {
        dataSet
            .getNamedApis()
            .forEach(api -> {
              String incomingRouteId = result.routeIds().get(api.getSlug());
              if (incomingRouteId == null) {
                // Already logged as unprovisioned above; preserve current routeId.
                return;
              }
              String currentRouteId = api.getRouteId();
              if (currentRouteId != null && !currentRouteId.equals(incomingRouteId)) {
                log.error(
                    "drift={} dataset={} slug={} previous={} incoming={} — prior APISIX route"
                        + " is likely leaked.",
                    DRIFT_REPLACED_ROUTEID,
                    dataSet.getId(),
                    Encode.forJava(api.getSlug()),
                    Encode.forJava(currentRouteId),
                    Encode.forJava(incomingRouteId));
              }
              api.setRouteId(incomingRouteId);
            });
      }
    } else if (result.routeIds() != null && !result.routeIds().isEmpty()) {
      log.error(
          "drift={} dataset={} slugs={} — saga returned routeIds but entity has no namedApis;"
              + " APISIX routes are likely leaked.",
          DRIFT_UNEXPECTED_ROUTEIDS,
          dataSet.getId(),
          Encode.forJava(result.routeIds().keySet().toString()));
    }
    if (result.serviceId() != null) {
      dataSet.setServiceId(result.serviceId());
    }
    if (result.publicUrl() != null) {
      dataSet.setPublicUrl(result.publicUrl());
    }
    if (result.ngsiLdSlug() != null) {
      dataSet.setReleasedNgsiLdSlug(result.ngsiLdSlug());
    }
    if (result.pipelineIds() != null) {
      dataSet.setPipelineIds(result.pipelineIds());
    }
    applyDashboardResults(dataSet, result);
  }

  /** Stores the dashboard-service ids from the result on the dashboards of this dataset. */
  private void applyDashboardResults(DataSet dataSet, SagaResultPayload result) {
    if (result.dashboards() != null) {
      for (SagaResultPayload.DashboardResult dashboardResult : result.dashboards()) {
        UUID dashboardId;
        try {
          dashboardId = UUID.fromString(dashboardResult.dashboardId());
        } catch (IllegalArgumentException | NullPointerException e) {
          log.error(
              "drift={} dataset={} dashboardId={} — saga returned a malformed dashboard id.",
              DRIFT_UNKNOWN_DASHBOARD,
              dataSet.getId(),
              Encode.forJava(String.valueOf(dashboardResult.dashboardId())));
          continue;
        }
        Dashboard dashboard = dashboardRepository.findById(dashboardId).orElse(null);
        if (dashboard == null) {
          log.error(
              "drift={} dataset={} dashboardId={} — saga returned a dashboard id absent"
                  + " from the platform.",
              DRIFT_UNKNOWN_DASHBOARD,
              dataSet.getId(),
              Encode.forJava(dashboardResult.dashboardId()));
          continue;
        }
        // The dashboard→dataset binding is the anchor for every dashboard authorization decision.
        // A result for this dataset's saga may only bind dashboards of this dataset.
        if (dashboard.getDataSet() == null
            || !dataSet.getId().equals(dashboard.getDataSet().getId())) {
          log.error(
              "drift={} dataset={} dashboardId={} — saga returned a dashboard of another dataset;"
                  + " ignoring it.",
              DRIFT_FOREIGN_DASHBOARD,
              dataSet.getId(),
              Encode.forJava(dashboardResult.dashboardId()));
          continue;
        }
        dashboard.setExternalDashboardId(dashboardResult.externalDashboardId());
      }
    }
  }
}
