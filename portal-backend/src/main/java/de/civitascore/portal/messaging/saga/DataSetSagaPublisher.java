package de.civitascore.portal.messaging.saga;

import de.civitascore.configadapter.model.dataset.Dashboard;
import de.civitascore.configadapter.model.dataset.DataPipeline;
import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import de.civitascore.portal.configuration.PipelineClosureValidationProperties;
import de.civitascore.portal.configuration.SagaProperties;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.PermissionName;
import de.civitascore.portal.model.embedded.PipelineAction;
import de.civitascore.portal.model.embedded.PipelineRuntimeState;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.entity.Style;
import de.civitascore.portal.model.saga.DataSinkPayload;
import de.civitascore.portal.model.saga.LayerPayload;
import de.civitascore.portal.model.saga.NamedApiPayload;
import de.civitascore.portal.model.saga.StylePayload;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.AssignmentRepository;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.service.DashboardModelStore;
import de.civitascore.portal.service.DataSetStaticNames;
import de.civitascore.portal.service.DataSinkDefinitions;
import de.civitascore.portal.service.NgsiLdContextService;
import de.civitascore.portal.util.InvalidInputException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.owasp.encoder.Encode;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Publishes dataset saga trigger messages to Kafka for the config-adapter orchestrator. Supports
 * create, update, and delete saga triggers that provision or tear down FROST, APISIX, and
 * pipeline-engine infrastructure. Sends synchronously to ensure Kafka acceptance before the
 * database transaction commits.
 */
@Slf4j
@Service
public class DataSetSagaPublisher {

  private static final Set<String> DATA_STRUCTURE_TYPES = Set.of("element", "datastructure");

  /** CORE groups holding this permission edit the dataset's dashboards in the engine. */
  private static final String DASHBOARD_EDIT_PERMISSION =
      PermissionName.DATASET_DASHBOARD_UPDATE.name();

  /** CORE groups holding this permission view the dataset's published dashboards. */
  private static final String DASHBOARD_VIEW_PERMISSION =
      PermissionName.DATASET_DASHBOARD_READ.name();

  private static final Set<String> EXPANDED_TYPES = Set.of("datasource", "datasink", "mapping");

  private final KafkaTemplate<String, String> eventKafkaTemplate;
  private final ObjectMapper objectMapper;
  private final SagaProperties sagaProperties;
  private final DataSinkRepository dataSinkRepository;
  private final DashboardRepository dashboardRepository;
  private final AssignmentRepository assignmentRepository;
  private final ModelRegistryGateway modelRegistryGateway;
  private final DashboardModelStore dashboardModelStore;
  private final PipelineClosureValidationProperties closureProperties;
  private final NgsiLdContextService ngsiLdContextService;
  private final DataSetStaticNames dataSetStaticNames;
  private final DataSinkDefinitions dataSinkDefinitions;

  public DataSetSagaPublisher(
      KafkaTemplate<String, String> eventKafkaTemplate,
      ObjectMapper objectMapper,
      SagaProperties sagaProperties,
      DataSinkRepository dataSinkRepository,
      DashboardRepository dashboardRepository,
      AssignmentRepository assignmentRepository,
      ModelRegistryGateway modelRegistryGateway,
      DashboardModelStore dashboardModelStore,
      PipelineClosureValidationProperties closureProperties,
      NgsiLdContextService ngsiLdContextService,
      DataSetStaticNames dataSetStaticNames,
      DataSinkDefinitions dataSinkDefinitions) {
    this.eventKafkaTemplate = eventKafkaTemplate;
    this.objectMapper = objectMapper;
    this.sagaProperties = sagaProperties;
    this.dataSinkRepository = dataSinkRepository;
    this.dashboardRepository = dashboardRepository;
    this.assignmentRepository = assignmentRepository;
    this.modelRegistryGateway = modelRegistryGateway;
    this.dashboardModelStore = dashboardModelStore;
    this.closureProperties = closureProperties;
    this.ngsiLdContextService = ngsiLdContextService;
    this.dataSetStaticNames = dataSetStaticNames;
    this.dataSinkDefinitions = dataSinkDefinitions;
  }

  /**
   * Publishes a {@code DATASET_CREATE} saga trigger. See {@link SagaTrigger} for the contract.
   *
   * <p>{@code openDataAccess} is intentionally NOT part of the saga payload: routes are always
   * provisioned protected and the FROST project is always private. Open data access is decided by
   * OPA at request time from the persisted {@code openDataAccess} flag (read via the AuthZ
   * Repository), not by saga-time route/FROST configuration.
   *
   * <p>The FROST adapter finds a prior release's project itself, by looking up the datasetId suffix
   * of its name. The {@code projectId} the trigger carries only names the project to delete when no
   * active FROST Data sink remains.
   */
  public void publishCreateRequested(DataSet dataset) {
    verifyLayerStyleReferences(dataset);
    List<String> editorGroupIds = groupIdsWithPermission(dataset, DASHBOARD_EDIT_PERMISSION);
    List<Dashboard> dashboards = buildDashboards(dataset, editorGroupIds);
    var trigger =
        SagaTrigger.DatasetCreate.of(
            dataset.getId().toString(),
            dataset.getName(),
            staticName(dataset),
            dataset.getDescription(),
            dataset.getProjectId(),
            buildDatasinks(dataset, true, DataSinkState.ACTIVE),
            buildPendingUnprovisionDatasinks(dataset),
            buildLayers(dataset),
            buildStyles(dataset),
            buildPipelines(dataset.getPipelines(), PipelineAction.ADD),
            buildNamedApis(dataset),
            dashboards,
            deletedDashboardIds(dataset),
            editorGroupIds,
            datasetCreatorGroupIds(),
            buildArtifacts(dataset.getPipelines(), dashboards),
            dataset.getReleasedNgsiLdSlug());
    sendTrigger(trigger);
  }

  /**
   * Publishes a {@code DATASET_UPDATE} saga trigger with a pipeline diff against {@code
   * previousPipelines}. Toggling {@code openDataAccess} does not trigger any route/FROST change —
   * it only changes what OPA reads per request (see {@link #publishCreateRequested}).
   *
   * <p>A {@code STOPPED} pipeline is left out of the trigger, with its artifacts: the update does
   * not replace or restart its process group, and the saga result does not list it. It runs again
   * only after an unrelease and a release.
   */
  public void publishUpdateRequested(DataSet dataset, Set<Pipeline> previousPipelines) {
    verifyLayerStyleReferences(dataset);
    List<String> editorGroupIds = groupIdsWithPermission(dataset, DASHBOARD_EDIT_PERMISSION);
    List<Dashboard> dashboards = buildDashboards(dataset, editorGroupIds);
    var trigger =
        SagaTrigger.DatasetUpdate.of(
            dataset.getId().toString(),
            dataset.getName(),
            staticName(dataset),
            dataset.getDescription(),
            dataset.getProjectId(),
            buildRouteIds(dataset),
            dataset.getServiceId(),
            dataset.getPipelineIds(),
            buildDatasinks(dataset, true, DataSinkState.ACTIVE),
            buildLayers(dataset),
            buildStyles(dataset),
            buildPipelineDiff(previousPipelines, dataset.getPipelines()),
            buildNamedApis(dataset),
            dashboards,
            deletedDashboardIds(dataset),
            editorGroupIds,
            datasetCreatorGroupIds(),
            buildArtifacts(withoutStopped(dataset.getPipelines()), dashboards));
    sendTrigger(trigger);
  }

  /**
   * Publishes a {@code DATASET_DASHBOARD_SYNC} saga trigger. It brings the dashboards, the deleted
   * dashboards and the dashboard rights of an AVAILABLE dataset to the dashboard service, without
   * an update of FROST, APISIX, GeoServer or the pipelines.
   */
  public void publishDashboardSyncRequested(DataSet dataset) {
    List<String> editorGroupIds = groupIdsWithPermission(dataset, DASHBOARD_EDIT_PERMISSION);
    List<Dashboard> dashboards = buildDashboards(dataset, editorGroupIds);
    var trigger =
        SagaTrigger.DatasetDashboardSync.of(
            dataset.getId().toString(),
            dataset.getName(),
            staticName(dataset),
            dataset.getProjectId(),
            buildDatasinks(dataset, false, DataSinkState.ACTIVE),
            dashboards,
            deletedDashboardIds(dataset),
            editorGroupIds,
            datasetCreatorGroupIds(),
            buildArtifacts(List.of(), dashboards));
    sendTrigger(trigger);
  }

  /**
   * Publishes a {@code DATASET_DASHBOARD_CLEANUP} saga trigger for a deleted dataset. The saga
   * deletes the dashboard-service datasets stamped with the dataset id and the given dashboards.
   */
  public void publishDashboardCleanupRequested(
      UUID sagaId, UUID datasetId, List<String> externalDashboardIds) {
    sendTrigger(
        SagaTrigger.DatasetDashboardCleanup.of(
            sagaId.toString(), datasetId.toString(), externalDashboardIds));
  }

  /**
   * Publishes a {@code DATASET_UNRELEASE} saga trigger. Carries only the route/pipeline fields the
   * teardown needs — {@code projectId}/{@code frostBaseUrl}/{@code datasinks} are deliberately
   * omitted because the data-holding sink is kept. It also carries the external ids of the
   * dashboards, so the saga withdraws their publication in the dashboard service.
   */
  public void publishUnreleaseRequested(DataSet dataset) {
    var trigger =
        SagaTrigger.DatasetUnrelease.of(
            dataset.getId().toString(),
            buildRouteIds(dataset),
            dataset.getServiceId(),
            dataset.getPipelineIds(),
            buildNamedApis(dataset),
            externalDashboardIds(dataset));
    sendTrigger(trigger);
  }

  /**
   * The static name of the dataset: the name of its readable SQL schema. CORE generates it once,
   * when the dataset is created, and stores it on the dataset and in its Model Forge manifest. It
   * then stays the same: a renamed dataset keeps its PostGIS views, its FROST schema and the
   * dashboard-service datasets on them. A dataset from before the static name gets it at the start
   * of the backend ({@code DataSetStaticNameBackfill}) or here, with its next saga.
   */
  String staticName(DataSet dataset) {
    if (dataset.getStaticName() != null && !dataset.getStaticName().isBlank()) {
      return dataset.getStaticName();
    }
    String stored =
        dataSetStaticNames.assign(
            dataset.getId(), dataset.getName(), dataset.getManifestLogicalUrn());
    dataset.setStaticName(stored);
    return stored;
  }

  /** Publishes a {@code DATASET_DELETE} saga trigger. */
  public void publishDeleteRequested(DataSet dataset) {
    var trigger =
        SagaTrigger.DatasetDelete.of(
            dataset.getId().toString(),
            staticName(dataset),
            dataset.getProjectId(),
            dataset.getFrostBaseUrl(),
            buildRouteIds(dataset),
            // The APISIX serviceId is deterministically the dataset id (the adapter returns it as
            // such on CREATE). Deriving it here instead of reading the persisted cache field lets
            // DELETE_ROUTE address the routes/upstream even after an unrelease cleared serviceId —
            // the delete is 404-tolerant, so an already-torn-down route is a clean no-op.
            dataset.getId().toString(),
            dataset.getPipelineIds(),
            // No @context: the delete removes the Dataset's folder in the context backend as a
            // whole, so it needs no document.
            buildDatasinks(dataset, false, DataSinkState.ACTIVE, DataSinkState.PENDING_UNPROVISION),
            buildNamedApis(dataset),
            externalDashboardIds(dataset));
    sendTrigger(trigger);
  }

  /**
   * Ids of all dashboards of the dataset in the dashboard service, including the ones deleted in
   * CORE but not yet removed there. See {@link #dashboardServiceRef(String, UUID)}.
   */
  public List<String> externalDashboardIds(DataSet dataset) {
    return Stream.concat(
            dashboardRepository.findByDataSetId(dataset.getId()).stream()
                .map(entity -> dashboardServiceRef(entity.getExternalDashboardId(), entity.getId()))
                .filter(Objects::nonNull),
            deletedDashboardIds(dataset).stream())
        .distinct()
        .toList();
  }

  /**
   * The id that finds a dashboard in the dashboard service: its external id, or the CORE dashboard
   * id when CORE has no external id. The dashboard service uses the CORE dashboard id as the UUID
   * of the dashboard, so it also finds a dashboard that a failed saga created before CORE got its
   * external id.
   */
  public static String dashboardServiceRef(String externalDashboardId, UUID dashboardId) {
    if (externalDashboardId != null && !externalDashboardId.isBlank()) {
      return externalDashboardId;
    }
    return dashboardId == null ? null : dashboardId.toString();
  }

  /**
   * Dashboard-service ids of dashboards deleted in CORE that the dashboard service still has, see
   * {@link DataSet#getDeletedDashboardIds()}.
   */
  private static List<String> deletedDashboardIds(DataSet dataset) {
    return dataset.getDeletedDashboardIds() == null
        ? List.of()
        : List.copyOf(dataset.getDeletedDashboardIds());
  }

  /**
   * Reads a configuration payload from the registry by its versioned pin. Returns {@code null} when
   * no configuration was ever stored ({@code urn} null — e.g. FROST sinks); fails the publish when
   * a stored pin cannot be resolved (host/registry inconsistency).
   */
  private Map<String, Object> fetchConfiguration(String urn, String entityName, UUID entityId) {
    if (urn == null) {
      return null;
    }
    return modelRegistryGateway
        .fetchPayload(urn)
        .map(ModelRegistryGateway.RegistryDocument::content)
        .orElseThrow(() ->
            new InvalidInputException(
                entityName,
                entityId,
                "Stored configuration not found in the model registry: " + urn));
  }

  /**
   * The Data storages of the dataset in the given states, as the config-adapter reads them: one
   * entry per POSTGIS table, one FROST entry, and one NGSI_LD entry per entity type of the storage,
   * each keyed by the storage's configuration URN. With PENDING_UNPROVISION, the storages and
   * tables that wait for their removal are listed as well, without an id.
   *
   * @param withContext whether each {@code NGSI_LD} entry carries its JSON-LD {@code @context}
   *     document (C13): true for the triggers that provision the Dataset
   */
  private List<DataSinkPayload> buildDatasinks(
      DataSet dataset, boolean withContext, DataSinkState... states) {
    Set<DataSinkState> wanted = Set.of(states);
    List<DataSinkPayload> payloads = new ArrayList<>();
    for (DataSink sink : dataSinkRepository.findByDataSetId(dataset.getId())) {
      if (!wanted.contains(sink.getState())) {
        continue;
      }
      if (wanted.contains(DataSinkState.PENDING_UNPROVISION)) {
        payloads.addAll(pendingEntriesOf(sink));
      }
      if (!sink.isActive()) {
        continue;
      }
      switch (sink.getDataSinkType()) {
        case POSTGIS -> payloads.addAll(tablesOf(sink));
        case FROST ->
            payloads.add(
                new DataSinkPayload(
                    sink.getConfigurationUrn(),
                    sink.getDataSinkType().name(),
                    configurationOf(sink),
                    null,
                    null));
        case NGSI_LD -> payloads.addAll(entityTypesOf(sink, withContext));
      }
    }
    return payloads;
  }

  /** Returns {@code null} when nothing is pending, so the JSON field is omitted. */
  private List<DataSinkPayload> buildPendingUnprovisionDatasinks(DataSet dataset) {
    List<DataSinkPayload> pending = new ArrayList<>();
    for (DataSink sink : dataSinkRepository.findByDataSetId(dataset.getId())) {
      pending.addAll(pendingEntriesOf(sink));
    }
    return pending.isEmpty() ? null : pending;
  }

  private Map<String, Object> configurationOf(DataSink sink) {
    return fetchConfiguration(sink.getConfigurationUrn(), "DataSink", sink.getId());
  }

  private List<DataSinkPayload> tablesOf(DataSink sink) {
    Map<String, String> elementByName = dataSinkDefinitions.elementsByName(sink);
    return sink.getTables().stream()
        .filter(DataSinkTable::isActive)
        .sorted(Comparator.comparing(DataSinkTable::getName))
        .map(table -> {
          String element = elementByName.get(table.getName());
          if (element == null) {
            throw new InvalidInputException(
                "DataSinkTable",
                table.getId(),
                "Table " + table.getName() + " is missing from its Data storage definition");
          }
          return new DataSinkPayload(
              sink.getConfigurationUrn(),
              DataSinkType.POSTGIS.name(),
              Map.of("connectionType", "postgis", "tableName", table.getName(), "element", element),
              fetchInlinedSchema(element, "DataSinkTable", "element"),
              null);
        })
        .toList();
  }

  /**
   * What of the storage waits for its removal: the pending tables of a POSTGIS storage, or a
   * pending FROST or NGSI_LD storage as one entry, whose teardown removes all its data.
   */
  private static List<DataSinkPayload> pendingEntriesOf(DataSink sink) {
    String type = sink.getDataSinkType().name();
    return switch (sink.getDataSinkType()) {
      case POSTGIS ->
          sink.getTables().stream()
              .filter(table -> !table.isActive() || !sink.isActive())
              .sorted(Comparator.comparing(DataSinkTable::getName))
              .map(table ->
                  new DataSinkPayload(null, type, Map.of("tableName", table.getName()), null, null))
              .toList();
      case FROST, NGSI_LD ->
          sink.isActive() ? List.of() : List.of(new DataSinkPayload(null, type, null, null, null));
    };
  }

  /** One entry per entity type of the storage, with the Data structure version of that type. */
  private List<DataSinkPayload> entityTypesOf(DataSink sink, boolean withContext) {
    Map<UUID, String> elements = dataSinkDefinitions.elementsById(sink);
    return sink.getEntityTypes().stream()
        .sorted(Comparator.comparing(DataSinkEntityType::getEntityType))
        .map(type -> {
          String element = elements.get(type.getId());
          if (element == null) {
            throw new InvalidInputException(
                "DataSinkEntityType",
                type.getId(),
                "Entity type "
                    + type.getEntityType()
                    + " is missing from its Data storage definition");
          }
          Map<String, Object> configuration =
              Map.of(
                  "connectionType",
                  "ngsi_ld",
                  "element",
                  element,
                  "entityType",
                  type.getEntityType());
          return new DataSinkPayload(
              sink.getConfigurationUrn(),
              DataSinkType.NGSI_LD.name(),
              configuration,
              fetchInlinedSchema(element, "DataSink", "element"),
              withContext ? resolveContext(sink, configuration) : null);
        })
        .toList();
  }

  /**
   * The JSON-LD {@code @context} document of an {@code NGSI_LD} entity type, from the builder that
   * also serves the named API links. Throws {@link InvalidInputException} when the document cannot
   * be built, so no entity type ships without its context.
   */
  private Map<String, Object> resolveContext(DataSink sink, Map<String, Object> sinkConfig) {
    Object element = sinkConfig.get("element");
    Object entityType = sinkConfig.get("entityType");
    String contextId;
    try {
      contextId =
          NgsiLdContextId.of(
              element instanceof String value ? value : null,
              entityType instanceof String value ? value : null);
    } catch (IllegalArgumentException e) {
      throw new InvalidInputException(
          "DataSink",
          sink.getId(),
          "NGSI_LD entity type has no valid element URN and name for its JSON-LD @context");
    }
    return ngsiLdContextService
        .context(contextId)
        .orElseThrow(() ->
            new InvalidInputException(
                "DataSink",
                sink.getId(),
                "No JSON-LD @context for "
                    + contextId
                    + ": the Data structure version is not AVAILABLE or has no model"));
  }

  /**
   * All WFS/WMS layers attached to the dataset, mapped to the payload shape. Returns {@code null}
   * when the dataset has no layers so {@code @JsonInclude(NON_NULL)} drops the field — keeps {@code
   * hasLayers=false} on the consumer side when no layers are configured.
   */
  private List<LayerPayload> buildLayers(DataSet dataset) {
    if (dataset.getLayers() == null || dataset.getLayers().isEmpty()) {
      return null;
    }
    return dataset.getLayers().stream().map(this::toLayerPayload).toList();
  }

  private LayerPayload toLayerPayload(Layer layer) {
    return new LayerPayload(
        layer.getId().toString(),
        layer.getLayerName(),
        resolveNativeName(layer),
        layer.getCrs(),
        layer.getGeometryColumnRef(),
        layer.getNativeBoundingBox(),
        layer.getLatLonBoundingBox(),
        layer.getDefaultStyle() != null ? layer.getDefaultStyle().getName() : null,
        buildAlternativeStyleNames(layer),
        layer.getTitle(),
        layer.getDescription(),
        layer.getAttribute(),
        layer.getCqlFilter());
  }

  /**
   * Sorted list of style names a layer references in addition to its default. Sorted so the JSON
   * output is stable across runs (the underlying {@link java.util.Set} has no defined iteration
   * order). Returns {@code null} when empty so {@code @JsonInclude(NON_NULL)} drops the field.
   */
  private List<String> buildAlternativeStyleNames(Layer layer) {
    if (layer.getAlternativeStyles() == null || layer.getAlternativeStyles().isEmpty()) {
      return null;
    }
    return layer.getAlternativeStyles().stream().map(Style::getName).sorted().toList();
  }

  /**
   * All SLD styles attached to the dataset, mapped to the payload shape. Carried once at the
   * dataset level; layers reference these by name. Returns {@code null} when the dataset has no
   * styles so {@code @JsonInclude(NON_NULL)} drops the field — keeps {@code hasStyles=false} on the
   * consumer side.
   */
  private List<StylePayload> buildStyles(DataSet dataset) {
    if (dataset.getStyles() == null || dataset.getStyles().isEmpty()) {
      return null;
    }
    return dataset.getStyles().stream()
        .map(s -> new StylePayload(s.getName(), s.getSldContent()))
        .toList();
  }

  /**
   * Fails the publish if a layer references a style that is not owned by the same dataset. Identity
   * is checked by {@code Style.id} (not name) so a layer cannot pick up a style from another
   * dataset that happens to share a name. The DB does not enforce this cross-table invariant, so
   * this check is defense-in-depth. Failing here propagates as an {@link InvalidInputException}
   * before the trigger is serialized or sent to Kafka.
   */
  private void verifyLayerStyleReferences(DataSet dataset) {
    if (dataset.getLayers() == null || dataset.getLayers().isEmpty()) {
      return;
    }
    Set<UUID> ownedStyleIds =
        dataset.getStyles() == null
            ? Set.of()
            : dataset.getStyles().stream().map(Style::getId).collect(Collectors.toSet());
    for (Layer layer : dataset.getLayers()) {
      if (layer.getDefaultStyle() != null) {
        checkStyleOwnership(layer, layer.getDefaultStyle(), ownedStyleIds, "defaultStyle");
      }
      if (layer.getAlternativeStyles() != null) {
        for (Style s : layer.getAlternativeStyles()) {
          checkStyleOwnership(layer, s, ownedStyleIds, "alternativeStyles");
        }
      }
    }
  }

  private void checkStyleOwnership(
      Layer layer, Style style, Set<UUID> ownedStyleIds, String field) {
    if (style.getId() == null || !ownedStyleIds.contains(style.getId())) {
      throw new InvalidInputException(
          "Layer",
          field,
          "Layer " + layer.getId() + " references style not owned by dataset: " + style.getName());
    }
  }

  /** The table the layer shows; GeoServer publishes it under this native name. */
  private static String resolveNativeName(Layer layer) {
    return layer.getTable().getName();
  }

  private Map<String, Object> fetchInlinedSchema(
      String urn, String resourceType, String resourceInfo) {
    return modelRegistryGateway
        .fetchInlinedModel(urn)
        .filter(model -> !model.isEmpty())
        .orElseThrow(() ->
            new InvalidInputException(
                resourceType,
                resourceInfo,
                "Referenced Data structure " + urn + " not found or has no model"));
  }

  /**
   * The {@code artifacts} of a CREATE or UPDATE trigger: every artifact the given Pipelines
   * reference plus each Dataset Dashboard model, keyed by its CORE URN. Pipeline artifacts use the
   * URNs reported by Model Forge's dependency graph; dashboard artifacts use their model pins. The
   * map is sorted for a deterministic payload. A Data structure is its inlined view, every other
   * artifact its stored document.
   *
   * <p>The config-adapter is callback-free, so it resolves every Pipeline node from this map. The
   * host learns the references from the dependency graph and never interprets Pipeline or Mapping
   * content. The walk stops at a Data structure, because its inlined view already contains the Data
   * structures it references.
   *
   * <p>A source node names its Data source by {@code :latest}, which the dependency graph reports
   * as the current configuration. A sink node, and a source node that a client stored with a pin,
   * keeps the configuration version that was current when it was picked, while a later edit or
   * release moves the entity on. The walk therefore also starts at the current configuration of
   * every associated Data source and Data sink, the version that {@code dataSourceIds} and {@code
   * dataSinkIds} name and that the adapter deploys.
   *
   * @throws InvalidInputException if the walk reaches an artifact the registry does not hold, an
   *     artifact type the payload does not carry, or more than {@code
   *     dataset.closure-validation.max-depth} hops, so that an incomplete map is never published
   */
  private Map<String, Map<String, Object>> buildArtifacts(
      Collection<Pipeline> pipelines, List<Dashboard> dashboards) {
    Map<String, Map<String, Object>> artifacts = new TreeMap<>();
    for (Dashboard dashboard : dashboards) {
      Map<String, Object> model =
          modelRegistryGateway
              .fetchPayload(dashboard.modelUrn())
              .map(ModelRegistryGateway.RegistryDocument::content)
              .orElseThrow(() ->
                  new InvalidInputException(
                      "Dashboard",
                      UUID.fromString(dashboard.id()),
                      "Dashboard model was not found in Model Forge"));
      artifacts.put(dashboard.modelUrn(), model);
    }
    for (Pipeline pipeline : pipelines) {
      if (pipeline.getModelUrn() != null) {
        collectArtifacts(pipeline, artifacts);
      }
    }
    return artifacts;
  }

  private void collectArtifacts(Pipeline pipeline, Map<String, Map<String, Object>> artifacts) {
    List<String> frontier =
        new ArrayList<>(modelRegistryGateway.dependencyUrns(pipeline.getModelUrn()));
    frontier.addAll(dataSourceUrns(pipeline));
    frontier.addAll(dataSinkUrns(pipeline));
    for (int depth = 1; !frontier.isEmpty(); depth++) {
      List<String> next = new ArrayList<>();
      for (String urn : frontier) {
        if (!artifacts.containsKey(urn)) {
          next.addAll(collectArtifact(pipeline, urn, artifacts));
        }
      }
      next.removeIf(artifacts::containsKey);
      if (!next.isEmpty() && depth + 1 > closureProperties.maxDepth()) {
        throw new InvalidInputException(
            "Pipeline",
            pipeline.getId(),
            "The artifacts of this pipeline reach beyond "
                + closureProperties.maxDepth()
                + " references");
      }
      frontier = next;
    }
  }

  /** Puts {@code urn} into {@code artifacts} and returns the dependencies to walk next. */
  private List<String> collectArtifact(
      Pipeline pipeline, String urn, Map<String, Map<String, Object>> artifacts) {
    String type = modelRegistryGateway.artifactType(urn);
    if (DATA_STRUCTURE_TYPES.contains(type)) {
      artifacts.put(urn, fetchInlinedSchema(urn, "Pipeline", pipeline.getId().toString()));
      return List.of();
    }
    if (!EXPANDED_TYPES.contains(type)) {
      throw new InvalidInputException(
          "Pipeline",
          pipeline.getId(),
          "Referenced artifact " + urn + " has the type " + type + ", which no pipeline uses");
    }
    artifacts.put(
        urn,
        modelRegistryGateway
            .fetchPayload(urn)
            .map(ModelRegistryGateway.RegistryDocument::content)
            .orElseThrow(() ->
                new InvalidInputException(
                    "Pipeline",
                    pipeline.getId(),
                    "Referenced artifact not found in the model registry: " + urn)));
    return modelRegistryGateway.dependencyUrns(urn);
  }

  private List<DataPipeline> buildPipelines(Set<Pipeline> pipelines, PipelineAction action) {
    return pipelines.stream().map(p -> toPipelineEntry(p, action)).toList();
  }

  private List<DataPipeline> buildPipelineDiff(Set<Pipeline> previous, Set<Pipeline> current) {
    Set<UUID> previousIds =
        previous == null
            ? Set.of()
            : previous.stream().map(Pipeline::getId).collect(Collectors.toSet());
    Map<UUID, Pipeline> currentMap =
        current.stream().collect(Collectors.toMap(Pipeline::getId, p -> p));

    List<DataPipeline> result = new ArrayList<>();

    for (Pipeline pipeline : withoutStopped(currentMap.values())) {
      PipelineAction action =
          previousIds.contains(pipeline.getId()) ? PipelineAction.UPDATE : PipelineAction.ADD;
      result.add(toPipelineEntry(pipeline, action));
    }

    for (UUID id : previousIds) {
      if (!currentMap.containsKey(id)) {
        result.add(
            new DataPipeline(
                id.toString(), "0", PipelineAction.DELETE.name(), null, List.of(), List.of()));
      }
    }

    return result;
  }

  private static List<Pipeline> withoutStopped(Collection<Pipeline> pipelines) {
    return pipelines.stream()
        .filter(pipeline ->
            pipeline.getRuntimeStatus() == null
                || pipeline.getRuntimeStatus().getState() != PipelineRuntimeState.STOPPED)
        .toList();
  }

  /**
   * Returns {@code null} when the dataset has no named APIs, so the JSON field is omitted. Each
   * entry contains {@code subscriptionsEnabled} and {@code writesEnabled}, also when they are off,
   * and its own {@code notificationAllowlist}, also when it is empty (R-49).
   */
  private List<NamedApiPayload> buildNamedApis(DataSet dataset) {
    if (dataset.getNamedApis().isEmpty()) {
      return null;
    }
    return dataset.getNamedApis().stream()
        .map(api ->
            new NamedApiPayload(
                api.getSlug(),
                api.getStandard().name(),
                api.getVersion(),
                api.getName(),
                api.getDescription(),
                api.isSubscriptionsEnabled(),
                api.isWritesEnabled(),
                api.getNotificationAllowlist()))
        .toList();
  }

  /**
   * Dashboards are provisioned with the dataset, so their dashboard-service datasets already exist.
   * The access lists depend only on the dataset, so the editors are passed in and the viewers are
   * read once for all dashboards.
   */
  private List<Dashboard> buildDashboards(DataSet dataset, List<String> editorGroupIds) {
    var dashboards = dashboardRepository.findByDataSetId(dataset.getId());
    if (dashboards.isEmpty()) {
      return List.of();
    }
    List<String> viewerGroupIds = groupIdsWithPermission(dataset, DASHBOARD_VIEW_PERMISSION);
    return dashboards.stream()
        .map(d -> toDashboardModel(dataset, d, editorGroupIds, viewerGroupIds))
        .toList();
  }

  /** Ensures each engine binding points to a model stored in the DataSet manifest. */
  private Dashboard toDashboardModel(
      DataSet dataset,
      de.civitascore.portal.model.entity.Dashboard entity,
      List<String> editorGroupIds,
      List<String> viewerGroupIds) {
    String manifestUrn = dataset.getManifestLogicalUrn();
    if (manifestUrn == null || manifestUrn.isBlank()) {
      throw new InvalidInputException(
          "Dashboard", entity.getId(), "DataSet has no Model Forge manifest to hold dashboards");
    }
    if (entity.getModelUrn() == null || entity.getModelUrn().isBlank()) {
      // A dashboard from before the Model Forge link has no model yet; it gets one on first use.
      dashboardModelStore.store(dataset, entity);
    }
    return new Dashboard(
        entity.getId().toString(),
        entity.getModelUrn(),
        entity.getExternalDashboardId(),
        editorGroupIds,
        viewerGroupIds,
        Boolean.TRUE.equals(dataset.getOpenDataAccess()));
  }

  /**
   * Builds the {@code slug -> routeId} map describing APISIX routes the orchestrator currently owns
   * for this dataset. Returns null when no entry has a populated {@code routeId} so
   * {@code @JsonInclude(NON_NULL)} drops the field; defense-in-depth against the DB {@code NOT
   * NULL} / {@code UNIQUE(dataset_id, slug)} constraints.
   *
   * <p><b>Contract with the orchestrator:</b>
   *
   * <ul>
   *   <li>{@code null} / field omitted — no existing routes; the CREATE saga provisions one route
   *       per named API from scratch.
   *   <li>Non-empty map — one entry per named-API route the dataset already owns, keyed by slug. It
   *       is 1:1 with {@code namedApis} because named APIs are immutable once the dataset is
   *       released (#1379/#1384): the APISIX handler iterates this map to UPDATE (re-apply auth) or
   *       DELETE/RESTORE each route — it does NOT add routes for new slugs. New named APIs are only
   *       ever provisioned by a fresh CREATE saga (unrelease → edit in DRAFT → re-release).
   * </ul>
   */
  private Map<String, String> buildRouteIds(DataSet dataset) {
    if (dataset.getNamedApis().isEmpty()) {
      return null;
    }
    Map<String, String> routeIds =
        dataset.getNamedApis().stream()
            .filter(api -> api.getRouteId() != null)
            .collect(
                Collectors.toMap(
                    api -> {
                      if (api.getSlug() == null) {
                        throw invariant(
                            "NamedApi %s on dataset %s has null slug",
                            api.getId(), dataset.getId());
                      }
                      return api.getSlug();
                    },
                    api -> api.getRouteId(),
                    (existing, duplicate) -> {
                      throw invariant(
                          "Dataset %s has duplicate slug; routeIds %s and %s",
                          dataset.getId(), existing, duplicate);
                    }));
    return routeIds.isEmpty() ? null : routeIds;
  }

  private static IllegalStateException invariant(String fmt, Object... args) {
    return new IllegalStateException(
        String.format(fmt, args) + " (DB constraint should prevent this)");
  }

  private DataPipeline toPipelineEntry(Pipeline pipeline, PipelineAction action) {
    // The model holds the clean CORE Pipeline document (nodes/edges referencing source/sink/mapping
    // by CORE URN), stored in the Model Forge registry and pinned by the pipeline's modelUrn. The
    // gateway strips the x-ui-styles keyword (React Flow layout), which was never part of the saga
    // payload. The config-adapter (NiFi) is the only place engine specifics appear.
    Map<String, Object> model =
        pipeline.getModelUrn() == null
            ? null
            : modelRegistryGateway
                .fetchPayload(pipeline.getModelUrn())
                .map(ModelRegistryGateway.RegistryDocument::content)
                .orElseThrow(() ->
                    new InvalidInputException(
                        "Pipeline",
                        pipeline.getId(),
                        "Stored pipeline definition not found in the model registry: "
                            + pipeline.getModelUrn()));
    return new DataPipeline(
        pipeline.getId().toString(),
        String.valueOf(pipeline.getVersion()),
        action.name(),
        model,
        dataSourceUrns(pipeline),
        dataSinkUrns(pipeline));
  }

  /**
   * The current configuration CORE URNs (not GUIDs) of the Pipeline's Data sources, which the
   * adapter matches against the graph's {@code sourceRef} by logical URN. Sorted so the payload is
   * deterministic (relations are unordered sets). A source without a stored configuration is
   * skipped.
   */
  private static List<String> dataSourceUrns(Pipeline pipeline) {
    // The relation is a @Builder.Default set and Hibernate never loads it as null (empty for a
    // pipeline without sources), so null can only mean a corrupted entity reached the publisher —
    // fail loud rather than publish a silently empty association.
    if (pipeline.getDataSources() == null) {
      throw invariant("pipeline %s has a null dataSources relation", pipeline.getId());
    }
    return pipeline.getDataSources().stream()
        .map(DataSource::getConfigurationUrn)
        .filter(Objects::nonNull)
        .sorted()
        .toList();
  }

  /** The Data sink counterpart of {@link #dataSourceUrns}. */
  private List<String> dataSinkUrns(Pipeline pipeline) {
    return dataSinkRepository.findByPipelinesId(pipeline.getId()).stream()
        .map(DataSink::getConfigurationUrn)
        .filter(Objects::nonNull)
        .sorted()
        .toList();
  }

  /**
   * Serializes and sends the saga trigger to Kafka synchronously (blocking). If Kafka rejects or
   * times out, the exception propagates before {@code @Transactional} commits, rolling back the DB
   * change. This guards against the "DB committed, Kafka missed" case. The inverse risk remains: if
   * Kafka accepts the message but the DB commit subsequently fails, the trigger is already in
   * flight with no corresponding DB state. Eliminating that would require
   * {@code @TransactionalEventListener(AFTER_COMMIT)}, which is a larger structural change.
   */
  private void sendTrigger(SagaTrigger trigger) {
    String datasetId = trigger.datasetId();
    String sagaType = trigger.sagaType().name();
    String json = toJson(trigger);
    int payloadBytes = json.getBytes(StandardCharsets.UTF_8).length;
    try {
      eventKafkaTemplate
          .send(sagaProperties.triggerTopic(), datasetId, json)
          .get(sagaProperties.publishTimeoutSeconds(), TimeUnit.SECONDS);
      log.info(
          "Published saga trigger: sagaType={}, datasetId={}, topic={}, bytes={}",
          Encode.forJava(sagaType),
          Encode.forJava(datasetId),
          Encode.forJava(sagaProperties.triggerTopic()),
          payloadBytes);
    } catch (ExecutionException | KafkaException e) {
      throw sendFailure(datasetId, sagaType, payloadBytes, e);
    } catch (TimeoutException e) {
      log.error(
          "Timed out after {}s waiting for Kafka ack for saga trigger: sagaType={}, datasetId={}",
          sagaProperties.publishTimeoutSeconds(),
          Encode.forJava(sagaType),
          Encode.forJava(datasetId),
          e);
      throw new IllegalStateException("Timeout sending saga trigger to Kafka", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.error(
          "Interrupted while waiting for Kafka ack for saga trigger: sagaType={}, datasetId={}",
          Encode.forJava(sagaType),
          Encode.forJava(datasetId),
          e);
      throw new IllegalStateException(
          "Interrupted while waiting for Kafka ack for saga trigger", e);
    }
  }

  private static RuntimeException sendFailure(
      String datasetId, String sagaType, int payloadBytes, Exception failure) {
    if (isCausedByRecordTooLarge(failure)) {
      log.warn(
          "Kafka rejected saga trigger for dataset {} as too large: sagaType={}, bytes={}",
          Encode.forJava(datasetId),
          Encode.forJava(sagaType),
          payloadBytes);
      return new InvalidInputException(
          "DataSet",
          UUID.fromString(datasetId),
          "The saga trigger of this Dataset is "
              + payloadBytes
              + " bytes, more than the platform accepts. Reduce the size of its Data"
              + " structures.");
    }
    log.error(
        "Kafka rejected saga trigger for dataset {}, sagaType={}: {}",
        Encode.forJava(datasetId),
        Encode.forJava(sagaType),
        failure.getCause() != null ? failure.getCause().getMessage() : failure.getMessage(),
        failure);
    return new IllegalStateException("Failed to send saga trigger to Kafka", failure);
  }

  private String toJson(SagaTrigger trigger) {
    try {
      return objectMapper.writeValueAsString(trigger);
    } catch (JacksonException e) {
      log.error(
          "Failed to serialize saga trigger for dataset {}: {}",
          Encode.forJava(trigger.datasetId()),
          e.getMessage(),
          e);
      throw new IllegalStateException("Failed to serialize saga trigger", e);
    }
  }

  /**
   * Every CORE group that edits dashboards of any dataset. The engine's dataset-creator role is not
   * scoped to one dataset, so it is reconciled against this global set: a group that no longer
   * holds the permission anywhere loses the role at the next sync.
   */
  private List<String> datasetCreatorGroupIds() {
    return assignmentRepository.findGroupIdsWithPermission(DASHBOARD_EDIT_PERMISSION).stream()
        .map(UUID::toString)
        .sorted()
        .toList();
  }

  private List<String> groupIdsWithPermission(DataSet dataset, String permission) {
    UUID poolId = dataset.getDataPool() == null ? null : dataset.getDataPool().getId();
    return assignmentRepository
        .findGroupIdsWithDatasetPermission(permission, dataset.getId(), poolId)
        .stream()
        .map(UUID::toString)
        .sorted()
        .toList();
  }

  private static boolean isCausedByRecordTooLarge(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof RecordTooLargeException) {
        return true;
      }
    }
    return false;
  }
}
