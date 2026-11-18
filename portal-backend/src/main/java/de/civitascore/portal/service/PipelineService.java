package de.civitascore.portal.service;

import de.civitascore.portal.mapper.PipelineMapper;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.input.PipelineInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSourceRepository;
import de.civitascore.portal.repository.PipelineRepository;
import de.civitascore.portal.security.AllowedScopes;
import de.civitascore.portal.security.dto.PrincipalUserDetails;
import de.civitascore.portal.service.removal.DataSinkChange;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.removal.PreparedDataSinkChange;
import de.civitascore.portal.service.removal.RemovalNotConfirmedException;
import de.civitascore.portal.service.validation.DataSourceDatapoolScopeValidator;
import de.civitascore.portal.util.DataSourceScopeViolationException;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for managing {@link Pipeline} entities, which define data processing pipelines belonging
 * to a {@link DataSet}. Handles dataset and datasource relationship resolution, unique name
 * validation within a dataset, and version incrementing on updates.
 */
@Slf4j
@Service
public class PipelineService extends DataSetOwnedService<Pipeline, PipelineInputDTO> {

  private final PipelineRepository pipelineRepository;
  private final PipelineMapper pipelineMapper;
  private final DataSetRepository dataSetRepository;
  private final DataSourceRepository dataSourceRepository;
  private final ModelRegistryGateway modelRegistryGateway;
  private final DataSourceDatapoolScopeValidator datapoolScopeValidator;
  private final ObjectProvider<AllowedScopes> allowedScopesProvider;
  private final DataSinkRemovalService dataSinkRemovalService;
  private final MappingService mappingService;

  public PipelineService(
      PipelineRepository pipelineRepository,
      PipelineMapper pipelineMapper,
      DataSetRepository dataSetRepository,
      DataSourceRepository dataSourceRepository,
      ModelRegistryGateway modelRegistryGateway,
      DataSourceDatapoolScopeValidator datapoolScopeValidator,
      ObjectProvider<AllowedScopes> allowedScopesProvider,
      DataSetMutationGuard dataSetMutationGuard,
      DataSinkRemovalService dataSinkRemovalService,
      MappingService mappingService) {
    super(dataSetMutationGuard);
    this.pipelineRepository = pipelineRepository;
    this.pipelineMapper = pipelineMapper;
    this.dataSetRepository = dataSetRepository;
    this.dataSourceRepository = dataSourceRepository;
    this.modelRegistryGateway = modelRegistryGateway;
    this.datapoolScopeValidator = datapoolScopeValidator;
    this.allowedScopesProvider = allowedScopesProvider;
    this.dataSinkRemovalService = dataSinkRemovalService;
    this.mappingService = mappingService;
  }

  @Override
  protected PipelineRepository getRepository() {
    return pipelineRepository;
  }

  @Override
  protected PipelineMapper getMapper() {
    return pipelineMapper;
  }

  @Override
  protected String getEntityName() {
    return Pipeline.class.getSimpleName();
  }

  /**
   * Resolves the parent dataset and data source references after DTO-to-entity conversion.
   *
   * @param entity the pipeline entity
   * @param input the pipeline input DTO
   * @return the entity with resolved dataset and data source relationships
   * @throws ResourceNotFoundException if the dataset is not found
   * @throws org.springframework.security.access.AccessDeniedException if no scope header is present
   * @throws DataSourceScopeViolationException if a referenced data source does not exist or is not
   *     released for the Dataset's Data pool. The cases are deliberately indistinguishable.
   */
  @Override
  protected Pipeline postConvertToEntity(Pipeline entity, PipelineInputDTO input) {
    Optional.ofNullable(input.getDataSetId())
        .flatMap(dataSetRepository::findById)
        .ifPresentOrElse(
            entity::setDataSet,
            () -> {
              throw new ResourceNotFoundException(
                  DataSet.class.getSimpleName(), input.getDataSetId());
            });

    if (input.getDataSourceIds() != null && !input.getDataSourceIds().isEmpty()) {
      // Referencing a DataSource is authorized by the Use relationship, not by DATASOURCE_READ: the
      // dataset's datapool decides, and OPA has already enforced the caller's permission on the
      // dataset. The scope header must still be present — its absence means the request reached the
      // backend without passing OPA at all.
      requireScopeHeader();
      List<DataSource> dataSources = dataSourceRepository.findAllById(input.getDataSourceIds());
      resolveUsableReferences(entity.getDataSet(), input.getDataSourceIds(), dataSources);
      entity.setDataSources(new HashSet<>(dataSources));
    } else {
      entity.setDataSources(null);
    }

    if (entity.getId() != null) {
      storeDefinitionInRegistry(entity, input);
    }

    return super.postConvertToEntity(entity, input);
  }

  @Override
  protected Pipeline postCreate(Pipeline saved, PipelineInputDTO input) {
    PreparedDataSinkChange dataSinkChange =
        dataSinkRemovalService.prepare(
            DataSinkChange.linkPipeline(saved, requestedDataSinkIds(input)), false);
    storeDefinitionInRegistry(saved, input);
    dataSinkRemovalService.apply(dataSinkChange);
    return super.postCreate(saved, input);
  }

  /**
   * Updates the pipeline and links it to exactly the DataSinks in {@code input.dataSinkIds}. A
   * DataSink that loses its last pipeline is removed (see {@link DataSinkRemovalService}). Every
   * check runs before the first write.
   *
   * @throws InvalidInputException if a requested DataSink cannot be linked
   * @throws RemovalNotConfirmedException if the update removes a provisioned DataSink without
   *     {@code input.confirmDataLoss}
   */
  @Override
  @Transactional
  public Pipeline update(UUID id, PipelineInputDTO input) {
    Pipeline entity = findByIdOrThrow(id);
    PipelineInputDTO guarded = preProcessUpdateInput(input, entity);
    PreparedDataSinkChange dataSinkChange =
        dataSinkRemovalService.prepare(
            DataSinkChange.linkPipeline(entity, requestedDataSinkIds(guarded)),
            guarded.isConfirmDataLoss());
    Pipeline saved = saveUpdate(entity, guarded);
    dataSinkRemovalService.apply(dataSinkChange);
    return saved;
  }

  private static Set<UUID> requestedDataSinkIds(PipelineInputDTO input) {
    return input.getDataSinkIds() != null ? input.getDataSinkIds() : Set.of();
  }

  /**
   * Stores the pipeline definition (editor-built graph plus the React Flow layout merged in as
   * {@code x-ui-styles}) in the Model Forge registry and mirrors the assigned pin onto the shell.
   * When the input carries neither model nor styles, the content pin is cleared (a full update may
   * clear the definition); the logical URN is kept so a later store versions the same artifact.
   *
   * @param entity the pipeline entity
   * @param input the input DTO carrying model and styles
   */
  private void storeDefinitionInRegistry(Pipeline entity, PipelineInputDTO input) {
    boolean hasModel = input.getModel() != null && !input.getModel().isEmpty();
    // A PIPELINE artifact's content IS the CORE model; the React Flow layout only decorates it as
    // x-ui-styles. Without a model there is nothing to store or validate — a draft may still carry
    // layout but no graph yet — so clear the content pin rather than shipping a null/empty model to
    // Model Forge, which would reject it against pipeline.schema.json.
    if (!hasModel) {
      entity.setModelUrn(null);
      return;
    }
    if (entity.getModelUrn() != null
        && modelRegistryGateway.isUnchanged(
            entity.getModelUrn(), input.getModel(), input.getStyles())) {
      // Unchanged content writes nothing — a metadata-only update or PATCH round-trip must not
      // overwrite the registry version.
      return;
    }
    // The FRONTEND delivers a schema-valid CORE Pipeline document, which is stored verbatim: Model
    // Forge validates it against pipeline.schema.json, stamps $schema + id, and links the pipeline
    // with its whole reference closure into the DataSet's manifest. The backend reads only the
    // mappingRefs, since that link would make another DataSet's Mapping editable here.
    String dataSetUrn =
        entity.getDataSet() != null ? entity.getDataSet().getManifestLogicalUrn() : null;
    mappingService.requireOwnMappings(dataSetUrn, mappingRefs(input.getModel()));
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storePayload(
            PayloadKind.PIPELINE,
            Optional.ofNullable(entity.getModelLogicalUrn()),
            entity.getId(),
            entity.getName(),
            input.getModel(),
            input.getStyles(),
            dataSetUrn);
    if (entity.getModelLogicalUrn() == null) {
      entity.setModelLogicalUrn(pin.logicalUrn());
    }
    entity.setModelUrn(pin.versionedUrn());
  }

  private static List<String> mappingRefs(Map<String, Object> model) {
    if (!(model.get("nodes") instanceof List<?> nodes)) {
      return List.of();
    }
    List<String> refs = new ArrayList<>();
    for (Object node : nodes) {
      if (node instanceof Map<?, ?> fields
          && "mapping".equals(fields.get("kind"))
          && fields.get("mappingRef") instanceof String ref) {
        refs.add(ref);
      }
    }
    return refs;
  }

  /**
   * Validates pipeline name uniqueness within the parent dataset and increments the version number
   * on updates.
   *
   * @param entity the pipeline entity to validate
   * @return the entity with version incremented (for updates)
   * @throws UniqueConstraintViolationException if another pipeline with the same name exists in the
   *     same dataset
   */
  @Override
  protected Pipeline preSave(Pipeline entity) {
    validateUniqueName(entity);
    if (entity.getId() != null) {
      entity.setVersion(entity.getVersion() + 1);
    }
    return super.preSave(entity);
  }

  /**
   * Runs the datapool-confinement check and records who established the relationship.
   *
   * <p>Establishing a Use relationship no longer passes through {@code ScopeAccessAuthorizer},
   * which used to log every grant and denial with the acting user. This is now the only place the
   * decision is attributable, so both outcomes are logged here rather than left to the exception
   * handler.
   */
  private void resolveUsableReferences(
      DataSet dataSet, Collection<UUID> requestedIds, List<DataSource> found) {
    Map<UUID, DataSource> byId =
        found.stream().collect(Collectors.toMap(DataSource::getId, Function.identity()));
    List<UUID> notUsable =
        requestedIds.stream().distinct().filter(id -> !isUsable(byId.get(id), dataSet)).toList();

    UUID dataPoolId = dataSet.getDataPool() == null ? null : dataSet.getDataPool().getId();
    if (!notUsable.isEmpty()) {
      log.warn(
          "DataSource reference denied for user {} on dataset {} (datapool {}): requested={} notUsable={}",
          Encode.forJava(actingUserId()),
          dataSet.getId(),
          dataPoolId,
          requestedIds,
          notUsable);
      throw DataSourceScopeViolationException.notUsableInPipeline(notUsable);
    }
    log.info(
        "DataSource reference granted for user {} on dataset {} (datapool {}): {}",
        Encode.forJava(actingUserId()),
        dataSet.getId(),
        dataPoolId,
        requestedIds);
  }

  /**
   * Whether a referenced Data source may feed this Dataset's Pipelines. It must exist and be
   * released for the Dataset's Data pool. A nonexistent id ({@code null} here) is treated like an
   * unusable one so the cases stay indistinguishable to the caller.
   */
  private boolean isUsable(DataSource dataSource, DataSet dataSet) {
    return dataSource != null
        && datapoolScopeValidator.isPermitted(dataSource, dataSet.getDataPool());
  }

  /**
   * Denies when no scope header is present, i.e. the request reached the backend without passing
   * APISIX/OPA. Defence in depth: the datapool rule below is not an authorization check on the
   * caller, so this is the only caller-facing guard left on this path.
   */
  private void requireScopeHeader() {
    if (!allowedScopesProvider.getObject().isHeaderPresent()) {
      log.warn(
          "DataSource reference denied for user {}: no scope header present (direct backend access)",
          Encode.forJava(actingUserId()));
      throw new AccessDeniedException("Missing scope information for DataSource reference");
    }
  }

  /**
   * The acting user's id for the audit lines, or {@code unknown} when no principal is resolvable.
   */
  private String actingUserId() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof PrincipalUserDetails principal
        && principal.getUserId() != null) {
      return principal.getUserId().toString();
    }
    return "unknown";
  }

  private void validateUniqueName(Pipeline entity) {
    pipelineRepository
        .findAllByNameAndDataSetId(entity.getName(), entity.getDataSet().getId())
        .stream()
        .filter(result -> !result.getId().equals(entity.getId()))
        .findFirst()
        .ifPresent(_ -> {
          throw new UniqueConstraintViolationException(
              Pipeline.class.getSimpleName(),
              "name",
              entity.getName(),
              "datasetId",
              entity.getDataSet().getId().toString());
        });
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
   * Deletes the pipeline. Its DataSinks stay with the dataset unless this pipeline was their last
   * one; those are removed (see {@link DataSinkRemovalService}). The Pipeline's Model Forge
   * artifact goes first: Model Forge refuses to delete a Data sink configuration that it still
   * references.
   *
   * @param confirmDataLoss whether the caller accepts that stored data goes
   * @throws RemovalNotConfirmedException if the delete removes a provisioned DataSink without
   *     {@code confirmDataLoss}
   */
  @Transactional
  public void deleteById(UUID id, boolean confirmDataLoss) {
    Pipeline pipeline = preProcessDelete(id);
    PreparedDataSinkChange dataSinkChange =
        dataSinkRemovalService.prepare(DataSinkChange.deletePipeline(pipeline), confirmDataLoss);
    pipelineRepository.deleteById(id);
    postDelete(pipeline);
    dataSinkRemovalService.apply(dataSinkChange);
  }

  /**
   * After the pipeline row is deleted, delete the backing definition artifact from Model Forge in
   * the same transaction, taking with it the mappings no other pipeline uses. No-op when no
   * definition was ever stored.
   *
   * <p>A mapping left behind would still name the two data structures it joined and refuse their
   * deletion, and no route reaches a mapping once its pipeline is gone. The data source the
   * pipeline wired belongs to the data set and stays.
   *
   * @param entity the deleted pipeline
   */
  @Override
  protected void postDelete(Pipeline entity) {
    if (entity != null && entity.getModelLogicalUrn() != null) {
      modelRegistryGateway.deleteArtifact(entity.getModelLogicalUrn(), true);
    }
  }
}
