package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.civitascore.portal.configuration.NgsiLdProperties;
import de.civitascore.portal.mapper.DataSetMapper;
import de.civitascore.portal.mapper.DataSetMapperImpl;
import de.civitascore.portal.messaging.saga.DataSetSagaPublisher;
import de.civitascore.portal.messaging.saga.SagaResultPayload;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DatapoolScopeType;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.entity.Assignment;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.input.DataSetInputDTO;
import de.civitascore.portal.model.input.DataSetMetaInputDTO;
import de.civitascore.portal.model.input.DataSetMoveInputDTO;
import de.civitascore.portal.model.input.NamedApiInputDTO;
import de.civitascore.portal.model.input.assignment.AssignmentScopedInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataPoolRepository;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.security.AllowedScopes;
import de.civitascore.portal.security.AssignmentChangeAuthorizer;
import de.civitascore.portal.security.RequestFactsVerifier;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.validation.DataSourceDatapoolScopeValidator;
import de.civitascore.portal.service.validation.PipelineClosureValidator;
import de.civitascore.portal.service.validation.SinkNodeReleaseValidator;
import de.civitascore.portal.util.DataSetPoolChangedException;
import de.civitascore.portal.util.DataSourceScopeViolationException;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.PipelineClosureValidationException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.SagaInFlightException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.AuditorAware;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("DataSetService Tests")
class DataSetServiceTest {

  @Mock private DataSetRepository dataSetRepository;
  @Mock private DashboardAccessSyncService dashboardAccessSyncService;
  @Mock private DashboardCleanupService dashboardCleanupService;
  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private LayerRepository layerRepository;
  @Mock private DataSinkDefinitions dataSinkDefinitions;
  @Mock private DataSetMapper dataSetMapper;
  @Mock private DataPoolRepository dataPoolRepository;
  @Mock private DashboardRepository dashboardRepository;
  @Mock private AssignmentFactory assignmentFactory;
  @Mock private AssignmentChangeAuthorizer assignmentChangeAuthorizer;
  @Mock private DataSetSagaPublisher sagaPublisher;
  @Mock private PipelineRuntimeStatusService pipelineRuntimeStatusService;
  @Mock private ObjectProvider<AllowedScopes> allowedScopesProvider;
  @Mock private RequestFactsVerifier requestFactsVerifier;
  @Mock private AuditorAware<UUID> auditorAware;
  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private PipelineClosureValidator pipelineClosureValidator;
  @Mock private SinkNodeReleaseValidator sinkNodeReleaseValidator;

  /** The NGSI-LD feature switch the service under test sees. */
  private boolean ngsiLdEnabled = true;

  private DataSetService createService() {
    lenient()
        .when(dataSetMapper.toUpdateInput(any()))
        .thenAnswer(inv -> new DataSetMapperImpl().toUpdateInput(inv.getArgument(0)));
    // Persisting a dataset creates its Model Forge manifest; return a dummy pin so tests exercising
    // create/update do not NPE (lenient — not every test triggers a persist).
    lenient()
        .when(modelRegistryGateway.createDataSetManifest(any(), any(), any()))
        .thenReturn(
            new ModelRegistryGateway.ModelPin(
                "urn:core:platform:civitas:dataset:common:83ebca2a-bf11-88fe-8a5b-692d06529fd7",
                "urn:core:platform:civitas:dataset:common:83ebca2a-bf11-88fe-8a5b-692d06529fd7:1.0.0",
                "1.0.0"));
    return new DataSetService(
        dataSetRepository,
        dataSinkRepository,
        layerRepository,
        dataSetMapper,
        dataPoolRepository,
        dashboardRepository,
        assignmentFactory,
        assignmentChangeAuthorizer,
        sagaPublisher,
        pipelineRuntimeStatusService,
        allowedScopesProvider,
        requestFactsVerifier,
        auditorAware,
        new DataSourceDatapoolScopeValidator(),
        modelRegistryGateway,
        new DataSetMutationGuard(dataSetRepository),
        pipelineClosureValidator,
        new NgsiLdProperties(ngsiLdEnabled),
        sinkNodeReleaseValidator,
        new DataSinkRemovalService(
            dataSinkRepository, layerRepository, modelRegistryGateway, dataSinkDefinitions),
        dashboardAccessSyncService,
        dashboardCleanupService);
  }

  private DataSet readyDataSet(UUID id) {
    DataSet ds = new DataSet();
    ds.setId(id);
    ds.setDataSetStatus(DataSetStatus.READY);
    ds.setPipelines(new HashSet<>());
    NamedApi api = new NamedApi();
    api.setName("Traffic Sensor Readings");
    api.setSlug("traffic");
    api.setStandard(ApiStandard.STA);
    ds.setNamedApis(new HashSet<>(Set.of(api)));
    return ds;
  }

  private DataSet availableDataSet(UUID id) {
    DataSet ds = readyDataSet(id);
    ds.setDataSetStatus(DataSetStatus.AVAILABLE);
    ds.setProvisioned(true);
    ds.setProjectId("proj-1");
    ds.setFrostBaseUrl("https://frost.example.com/Projects(1)");
    ds.getNamedApis().forEach(api -> api.setRouteId("route-1"));
    ds.setServiceId("svc-1");
    ds.setPublicUrl("https://example.com");
    ds.setPipelineIds(List.of("pipe-1"));
    return ds;
  }

  /** A persisted dataset whose active data sinks have these types. */
  private DataSet dataSetWithActiveSinks(DataSinkType... types) {
    DataSet dataSet = new DataSet();
    dataSet.setId(UUID.randomUUID());
    when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(activeSinks(types));
    return dataSet;
  }

  /** Active sinks of these types; an NGSI_LD sink has one entity type. */
  private static List<DataSink> activeSinks(DataSinkType... types) {
    return Arrays.stream(types)
        .map(type -> {
          DataSink sink = new DataSink();
          sink.setDataSinkType(type);
          if (type == DataSinkType.NGSI_LD) {
            entityType(sink, "WeatherObserved");
          }
          return sink;
        })
        .toList();
  }

  private static DataSinkEntityType entityType(DataSink sink, String name) {
    DataSinkEntityType type = new DataSinkEntityType();
    type.setDataSink(sink);
    type.setEntityType(name);
    sink.getEntityTypes().add(type);
    return type;
  }

  private DataSet draftDataSet(UUID id) {
    DataSet ds = new DataSet();
    ds.setId(id);
    ds.setName("test-dataset");
    ds.setDescription("test description");
    ds.setDataSetStatus(DataSetStatus.DRAFT);
    ds.setPipelines(new HashSet<>());
    return ds;
  }

  @Nested
  @DisplayName("stage()")
  class StageTests {

    @Test
    @DisplayName("stages dataset with feed-in pipeline (has datasources)")
    void stagesWithDatasources() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSet(id);
      Pipeline p = new Pipeline();
      p.setModelUrn(
          "urn:core:platform:civitas:pipeline:common:0f06f650-1a5b-8a24-82f4-c0437cf5f796:1.0.0");
      p.setDataSources(new HashSet<>(List.of(new DataSource())));
      ds.getPipelines().add(p);

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().stage(id);
      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
    }

    @Test
    @DisplayName("rejects a pipeline with a source node without an API call")
    void rejectsPipelineWithSourceNodeWithoutApiCall() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSet(id);
      Pipeline p = new Pipeline();
      p.setName("Weather");
      p.setModelUrn(
          "urn:core:platform:civitas:pipeline:common:0f06f650-1a5b-8a24-82f4-c0437cf5f796:1.0.0");
      p.setDataSources(new HashSet<>(List.of(new DataSource())));
      ds.getPipelines().add(p);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(modelRegistryGateway.hasSourceNodeWithoutApiCall(p.getModelUrn())).thenReturn(true);

      assertThatThrownBy(() -> createService().stage(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Pipeline 'Weather' has a source node without an API call");
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejects pipeline without datasources")
    void rejectsEmptyPipeline() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSet(id);
      ds.getPipelines().add(new Pipeline());

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().stage(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("DataSources");
    }

    @Test
    @DisplayName("rejects a pipeline whose flow has not been authored yet")
    void rejectsPipelineWithoutStoredDefinition() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSet(id);
      Pipeline p = new Pipeline();
      p.setName("Ingest");
      p.setDataSources(new HashSet<>(List.of(new DataSource())));
      ds.getPipelines().add(p);

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().stage(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Ingest")
          .hasMessageContaining("no stored definition");
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejects a dataset without pipeline, data sink and named API")
    void rejectsNoPipelines() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSet(id);

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().stage(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Pipeline");
    }

    @Test
    @DisplayName("stages dataset without pipelines when a removed data sink waits for its release")
    void stagesWithoutPipelinesWhenRemovedDataSinkWaits() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSet(id);
      DataSink removed = new DataSink();
      removed.setDataSinkType(DataSinkType.FROST);
      removed.markPendingUnprovision();

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(List.of(removed));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().stage(id);
      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
    }

    @Test
    @DisplayName("stages dataset without pipelines when it has a data sink")
    void stagesWithoutPipelinesWithDataSink() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSet(id);

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(activeSinks(DataSinkType.FROST));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().stage(id);
      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
    }

    @Test
    @DisplayName("stages dataset without pipelines when it has a named API")
    void stagesWithoutPipelinesWithNamedApi() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSet(id);
      NamedApi api = new NamedApi();
      api.setSlug("weather");
      api.setStandard(ApiStandard.CUSTOM);
      ds.setNamedApis(new HashSet<>(Set.of(api)));

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().stage(id);
      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
    }

    @Test
    @DisplayName("stages dataset with valid named APIs")
    void stagesWithValidNamedApis() {
      UUID id = UUID.randomUUID();
      DataSet ds = draftDataSetWithPipeline(id);
      NamedApi api = new NamedApi();
      api.setName("Traffic");
      api.setSlug("traffic");
      api.setStandard(ApiStandard.STA);
      ds.setNamedApis(new HashSet<>(Set.of(api)));

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().stage(id);
      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
    }

    /** A DRAFT dataset that passes the pipeline precondition of {@code stage()}. */
    private DataSet draftDataSetWithPipeline(UUID id) {
      DataSet ds = draftDataSet(id);
      Pipeline p = new Pipeline();
      p.setModelUrn(
          "urn:core:platform:civitas:pipeline:common:0f06f650-1a5b-8a24-82f4-c0437cf5f796:1.0.0");
      p.setDataSources(new HashSet<>(List.of(new DataSource())));
      ds.getPipelines().add(p);
      return ds;
    }
  }

  @Nested
  @DisplayName("unstage()")
  class UnstageTests {

    @Test
    @DisplayName("throws when dataset not in READY status")
    void throwsWhenNotReady() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().unstage(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("READY");
    }

    @Test
    @DisplayName("throws SagaInFlightException when a CREATE saga is in-flight")
    void throwsWhenCreateSagaInFlight() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().unstage(id))
          .isInstanceOfSatisfying(
              SagaInFlightException.class,
              exception -> {
                assertThat(exception.getDataSetId()).isEqualTo(id);
                assertThat(exception.getPendingSagaType()).isEqualTo(PendingSagaType.CREATE);
              })
          .hasMessageContaining("saga is in-flight")
          .hasMessageContaining(PendingSagaType.CREATE.name());
    }

    @Test
    @DisplayName("allows unstage while an UNRELEASE saga is in-flight (AVAILABLE -> DRAFT chain)")
    void allowsUnstageWhileUnreleaseInFlight() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UNRELEASE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().unstage(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.DRAFT);
      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.UNRELEASE);
    }

    @Test
    @DisplayName("reverts status to DRAFT")
    void revertsToDraft() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().unstage(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.DRAFT);
    }
  }

  @Nested
  @DisplayName("release()")
  class ReleaseTests {

    @Test
    @DisplayName("throws when dataset not found")
    void throwsWhenDatasetNotFound() {
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("throws when dataset not in READY status")
    void throwsWhenNotReady() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("READY");
    }

    @Test
    @DisplayName("throws SagaInFlightException when a saga is in-flight")
    void throwsWhenSagaInFlight() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setPendingSagaType(PendingSagaType.DELETE);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOfSatisfying(
              SagaInFlightException.class,
              exception -> {
                assertThat(exception.getDataSetId()).isEqualTo(id);
                assertThat(exception.getPendingSagaType()).isEqualTo(PendingSagaType.DELETE);
              })
          .hasMessageContaining("saga is in-flight")
          .hasMessageContaining(PendingSagaType.DELETE.name());
    }

    @Test
    @DisplayName("sets status to AVAILABLE, pendingSagaType to CREATE, publishes trigger")
    void setsStatusAndPublishesTrigger() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.FROST));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetService service = createService();
      DataSet result = service.release(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.CREATE);
      verify(sagaPublisher).publishCreateRequested(result);
    }

    @Test
    @DisplayName("rejects layers with no named API that publishes them")
    void rejectsLayersWithoutOwsApi() {
      // Layers and the OWS route are gated independently downstream, so this would provision
      // feature types that no route can reach and still report the release successful.
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(layerRepository.existsByDataSetId(id)).thenReturn(true);

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("no named API that publishes Layers");

      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("rejects an OWS named API with no POSTGIS sink behind it")
    void rejectsOwsApiWithoutPostgisSink() {
      // The route would rewrite to a workspace that is only provisioned when a POSTGIS sink
      // exists — without one the published endpoint 404s.
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.getNamedApis().forEach(api -> api.setStandard(ApiStandard.OWS));
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(layerRepository.existsByDataSetId(id)).thenReturn(false);

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("no active POSTGIS data sink");

      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("rejects an STA named API with no FROST sink behind it")
    void rejectsStaApiWithoutFrostSink() {
      // The FROST project is only provisioned when a FROST sink exists — without one the published
      // STA endpoint has no upstream at all.
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(layerRepository.existsByDataSetId(id)).thenReturn(false);

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("no active FROST data sink");

      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("rejects a release while a pipeline has a source node without an API call")
    void releaseRejectsPipelineWithSourceNodeWithoutApiCall() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      Pipeline p = new Pipeline();
      p.setName("Weather");
      p.setModelUrn(
          "urn:core:platform:civitas:pipeline:common:0f06f650-1a5b-8a24-82f4-c0437cf5f796:1.0.0");
      ds.getPipelines().add(p);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(modelRegistryGateway.hasSourceNodeWithoutApiCall(p.getModelUrn())).thenReturn(true);

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Pipeline 'Weather' has a source node without an API call");
      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("releases layers served by an OWS named API backed by a POSTGIS sink")
    void releasesCompleteMapSurface() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.getNamedApis().forEach(api -> api.setStandard(ApiStandard.OWS));
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(layerRepository.existsByDataSetId(id)).thenReturn(true);
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.POSTGIS));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().release(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      verify(sagaPublisher).publishCreateRequested(result);
    }

    private DataSet readyNgsiLdDataSet(UUID id) {
      DataSet ds = readyDataSet(id);
      ds.getNamedApis().forEach(api -> api.setStandard(ApiStandard.NGSI_LD));
      return ds;
    }

    @Test
    @DisplayName("rejects an NGSI_LD named API with no NGSI_LD sink behind it")
    void rejectsNgsiLdApiWithoutNgsiLdSink() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyNgsiLdDataSet(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks());

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("no active NGSI_LD data sink");

      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("rejects an NGSI_LD named API whose NGSI_LD sink has no entity type")
    void rejectsNgsiLdApiWithNgsiLdSinkWithoutEntityTypes() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyNgsiLdDataSet(id);
      DataSink empty = new DataSink();
      empty.setDataSinkType(DataSinkType.NGSI_LD);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(List.of(empty));

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("no active NGSI_LD data sink");

      assertThat(ds.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("rejects the release when an NGSI_LD sink names a DRAFT version (R-8)")
    void rejectsNgsiLdSinkPinnedToDraftVersion() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyNgsiLdDataSet(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.NGSI_LD));
      doThrow(new InvalidInputException("dataSinks", id, "not AVAILABLE"))
          .when(sinkNodeReleaseValidator)
          .validate(ds);

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("not AVAILABLE");

      assertThat(ds.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName(
        "names the entity type with a DRAFT version, not the Pipelines that reach its storage")
    void namesTheDraftEntityTypeBeforeTheClosureCheck() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyNgsiLdDataSet(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.NGSI_LD));
      doThrow(new InvalidInputException("dataSinks", "Station", "not AVAILABLE"))
          .when(sinkNodeReleaseValidator)
          .validate(ds);
      lenient()
          .doThrow(new PipelineClosureValidationException(List.of(), List.of(UUID.randomUUID())))
          .when(pipelineClosureValidator)
          .validate(any(), any());

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("not AVAILABLE");
    }

    @Test
    @DisplayName("releases an NGSI_LD API with an NGSI_LD sink behind it")
    void releasesCompleteNgsiLdSurface() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyNgsiLdDataSet(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.NGSI_LD));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().release(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      verify(sinkNodeReleaseValidator).validate(ds);
      verify(sagaPublisher).publishCreateRequested(result);
    }
  }

  @Nested
  @DisplayName("datapool scope re-validation (backstop)")
  class DatapoolScopeRevalidationTests {

    private DataPool pool(UUID id) {
      DataPool p = new DataPool();
      p.setId(id);
      return p;
    }

    private DataSource dataSource(UUID id, DatapoolScopeType scopeType, DataPool... scopedPools) {
      DataSource ds = new DataSource();
      ds.setId(id);
      ds.setDatapoolScopeType(scopeType);
      ds.setScopedDataPools(new HashSet<>(Set.of(scopedPools)));
      return ds;
    }

    private void addPipelineWithSource(DataSet dataSet, DataSource source) {
      Pipeline p = new Pipeline();
      p.setModelUrn(
          "urn:core:platform:civitas:pipeline:common:0f06f650-1a5b-8a24-82f4-c0437cf5f796:1.0.0");
      p.setDataSources(new HashSet<>(Set.of(source)));
      dataSet.getPipelines().add(p);
    }

    @Test
    @DisplayName(
        "release rejects when a pipeline datasource is out of scope for the dataset's pool")
    void releaseRejectsOutOfScopeDataSource() {
      UUID id = UUID.randomUUID();
      DataPool poolB = pool(UUID.randomUUID());
      DataSet ds = readyDataSet(id);
      ds.setDataPool(poolB);
      // SPECIFIC-scoped to a DIFFERENT pool than the dataset now sits in.
      UUID offendingId = UUID.randomUUID();
      addPipelineWithSource(
          ds, dataSource(offendingId, DatapoolScopeType.SPECIFIC, pool(UUID.randomUUID())));

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(DataSourceScopeViolationException.class)
          .satisfies(ex ->
              assertThat(((DataSourceScopeViolationException) ex).getOffendingDataSourceIds())
                  .containsExactly(offendingId));
      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("release passes when the pipeline datasource is in scope for the dataset's pool")
    void releasePassesInScopeDataSource() {
      UUID id = UUID.randomUUID();
      DataPool poolB = pool(UUID.randomUUID());
      DataSet ds = readyDataSet(id);
      ds.setDataPool(poolB);
      addPipelineWithSource(ds, dataSource(UUID.randomUUID(), DatapoolScopeType.SPECIFIC, poolB));

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.FROST));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().release(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      verify(sagaPublisher).publishCreateRequested(result);
    }

    @Test
    @DisplayName("stage rejects when a pipeline datasource is out of scope for the dataset's pool")
    void stageRejectsOutOfScopeDataSource() {
      UUID id = UUID.randomUUID();
      DataPool poolB = pool(UUID.randomUUID());
      DataSet ds = draftDataSet(id);
      ds.setName("name");
      ds.setDescription("desc");
      ds.setDataPool(poolB);
      UUID offendingId = UUID.randomUUID();
      addPipelineWithSource(
          ds, dataSource(offendingId, DatapoolScopeType.SPECIFIC, pool(UUID.randomUUID())));

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().stage(id))
          .isInstanceOf(DataSourceScopeViolationException.class)
          .satisfies(ex ->
              assertThat(((DataSourceScopeViolationException) ex).getOffendingDataSourceIds())
                  .containsExactly(offendingId));
    }

    @Test
    @DisplayName("release rejects a pool-less dataset carrying a SPECIFIC-scoped datasource")
    void releaseRejectsSpecificSourceInPoolLessDataset() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataPool(null);
      UUID offendingId = UUID.randomUUID();
      addPipelineWithSource(
          ds, dataSource(offendingId, DatapoolScopeType.SPECIFIC, pool(UUID.randomUUID())));

      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(DataSourceScopeViolationException.class);
      verify(sagaPublisher, never()).publishCreateRequested(any());
    }
  }

  @Nested
  @DisplayName("unrelease()")
  class UnreleaseTests {

    @Test
    @DisplayName("throws when dataset not in AVAILABLE status")
    void throwsWhenNotAvailable() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().unrelease(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("AVAILABLE");
    }

    @Test
    @DisplayName("throws SagaInFlightException when saga already in-flight")
    void throwsWhenSagaInFlight() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().unrelease(id))
          .isInstanceOfSatisfying(
              SagaInFlightException.class,
              exception -> {
                assertThat(exception.getDataSetId()).isEqualTo(id);
                assertThat(exception.getPendingSagaType()).isEqualTo(PendingSagaType.CREATE);
              })
          .hasMessageContaining("saga is in-flight")
          .hasMessageContaining(PendingSagaType.CREATE.name());
    }

    @Test
    @DisplayName(
        "optimistically sets status to READY, pendingSagaType to UNRELEASE, publishes trigger")
    void setsReadyAndPendingUnreleaseAndPublishes() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetService service = createService();
      DataSet result = service.unrelease(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.UNRELEASE);
      // Infrastructure fields must survive unrelease so the teardown payload carries the resource
      // IDs; the completion callback clears route/pipeline, not unrelease.
      assertThat(result.getProjectId()).isEqualTo("proj-1");
      assertThat(result.getServiceId()).isEqualTo("svc-1");
      verify(sagaPublisher).publishUnreleaseRequested(result);
    }
  }

  @Nested
  @DisplayName("assignment changes")
  class AssignmentChangeTests {

    @Test
    @DisplayName("stores nothing and publishes no update when the change is denied")
    void deniedChangeStoresNothing() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      AssignmentScopedInputDTO requested = new AssignmentScopedInputDTO();
      requested.setGroupId(UUID.randomUUID());
      requested.setRoleId(UUID.randomUUID());
      when(assignmentFactory.build(requested)).thenReturn(new Assignment());
      doThrow(new AccessDeniedException("denied"))
          .when(assignmentChangeAuthorizer)
          .authorizeReplacement(eq(ds), any());

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");
      input.setAssignments(Set.of(requested));

      assertThatThrownBy(() -> createService().updateReleasedMeta(id, input))
          .isInstanceOf(AccessDeniedException.class);
      assertThat(ds.getAssignments()).isEmpty();
      assertThat(ds.getPendingSagaType()).isNull();
      verify(dataSetRepository, never()).save(any());
      verify(sagaPublisher, never()).publishUpdateRequested(any(), any());
    }

    @Test
    @DisplayName("skips the check when the input omits assignments")
    void omittedAssignmentsSkipTheCheck() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      createService().updateReadyMeta(id, input);

      verifyNoInteractions(assignmentChangeAuthorizer);
    }
  }

  @Nested
  @DisplayName("updateReleasedMeta()")
  class UpdateReleasedMetaTests {

    @ParameterizedTest(name = "{0}")
    @EnumSource(PendingSagaType.class)
    @DisplayName("throws SagaInFlightException for every saga type")
    void throwsWhenSagaInFlight(PendingSagaType pendingSagaType) {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(pendingSagaType);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      assertThatThrownBy(() -> createService().updateReleasedMeta(id, input))
          .isInstanceOfSatisfying(
              SagaInFlightException.class,
              exception -> {
                assertThat(exception.getDataSetId()).isEqualTo(id);
                assertThat(exception.getPendingSagaType()).isEqualTo(pendingSagaType);
              })
          .hasMessageContaining("saga is in-flight")
          .hasMessageContaining(pendingSagaType.name());
    }

    @Test
    @DisplayName("allows update when no saga is pending")
    void allowsUpdateWhenNoSagaPending() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      DataSet result = createService().updateReleasedMeta(id, input);
      assertThat(result).isNotNull();
      verify(sagaPublisher, never()).publishUpdateRequested(any(), any());
    }

    @Test
    @DisplayName("publishes an update for a provisioned dataset that has no FROST project")
    void publishesUpdateForProvisionedDatasetWithoutFrostProject() {
      // A dataset with no FROST sink has no projectId, so keying the publish on one would silently
      // stop all UPDATE sagas for it — no route auth re-apply, no GeoServer prune. Its named API is
      // OWS: an STA one could not have been released without a FROST sink in the first place.
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.getNamedApis().forEach(api -> api.setStandard(ApiStandard.OWS));
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setProvisioned(true);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      DataSet result = createService().updateReleasedMeta(id, input);

      assertThat(result.getProjectId()).isNull();
      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.UPDATE);
      verify(sagaPublisher).publishUpdateRequested(eq(result), any());
    }

    @Test
    void updateReleasedMeta_failedDashboardSyncsBefore_startsTheRetryFromZero() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.getNamedApis().forEach(api -> api.setStandard(ApiStandard.OWS));
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setProvisioned(true);
      ds.setDashboardSyncAttempts(11);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      DataSet result = createService().updateReleasedMeta(id, input);

      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.UPDATE);
      assertThat(result.getDashboardSyncAttempts()).isZero();
      assertThat(result.getDashboardSyncNextAttemptAt()).isNull();
    }

    @Test
    @DisplayName("rejects duplicate named-API slugs with a business 400 (not a DB 500)")
    void rejectsDuplicateNamedApiSlugs() {
      // Two named APIs sharing a slug must be rejected up front; otherwise both reach the DB unique
      // constraint as an opaque 500 (and the slug is the per-named-API route key).
      DataSet entity = new DataSet();
      NamedApiInputDTO first = new NamedApiInputDTO();
      first.setName("Traffic A");
      first.setSlug("traffic");
      first.setStandard(ApiStandard.STA);
      NamedApiInputDTO duplicate = new NamedApiInputDTO();
      duplicate.setName("Traffic B");
      duplicate.setSlug("traffic");
      duplicate.setStandard(ApiStandard.STA);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(first, duplicate));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Duplicate named-API slug")
          .hasMessageContaining("traffic");
    }

    @Test
    @DisplayName("rejects a second OWS named API on the same dataset")
    void rejectsSecondOwsNamedApi() {
      DataSet entity = new DataSet();
      NamedApiInputDTO maps = new NamedApiInputDTO();
      maps.setName("Maps");
      maps.setSlug("maps");
      maps.setStandard(ApiStandard.OWS);
      NamedApiInputDTO alias = new NamedApiInputDTO();
      alias.setName("Maps Alias");
      alias.setSlug("maps-alias");
      alias.setStandard(ApiStandard.OWS);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(maps, alias));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("at most 1 OWS named API");
    }

    @Test
    @DisplayName("rejects a second STA named API on the same dataset")
    void rejectsSecondStaNamedApi() {
      DataSet entity = new DataSet();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(
          List.of(namedApi("traffic", ApiStandard.STA), namedApi("weather", ApiStandard.STA)));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("at most 1 STA named API");
    }

    @Test
    @DisplayName("rejects a second NGSI_LD named API on the same dataset")
    void rejectsSecondNgsiLdNamedApi() {
      DataSet entity = new DataSet();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(
          List.of(
              namedApi("ngsi-ld", ApiStandard.NGSI_LD), namedApi("partner", ApiStandard.NGSI_LD)));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("at most 1 NGSI_LD named API");
    }

    @Test
    @DisplayName("adds an OWS named API to a dataset that already has two STA named APIs")
    void addsOwsApiNextToExistingDuplicateStaApis() {
      UUID id = UUID.randomUUID();
      DataSet entity = new DataSet();
      entity.setId(id);
      entity.setNamedApis(
          new HashSet<>(
              Set.of(
                  NamedApi.builder().name("t").slug("traffic").standard(ApiStandard.STA).build(),
                  NamedApi.builder().name("w").slug("weather").standard(ApiStandard.STA).build())));
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(
          List.of(
              namedApi("traffic", ApiStandard.STA),
              namedApi("weather", ApiStandard.STA),
              namedApi("maps", ApiStandard.OWS)));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.POSTGIS));
      mapNamedApis();

      createService().postConvertToEntity(entity, input);

      assertThat(entity.getNamedApis()).hasSize(3);
    }

    @Test
    @DisplayName("rejects a third STA named API on a dataset that already has two")
    void rejectsThirdStaApiNextToExistingDuplicates() {
      DataSet entity = new DataSet();
      entity.setNamedApis(
          new HashSet<>(
              Set.of(
                  NamedApi.builder().name("t").slug("traffic").standard(ApiStandard.STA).build(),
                  NamedApi.builder().name("w").slug("weather").standard(ApiStandard.STA).build())));
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(
          List.of(
              namedApi("traffic", ApiStandard.STA),
              namedApi("weather", ApiStandard.STA),
              namedApi("air", ApiStandard.STA)));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("at most 1 STA named API");
    }

    @Test
    @DisplayName("accepts several CUSTOM named APIs without a data sink")
    void acceptsSeveralCustomApisWithoutDataSink() {
      DataSet entity = new DataSet();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(
          List.of(namedApi("one", ApiStandard.CUSTOM), namedApi("two", ApiStandard.CUSTOM)));
      mapNamedApis();

      createService().postConvertToEntity(entity, input);

      assertThat(entity.getNamedApis()).hasSize(2);
      verify(dataSinkRepository, never()).findByDataSetIdAndState(any(), any());
    }

    @Test
    @DisplayName("rejects a new STA named API without an active FROST data sink")
    void rejectsNewStaApiWithoutActiveFrostSink() {
      UUID id = UUID.randomUUID();
      DataSet entity = new DataSet();
      entity.setId(id);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApi("sensors", ApiStandard.STA)));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("needs an active FROST data sink");
      assertThat(entity.getNamedApis()).isEmpty();
    }

    @Test
    @DisplayName("adds an OWS named API when an active POSTGIS sink exists")
    void addsOwsApiWithActivePostgisSink() {
      UUID id = UUID.randomUUID();
      DataSet entity = new DataSet();
      entity.setId(id);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApi("maps", ApiStandard.OWS)));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.POSTGIS));
      mapNamedApis();

      createService().postConvertToEntity(entity, input);

      assertThat(entity.getNamedApis())
          .singleElement()
          .extracting(NamedApi::getStandard)
          .isEqualTo(ApiStandard.OWS);
    }

    @Test
    @DisplayName("keeps an existing STA named API whose FROST sink is gone")
    void keepsExistingStaApiWithoutRecheck() {
      // Existing APIs are not re-checked: the removal cascade and the release check own them.
      UUID id = UUID.randomUUID();
      DataSet entity = new DataSet();
      entity.setId(id);
      entity.setNamedApis(
          new HashSet<>(
              Set.of(
                  NamedApi.builder().name("s").slug("sensors").standard(ApiStandard.STA).build())));
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApi("sensors", ApiStandard.STA)));

      assertThatCode(() -> createService().postConvertToEntity(entity, input))
          .doesNotThrowAnyException();
      verify(dataSinkRepository, never()).findByDataSetIdAndState(any(), any());
    }

    @Test
    @DisplayName(
        "rejects changing an existing CUSTOM named API to STA without an active FROST sink")
    void rejectsStandardChangeToStaWithoutActiveFrostSink() {
      UUID id = UUID.randomUUID();
      DataSet entity = new DataSet();
      entity.setId(id);
      entity.setNamedApis(
          new HashSet<>(
              Set.of(
                  NamedApi.builder()
                      .name("s")
                      .slug("sensors")
                      .standard(ApiStandard.CUSTOM)
                      .build())));
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApi("sensors", ApiStandard.STA)));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("needs an active FROST data sink");
      assertThat(entity.getNamedApis())
          .singleElement()
          .extracting(NamedApi::getStandard)
          .isEqualTo(ApiStandard.CUSTOM);
    }

    private NamedApiInputDTO namedApi(String slug, ApiStandard standard) {
      NamedApiInputDTO dto = new NamedApiInputDTO();
      dto.setName(slug);
      dto.setSlug(slug);
      dto.setStandard(standard);
      return dto;
    }

    private void mapNamedApis() {
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> {
            NamedApiInputDTO dto = inv.getArgument(0);
            return NamedApi.builder()
                .name(dto.getName())
                .slug(dto.getSlug())
                .standard(dto.getStandard())
                .build();
          });
    }

    @Test
    @DisplayName("accepts one OWS named API alongside other standards")
    void acceptsOneOwsApiWithOtherStandards() {
      DataSet entity = new DataSet();
      entity.setId(UUID.randomUUID());
      when(dataSinkRepository.findByDataSetIdAndState(any(), any()))
          .thenReturn(activeSinks(DataSinkType.POSTGIS, DataSinkType.FROST));
      NamedApiInputDTO maps = new NamedApiInputDTO();
      maps.setName("Maps");
      maps.setSlug("maps");
      maps.setStandard(ApiStandard.OWS);
      NamedApiInputDTO sensors = new NamedApiInputDTO();
      sensors.setName("Sensors");
      sensors.setSlug("sensors");
      sensors.setStandard(ApiStandard.STA);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(maps, sensors));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> {
            NamedApiInputDTO dto = inv.getArgument(0);
            NamedApi api = new NamedApi();
            api.setName(dto.getName());
            api.setSlug(dto.getSlug());
            api.setStandard(dto.getStandard());
            return api;
          });

      assertThatCode(() -> createService().postConvertToEntity(entity, input))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("saves subscriptionsEnabled=true on a new NGSI_LD named API (AC-55)")
    void savesSubscriptionsEnabledOnNewNgsiLdApi() {
      DataSet entity = dataSetWithActiveSinks(DataSinkType.NGSI_LD);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApiInput("ngsi-ld", ApiStandard.NGSI_LD, true)));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      createService().postConvertToEntity(entity, input);

      assertThat(entity.getNamedApis())
          .singleElement()
          .extracting(NamedApi::isSubscriptionsEnabled)
          .isEqualTo(true);
    }

    @Test
    @DisplayName("keeps subscriptionsEnabled off when the input does not send it (AC-55)")
    void subscriptionsEnabledOffByDefault() {
      DataSet entity = dataSetWithActiveSinks(DataSinkType.NGSI_LD);
      NamedApiInputDTO dto = namedApiInput("ngsi-ld", ApiStandard.NGSI_LD, null);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(dto));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      createService().postConvertToEntity(entity, input);

      assertThat(entity.getNamedApis())
          .singleElement()
          .extracting(NamedApi::isSubscriptionsEnabled)
          .isEqualTo(false);
    }

    @Test
    @DisplayName(
        "switches subscriptionsEnabled of an existing NGSI_LD named API on and off (AC-56)")
    void changesSubscriptionsEnabledOfExistingApi() {
      DataSet entity = new DataSet();
      NamedApi existing = new NamedApi();
      existing.setName("ngsi-ld");
      existing.setSlug("ngsi-ld");
      existing.setStandard(ApiStandard.NGSI_LD);
      entity.setNamedApis(new HashSet<>(Set.of(existing)));
      DataSetService service = createService();

      DataSetInputDTO on = new DataSetInputDTO();
      on.setNamedApis(List.of(namedApiInput("ngsi-ld", ApiStandard.NGSI_LD, true)));
      service.postConvertToEntity(entity, on);
      assertThat(existing.isSubscriptionsEnabled()).isTrue();

      // An entry without the field is the new source of truth too: absent means off.
      DataSetInputDTO absent = new DataSetInputDTO();
      absent.setNamedApis(List.of(namedApiInput("ngsi-ld", ApiStandard.NGSI_LD, null)));
      service.postConvertToEntity(entity, absent);
      assertThat(existing.isSubscriptionsEnabled()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(
        value = ApiStandard.class,
        mode = EnumSource.Mode.EXCLUDE,
        names = {"NGSI_LD"})
    @DisplayName("rejects subscriptionsEnabled=true on a named API of another standard")
    void rejectsSubscriptionsEnabledOnOtherStandard(ApiStandard standard) {
      DataSet entity = new DataSet();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApiInput("other", standard, true)));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("only an NGSI_LD named API can have subscriptionsEnabled=true");
      assertThat(entity.getNamedApis()).isEmpty();
    }

    @Test
    @DisplayName("accepts subscriptionsEnabled=false on a named API of another standard")
    void acceptsSubscriptionsDisabledOnOtherStandard() {
      DataSet entity = dataSetWithActiveSinks(DataSinkType.FROST);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApiInput("sta", ApiStandard.STA, false)));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      assertThatCode(() -> createService().postConvertToEntity(entity, input))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("saves writesEnabled=true on a new NGSI_LD named API (AC-51)")
    void savesWritesEnabledOnNewNgsiLdApi() {
      DataSet entity = dataSetWithActiveSinks(DataSinkType.NGSI_LD);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApiWritesInput("ngsi-ld", ApiStandard.NGSI_LD, true)));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      createService().postConvertToEntity(entity, input);

      assertThat(entity.getNamedApis())
          .singleElement()
          .extracting(NamedApi::isWritesEnabled)
          .isEqualTo(true);
    }

    @Test
    @DisplayName("keeps writesEnabled off when the input does not send it (AC-50)")
    void writesEnabledOffByDefault() {
      DataSet entity = dataSetWithActiveSinks(DataSinkType.NGSI_LD);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApiWritesInput("ngsi-ld", ApiStandard.NGSI_LD, null)));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      createService().postConvertToEntity(entity, input);

      assertThat(entity.getNamedApis())
          .singleElement()
          .extracting(NamedApi::isWritesEnabled)
          .isEqualTo(false);
    }

    @Test
    @DisplayName("switches writesEnabled of an existing NGSI_LD named API on and off (AC-51)")
    void changesWritesEnabledOfExistingApi() {
      DataSet entity = new DataSet();
      NamedApi existing = new NamedApi();
      existing.setName("ngsi-ld");
      existing.setSlug("ngsi-ld");
      existing.setStandard(ApiStandard.NGSI_LD);
      entity.setNamedApis(new HashSet<>(Set.of(existing)));
      DataSetService service = createService();

      DataSetInputDTO on = new DataSetInputDTO();
      on.setNamedApis(List.of(namedApiWritesInput("ngsi-ld", ApiStandard.NGSI_LD, true)));
      service.postConvertToEntity(entity, on);
      assertThat(existing.isWritesEnabled()).isTrue();
      assertThat(existing.isSubscriptionsEnabled())
          .as("the two switches are independent")
          .isFalse();

      // An entry without the field is the new source of truth too: absent means off.
      DataSetInputDTO absent = new DataSetInputDTO();
      absent.setNamedApis(List.of(namedApiWritesInput("ngsi-ld", ApiStandard.NGSI_LD, null)));
      service.postConvertToEntity(entity, absent);
      assertThat(existing.isWritesEnabled()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(
        value = ApiStandard.class,
        mode = EnumSource.Mode.EXCLUDE,
        names = {"NGSI_LD"})
    @DisplayName("rejects writesEnabled=true on a named API of another standard")
    void rejectsWritesEnabledOnOtherStandard(ApiStandard standard) {
      DataSet entity = new DataSet();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApiWritesInput("other", standard, true)));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("only an NGSI_LD named API can have writesEnabled=true");
      assertThat(entity.getNamedApis()).isEmpty();
    }

    @Test
    @DisplayName("accepts writesEnabled=false on a named API of another standard")
    void acceptsWritesDisabledOnOtherStandard() {
      DataSet entity = dataSetWithActiveSinks(DataSinkType.FROST);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApiWritesInput("sta", ApiStandard.STA, false)));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      assertThatCode(() -> createService().postConvertToEntity(entity, input))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("saves the notification allowlist of a new NGSI_LD named API (AC-49, R-49)")
    void savesNotificationAllowlistOnNewNgsiLdApi() {
      DataSet entity = dataSetWithActiveSinks(DataSinkType.NGSI_LD);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(
          List.of(
              namedApiAllowlistInput(
                  "ngsi-ld",
                  ApiStandard.NGSI_LD,
                  List.of("https://*.stadt-x.de/", "https://partner.example.org/hook"))));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      createService().postConvertToEntity(entity, input);

      assertThat(entity.getNamedApis())
          .singleElement()
          .extracting(NamedApi::getNotificationAllowlist)
          .isEqualTo(List.of("https://*.stadt-x.de/", "https://partner.example.org/hook"));
    }

    @Test
    @DisplayName("an absent or null notification allowlist is empty (secure default, R-49)")
    void notificationAllowlistEmptyByDefault() {
      NamedApiInputDTO absent = namedApiInput("absent", ApiStandard.NGSI_LD, false);
      NamedApiInputDTO explicitNull = namedApiAllowlistInput("null", ApiStandard.NGSI_LD, null);
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      for (NamedApiInputDTO api : List.of(absent, explicitNull)) {
        DataSet entity = dataSetWithActiveSinks(DataSinkType.NGSI_LD);
        DataSetInputDTO input = new DataSetInputDTO();
        input.setNamedApis(List.of(api));

        createService().postConvertToEntity(entity, input);

        assertThat(entity.getNamedApis())
            .extracting(NamedApi::getNotificationAllowlist)
            .containsOnly(List.of());
      }
      assertThat(absent.getNotificationAllowlist()).isEmpty();
    }

    @Test
    @DisplayName("replaces the notification allowlist of an existing NGSI_LD named API (R-49)")
    void changesNotificationAllowlistOfExistingApi() {
      DataSet entity = new DataSet();
      NamedApi existing = new NamedApi();
      existing.setName("ngsi-ld");
      existing.setSlug("ngsi-ld");
      existing.setStandard(ApiStandard.NGSI_LD);
      entity.setNamedApis(new HashSet<>(Set.of(existing)));
      DataSetService service = createService();

      DataSetInputDTO add = new DataSetInputDTO();
      add.setNamedApis(
          List.of(
              namedApiAllowlistInput(
                  "ngsi-ld", ApiStandard.NGSI_LD, List.of("https://a.example.org/"))));
      service.postConvertToEntity(entity, add);
      assertThat(existing.getNotificationAllowlist()).containsExactly("https://a.example.org/");

      // An entry without the field is the new source of truth too: absent means empty.
      DataSetInputDTO absent = new DataSetInputDTO();
      absent.setNamedApis(List.of(namedApiAllowlistInput("ngsi-ld", ApiStandard.NGSI_LD, null)));
      service.postConvertToEntity(entity, absent);
      assertThat(existing.getNotificationAllowlist()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "http://localhost:3000/hook",
          "http://*.localhost/",
          "https://127.0.0.1/",
          "https://10.1.2.3/",
          "https://169.254.169.254/",
          "https://portal-backend.civitas.svc/",
          "https://*/",
          "https://*.de/",
          "https://partner.example.org/*",
          "https://user@partner.example.org/",
          "ftp://partner.example.org/",
          " "
        })
    @DisplayName("rejects an allowlist entry that breaks the target rules (E5, R-49)")
    void rejectsInvalidNotificationAllowlistEntry(String pattern) {
      DataSet entity = new DataSet();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(
          List.of(
              namedApiAllowlistInput(
                  "ngsi-ld", ApiStandard.NGSI_LD, List.of("https://a.example.org/", pattern))));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("namedApis[0].notificationAllowlist[1]");
      assertThat(entity.getNamedApis()).isEmpty();
    }

    @Test
    @DisplayName("rejects a null allowlist entry (R-49)")
    void rejectsNullNotificationAllowlistEntry() {
      DataSet entity = new DataSet();
      DataSetInputDTO input = new DataSetInputDTO();
      List<String> withNull = new java.util.ArrayList<>();
      withNull.add(null);
      input.setNamedApis(List.of(namedApiAllowlistInput("ngsi-ld", ApiStandard.NGSI_LD, withNull)));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("namedApis[0].notificationAllowlist[0]");
    }

    @Test
    @DisplayName("accepts 100 allowlist entries and rejects 101 (R-49)")
    void limitsTheNumberOfNotificationAllowlistEntries() {
      List<String> hundred =
          java.util.stream.IntStream.range(0, 100)
              .mapToObj(i -> "https://host" + i + ".example.org/")
              .toList();
      List<String> hundredAndOne = new java.util.ArrayList<>(hundred);
      hundredAndOne.add("https://one-more.example.org/");
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      DataSetInputDTO allowed = new DataSetInputDTO();
      allowed.setNamedApis(
          List.of(namedApiAllowlistInput("ngsi-ld", ApiStandard.NGSI_LD, hundred)));
      assertThatCode(() ->
              createService()
                  .postConvertToEntity(dataSetWithActiveSinks(DataSinkType.NGSI_LD), allowed))
          .doesNotThrowAnyException();

      DataSetInputDTO blocked = new DataSetInputDTO();
      blocked.setNamedApis(
          List.of(namedApiAllowlistInput("ngsi-ld", ApiStandard.NGSI_LD, hundredAndOne)));
      assertThatThrownBy(() -> createService().postConvertToEntity(new DataSet(), blocked))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("at most 100");
    }

    @ParameterizedTest
    @EnumSource(
        value = ApiStandard.class,
        mode = EnumSource.Mode.EXCLUDE,
        names = {"NGSI_LD"})
    @DisplayName("rejects a non-empty notification allowlist on a named API of another standard")
    void rejectsNotificationAllowlistOnOtherStandard(ApiStandard standard) {
      DataSet entity = new DataSet();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(
          List.of(namedApiAllowlistInput("other", standard, List.of("https://a.example.org/"))));

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("only an NGSI_LD named API can have a notificationAllowlist");
      assertThat(entity.getNamedApis()).isEmpty();
    }

    @Test
    @DisplayName("accepts an empty notification allowlist on a named API of another standard")
    void acceptsEmptyNotificationAllowlistOnOtherStandard() {
      DataSet entity = dataSetWithActiveSinks(DataSinkType.FROST);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(namedApiAllowlistInput("sta", ApiStandard.STA, List.of())));
      when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> new DataSetMapperImpl().toNamedApiEntity(inv.getArgument(0)));

      assertThatCode(() -> createService().postConvertToEntity(entity, input))
          .doesNotThrowAnyException();
    }

    private NamedApiInputDTO namedApiAllowlistInput(
        String slug, ApiStandard standard, List<String> allowlist) {
      NamedApiInputDTO dto = namedApiInput(slug, standard, false);
      dto.setNotificationAllowlist(allowlist);
      return dto;
    }

    private NamedApiInputDTO namedApiWritesInput(
        String slug, ApiStandard standard, Boolean writesEnabled) {
      NamedApiInputDTO dto = namedApiInput(slug, standard, false);
      dto.setWritesEnabled(writesEnabled);
      return dto;
    }

    private NamedApiInputDTO namedApiInput(
        String slug, ApiStandard standard, Boolean subscriptionsEnabled) {
      NamedApiInputDTO dto = new NamedApiInputDTO();
      dto.setName(slug);
      dto.setSlug(slug);
      dto.setStandard(standard);
      dto.setSubscriptionsEnabled(subscriptionsEnabled);
      return dto;
    }

    @Test
    @DisplayName("allows updateReleasedMeta with namedApis omitted (PATCH semantics)")
    void allowsOmittedNamedApis() {
      UUID id = UUID.randomUUID();
      // availableDataSet seeds a NamedApi with slug "traffic"; the omit-means-unchanged
      // contract must leave that collection untouched.
      DataSet ds = availableDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");
      // input.getNamedApis() stays null

      DataSet result = createService().updateReleasedMeta(id, input);
      assertThat(result.getNamedApis()).extracting(NamedApi::getSlug).containsExactly("traffic");
    }

    @Test
    @DisplayName("publishes an UPDATE saga with the pre-update pipelines for a provisioned dataset")
    void publishesUpdateSagaForAvailableDataSet() {
      // The saga trigger is the only path that propagates a metadata edit to the provisioned
      // infrastructure; without this test, removing it leaves the DB updated and NiFi/APISIX stale
      // with nothing failing. The pipeline snapshot must predate the update, since the publisher
      // derives removals from it.
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      Pipeline existing = new Pipeline();
      existing.setId(UUID.randomUUID());
      ds.getPipelines().add(existing);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      DataSet result = createService().updateReleasedMeta(id, input);

      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.UPDATE);
      @SuppressWarnings("unchecked")
      ArgumentCaptor<Set<Pipeline>> previousPipelines = ArgumentCaptor.forClass(Set.class);
      verify(sagaPublisher).publishUpdateRequested(eq(result), previousPipelines.capture());
      assertThat(previousPipelines.getValue()).containsExactly(existing);
    }

    @Test
    @DisplayName("publishes no saga for an AVAILABLE dataset that was never provisioned")
    void publishesNoSagaWithoutProjectId() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setProvisioned(false);
      ds.setProjectId(null);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      DataSet result = createService().updateReleasedMeta(id, input);

      assertThat(result.getPendingSagaType()).isNull();
      verify(sagaPublisher, never()).publishUpdateRequested(any(), any());
    }
  }

  @Nested
  @DisplayName("updateReadyMeta()")
  class UpdateReadyMetaTests {

    @Test
    @DisplayName("applies the updated fields to a READY dataset")
    void updatesReadyDataSet() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");
      input.setDescription("updated description");

      DataSet result = createService().updateReadyMeta(id, input);

      ArgumentCaptor<DataSetInputDTO> applied = ArgumentCaptor.forClass(DataSetInputDTO.class);
      verify(dataSetMapper).updateEntity(eq(ds), applied.capture());
      assertThat(applied.getValue())
          .usingRecursiveComparison()
          .ignoringFields("namedApis", "datapoolId", "datapoolIdPresent")
          .isEqualTo(input);
      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
      assertThat(result.getPendingSagaType()).isNull();
      verify(sagaPublisher, never()).publishUpdateRequested(any(), any());
    }

    @Test
    @DisplayName("rejects a DRAFT dataset")
    void rejectsDraftDataSet() {
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(draftDataSet(id)));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      assertThatThrownBy(() -> createService().updateReadyMeta(id, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("requires a READY dataset")
          .hasMessageContaining("DRAFT");
    }

    @Test
    @DisplayName("rejects an AVAILABLE dataset — releasing it makes /released/meta the only path")
    void rejectsAvailableDataSet() {
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(availableDataSet(id)));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      assertThatThrownBy(() -> createService().updateReadyMeta(id, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("requires a READY dataset")
          .hasMessageContaining("AVAILABLE");
      verify(sagaPublisher, never()).publishUpdateRequested(any(), any());
    }
  }

  private enum MetaEndpoint {
    READY,
    RELEASED;

    DataSet update(DataSetService service, UUID id, DataSetMetaInputDTO input) {
      return this == READY
          ? service.updateReadyMeta(id, input)
          : service.updateReleasedMeta(id, input);
    }
  }

  /**
   * Both endpoints delegate to the same private helper, so the shared guards are asserted against
   * both entry points rather than against one. A guard added to a single public method instead of
   * the helper fails here.
   */
  @Nested
  @DisplayName("shared metadata-update behaviour of /ready/meta and /released/meta")
  class SharedMetaUpdateTests {

    private DataSetMetaInputDTO renameInput() {
      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");
      return input;
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(MetaEndpoint.class)
    @DisplayName("accepts the same editable field set")
    void acceptsSameFieldSet(MetaEndpoint endpoint) {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");
      input.setDescription("updated description");
      input.setOpenDataAccess(true);

      endpoint.update(createService(), id, input);

      ArgumentCaptor<DataSetInputDTO> applied = ArgumentCaptor.forClass(DataSetInputDTO.class);
      verify(dataSetMapper).updateEntity(eq(ds), applied.capture());
      assertThat(applied.getValue())
          .usingRecursiveComparison()
          .ignoringFields("namedApis", "datapoolId", "datapoolIdPresent")
          .isEqualTo(input);
      assertThat(applied.getValue().isDatapoolIdPresent()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(MetaEndpoint.class)
    @DisplayName("rejects an in-flight saga")
    void rejectsInFlightSaga(MetaEndpoint endpoint) {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> endpoint.update(createService(), id, renameInput()))
          .isInstanceOf(SagaInFlightException.class)
          .hasMessageContaining("saga is in-flight")
          .hasMessageContaining("CREATE");
    }
  }

  @Nested
  @DisplayName("handleSagaCompleted()")
  class HandleSagaCompletedTests {

    @BeforeEach
    void initSynchronization() {
      TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearSynchronization() {
      TransactionSynchronizationManager.clearSynchronization();
    }

    private static void commit() {
      TransactionSynchronizationUtils.invokeAfterCommit(
          TransactionSynchronizationManager.getSynchronizations());
    }

    @Test
    @DisplayName("CREATE: persists infrastructure fields and clears pendingSagaType")
    void createPersistsInfrastructure() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-1"),
              "svc-1",
              "https://public.example.com",
              List.of("pipe-1"),
              null,
              null,
              null);

      createService().handleSagaCompleted(id, result);

      // The row is locked before it is read, so the save cannot undo a concurrent stale mark.
      InOrder lockFirst = inOrder(dataSetRepository);
      lockFirst.verify(dataSetRepository).lockAndReadPendingSagaType(id);
      lockFirst.verify(dataSetRepository).findById(id);
      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      DataSet persisted = saved.getValue();
      assertThat(persisted.getProjectId()).isEqualTo("proj-1");
      assertThat(persisted.getFrostBaseUrl()).isEqualTo("https://frost.example.com");
      assertThat(persisted.getNamedApis())
          .extracting(NamedApi::getSlug, NamedApi::getRouteId)
          .containsExactly(tuple("traffic", "route-1"));
      assertThat(persisted.getServiceId()).isEqualTo("svc-1");
      assertThat(persisted.getPublicUrl()).isEqualTo("https://public.example.com");
      assertThat(persisted.getPipelineIds()).containsExactly("pipe-1");
      assertThat(persisted.getPendingSagaType()).isNull();
      assertThat(persisted.isProvisioned()).isTrue();
    }

    @Test
    @DisplayName(
        "CREATE: records the slug of the released NGSI_LD API; a result without one keeps it")
    void createRecordsTheReleasedNgsiLdSlug() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      ds.setReleasedNgsiLdSlug("old-api");
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaCompleted(id, ngsiLdResult(id, "ngsi-ld"));
      assertThat(ds.getReleasedNgsiLdSlug()).isEqualTo("ngsi-ld");

      ds.setPendingSagaType(PendingSagaType.CREATE);
      createService().handleSagaCompleted(id, ngsiLdResult(id, null));
      assertThat(ds.getReleasedNgsiLdSlug()).isEqualTo("ngsi-ld");
    }

    private SagaResultPayload ngsiLdResult(UUID id, String slug) {
      return new SagaResultPayload(
          id.toString(),
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          slug);
    }

    @Test
    @DisplayName("UPDATE: a successful dashboard sync clears the pending dashboard deletions")
    void handleSagaCompleted_updateWithDashboardSync_clearsDeletedDashboardIds() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      ds.setDeletedDashboardIds(List.of("42"));
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService().handleSagaCompleted(id, sagaResult(id, false));

      assertThat(ds.getDeletedDashboardIds()).isNull();
    }

    @Test
    @DisplayName("UPDATE: a failed dashboard sync keeps the pending dashboard deletions")
    void handleSagaCompleted_updateWithFailedDashboardSync_keepsDeletedDashboardIds() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      ds.setDeletedDashboardIds(List.of("42"));
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService().handleSagaCompleted(id, sagaResult(id, true));

      assertThat(ds.getDeletedDashboardIds()).containsExactly("42");
    }

    @Test
    @DisplayName("UPDATE: a failed dashboard sync marks the dashboard access for a retry")
    void handleSagaCompleted_updateWithFailedDashboardSync_marksAccessAfterTheWaitingSync() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService().handleSagaCompleted(id, sagaResult(id, true));

      InOrder order = inOrder(dashboardAccessSyncService);
      order.verify(dashboardAccessSyncService).syncIfStale(ds);
      order.verify(dashboardAccessSyncService).accessNotDelivered(eq(ds), any());
    }

    @Test
    @DisplayName("UPDATE: a successful dashboard sync sets no retry mark")
    void handleSagaCompleted_updateWithDashboardSync_setsNoMark() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService().handleSagaCompleted(id, sagaResult(id, false));

      verify(dashboardAccessSyncService, never()).accessNotDelivered(any(), any());
      verify(dashboardAccessSyncService).accessDelivered(ds);
    }

    @Test
    void handleSagaCompleted_dashboardStepFailed_passesTheErrorOfTheStep() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.DASHBOARD_SYNC);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      SagaResultPayload failed = sagaResult(id, true);
      SagaResultPayload withError =
          new SagaResultPayload(
              failed.datasetId(),
              failed.projectId(),
              failed.baseUrl(),
              failed.projectDeleted(),
              failed.routeIds(),
              failed.serviceId(),
              failed.publicUrl(),
              failed.pipelineIds(),
              failed.failedStep(),
              failed.error(),
              failed.compensated(),
              failed.pipelineStatus(),
              failed.dashboards(),
              failed.dashboardSyncFailed(),
              failed.sagaId(),
              failed.dashboardCleanupFailed(),
              failed.ngsiLdSlug(),
              "Superset unavailable");

      createService().handleSagaCompleted(id, withError);

      verify(dashboardAccessSyncService).accessNotDelivered(ds, "Superset unavailable");
      verify(dashboardAccessSyncService, never()).accessDelivered(any());
    }

    private SagaResultPayload sagaResult(UUID id, boolean dashboardSyncFailed) {
      return new SagaResultPayload(
          id.toString(),
          null,
          null,
          null,
          Map.of(),
          null,
          null,
          List.of(),
          null,
          null,
          null,
          null,
          List.of(),
          dashboardSyncFailed);
    }

    @Test
    @DisplayName("Dashboard results bind only dashboards of the saga's own dataset")
    void handleSagaCompleted_dashboardResults_bindOnlyOwnDashboards() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      DataSet otherDataSet = readyDataSet(UUID.randomUUID());

      Dashboard own = new Dashboard();
      own.setId(UUID.randomUUID());
      own.setDataSet(ds);
      Dashboard foreign = new Dashboard();
      foreign.setId(UUID.randomUUID());
      foreign.setDataSet(otherDataSet);

      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(dashboardRepository.findById(own.getId())).thenReturn(Optional.of(own));
      when(dashboardRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of(),
              "svc-1",
              "https://public.example.com",
              List.of(),
              null,
              null,
              null,
              null,
              List.of(
                  new SagaResultPayload.DashboardResult(own.getId().toString(), "11"),
                  new SagaResultPayload.DashboardResult(foreign.getId().toString(), "12")));

      createService().handleSagaCompleted(id, result);

      assertThat(own.getExternalDashboardId()).isEqualTo("11");
      assertThat(foreign.getExternalDashboardId()).isNull();
    }

    @Test
    @DisplayName("UPDATE: a successful completion marks the dataset provisioned")
    void updateMarksProvisioned() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-1"),
              "svc-1",
              "https://public.example.com",
              List.of("pipe-1"),
              null,
              null,
              null);

      createService().handleSagaCompleted(id, result);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().isProvisioned()).isTrue();
      assertThat(saved.getValue().getPendingSagaType()).isNull();
    }

    private Pipeline attachedPipeline(DataSet ds, UUID pipelineId) {
      Pipeline pipeline = new Pipeline();
      pipeline.setId(pipelineId);
      ds.getPipelines().add(pipeline);
      return pipeline;
    }

    @Test
    @DisplayName("CREATE: marks the deployed pipelines as successfully deployed")
    void createMarksPipelinesDeployed() {
      UUID id = UUID.randomUUID();
      UUID firstPipeline = UUID.randomUUID();
      UUID secondPipeline = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      attachedPipeline(ds, firstPipeline);
      attachedPipeline(ds, secondPipeline);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-1"),
              "svc-1",
              "https://public.example.com",
              List.of(firstPipeline.toString(), secondPipeline.toString()),
              null,
              null,
              null);

      createService().handleSagaCompleted(id, result);

      ArgumentCaptor<List<String>> marked = ArgumentCaptor.captor();
      verify(pipelineRuntimeStatusService).markDeploymentSucceeded(marked.capture());
      assertThat(marked.getValue())
          .containsExactlyInAnyOrder(firstPipeline.toString(), secondPipeline.toString());
    }

    @Test
    @DisplayName("UPDATE: marks the deployed pipelines as successfully deployed")
    void updateMarksPipelinesDeployed() {
      UUID id = UUID.randomUUID();
      UUID pipelineId = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      attachedPipeline(ds, pipelineId);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-1"),
              "svc-1",
              "https://public.example.com",
              List.of(pipelineId.toString()),
              null,
              null,
              null);

      createService().handleSagaCompleted(id, result);

      verify(pipelineRuntimeStatusService).markDeploymentSucceeded(List.of(pipelineId.toString()));
    }

    @Test
    @DisplayName("UPDATE: a pipeline the same saga tore down is not marked as deployed")
    void updateDoesNotMarkTornDownPipelines() {
      UUID id = UUID.randomUUID();
      UUID keptPipeline = UUID.randomUUID();
      UUID removedPipeline = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      // Only the kept pipeline is still attached; the removed one was detached before the saga ran.
      attachedPipeline(ds, keptPipeline);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      // The adapter reports every id it processed, including the one it deleted.
      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-1"),
              "svc-1",
              "https://public.example.com",
              List.of(keptPipeline.toString(), removedPipeline.toString()),
              null,
              null,
              null);

      createService().handleSagaCompleted(id, result);

      verify(pipelineRuntimeStatusService)
          .markDeploymentSucceeded(List.of(keptPipeline.toString()));
    }

    private SagaResultPayload updateResult(UUID id, List<String> pipelineIds) {
      return new SagaResultPayload(
          id.toString(),
          "proj-1",
          "https://frost.example.com",
          Map.of("traffic", "route-1"),
          "svc-1",
          "https://public.example.com",
          pipelineIds,
          null,
          null,
          null);
    }

    @Test
    @DisplayName(
        "UPDATE: a pipeline the saga left out keeps its deployed id and is not marked as deployed")
    void updateRetainsPipelinesLeftOutOfTheSaga() {
      UUID id = UUID.randomUUID();
      UUID runningPipeline = UUID.randomUUID();
      UUID stoppedPipeline = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      attachedPipeline(ds, runningPipeline);
      attachedPipeline(ds, stoppedPipeline);
      ds.setPipelineIds(List.of(runningPipeline.toString(), stoppedPipeline.toString()));
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService()
          .handleSagaCompleted(id, updateResult(id, List.of(runningPipeline.toString())));

      assertThat(ds.getPipelineIds())
          .containsExactlyInAnyOrder(runningPipeline.toString(), stoppedPipeline.toString());
      verify(pipelineRuntimeStatusService)
          .markDeploymentSucceeded(List.of(runningPipeline.toString()));
    }

    @Test
    @DisplayName("UPDATE: an empty result keeps the ids of the pipelines the saga left out")
    void updateWithEmptyResultRetainsDeployedPipelines() {
      UUID id = UUID.randomUUID();
      UUID stoppedPipeline = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      attachedPipeline(ds, stoppedPipeline);
      ds.setPipelineIds(List.of(stoppedPipeline.toString()));
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaCompleted(id, updateResult(id, List.of()));

      assertThat(ds.getPipelineIds()).containsExactly(stoppedPipeline.toString());
      verify(pipelineRuntimeStatusService).markDeploymentSucceeded(List.of());
    }

    @Test
    @DisplayName("UPDATE: a detached pipeline the saga tore down loses its deployed id")
    void updateDropsTornDownPipelineIds() {
      UUID id = UUID.randomUUID();
      UUID keptPipeline = UUID.randomUUID();
      UUID removedPipeline = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      attachedPipeline(ds, keptPipeline);
      ds.setPipelineIds(List.of(keptPipeline.toString(), removedPipeline.toString()));
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaCompleted(id, updateResult(id, List.of(keptPipeline.toString())));

      assertThat(ds.getPipelineIds()).containsExactly(keptPipeline.toString());
    }

    @Test
    @DisplayName("UNRELEASE: torn-down pipelines are not marked as deployed")
    void unreleaseDoesNotMarkPipelinesDeployed() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UNRELEASE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(), null, null, null, null, null, List.of("pipe-1"), null, null, null);

      createService().handleSagaCompleted(id, result);

      verify(pipelineRuntimeStatusService, never()).markDeploymentSucceeded(any());
    }

    @Test
    @DisplayName("CREATE: writes per-slug routeIds across multiple named APIs")
    void createWritesMultipleRouteIds() {
      UUID id = UUID.randomUUID();
      DataSet ds = new DataSet();
      ds.setId(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      ds.setPipelines(new HashSet<>());
      NamedApi traffic = new NamedApi();
      traffic.setName("Traffic");
      traffic.setSlug("traffic");
      traffic.setStandard(ApiStandard.STA);
      NamedApi weather = new NamedApi();
      weather.setName("Weather");
      weather.setSlug("weather");
      weather.setStandard(ApiStandard.STA);
      ds.setNamedApis(new HashSet<>(Set.of(traffic, weather)));

      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-1", "weather", "route-2"),
              "svc-1",
              "https://public.example.com",
              List.of("pipe-1"),
              null,
              null,
              null);

      createService().handleSagaCompleted(id, result);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().getNamedApis())
          .extracting(NamedApi::getSlug, NamedApi::getRouteId)
          .containsExactlyInAnyOrder(tuple("traffic", "route-1"), tuple("weather", "route-2"));
    }

    @Test
    @DisplayName("CREATE: partial routeIds map leaves unmatched entries with null routeId")
    void createPartialRouteIdsLeavesEntriesUnchanged() {
      UUID id = UUID.randomUUID();
      DataSet ds = new DataSet();
      ds.setId(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      ds.setPipelines(new HashSet<>());
      NamedApi traffic = new NamedApi();
      traffic.setName("Traffic");
      traffic.setSlug("traffic");
      traffic.setStandard(ApiStandard.STA);
      NamedApi weather = new NamedApi();
      weather.setName("Weather");
      weather.setSlug("weather");
      weather.setStandard(ApiStandard.STA);
      ds.setNamedApis(new HashSet<>(Set.of(traffic, weather)));

      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      // Saga returned only one of the two slugs
      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-1"),
              "svc-1",
              "https://public.example.com",
              List.of("pipe-1"),
              null,
              null,
              null);

      createService().handleSagaCompleted(id, result);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().getNamedApis())
          .extracting(NamedApi::getSlug, NamedApi::getRouteId)
          .containsExactlyInAnyOrder(tuple("traffic", "route-1"), tuple("weather", null));
    }

    @Test
    @DisplayName("CREATE: empty routeIds map leaves entity routeIds untouched")
    void createEmptyRouteIdsMapIsNoOp() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id); // routeId already "route-1" via helper
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      // routeIds present but empty — distinct from null (which means "no infrastructure step
      // ran"). The branch must skip without overwriting anything.
      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(), null, null, Map.of(), null, null, null, null, null, null);

      createService().handleSagaCompleted(id, result);

      assertThat(ds.getNamedApis()).extracting(NamedApi::getRouteId).containsExactly("route-1");
    }

    @Test
    @DisplayName("CREATE: incoming routeId replaces a previously-set routeId for the same slug")
    void createIncomingRouteIdReplacesExisting() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      // Simulate: entity already has a routeId from a previous saga response.
      ds.getNamedApis().forEach(api -> api.setRouteId("route-old"));
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-NEW"),
              "svc-1",
              "https://public.example.com",
              List.of("pipe-1"),
              null,
              null,
              null);

      Logger serviceLogger = (Logger) LoggerFactory.getLogger(DataSetService.class);
      ListAppender<ILoggingEvent> appender = new ListAppender<>();
      appender.start();
      serviceLogger.addAppender(appender);
      try {
        createService().handleSagaCompleted(id, result);
      } finally {
        serviceLogger.detachAppender(appender);
      }

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().getNamedApis())
          .extracting(NamedApi::getSlug, NamedApi::getRouteId)
          .containsExactly(tuple("traffic", "route-NEW"));
      assertThat(appender.list)
          .anyMatch(event ->
              event.getLevel() == Level.ERROR
                  && event.getFormattedMessage().contains("drift=replaced-routeid")
                  && event.getFormattedMessage().contains("traffic")
                  && event.getFormattedMessage().contains("route-old")
                  && event.getFormattedMessage().contains("route-NEW"));
    }

    @Test
    @DisplayName("CREATE: orphan slug in saga result is logged as drift but does not throw")
    void createOrphanSlugSilentlySkipped() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      // Saga returned a slug that doesn't exist on the entity (drift)
      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("traffic", "route-1", "ghost", "route-orphan"),
              "svc-1",
              "https://public.example.com",
              List.of("pipe-1"),
              null,
              null,
              null);

      createService().handleSagaCompleted(id, result);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      // The matching slug still gets its routeId; orphan is ignored without throwing.
      assertThat(saved.getValue().getNamedApis())
          .extracting(NamedApi::getSlug, NamedApi::getRouteId)
          .containsExactly(tuple("traffic", "route-1"));
    }

    @Test
    @DisplayName(
        "CREATE: routeIds returned for entity without namedApis is logged as drift but does not"
            + " throw")
    void createUnexpectedRouteIdsLoggedAsDrift() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      ds.setNamedApis(new HashSet<>());
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      SagaResultPayload result =
          new SagaResultPayload(
              id.toString(),
              "proj-1",
              "https://frost.example.com",
              Map.of("ghost", "route-orphan"),
              "svc-1",
              "https://public.example.com",
              List.of("pipe-1"),
              null,
              null,
              null);

      Logger serviceLogger = (Logger) LoggerFactory.getLogger(DataSetService.class);
      ListAppender<ILoggingEvent> appender = new ListAppender<>();
      appender.start();
      serviceLogger.addAppender(appender);
      try {
        createService().handleSagaCompleted(id, result);
      } finally {
        serviceLogger.detachAppender(appender);
      }

      assertThat(appender.list)
          .anyMatch(event ->
              event.getLevel() == Level.ERROR
                  && event.getFormattedMessage().contains("drift=unexpected-routeids")
                  && event.getFormattedMessage().contains("ghost"));
    }

    @Test
    @DisplayName("UNRELEASE: clears only route/pipeline fields, keeps the sink, stays READY")
    void unreleaseClearsRouteAndPipelineKeepsSink() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      // unrelease set READY optimistically before the saga ran.
      ds.setDataSetStatus(DataSetStatus.READY);
      ds.setPendingSagaType(PendingSagaType.UNRELEASE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      DataSet persisted = saved.getValue();
      assertThat(persisted.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
      assertThat(persisted.getPendingSagaType()).isNull();
      // Route/consumer-access layer torn down (routes/upstream deleted by DELETE_ROUTE).
      assertThat(persisted.getPipelineIds()).isNull();
      assertThat(persisted.getNamedApis()).allMatch(api -> api.getRouteId() == null);
      assertThat(persisted.getServiceId()).isNull();
      assertThat(persisted.getPublicUrl()).isNull();
      // Data-holding sink references survive so a re-release reuses the existing data.
      assertThat(persisted.getProjectId()).isEqualTo("proj-1");
      assertThat(persisted.getFrostBaseUrl()).isEqualTo("https://frost.example.com/Projects(1)");
      verify(dataSetRepository, never()).delete(any(DataSet.class));
    }

    @Test
    @DisplayName("UNRELEASE: leaves a user-moved DRAFT status untouched")
    void unreleaseLeavesDraftUntouched() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      // AVAILABLE -> DRAFT chain moved the dataset on to DRAFT while the teardown was running.
      ds.setDataSetStatus(DataSetStatus.DRAFT);
      ds.setPendingSagaType(PendingSagaType.UNRELEASE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().getDataSetStatus()).isEqualTo(DataSetStatus.DRAFT);
      assertThat(saved.getValue().getPendingSagaType()).isNull();
    }

    @Test
    @DisplayName("DELETE: removes the entity after teardown, without a status save")
    void deleteRemovesEntity() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.DELETE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      verify(dataSetRepository).delete(ds);
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("DELETE with a failed dashboard step: keeps the dashboard ids for the cleanup")
    void handleSagaCompleted_deleteWithFailedDashboardStep_recordsTheCleanup() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.DELETE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(sagaPublisher.externalDashboardIds(ds)).thenReturn(List.of("13"));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(),
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  true,
                  null));

      verify(dashboardCleanupService).record(id, List.of("13"));
      verify(dataSetRepository).delete(ds);
    }

    @Test
    @DisplayName("DELETE without a failed dashboard step: records no cleanup")
    void handleSagaCompleted_deleteWithoutFailedDashboardStep_recordsNoCleanup() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.DELETE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      verify(dashboardCleanupService, never()).record(any(), any());
    }

    @Test
    @DisplayName("DASHBOARD_SYNC: stores the dashboard ids and keeps the infrastructure fields")
    void handleSagaCompleted_dashboardSync_storesOnlyTheDashboardIds() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.DASHBOARD_SYNC);
      UUID dashboardId = UUID.randomUUID();
      Dashboard dashboard = new Dashboard();
      dashboard.setId(dashboardId);
      dashboard.setDataSet(ds);
      dashboard.setSyncFailed(true);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dashboardRepository.findById(dashboardId)).thenReturn(Optional.of(dashboard));
      when(dashboardRepository.findByDataSetId(id)).thenReturn(List.of(dashboard));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(),
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  List.of(new SagaResultPayload.DashboardResult(dashboardId.toString(), "42"))));

      assertThat(dashboard.getExternalDashboardId()).isEqualTo("42");
      assertThat(dashboard.isSyncFailed()).isFalse();
      assertThat(ds.getPendingSagaType()).isNull();
      assertThat(ds.getPipelineIds()).containsExactly("pipe-1");
      assertThat(ds.getServiceId()).isEqualTo("svc-1");
      assertThat(ds.getProjectId()).isEqualTo("proj-1");
      verify(dashboardAccessSyncService, never()).accessNotDelivered(any(), any());
    }

    @Test
    @DisplayName("CREATE: marks the dataset provisioned")
    void createMarksProvisioned() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      ds.setProvisioned(false);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().isProvisioned()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(
        value = PendingSagaType.class,
        names = {"CREATE", "UPDATE"})
    @DisplayName("provisioning saga: marks every active sink of the dataset provisioned")
    void provisioningSagaMarksEveryActiveSinkProvisioned(PendingSagaType sagaType) {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(sagaType);
      DataSink postgis = new DataSink();
      postgis.setDataSinkType(DataSinkType.POSTGIS);
      DataSinkTable table = new DataSinkTable();
      table.setName("readings");
      postgis.getTables().add(table);
      DataSink frost = new DataSink();
      frost.setDataSinkType(DataSinkType.FROST);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(List.of(postgis, frost));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      assertThat(List.of(postgis, frost)).extracting(DataSink::isProvisioned).containsOnly(true);
      verify(dataSinkRepository).save(postgis);
      verify(dataSinkRepository).save(frost);
    }

    @ParameterizedTest
    @EnumSource(
        value = PendingSagaType.class,
        names = {"CREATE", "UPDATE"})
    @DisplayName("provisioning saga: marks the active tables provisioned, not the pending ones")
    void provisioningSagaMarksActiveTablesProvisioned(PendingSagaType sagaType) {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(sagaType);
      DataSink postgis = new DataSink();
      postgis.setDataSinkType(DataSinkType.POSTGIS);
      DataSinkTable active = new DataSinkTable();
      active.setName("readings");
      DataSinkTable pending = new DataSinkTable();
      pending.setName("dropped");
      pending.markPendingUnprovision();
      postgis.getTables().addAll(List.of(active, pending));
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(List.of(postgis));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      assertThat(active.isProvisioned()).isTrue();
      assertThat(pending.isProvisioned()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(
        value = PendingSagaType.class,
        names = {"CREATE", "UPDATE"})
    @DisplayName("provisioning saga: leaves a POSTGIS sink without active table unprovisioned")
    void provisioningSagaLeavesEmptyPostgisSinkUnprovisioned(PendingSagaType sagaType) {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(sagaType);
      DataSink postgis = new DataSink();
      postgis.setDataSinkType(DataSinkType.POSTGIS);
      DataSinkTable pending = new DataSinkTable();
      pending.setName("dropped");
      pending.markPendingUnprovision();
      postgis.getTables().add(pending);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(List.of(postgis));

      createService().handleSagaCompleted(id, emptyResult(id));

      assertThat(postgis.isProvisioned()).isFalse();
      assertThat(pending.isProvisioned()).isFalse();
    }

    @Test
    @DisplayName("release: a POSTGIS storage whose last table was dropped is no longer provisioned")
    void releaseUnmarksPostgisStorageWhoseLastTableWasDropped() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      DataSink postgis = new DataSink();
      postgis.setDataSinkType(DataSinkType.POSTGIS);
      postgis.setProvisioned(true);
      DataSinkTable dropped = new DataSinkTable();
      dropped.setName("dropped");
      dropped.setProvisioned(true);
      dropped.markPendingUnprovision();
      postgis.getTables().add(dropped);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(List.of(postgis));

      createService().handleSagaCompleted(id, emptyResult(id));

      assertThat(postgis.isProvisioned()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(
        value = PendingSagaType.class,
        names = {"CREATE", "UPDATE"})
    @DisplayName("provisioning saga: marks the NGSI_LD sink and its entity types provisioned")
    void provisioningSagaMarksEntityTypesProvisioned(PendingSagaType sagaType) {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(sagaType);
      DataSink ngsiLd = new DataSink();
      ngsiLd.setDataSinkType(DataSinkType.NGSI_LD);
      DataSinkEntityType weather = entityType(ngsiLd, "WeatherObserved");
      DataSinkEntityType station = entityType(ngsiLd, "Station");
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(List.of(ngsiLd));

      createService().handleSagaCompleted(id, emptyResult(id));

      assertThat(ngsiLd.isProvisioned()).isTrue();
      assertThat(List.of(weather, station))
          .extracting(DataSinkEntityType::isProvisioned)
          .containsOnly(true);
      verify(dataSinkRepository).save(ngsiLd);
    }

    @Test
    @DisplayName("CREATE: deletes the pending sinks")
    void createDeletesPendingSinks() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      DataSink pending = pendingSink(DataSinkType.POSTGIS);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      stubPendingSinks(id, List.of(pending));

      createService().handleSagaCompleted(id, emptyResult(id));
      commit();

      verify(dataSinkRepository).delete(pending);
      verify(dataSinkRepository, never()).save(pending);
      assertThat(ds.getProjectId()).isEqualTo("proj-1");
    }

    @Test
    @DisplayName("CREATE: the saga reports the project deleted, the dataset forgets it")
    void createForgetsFrostProjectReportedDeleted() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      stubPendingSinks(id, List.of(pendingSink(DataSinkType.FROST)));

      createService().handleSagaCompleted(id, projectDeletedResult(id));

      assertThat(ds.getProjectId()).isNull();
      assertThat(ds.getFrostBaseUrl()).isNull();
    }

    @Test
    @DisplayName("CREATE: without a reported deletion the dataset keeps its FROST project")
    void createKeepsFrostProjectWithoutReportedDeletion() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      stubPendingSinks(id, List.of(pendingSink(DataSinkType.FROST)));

      createService().handleSagaCompleted(id, emptyResult(id));

      assertThat(ds.getProjectId()).isEqualTo("proj-1");
      assertThat(ds.getFrostBaseUrl()).isEqualTo("https://frost.example.com/Projects(1)");
    }

    @Test
    @DisplayName("UPDATE: the saga reports the project deleted, the dataset forgets it")
    void updateForgetsFrostProjectReportedDeleted() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaCompleted(id, projectDeletedResult(id));

      assertThat(ds.getProjectId()).isNull();
      assertThat(ds.getFrostBaseUrl()).isNull();
    }

    @Test
    @DisplayName("UPDATE: deletes no pending sink")
    void updateDeletesNoPendingSink() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaCompleted(id, emptyResult(id));

      verify(dataSinkRepository, never())
          .findByDataSetIdAndState(id, DataSinkState.PENDING_UNPROVISION);
      verify(dataSinkRepository, never()).delete(any(DataSink.class));
    }

    private void stubPendingSinks(UUID id, List<DataSink> pending) {
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(List.of());
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.PENDING_UNPROVISION))
          .thenReturn(pending);
    }

    private static DataSink pendingSink(DataSinkType type) {
      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setDataSinkType(type);
      sink.setProvisioned(true);
      sink.markPendingUnprovision();
      return sink;
    }

    private static SagaResultPayload emptyResult(UUID id) {
      return new SagaResultPayload(
          id.toString(), null, null, null, null, null, null, null, null, null);
    }

    private static SagaResultPayload projectDeletedResult(UUID id) {
      return new SagaResultPayload(
          id.toString(),
          null,
          null,
          true,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null);
    }

    @Test
    @DisplayName("CREATE: marks a dataset with no FROST project provisioned")
    void createMarksProvisionedWithoutFrostProject() {
      // A dataset with no FROST sink gets no project, so the flag cannot be inferred from one — and
      // without the flag its delete would skip the teardown saga and leak the rest of its
      // infrastructure.
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setDataSetStatus(DataSetStatus.AVAILABLE);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      ArgumentCaptor<DataSet> savedWithoutProject = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(savedWithoutProject.capture());
      assertThat(savedWithoutProject.getValue().getProjectId()).isNull();
      assertThat(savedWithoutProject.getValue().isProvisioned()).isTrue();
    }

    @Test
    @DisplayName("no pending saga: skips save (duplicate delivery)")
    void noPendingSagaSkipsSave() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(null);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      verify(dataSetRepository, never()).save(any());
    }
  }

  @Nested
  @DisplayName("handleSagaFailed()")
  class HandleSagaFailedTests {

    @Test
    @DisplayName("CREATE failure: reverts status to READY")
    void createFailureRevertsToReady() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaFailed(id, "FROST", "timeout", true);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().getDataSetStatus()).isEqualTo(DataSetStatus.READY);
      assertThat(saved.getValue().getPendingSagaType()).isNull();
      assertThat(saved.getValue().getProjectId()).isEqualTo("proj-1");
      verify(dataSinkRepository, never()).delete(any(DataSink.class));
      verifyNoInteractions(modelRegistryGateway);
    }

    @ParameterizedTest
    @EnumSource(
        value = PendingSagaType.class,
        names = {"CREATE", "UPDATE"})
    @DisplayName("release failure: keeps the data sinks waiting for removal")
    void releaseFailureKeepsPendingSinks(PendingSagaType sagaType) {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(sagaType);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaFailed(id, "deprovision-sink", "PostGIS down", false);

      verify(dataSinkRepository, never())
          .findByDataSetIdAndState(id, DataSinkState.PENDING_UNPROVISION);
      verify(dataSinkRepository, never()).delete(any(DataSink.class));
    }

    @Test
    @DisplayName("UNRELEASE failure: reverts optimistic READY to AVAILABLE, pending cleared")
    void unreleaseFailureRevertsToAvailable() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setDataSetStatus(DataSetStatus.READY);
      ds.setPendingSagaType(PendingSagaType.UNRELEASE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaFailed(id, "delete-route", "APISIX down", false);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      // A failed teardown must NOT stay READY — live routes may remain, so undo the optimistic set.
      assertThat(saved.getValue().getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      assertThat(saved.getValue().getPendingSagaType()).isNull();
    }

    @Test
    @DisplayName("UNRELEASE failure: leaves a user-moved DRAFT status untouched")
    void unreleaseFailureLeavesDraftUntouched() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setDataSetStatus(DataSetStatus.DRAFT);
      ds.setPendingSagaType(PendingSagaType.UNRELEASE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaFailed(id, "delete-route", "APISIX down", false);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().getDataSetStatus()).isEqualTo(DataSetStatus.DRAFT);
      assertThat(saved.getValue().getPendingSagaType()).isNull();
    }

    @Test
    @DisplayName("DELETE failure: stays AVAILABLE, pending cleared, entity kept")
    void deleteFailureStaysAvailable() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.DELETE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaFailed(id, "deprovision-sink", "PostGIS down", false);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      assertThat(saved.getValue().getPendingSagaType()).isNull();
      verify(dataSetRepository, never()).delete(any(DataSet.class));
    }

    @Test
    @DisplayName("UPDATE failure: stays AVAILABLE, pending cleared")
    void updateFailureStaysAvailable() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().handleSagaFailed(id, "update-route", "APISIX timeout", false);

      ArgumentCaptor<DataSet> saved = ArgumentCaptor.forClass(DataSet.class);
      verify(dataSetRepository).save(saved.capture());
      assertThat(saved.getValue().getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      assertThat(saved.getValue().getPendingSagaType()).isNull();
    }

    @Test
    @DisplayName("UPDATE failure with dashboards: marks the dashboard access for a retry")
    void handleSagaFailed_updateWithDashboards_marksAccessAfterTheWaitingSync() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dashboardRepository.findByDataSetId(id)).thenReturn(List.of(new Dashboard()));

      createService().handleSagaFailed(id, "sync-superset", "dashboard service down", false, true);

      InOrder order = inOrder(dashboardAccessSyncService);
      order.verify(dashboardAccessSyncService).syncIfStale(ds);
      order.verify(dashboardAccessSyncService).accessNotDelivered(eq(ds), any());
    }

    @Test
    @DisplayName("UPDATE failure after a completed dashboard step: sets no retry mark")
    void handleSagaFailed_updateAfterCompletedDashboardStep_setsNoMark() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService().handleSagaFailed(id, "update-route", "APISIX timeout", false, false);

      verify(dashboardAccessSyncService, never()).accessNotDelivered(any(), any());
      verify(dashboardRepository, never()).findByDataSetId(any());
    }

    @Test
    @DisplayName("UPDATE failure before the dashboard step: marks the dashboards as not synced")
    void handleSagaFailed_updateBeforeTheDashboardStep_marksTheDashboards() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      Dashboard dashboard = new Dashboard();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dashboardRepository.findByDataSetId(id)).thenReturn(List.of(dashboard));

      createService().handleSagaFailed(id, "update-pipelines", "NiFi down", true, true);

      assertThat(dashboard.isSyncFailed()).isTrue();
      assertThat(ds.getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      verify(dashboardAccessSyncService).accessNotDelivered(ds, "update-pipelines: NiFi down");
    }

    @Test
    @DisplayName("DASHBOARD_SYNC failure: marks the dashboards and frees the dataset")
    void handleSagaFailed_dashboardSync_marksTheDashboardsAndFreesTheDataset() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.DASHBOARD_SYNC);
      Dashboard dashboard = new Dashboard();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dashboardRepository.findByDataSetId(id)).thenReturn(List.of(dashboard));

      createService().handleSagaFailed(id, "sync-superset", "dashboard service down", false, true);

      assertThat(dashboard.isSyncFailed()).isTrue();
      assertThat(ds.getPendingSagaType()).isNull();
      assertThat(ds.getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      InOrder order = inOrder(dashboardAccessSyncService);
      order.verify(dashboardAccessSyncService).syncIfStale(ds);
      order.verify(dashboardAccessSyncService).accessNotDelivered(eq(ds), any());
    }

    @Test
    @DisplayName("CREATE failure: leaves the dashboards to the next release")
    void handleSagaFailed_create_leavesTheDashboardsUnmarked() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService().handleSagaFailed(id, "create-route", "APISIX down", true, true);

      verify(dashboardRepository, never()).findByDataSetId(any());
      verify(dashboardAccessSyncService, never()).accessNotDelivered(any(), any());
    }

    @Test
    @DisplayName("no pending saga: skips save (duplicate delivery)")
    void noPendingSagaSkipsSave() {
      UUID id = UUID.randomUUID();
      DataSet ds = availableDataSet(id);
      ds.setPendingSagaType(null);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      createService().handleSagaFailed(id, "any", "any", false);

      verify(dataSetRepository, never()).save(any());
    }
  }

  @Nested
  @DisplayName("data pool on create")
  class CreateDataPoolTests {

    @Test
    @DisplayName("creates the dataset in the pool OPA authorized")
    void createAssignsResolvedDataPool() {
      UUID poolId = UUID.randomUUID();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("ds");
      input.setDatapoolId(poolId);

      DataSet entity = draftDataSet(UUID.randomUUID());
      DataPool pool = new DataPool();
      pool.setId(poolId);
      when(dataSetMapper.toEntity(any())).thenReturn(entity);
      when(dataPoolRepository.findById(poolId)).thenReturn(Optional.of(pool));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet saved = createService().create(input);

      assertThat(saved.getDataPool()).isSameAs(pool);
      verify(requestFactsVerifier).requireUuid("/datapoolId", poolId);
    }

    @Test
    @DisplayName("creates the dataset without a pool when the body names none")
    void createWithoutDatapoolIdLeavesDataPoolNull() {
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("ds");

      DataSet entity = draftDataSet(UUID.randomUUID());
      when(dataSetMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet saved = createService().create(input);

      assertThat(saved.getDataPool()).isNull();
      verify(requestFactsVerifier).requireUuid("/datapoolId", null);
      verify(dataPoolRepository, never()).findById(any());
    }

    @Test
    @DisplayName("creates nothing when the pool differs from the one OPA authorized")
    void createRejectsUnverifiedPool() {
      UUID poolId = UUID.randomUUID();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("ds");
      input.setDatapoolId(poolId);
      doThrow(new AccessDeniedException("differs"))
          .when(requestFactsVerifier)
          .requireUuid("/datapoolId", poolId);

      assertThatThrownBy(() -> createService().create(input))
          .isInstanceOf(AccessDeniedException.class);
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("answers 404 for an unknown pool")
    void createRejectsUnknownDatapoolId() {
      UUID poolId = UUID.randomUUID();
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("ds");
      input.setDatapoolId(poolId);

      when(dataSetMapper.toEntity(any())).thenReturn(draftDataSet(UUID.randomUUID()));
      when(dataPoolRepository.findById(poolId)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> createService().create(input))
          .isInstanceOf(ResourceNotFoundException.class);
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("create generates the static name and writes it into the Model Forge manifest")
    void create_newDataSet_generatesTheStaticName() {
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("test-dataset");

      DataSet entity = draftDataSet(UUID.fromString("5b3f7428-9004-4b76-becc-1538eb3b8388"));
      when(dataSetMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet saved = createService().create(input);

      assertThat(saved.getStaticName()).isEqualTo("test_dataset_eb3b8388");
      verify(modelRegistryGateway)
          .createDataSetManifest(entity.getId(), "test-dataset", "test_dataset_eb3b8388");
    }
  }

  @Nested
  @DisplayName("data pool on update")
  class UpdateDataPoolTests {

    private final UUID id = UUID.randomUUID();
    private final DataPool pool = pool();

    private DataPool pool() {
      DataPool dataPool = new DataPool();
      dataPool.setId(UUID.randomUUID());
      return dataPool;
    }

    @Test
    void create_staticNameTakenByAnotherDataSet_generatesALongerName() {
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("test-dataset");
      DataSet entity = draftDataSet(UUID.fromString("5b3f7428-9004-4b76-becc-1538eb3b8388"));
      when(dataSetMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(dataSetRepository.existsByStaticNameAndIdNot("test_dataset_eb3b8388", entity.getId()))
          .thenReturn(true);

      DataSet saved = createService().create(input);

      assertThat(saved.getStaticName()).isEqualTo("test_dataset_becc1538_eb3b8388");
      verify(modelRegistryGateway)
          .createDataSetManifest(entity.getId(), "test-dataset", "test_dataset_becc1538_eb3b8388");
    }

    private DataSet storedInPool(DataSet ds) {
      ds.setDataPool(pool);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      return ds;
    }

    @Test
    @DisplayName("rejects another pool")
    void updateRejectsOtherPool() {
      storedInPool(draftDataSet(id));
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("updated name");
      input.setDatapoolId(UUID.randomUUID());

      assertThatThrownBy(() -> createService().update(id, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("cannot be changed on this route");
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejects null for a dataset in a pool")
    void updateRejectsNullForPooledDataset() {
      storedInPool(draftDataSet(id));
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("updated name");
      input.setDatapoolId(null);

      assertThatThrownBy(() -> createService().update(id, input))
          .isInstanceOf(InvalidInputException.class);
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("accepts the current pool and keeps it")
    void updateAcceptsCurrentPool() {
      storedInPool(draftDataSet(id));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("renamed");
      input.setDatapoolId(pool.getId());

      DataSet result = createService().update(id, input);

      assertThat(result.getDataPool()).isSameAs(pool);
    }

    @Test
    @DisplayName("rejects another pool on the ready metadata route")
    void readyMetaRejectsOtherPool() {
      storedInPool(readyDataSet(id));
      DataSetMetaInputDTO meta = new DataSetMetaInputDTO();
      meta.setName("renamed");
      meta.setDatapoolId(UUID.randomUUID());

      assertThatThrownBy(() -> createService().updateReadyMeta(id, meta))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("cannot be changed on this route");
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("keeps the pool and its in-scope pipeline data sources on a rename")
    void renameKeepsPool() {
      UUID id = UUID.randomUUID();
      DataPool pool = new DataPool();
      pool.setId(UUID.randomUUID());
      DataSet entity = draftDataSet(id);
      entity.setDataPool(pool);
      DataSource specificToPool = new DataSource();
      specificToPool.setId(UUID.randomUUID());
      specificToPool.setDatapoolScopeType(DatapoolScopeType.SPECIFIC);
      specificToPool.setScopedDataPools(new HashSet<>(Set.of(pool)));
      Pipeline pipeline = new Pipeline();
      pipeline.setDataSources(new HashSet<>(Set.of(specificToPool)));
      entity.setPipelines(new HashSet<>(Set.of(pipeline)));

      when(dataSetRepository.findById(id)).thenReturn(Optional.of(entity));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSetInputDTO input = new DataSetInputDTO();
      input.setName("renamed");

      DataSet result = createService().update(id, input);

      assertThat(result.getDataPool()).isSameAs(pool);
      verify(dataPoolRepository, never()).findById(any());
    }
  }

  @Nested
  @DisplayName("move()")
  class MoveTests {

    private final UUID id = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final DataPool poolA = pool();
    private final DataPool poolB = pool();

    private DataPool pool() {
      DataPool pool = new DataPool();
      pool.setId(UUID.randomUUID());
      return pool;
    }

    private DataSetMoveInputDTO move(DataPool to) {
      DataSetMoveInputDTO input = new DataSetMoveInputDTO();
      input.setDatapoolId(to == null ? null : to.getId());
      return input;
    }

    private DataSet storedIn(DataPool pool) {
      DataSet ds = readyDataSet(id);
      ds.setDataPool(pool);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      return ds;
    }

    private DataSource sourceOnlyFor(DataPool pool) {
      DataSource source = new DataSource();
      source.setId(UUID.randomUUID());
      source.setDatapoolScopeType(DatapoolScopeType.SPECIFIC);
      source.setScopedDataPools(new HashSet<>(Set.of(pool)));
      return source;
    }

    private void withPipelineSource(DataSet ds, DataSource source) {
      Pipeline pipeline = new Pipeline();
      pipeline.setDataSources(new HashSet<>(Set.of(source)));
      ds.getPipelines().add(pipeline);
    }

    @Test
    @DisplayName("moves A to B only if the dataset is still in A, and reloads it")
    void movesFromPoolToPool() {
      storedIn(poolA);
      when(dataPoolRepository.findById(poolB.getId())).thenReturn(Optional.of(poolB));
      when(auditorAware.getCurrentAuditor()).thenReturn(Optional.of(user));
      when(dataSetRepository.moveFromPool(
              eq(id), eq(poolA.getId()), eq(poolB), any(LocalDateTime.class), eq(user)))
          .thenReturn(1);

      createService().move(id, move(poolB));

      verify(requestFactsVerifier).requirePresentUuid("/datapoolId", poolB.getId());
      verify(dataSetRepository, times(2)).findById(id);
      verify(dataSetRepository, never()).save(any());
      // The Data pool decides which DATAPOOL assignments give dashboard rights.
      verify(dashboardAccessSyncService).dataSetAccessChanged(id);
    }

    @Test
    @DisplayName("assigns a pool-less dataset only if it still has no pool")
    void assignsPoollessDataset() {
      storedIn(null);
      when(dataPoolRepository.findById(poolB.getId())).thenReturn(Optional.of(poolB));
      when(auditorAware.getCurrentAuditor()).thenReturn(Optional.of(user));
      when(dataSetRepository.moveFromNoPool(eq(id), eq(poolB), any(LocalDateTime.class), eq(user)))
          .thenReturn(1);

      createService().move(id, move(poolB));

      verify(dataSetRepository, never()).moveFromPool(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("removes the dataset from its pool")
    void removesFromPool() {
      storedIn(poolA);
      when(auditorAware.getCurrentAuditor()).thenReturn(Optional.of(user));
      when(dataSetRepository.moveFromPool(
              eq(id), eq(poolA.getId()), isNull(), any(LocalDateTime.class), eq(user)))
          .thenReturn(1);

      createService().move(id, move(null));

      verify(dataPoolRepository, never()).findById(any());
    }

    @Test
    @DisplayName("answers 409 when a concurrent move won between read and write")
    void rejectsLostRace() {
      storedIn(poolA);
      when(dataPoolRepository.findById(poolB.getId())).thenReturn(Optional.of(poolB));
      when(auditorAware.getCurrentAuditor()).thenReturn(Optional.of(user));
      when(dataSetRepository.moveFromPool(any(), any(), any(), any(), any())).thenReturn(0);

      assertThatThrownBy(() -> createService().move(id, move(poolB)))
          .isInstanceOf(DataSetPoolChangedException.class);

      verify(dashboardAccessSyncService, never()).dataSetAccessChanged(any());
    }

    @Test
    @DisplayName("answers 409 for a saga that started between read and write")
    void rejectsSagaStartedBeforeWrite() {
      DataSet before = readyDataSet(id);
      before.setDataPool(poolA);
      DataSet after = readyDataSet(id);
      after.setDataPool(poolA);
      after.setPendingSagaType(PendingSagaType.CREATE);
      when(dataSetRepository.findById(id))
          .thenReturn(Optional.of(before))
          .thenReturn(Optional.of(after));
      when(dataPoolRepository.findById(poolB.getId())).thenReturn(Optional.of(poolB));
      when(dataSetRepository.moveFromPool(any(), any(), any(), any(), any())).thenReturn(0);

      assertThatThrownBy(() -> createService().move(id, move(poolB)))
          .isInstanceOf(SagaInFlightException.class);
    }

    @Test
    @DisplayName("answers 404 for a dataset deleted between read and write")
    void rejectsDatasetDeletedBeforeWrite() {
      DataSet before = readyDataSet(id);
      before.setDataPool(poolA);
      when(dataSetRepository.findById(id))
          .thenReturn(Optional.of(before))
          .thenReturn(Optional.empty());
      when(dataPoolRepository.findById(poolB.getId())).thenReturn(Optional.of(poolB));
      when(dataSetRepository.moveFromPool(any(), any(), any(), any(), any())).thenReturn(0);

      assertThatThrownBy(() -> createService().move(id, move(poolB)))
          .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("changes nothing when the target is the current pool")
    void sameTargetIsNoOp() {
      DataSet ds = storedIn(poolA);

      DataSet result = createService().move(id, move(poolA));

      assertThat(result).isSameAs(ds);
      verify(dataPoolRepository, never()).findById(any());
      verify(dataSetRepository, never()).moveFromPool(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("answers 404 for an unknown target pool")
    void rejectsUnknownTarget() {
      storedIn(poolA);
      when(dataPoolRepository.findById(poolB.getId())).thenReturn(Optional.empty());

      assertThatThrownBy(() -> createService().move(id, move(poolB)))
          .isInstanceOf(ResourceNotFoundException.class);
      verify(dataSetRepository, never()).moveFromPool(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("rejects a target pool a pipeline data source may not be used in")
    void rejectsOutOfScopePipelineDataSource() {
      DataSet ds = storedIn(poolA);
      DataSource onlyForA = sourceOnlyFor(poolA);
      withPipelineSource(ds, onlyForA);
      when(dataPoolRepository.findById(poolB.getId())).thenReturn(Optional.of(poolB));

      assertThatThrownBy(() -> createService().move(id, move(poolB)))
          .isInstanceOf(DataSourceScopeViolationException.class)
          .satisfies(ex ->
              assertThat(((DataSourceScopeViolationException) ex).getOffendingDataSourceIds())
                  .containsExactly(onlyForA.getId()));
      verify(dataSetRepository, never()).moveFromPool(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("rejects removing a dataset whose pipeline data source is pool-specific")
    void rejectsRemovalWithPoolSpecificDataSource() {
      DataSet ds = storedIn(poolA);
      withPipelineSource(ds, sourceOnlyFor(poolA));

      assertThatThrownBy(() -> createService().move(id, move(null)))
          .isInstanceOf(DataSourceScopeViolationException.class);
      verify(dataSetRepository, never()).moveFromPool(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("accepts a target pool for an ALL-scoped pipeline data source")
    void acceptsAllScopedPipelineDataSource() {
      DataSet ds = storedIn(poolA);
      DataSource allScoped = new DataSource();
      allScoped.setId(UUID.randomUUID());
      allScoped.setDatapoolScopeType(DatapoolScopeType.ALL);
      withPipelineSource(ds, allScoped);
      when(dataPoolRepository.findById(poolB.getId())).thenReturn(Optional.of(poolB));
      when(dataSetRepository.moveFromPool(any(), any(), any(), any(), any())).thenReturn(1);

      assertThatCode(() -> createService().move(id, move(poolB))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("answers 409 while a saga is in flight")
    void rejectsInFlightSaga() {
      DataSet ds = storedIn(poolA);
      ds.setPendingSagaType(PendingSagaType.UPDATE);

      assertThatThrownBy(() -> createService().move(id, move(poolB)))
          .isInstanceOf(SagaInFlightException.class);
      verify(dataSetRepository, never()).moveFromPool(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("touches nothing when the body differs from the facts OPA decided on")
    void rejectsUnverifiedBody() {
      doThrow(new AccessDeniedException("differs"))
          .when(requestFactsVerifier)
          .requirePresentUuid("/datapoolId", poolB.getId());

      assertThatThrownBy(() -> createService().move(id, move(poolB)))
          .isInstanceOf(AccessDeniedException.class);
      verify(dataSetRepository, never()).findById(any());
    }

    @Test
    @DisplayName("answers 404 for an unknown dataset")
    void rejectsUnknownDataset() {
      when(dataSetRepository.findById(id)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> createService().move(id, move(poolB)))
          .isInstanceOf(ResourceNotFoundException.class);
    }
  }

  @Nested
  @DisplayName("deleteById() — teardown routing")
  class DeleteByIdTests {

    @Test
    @DisplayName("routes a released dataset through the teardown saga")
    void routesReleasedDatasetThroughSaga() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setProvisioned(true);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().deleteById(id);

      // No FROST project on this dataset: the teardown must still run for its other infrastructure.
      assertThat(ds.getProjectId()).isNull();
      assertThat(ds.getPendingSagaType()).isEqualTo(PendingSagaType.DELETE);
      verify(sagaPublisher).publishDeleteRequested(ds);
      verify(dataSetRepository, never()).delete(any(DataSet.class));
    }

    @Test
    @DisplayName("throws SagaInFlightException when a saga is in-flight")
    void throwsWhenSagaInFlight() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setProvisioned(true);
      ds.setPendingSagaType(PendingSagaType.UPDATE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().deleteById(id))
          .isInstanceOfSatisfying(
              SagaInFlightException.class,
              exception -> {
                assertThat(exception.getDataSetId()).isEqualTo(id);
                assertThat(exception.getPendingSagaType()).isEqualTo(PendingSagaType.UPDATE);
              })
          .hasMessageContaining("saga is in-flight")
          .hasMessageContaining(PendingSagaType.UPDATE.name());
      verify(sagaPublisher, never()).publishDeleteRequested(any());
    }

    @Test
    @DisplayName(
        "removes a never-released dataset directly, even when it configures a PostGIS sink")
    void removesNeverReleasedPostgisDatasetDirectly() {
      // A sink row exists from the moment it is configured, long before anything is provisioned.
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setProvisioned(false);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(List.of());

      createService().deleteById(id);

      verify(dataSetRepository).delete(ds);
      verify(sagaPublisher, never()).publishDeleteRequested(any());
    }

    @Test
    void deleteById_withDashboard_deletesDashboardBeforeDataset() {
      UUID id = UUID.randomUUID();
      DataSet dataset = readyDataSet(id);
      dataset.setProvisioned(false);
      Dashboard dashboard = new Dashboard();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(dataset));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(List.of());
      when(dashboardRepository.findByDataSetId(id)).thenReturn(List.of(dashboard));

      createService().deleteById(id);

      InOrder order = inOrder(dashboardRepository, dataSetRepository);
      order.verify(dashboardRepository).deleteAll(List.of(dashboard));
      order.verify(dashboardRepository).flush();
      order.verify(dataSetRepository).delete(dataset);
    }

    @Test
    void deleteById_withDashboard_removesTheDashboardModelAfterTheManifest() {
      UUID id = UUID.randomUUID();
      DataSet dataset = readyDataSet(id);
      dataset.setProvisioned(false);
      dataset.setManifestLogicalUrn("urn:core:platform:civitas:dataset:common:test");
      Dashboard dashboard = new Dashboard();
      dashboard.setModelUrn("urn:core:platform:civitas:dashboard:common:test");
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(dataset));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(List.of());
      when(dashboardRepository.findByDataSetId(id)).thenReturn(List.of(dashboard));

      createService().deleteById(id);

      InOrder order = inOrder(modelRegistryGateway);
      order
          .verify(modelRegistryGateway)
          .deleteArtifact("urn:core:platform:civitas:dataset:common:test", true);
      order
          .verify(modelRegistryGateway)
          .deleteArtifact("urn:core:platform:civitas:dashboard:common:test", false);
    }

    private static final String PIPELINE_URN =
        "urn:core:platform:civitas:pipeline:common:693e0c61-f16a-805a-b831-68467243ee12";
    private static final String SINK_URN =
        "urn:core:platform:civitas:datasink:common:00000000-0000-4000-8000-000000000011";

    /** A dataset carrying one pipeline that wires one mapping and one sink. */
    private DataSet datasetWithOwnedArtifacts(UUID id, String manifestUrn) {
      DataSet ds = readyDataSet(id);
      ds.setManifestLogicalUrn(manifestUrn);
      Pipeline pipeline = new Pipeline();
      pipeline.setId(UUID.randomUUID());
      pipeline.setModelLogicalUrn(PIPELINE_URN);
      ds.setPipelines(new java.util.HashSet<>(Set.of(pipeline)));
      return ds;
    }

    private DataSink ownedSink() {
      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setConfigurationLogicalUrn(SINK_URN);
      return sink;
    }

    private void stubOwnedArtifacts(UUID id, DataSet ds) {
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(List.of(ownedSink()));
    }

    @Test
    @DisplayName("removing a dataset directly deletes the artifacts it owned")
    void directRemovalDeletesRegistryArtifacts() {
      UUID id = UUID.randomUUID();
      DataSet ds =
          datasetWithOwnedArtifacts(
              id, "urn:core:platform:civitas:dataset:common:4a91a939-edf2-82e0-be60-14a28715e829");
      ds.setProvisioned(false);
      stubOwnedArtifacts(id, ds);

      createService().deleteById(id);

      // The manifest's membership edges carry the pipelines, and each pipeline the mappings no
      // other pipeline uses, so one cascading removal covers them all.
      verify(modelRegistryGateway).deleteArtifact(ds.getManifestLogicalUrn(), true);
      verify(modelRegistryGateway).deleteArtifact(SINK_URN, false);
    }

    @Test
    @DisplayName("the manifest goes before the sink configurations its pipelines wrote through")
    void deletesArtifactsInReferenceOrder() {
      UUID id = UUID.randomUUID();
      DataSet ds =
          datasetWithOwnedArtifacts(
              id, "urn:core:platform:civitas:dataset:common:97c2bd7f-5507-8cc1-a8e1-9444d7c1e694");
      ds.setProvisioned(false);
      stubOwnedArtifacts(id, ds);

      createService().deleteById(id);

      // Order is the whole point: a referenced artifact cannot be deleted, and the pipelines the
      // manifest cascade takes hold the edges onto the sink configurations.
      InOrder order = inOrder(modelRegistryGateway);
      order.verify(modelRegistryGateway).deleteArtifact(ds.getManifestLogicalUrn(), true);
      order.verify(modelRegistryGateway).deleteArtifact(SINK_URN, false);
    }

    @Test
    @DisplayName("a refused removal fails the whole delete rather than stranding the artifact")
    void refusedRemovalFailsTheWholeDelete() {
      UUID id = UUID.randomUUID();
      DataSet ds =
          datasetWithOwnedArtifacts(
              id, "urn:core:platform:civitas:dataset:common:8954c085-5ac1-83bf-8a50-2249baafd63e");
      ds.setProvisioned(false);
      stubOwnedArtifacts(id, ds);
      doThrow(new IllegalStateException("still referenced"))
          .when(modelRegistryGateway)
          .deleteArtifact(ds.getManifestLogicalUrn(), true);

      // Swallowing this would commit the row deletions and leave the artifact behind with nothing
      // left to reach it; the transaction rolls back instead.
      assertThatThrownBy(() -> createService().deleteById(id))
          .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("a refusal after the teardown saga does not restore the dataset")
    void refusalAfterTeardownDoesNotRestoreTheDataSet() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setProvisioned(true);
      ds.setPendingSagaType(PendingSagaType.DELETE);
      ds.setManifestLogicalUrn(
          "urn:core:platform:civitas:dataset:common:f6270e94-174b-8a30-b5bb-d9a07194d9ef");

      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setConfigurationLogicalUrn(
          "urn:core:platform:civitas:datasink:common:00000000-0000-4000-8000-000000000012");

      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(List.of(sink));
      doThrow(new IllegalStateException("still referenced"))
          .when(modelRegistryGateway)
          .deleteArtifact(sink.getConfigurationLogicalUrn(), false);

      // The infrastructure this dataset described is already gone. Letting the refusal out would
      // roll the row back with its pending saga type set, and every later delete refuses that.
      assertThatCode(() ->
              createService()
                  .handleSagaCompleted(
                      id,
                      new SagaResultPayload(
                          id.toString(), null, null, null, null, null, null, null, null, null)))
          .doesNotThrowAnyException();
      verify(dataSetRepository).delete(ds);
    }

    @Test
    @DisplayName("completing the teardown saga deletes the manifest and the sinks' configurations")
    void sagaCompletionDeletesRegistryArtifacts() {
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.setProvisioned(true);
      ds.setPendingSagaType(PendingSagaType.DELETE);
      ds.setManifestLogicalUrn(
          "urn:core:platform:civitas:dataset:common:f6270e94-174b-8a30-b5bb-d9a07194d9ef");

      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setConfigurationLogicalUrn(
          "urn:core:platform:civitas:datasink:common:00000000-0000-4000-8000-000000000012");

      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(List.of(sink));

      createService()
          .handleSagaCompleted(
              id,
              new SagaResultPayload(
                  id.toString(), null, null, null, null, null, null, null, null, null));

      verify(modelRegistryGateway).deleteArtifact(ds.getManifestLogicalUrn(), true);
      verify(modelRegistryGateway).deleteArtifact(sink.getConfigurationLogicalUrn(), false);
    }
  }

  @Nested
  @DisplayName("NGSI_LD named API and the NGSI-LD feature switch")
  class NgsiLdFeatureTests {

    @BeforeEach
    void mapIncomingApis() {
      lenient()
          .when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> {
            NamedApiInputDTO dto = inv.getArgument(0);
            return NamedApi.builder()
                .name(dto.getName())
                .slug(dto.getSlug())
                .standard(dto.getStandard())
                .build();
          });
    }

    private DataSetInputDTO inputWithNgsiLdApi() {
      NamedApiInputDTO dto = new NamedApiInputDTO();
      dto.setName("Weather");
      dto.setSlug("ngsi-ld");
      dto.setStandard(ApiStandard.NGSI_LD);
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(dto));
      return input;
    }

    private DataSet persisted(NamedApi... apis) {
      DataSet entity = new DataSet();
      entity.setId(UUID.randomUUID());
      entity.setNamedApis(new HashSet<>(Set.of(apis)));
      return entity;
    }

    @Test
    @DisplayName("adds an NGSI_LD named API when NGSI-LD is on")
    void addsNgsiLdApiWhenEnabled() {
      ngsiLdEnabled = true;
      DataSet entity = dataSetWithActiveSinks(DataSinkType.NGSI_LD);

      createService().postConvertToEntity(entity, inputWithNgsiLdApi());

      assertThat(entity.getNamedApis())
          .extracting(NamedApi::getStandard)
          .containsExactly(ApiStandard.NGSI_LD);
    }

    @Test
    @DisplayName("rejects a new NGSI_LD named API when NGSI-LD is off")
    void rejectsNewNgsiLdApiWhenDisabled() {
      ngsiLdEnabled = false;
      DataSet entity = persisted();

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, inputWithNgsiLdApi()))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      assertThat(entity.getNamedApis()).isEmpty();
    }

    @Test
    @DisplayName("rejects turning an existing API into an NGSI_LD API when NGSI-LD is off")
    void rejectsChangedStandardWhenDisabled() {
      ngsiLdEnabled = false;
      DataSet entity =
          persisted(
              NamedApi.builder().name("Weather").slug("ngsi-ld").standard(ApiStandard.STA).build());

      assertThatThrownBy(() -> createService().postConvertToEntity(entity, inputWithNgsiLdApi()))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
    }

    @Test
    @DisplayName("keeps an existing NGSI_LD named API when NGSI-LD is off")
    void keepsExistingNgsiLdApiWhenDisabled() {
      ngsiLdEnabled = false;
      DataSet entity =
          persisted(
              NamedApi.builder()
                  .name("Weather")
                  .slug("ngsi-ld")
                  .standard(ApiStandard.NGSI_LD)
                  .build());

      createService().postConvertToEntity(entity, inputWithNgsiLdApi());

      assertThat(entity.getNamedApis())
          .extracting(NamedApi::getStandard)
          .containsExactly(ApiStandard.NGSI_LD);
    }

    private DataSet draftWithNgsiLdApi(UUID id) {
      DataSet ds = draftDataSet(id);
      ds.setNamedApis(
          new HashSet<>(
              Set.of(
                  NamedApi.builder()
                      .name("Weather")
                      .slug("ngsi-ld")
                      .standard(ApiStandard.NGSI_LD)
                      .build())));
      return ds;
    }

    @Test
    @DisplayName("rejects staging a dataset with an NGSI_LD named API when NGSI-LD is off")
    void rejectsStageWithNgsiLdApiWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findByIdWithPipelineDataSources(id))
          .thenReturn(Optional.of(draftWithNgsiLdApi(id)));

      assertThatThrownBy(() -> createService().stage(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejects staging a dataset with an NGSI_LD sink when NGSI-LD is off")
    void rejectsStageWithNgsiLdSinkWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findByIdWithPipelineDataSources(id))
          .thenReturn(Optional.of(draftDataSet(id)));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.NGSI_LD));

      assertThatThrownBy(() -> createService().stage(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      verify(dataSetRepository, never()).save(any());
    }

    @Test
    @DisplayName("stages a dataset with an NGSI_LD API when NGSI-LD is on")
    void stagesNgsiLdDatasetWhenEnabled() {
      ngsiLdEnabled = true;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findByIdWithPipelineDataSources(id))
          .thenReturn(Optional.of(draftWithNgsiLdApi(id)));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      assertThat(createService().stage(id).getDataSetStatus()).isEqualTo(DataSetStatus.READY);
    }

    @Test
    @DisplayName("rejects releasing a dataset with an NGSI_LD named API when NGSI-LD is off")
    void rejectsReleaseWithNgsiLdApiWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      DataSet ds = readyDataSet(id);
      ds.getNamedApis().forEach(api -> api.setStandard(ApiStandard.NGSI_LD));
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("rejects releasing a dataset with an NGSI_LD sink when NGSI-LD is off")
    void rejectsReleaseWithNgsiLdSinkWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findByIdWithPipelineDataSources(id))
          .thenReturn(Optional.of(readyDataSet(id)));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.NGSI_LD));

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("rejects releasing a dataset with a removed NGSI_LD sink when NGSI-LD is off")
    void rejectsReleaseWithRemovedNgsiLdSinkWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      DataSink removed = new DataSink();
      removed.setDataSinkType(DataSinkType.NGSI_LD);
      removed.setProvisioned(true);
      removed.markPendingUnprovision();
      when(dataSetRepository.findByIdWithPipelineDataSources(id))
          .thenReturn(Optional.of(readyDataSet(id)));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.FROST));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.PENDING_UNPROVISION))
          .thenReturn(List.of(removed));

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled")
          .hasMessageContaining("removed NGSI_LD data sink");
      verify(sagaPublisher, never()).publishCreateRequested(any());
    }

    @Test
    @DisplayName("releases a dataset without NGSI-LD when NGSI-LD is off")
    void releasesDatasetWithoutNgsiLdWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findByIdWithPipelineDataSources(id))
          .thenReturn(Optional.of(readyDataSet(id)));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.FROST));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().release(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.AVAILABLE);
      verify(sagaPublisher).publishCreateRequested(result);
    }

    /** A released dataset with an NGSI_LD named API, as it was before the switch-off. */
    private DataSet availableNgsiLdDataSet(UUID id) {
      DataSet ds = availableDataSet(id);
      ds.getNamedApis().forEach(api -> api.setStandard(ApiStandard.NGSI_LD));
      return ds;
    }

    @Test
    @DisplayName("unreleases a dataset with an NGSI_LD named API when NGSI-LD is off (AC-45)")
    void unreleasesNgsiLdDatasetWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(availableNgsiLdDataSet(id)));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSet result = createService().unrelease(id);

      assertThat(result.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.UNRELEASE);
      verify(sagaPublisher).publishUnreleaseRequested(result);
    }

    @Test
    @DisplayName("deletes an unreleased dataset with an NGSI_LD named API when NGSI-LD is off")
    void deletesNgsiLdDatasetWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      DataSet ds = availableNgsiLdDataSet(id);
      ds.setDataSetStatus(DataSetStatus.READY);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      createService().deleteById(id);

      assertThat(ds.getPendingSagaType()).isEqualTo(PendingSagaType.DELETE);
      verify(sagaPublisher).publishDeleteRequested(ds);
    }

    @Test
    @DisplayName("removes the dataset when its delete saga completes with NGSI-LD off (AC-45)")
    void removesNgsiLdDatasetOnDeleteCompletedWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      DataSet ds = availableNgsiLdDataSet(id);
      ds.setDataSetStatus(DataSetStatus.READY);
      ds.setPendingSagaType(PendingSagaType.DELETE);
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(ds));
      when(dataSinkRepository.findByDataSetId(id)).thenReturn(List.of());

      createService().handleSagaCompleted(id, null);

      verify(dataSetRepository).delete(ds);
    }

    @Test
    @DisplayName("rejects a metadata update of a released NGSI-LD dataset when NGSI-LD is off")
    void rejectsReleasedMetaUpdateWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(availableNgsiLdDataSet(id)));
      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      assertThatThrownBy(() -> createService().updateReleasedMeta(id, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      verify(dataSetRepository, never()).save(any());
      verify(sagaPublisher, never()).publishUpdateRequested(any(), any());
    }

    @Test
    @DisplayName("rejects a metadata update of a released dataset with an NGSI_LD sink when off")
    void rejectsReleasedMetaUpdateWithNgsiLdSinkWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(availableDataSet(id)));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks(DataSinkType.NGSI_LD));
      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      assertThatThrownBy(() -> createService().updateReleasedMeta(id, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      verify(sagaPublisher, never()).publishUpdateRequested(any(), any());
    }

    @Test
    @DisplayName("updates the metadata of a released NGSI-LD dataset when NGSI-LD is on")
    void updatesReleasedMetaWhenEnabled() {
      ngsiLdEnabled = true;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(availableNgsiLdDataSet(id)));
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      DataSet result = createService().updateReleasedMeta(id, input);

      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.UPDATE);
      verify(sagaPublisher).publishUpdateRequested(eq(result), any());
    }

    @Test
    @DisplayName("updates the metadata of a released dataset without NGSI-LD when NGSI-LD is off")
    void updatesReleasedMetaWithoutNgsiLdWhenDisabled() {
      ngsiLdEnabled = false;
      UUID id = UUID.randomUUID();
      when(dataSetRepository.findById(id)).thenReturn(Optional.of(availableDataSet(id)));
      when(dataSinkRepository.findByDataSetIdAndState(id, DataSinkState.ACTIVE))
          .thenReturn(activeSinks());
      when(dataSetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      DataSetMetaInputDTO input = new DataSetMetaInputDTO();
      input.setName("updated name");

      DataSet result = createService().updateReleasedMeta(id, input);

      assertThat(result.getPendingSagaType()).isEqualTo(PendingSagaType.UPDATE);
      verify(sagaPublisher).publishUpdateRequested(eq(result), any());
    }
  }

  @Nested
  @DisplayName("orphaned-layer cleanup on namedApis reconciliation")
  class OwsLayerCleanupTests {

    @BeforeEach
    void mapIncomingApis() {
      lenient()
          .when(dataSinkRepository.findByDataSetIdAndState(any(), any()))
          .thenReturn(activeSinks(DataSinkType.POSTGIS, DataSinkType.FROST));
      // Every case here adds at least one slug the entity does not carry yet, which routes through
      // the mapper.
      lenient()
          .when(dataSetMapper.toNamedApiEntity(any()))
          .thenAnswer(inv -> {
            NamedApiInputDTO dto = inv.getArgument(0);
            return NamedApi.builder()
                .name(dto.getName())
                .slug(dto.getSlug())
                .standard(dto.getStandard())
                .build();
          });
    }

    private DataSetInputDTO inputWithApis(NamedApiInputDTO... apis) {
      DataSetInputDTO input = new DataSetInputDTO();
      input.setNamedApis(List.of(apis));
      return input;
    }

    private NamedApiInputDTO api(String slug, ApiStandard standard) {
      NamedApiInputDTO dto = new NamedApiInputDTO();
      dto.setName(slug);
      dto.setSlug(slug);
      dto.setStandard(standard);
      return dto;
    }

    /** A persisted dataset already exposing one OWS named API, as the update path sees it. */
    private DataSet persistedWithOwsApi(UUID id) {
      DataSet entity = new DataSet();
      entity.setId(id);
      entity.setNamedApis(
          new HashSet<>(
              Set.of(
                  NamedApi.builder().name("Maps").slug("maps").standard(ApiStandard.OWS).build())));
      return entity;
    }

    @Test
    @DisplayName("deletes the layers when the reconciled state has no OWS named API left")
    void deletesLayersWhenNoOwsApiRemains() {
      UUID id = UUID.randomUUID();
      DataSet entity = persistedWithOwsApi(id);

      createService().postConvertToEntity(entity, inputWithApis(api("sensors", ApiStandard.STA)));

      verify(layerRepository).deleteByDataSetId(id);
    }

    @Test
    @DisplayName("deletes the layers of a dataset that never had an OWS named API")
    void deletesLayersWhenNoOwsApiEverExisted() {
      // Keying on a disappeared OWS entry instead would leave these layers unserved indefinitely.
      UUID id = UUID.randomUUID();
      DataSet entity = new DataSet();
      entity.setId(id);
      entity.setNamedApis(new HashSet<>());

      createService().postConvertToEntity(entity, inputWithApis(api("sensors", ApiStandard.STA)));

      verify(layerRepository).deleteByDataSetId(id);
    }

    @Test
    @DisplayName("keeps the layers while an OWS named API remains")
    void keepsLayersWhileOwsApiRemains() {
      UUID id = UUID.randomUUID();
      DataSet entity = persistedWithOwsApi(id);

      createService()
          .postConvertToEntity(
              entity, inputWithApis(api("maps", ApiStandard.OWS), api("sensors", ApiStandard.STA)));

      verify(layerRepository, never()).deleteByDataSetId(any());
    }

    @Test
    @DisplayName("keeps the layers when the OWS named API is replaced by a differently-slugged one")
    void keepsLayersWhenOwsApiIsReslugged() {
      // The remove+add of the row must not read as "no OWS API left" — the cleanup keys on the
      // reconciled state, not on the removed entry.
      UUID id = UUID.randomUUID();
      DataSet entity = persistedWithOwsApi(id);

      Layer layer = new Layer();
      layer.setNamedApi(entity.getNamedApis().iterator().next());
      when(layerRepository.findByDataSetId(id)).thenReturn(List.of(layer));

      createService().postConvertToEntity(entity, inputWithApis(api("maps-v2", ApiStandard.OWS)));

      verify(layerRepository, never()).deleteByDataSetId(any());
      assertThat(layer.getNamedApi().getSlug()).isEqualTo("maps-v2");
    }

    @Test
    @DisplayName("does not touch layers on create, where the dataset has no id yet")
    void skipsCleanupOnCreate() {
      // A create cannot have orphaned anything, and deleteByDataSetId(null) would be meaningless.
      createService()
          .postConvertToEntity(new DataSet(), inputWithApis(api("sensors", ApiStandard.CUSTOM)));

      verify(layerRepository, never()).deleteByDataSetId(any());
    }
  }

  @Nested
  @DisplayName("participating artifact validation")
  class ParticipatingArtifactValidation {

    /**
     * A READY dataset publishing no named API, so the map/API-surface check passes and the
     * participating-artifact validation is the only thing that can reject the release.
     */
    private DataSet releasable(UUID id) {
      DataSet ds = new DataSet();
      ds.setId(id);
      ds.setDataSetStatus(DataSetStatus.READY);
      ds.setPipelines(new HashSet<>());
      ds.setNamedApis(new HashSet<>());
      return ds;
    }

    @Test
    @DisplayName("a blocked release provisions nothing, rather than compensating afterwards")
    void blockedReleasePublishesNoSaga() {
      UUID id = UUID.randomUUID();
      DataSet ds = releasable(id);
      when(dataSetRepository.findByIdWithPipelineDataSources(id)).thenReturn(Optional.of(ds));
      doThrow(new PipelineClosureValidationException(List.of(UUID.randomUUID()), List.of()))
          .when(pipelineClosureValidator)
          .validate(any(), any());

      assertThatThrownBy(() -> createService().release(id))
          .isInstanceOf(PipelineClosureValidationException.class);

      verify(sagaPublisher, never()).publishCreateRequested(any());
      assertThat(ds.getDataSetStatus()).isEqualTo(DataSetStatus.READY);
      assertThat(ds.getPendingSagaType()).isNull();
      verify(dataSetRepository, never()).save(any());
    }
  }
}
