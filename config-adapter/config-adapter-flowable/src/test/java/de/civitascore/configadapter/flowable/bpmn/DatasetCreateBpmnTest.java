/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.flowable.bpmn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.SagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.flowable.FlowableTestSupport;
import de.civitascore.configadapter.flowable.common.SagaHandlerRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.runtime.ProcessInstance;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DatasetCreateBpmnTest {

  private static final String RECORDED_PROJECT_ID = "proj-recorded";

  private ProcessEngine processEngine;
  private RuntimeService runtimeService;
  private HistoryService historyService;

  private SagaCommandHandler frostHandler;
  private SagaCommandHandler apisixHandler;
  private SagaCommandHandler pipelineHandler;
  private SagaCommandHandler geoserverHandler;
  private SagaCommandHandler postgisHandler;
  private SagaCommandHandler supersetHandler;

  @BeforeEach
  void setUp() {
    frostHandler = FlowableTestSupport.mockHandler("frost");
    apisixHandler = FlowableTestSupport.mockHandler("apisix");
    pipelineHandler = FlowableTestSupport.mockHandler("nifi");
    geoserverHandler = FlowableTestSupport.mockHandler("geoserver");
    postgisHandler = FlowableTestSupport.mockHandler("postgis");
    supersetHandler = FlowableTestSupport.mockHandler("superset");
    when(supersetHandler.handle(any()))
        .thenAnswer(invocation -> {
          SagaCommandMessage command = invocation.getArgument(0);
          return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
        });
    stubGeoserverSuccess();
    stubPostgisSuccess();

    SagaHandlerRegistry registry = new SagaHandlerRegistry();
    registry.register(frostHandler);
    registry.register(apisixHandler);
    registry.register(pipelineHandler);
    registry.register(geoserverHandler);
    registry.register(postgisHandler);
    registry.register(supersetHandler);

    processEngine = FlowableTestSupport.createTestEngine(Map.of("sagaHandlerRegistry", registry));
    runtimeService = processEngine.getRuntimeService();
    historyService = processEngine.getHistoryService();

    RepositoryService repositoryService = processEngine.getRepositoryService();
    repositoryService
        .createDeployment()
        .addClasspathResource("processes/dataset-create.bpmn")
        .deploy();
  }

  @AfterEach
  void tearDown() {
    if (processEngine != null) {
      processEngine.close();
    }
  }

  @Test
  void shouldCompleteHappyPathWithPipelines() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineSuccess();

    ProcessInstance instance = startProcess(true);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    var inOrder = inOrder(frostHandler, apisixHandler, pipelineHandler);
    inOrder.verify(frostHandler).handle(any());
    inOrder.verify(apisixHandler).handle(any());
    inOrder.verify(pipelineHandler).handle(any());
  }

  @Test
  void shouldSkipPipelineWhenNoPipelines() {
    stubFrostSuccess();
    stubApisixSuccess();

    ProcessInstance instance = startProcess(false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    var inOrder = inOrder(frostHandler, apisixHandler);
    inOrder.verify(frostHandler).handle(any());
    inOrder.verify(apisixHandler).handle(any());
    verify(pipelineHandler, never()).handle(any());
  }

  @Test
  void shouldSkipFrostProjectWhenDatasetHasNoFrostSink() {
    stubApisixSuccess();

    ProcessInstance instance = startProcessWithGeo(false, false, false, false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    // A dataset with no FROST sink gets no FROST project — and the route step must still run
    // without the upstream URL that project would have supplied.
    verify(frostHandler, never()).handle(any());
    verify(apisixHandler).handle(any());
  }

  @Test
  void shouldSkipFrostCompensationWhenDatasetHasNoFrostSink() {
    stubApisixFailure("APISIX connection refused");

    ProcessInstance instance = startProcessWithGeo(false, false, false, false);
    executeAllJobs();

    assertProcessFinished(instance.getId());

    // The route failure routes through the compensation gateway straight to publish-failure: there
    // is no project to delete, so FROST is never called in either direction. The saga must still
    // report the failure — skipping compensation is not the same as succeeding.
    verify(frostHandler, never()).handle(any());
    assertEquals(
        List.of("publish-failure"),
        FlowableTestSupport.getPublishedResultTaskIds(historyService, instance.getId()));
  }

  @Test
  void shouldSkipFrostCompensationOnPipelineFailureWithoutFrostSink() {
    stubApisixSuccess();
    stubPipelineFailure("Pipeline deployment failed");
    stubPipelineCompensationSuccess();
    stubApisixCompensationSuccess();

    ProcessInstance instance = startProcessWithGeo(true, false, false, false);
    executeAllJobs();

    assertProcessFinished(instance.getId());

    // The route is still rolled back; only the FROST leg is skipped.
    ArgumentCaptor<SagaCommandMessage> apisixCaptor =
        ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(apisixHandler, times(2)).handle(apisixCaptor.capture());
    assertEquals(
        "DELETE_ROUTE",
        apisixCaptor.getAllValues().stream()
            .filter(c -> "COMPENSATE_STEP".equals(c.type()))
            .findFirst()
            .orElseThrow()
            .operation());

    verify(frostHandler, never()).handle(any());
  }

  @Test
  void shouldCompensateFrostWhenApisixFails() {
    stubFrostSuccess();
    stubApisixFailure("APISIX connection refused");
    stubFrostCompensationSuccess();

    ProcessInstance instance = startProcess(false);
    executeAllJobs();

    assertProcessFinished(instance.getId());

    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(frostHandler, times(2)).handle(captor.capture());

    List<SagaCommandMessage> frostCalls = captor.getAllValues();
    assertEquals("EXECUTE_STEP", frostCalls.get(0).type());
    assertEquals("COMPENSATE_STEP", frostCalls.get(1).type());
    assertEquals("DELETE_PROJECT", frostCalls.get(1).operation());
  }

  @Test
  void shouldCompensateInReverseOrderWhenPipelineFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineFailure("Pipeline deployment failed");
    stubPipelineCompensationSuccess();
    stubApisixCompensationSuccess();
    stubFrostCompensationSuccess();

    ProcessInstance instance = startProcess(true);
    executeAllJobs();

    assertProcessFinished(instance.getId());

    ArgumentCaptor<SagaCommandMessage> apisixCaptor =
        ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(apisixHandler, times(2)).handle(apisixCaptor.capture());

    List<SagaCommandMessage> apisixCalls = apisixCaptor.getAllValues();
    SagaCommandMessage apisixCompensation =
        apisixCalls.stream()
            .filter(c -> "COMPENSATE_STEP".equals(c.type()))
            .findFirst()
            .orElseThrow();
    assertEquals("DELETE_ROUTE", apisixCompensation.operation());

    ArgumentCaptor<SagaCommandMessage> frostCaptor =
        ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(frostHandler, times(2)).handle(frostCaptor.capture());

    List<SagaCommandMessage> frostCalls = frostCaptor.getAllValues();
    SagaCommandMessage frostCompensation =
        frostCalls.stream()
            .filter(c -> "COMPENSATE_STEP".equals(c.type()))
            .findFirst()
            .orElseThrow();
    assertEquals("DELETE_PROJECT", frostCompensation.operation());

    // hasGeoSink=false → the pipeline-failure compensation must skip GeoServer entirely.
    verify(geoserverHandler, never()).handle(any());
  }

  @Test
  void shouldPassBaseUrlFromFrostToApisixAsUpstreamUrl() {
    stubFrostSuccess();
    stubApisixSuccess();

    ProcessInstance instance = startProcess(false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(apisixHandler).handle(captor.capture());

    assertEquals(
        "http://frost/v1.1/Projects(1)",
        captor.getValue().payload().get("upstreamUrl"),
        "FROST baseUrl should be mapped to upstreamUrl for APISIX");
  }

  @Test
  void shouldPassFrostBaseUrlToPipelineStep() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineSuccess();

    ProcessInstance instance = startProcess(true);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(pipelineHandler).handle(captor.capture());

    // The NiFi pipeline adapter declares no field aliases, so the FROST baseUrl reaches the
    // pipeline step under its original key (no baseUrl->targetUrl rename).
    assertEquals(
        "http://frost/v1.1/Projects(1)",
        captor.getValue().payload().get("baseUrl"),
        "FROST baseUrl should reach the pipeline step unrenamed");
  }

  @Test
  void shouldRunGeoServerStepsWhenHasGeoSink() {
    stubFrostSuccess();
    stubApisixSuccess();

    ProcessInstance instance = startProcessWithGeo(false, true, true, true, true);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    // Assert execution order via the handlers' actual invocation order (deterministic). Sorting
    // HistoricActivityInstances by start time is flaky: sequential synchronous tasks can share a
    // millisecond timestamp, so workspace/datastore can appear swapped.
    // PostGIS sink is provisioned first (so the table exists), then the GeoServer steps run.
    var inOrder = inOrder(frostHandler, apisixHandler, postgisHandler, geoserverHandler);
    inOrder.verify(frostHandler).handle(any());
    inOrder.verify(apisixHandler).handle(any());
    inOrder.verify(postgisHandler).handle(any());
    inOrder.verify(geoserverHandler, times(4)).handle(any());
    verify(supersetHandler).handle(any());

    ArgumentCaptor<SagaCommandMessage> sink = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(postgisHandler).handle(sink.capture());
    assertEquals("PROVISION_SINK", sink.getValue().operation());

    ArgumentCaptor<SagaCommandMessage> geo = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(geoserverHandler, times(4)).handle(geo.capture());
    assertEquals(
        List.of("CREATE_WORKSPACE", "CREATE_DATASTORE", "PROVISION_LAYERS", "PRUNE_FEATURE_TYPES"),
        geo.getAllValues().stream().map(SagaCommandMessage::operation).toList());
    ArgumentCaptor<SagaCommandMessage> superset = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(supersetHandler).handle(superset.capture());
    assertEquals("REGISTER_DATASET", superset.getValue().operation());
  }

  @Test
  void shouldKeepPipelineWhenSupersetRegistrationFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineSuccess();
    doReturn(
            SagaCommandResult.retryableFailure(
                "saga-test-123", "register-superset", "Superset unavailable"))
        .when(supersetHandler)
        .handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type())));
    doReturn(SagaCommandResult.compensationSuccess("saga-test-123", "register-superset"))
        .when(supersetHandler)
        .handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type())));

    ProcessInstance instance = startProcessWithGeo(true, true, true, true, true);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    verify(supersetHandler, times(4))
        .handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type())));
    verify(pipelineHandler)
        .handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type())));
    verify(pipelineHandler, never())
        .handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type())));
  }

  @Test
  void shouldPruneFeatureTypesAfterTheLastFailableStep() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineSuccess();

    ProcessInstance instance = startProcessWithGeo(true, true, true);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    var inOrder = inOrder(pipelineHandler, geoserverHandler);
    inOrder.verify(pipelineHandler).handle(any());
    inOrder
        .verify(geoserverHandler)
        .handle(argThat(cmd -> cmd != null && "PRUNE_FEATURE_TYPES".equals(cmd.operation())));
  }

  @Test
  void shouldFailAndDeleteTheWorkspaceWhenTheFeatureTypePruneFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubApisixCompensationSuccess();
    stubFrostCompensationSuccess();
    stubPruneFailure();

    ProcessInstance instance = startProcessWithGeo(false, true, true);
    executeAllJobs();

    assertProcessFinished(instance.getId());
    assertEquals(
        List.of("publish-failure"),
        FlowableTestSupport.getPublishedResultTaskIds(historyService, instance.getId()));
    verify(geoserverHandler)
        .handle(
            argThat(cmd ->
                cmd != null
                    && "COMPENSATE_STEP".equals(cmd.type())
                    && "DELETE_WORKSPACE".equals(cmd.operation())));
    verify(pipelineHandler, never()).handle(any());
  }

  @Test
  void shouldCompensatePipelinesFirstWhenTheFeatureTypePruneFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubApisixCompensationSuccess();
    stubFrostCompensationSuccess();
    stubPipelineSuccess();
    stubPipelineCompensationSuccess();
    stubPruneFailure();

    ProcessInstance instance = startProcessWithGeo(true, true, true);
    executeAllJobs();

    assertProcessFinished(instance.getId());
    var inOrder = inOrder(pipelineHandler, geoserverHandler);
    inOrder
        .verify(pipelineHandler)
        .handle(argThat(cmd -> cmd != null && "DELETE_PIPELINES".equals(cmd.operation())));
    inOrder
        .verify(geoserverHandler)
        .handle(argThat(cmd -> cmd != null && "DELETE_WORKSPACE".equals(cmd.operation())));
  }

  @Test
  void shouldNotCallGeoServerWhenDatasetHasNoGeoSink() {
    stubFrostSuccess();
    stubApisixSuccess();

    ProcessInstance instance = startProcess(false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    verify(geoserverHandler, never()).handle(any());
  }

  @Test
  void shouldPruneEveryFeatureTypeWhenReleasedWithoutLayers() {
    stubFrostSuccess();
    stubApisixSuccess();

    ProcessInstance instance = startProcessWithGeo(false, true, false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    var inOrder = inOrder(frostHandler, apisixHandler, postgisHandler, geoserverHandler);
    inOrder.verify(frostHandler).handle(any());
    inOrder.verify(apisixHandler).handle(any());
    inOrder.verify(postgisHandler).handle(any());

    // Guards against layers deleted before a re-release staying served.
    ArgumentCaptor<SagaCommandMessage> geo = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(geoserverHandler, times(3)).handle(geo.capture());
    assertEquals(
        List.of("CREATE_WORKSPACE", "CREATE_DATASTORE", "PRUNE_FEATURE_TYPES"),
        geo.getAllValues().stream().map(SagaCommandMessage::operation).toList());
  }

  @Test
  void shouldCompensateGeoServerWhenPipelineFailsWithGeoSink() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineFailure("Pipeline deployment failed");
    stubPipelineCompensationSuccess();
    stubApisixCompensationSuccess();
    stubFrostCompensationSuccess();

    ProcessInstance instance = startProcessWithGeo(true, true, true);
    executeAllJobs();

    assertProcessFinished(instance.getId());

    // GeoServer ran (hasGeoSink), so the pipeline failure must compensate it: 3 forward steps
    // (workspace, datastore, layers) followed by the DELETE_WORKSPACE compensation.
    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(geoserverHandler, times(4)).handle(captor.capture());
    SagaCommandMessage compensation = captor.getAllValues().get(3);
    assertEquals("COMPENSATE_STEP", compensation.type());
    assertEquals("DELETE_WORKSPACE", compensation.operation());
  }

  @Test
  void shouldDeleteWorkspaceWhenGeoServerStepFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubFrostCompensationSuccess();
    stubApisixCompensationSuccess();
    stubGeoserverDatastoreFailure();

    ProcessInstance instance = startProcessWithGeo(false, true, true);
    executeAllJobs();

    assertProcessFinished(instance.getId());

    // create-workspace (execute) + create-datastore (execute, fails) + compensate
    // (DELETE_WORKSPACE)
    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(geoserverHandler, times(3)).handle(captor.capture());
    SagaCommandMessage geoCompensation =
        captor.getAllValues().stream()
            .filter(c -> "COMPENSATE_STEP".equals(c.type()))
            .findFirst()
            .orElseThrow();
    assertEquals("DELETE_WORKSPACE", geoCompensation.operation());

    SagaCommandMessage apisixCompensation = captureCompensation(apisixHandler);
    assertEquals("DELETE_ROUTE", apisixCompensation.operation());
    SagaCommandMessage frostCompensation = captureCompensation(frostHandler);
    assertEquals("DELETE_PROJECT", frostCompensation.operation());

    // The PostGIS sink was provisioned (forward) and dropped during compensation.
    ArgumentCaptor<SagaCommandMessage> sink = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(postgisHandler, times(2)).handle(sink.capture());
    assertEquals(
        List.of("PROVISION_SINK", "DEPROVISION_SINK"),
        sink.getAllValues().stream().map(SagaCommandMessage::operation).toList());
    Map<String, Object> deprovision = sink.getAllValues().get(1).payload();
    assertEquals(List.of("t1"), deprovision.get("createdTables"));
    assertEquals(true, deprovision.get("createdSchema"));
  }

  @Test
  void shouldDeleteWorkspaceThenUnprovisionWhenOnlyPendingGeoSinksRemain() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineSuccess();

    ProcessInstance instance = startProcessWithPendingSinks(true, false, true, true, false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    var inOrder = inOrder(pipelineHandler, geoserverHandler, postgisHandler);
    inOrder.verify(pipelineHandler).handle(any());
    inOrder.verify(geoserverHandler).handle(operation("DELETE_WORKSPACE"));
    inOrder.verify(postgisHandler).handle(operation("UNPROVISION_SINKS"));
    assertEquals(List.of("UNPROVISION_SINKS"), operations(postgisHandler, 1));
    assertEquals(List.of("CREATE_PROJECT"), operations(frostHandler, 1));
  }

  @Test
  void shouldKeepWorkspaceAndUnprovisionAfterPruneWhileAnActiveGeoSinkRemains() {
    stubFrostSuccess();
    stubApisixSuccess();

    ProcessInstance instance = startProcessWithPendingSinks(false, true, true, true, false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    var inOrder = inOrder(geoserverHandler, postgisHandler);
    inOrder.verify(geoserverHandler).handle(operation("PRUNE_FEATURE_TYPES"));
    inOrder.verify(postgisHandler).handle(operation("UNPROVISION_SINKS"));
    assertEquals(
        List.of("CREATE_WORKSPACE", "CREATE_DATASTORE", "PRUNE_FEATURE_TYPES"),
        operations(geoserverHandler, 3));
    assertEquals(List.of("PROVISION_SINK", "UNPROVISION_SINKS"), operations(postgisHandler, 2));
  }

  @Test
  void shouldDeleteTheRecordedFrostProjectLastWhenOnlyPendingFrostSinksRemain() {
    stubApisixSuccess();
    stubFrostSuccess();

    ProcessInstance instance = startProcessWithPendingSinks(false, false, false, true, true);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    var inOrder = inOrder(apisixHandler, postgisHandler, frostHandler);
    inOrder.verify(apisixHandler).handle(any());
    inOrder.verify(postgisHandler).handle(operation("UNPROVISION_SINKS"));
    inOrder.verify(frostHandler).handle(operation("DELETE_PROJECT"));
    ArgumentCaptor<SagaCommandMessage> frost = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(frostHandler).handle(frost.capture());
    assertEquals("EXECUTE_STEP", frost.getValue().type());
    assertEquals(RECORDED_PROJECT_ID, frost.getValue().payload().get("projectId"));
  }

  @Test
  void shouldKeepTheFrostProjectWhileAnActiveFrostSinkRemains() {
    stubFrostSuccess();
    stubApisixSuccess();

    ProcessInstance instance = startProcessWithPendingSinks(false, false, true, false, true);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    assertEquals(List.of("CREATE_PROJECT"), operations(frostHandler, 1));
    verify(postgisHandler, never()).handle(any());
    verify(geoserverHandler, never()).handle(any());
  }

  @Test
  void shouldFailAndCompensateTheReleaseWhenUnprovisioningFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubApisixCompensationSuccess();
    stubFrostCompensationSuccess();
    stubPipelineSuccess();
    stubPipelineCompensationSuccess();
    when(postgisHandler.handle(operation("UNPROVISION_SINKS")))
        .thenReturn(SagaCommandResult.failure("saga-test-123", "unprovision-sinks", "DB down"));

    ProcessInstance instance = startProcessWithPendingSinks(true, false, true, true, false);
    executeAllJobs();

    assertProcessFinished(instance.getId());
    assertEquals(
        List.of("publish-failure"),
        FlowableTestSupport.getPublishedResultTaskIds(historyService, instance.getId()));
    var inOrder = inOrder(pipelineHandler, apisixHandler, frostHandler);
    inOrder.verify(pipelineHandler).handle(operation("DELETE_PIPELINES"));
    inOrder.verify(apisixHandler).handle(operation("DELETE_ROUTE"));
    inOrder.verify(frostHandler).handle(operation("DELETE_PROJECT"));
    assertEquals(
        List.of("DELETE_WORKSPACE"),
        operations(geoserverHandler, 1),
        "no active geo sink, so GeoServer has nothing to compensate");
  }

  @Test
  void shouldCompensateTheRouteWhenUnprovisioningFailsWithoutPipelinesOrActiveGeoSink() {
    stubApisixSuccess();
    stubApisixCompensationSuccess();
    when(postgisHandler.handle(operation("UNPROVISION_SINKS")))
        .thenReturn(SagaCommandResult.failure("saga-test-123", "unprovision-sinks", "DB down"));

    ProcessInstance instance = startProcessWithPendingSinks(false, false, false, true, false);
    executeAllJobs();

    assertProcessFinished(instance.getId());
    assertEquals(
        List.of("publish-failure"),
        FlowableTestSupport.getPublishedResultTaskIds(historyService, instance.getId()));
    assertEquals("DELETE_ROUTE", captureCompensation(apisixHandler).operation());
    verify(pipelineHandler, never()).handle(any());
  }

  private static SagaCommandMessage operation(String operation) {
    return argThat(cmd -> cmd != null && operation.equals(cmd.operation()));
  }

  private static List<String> operations(SagaCommandHandler handler, int expectedCalls) {
    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(handler, times(expectedCalls)).handle(captor.capture());
    return captor.getAllValues().stream().map(SagaCommandMessage::operation).toList();
  }

  private SagaCommandMessage captureCompensation(SagaCommandHandler handler) {
    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(handler, times(2)).handle(captor.capture());
    return captor.getAllValues().stream()
        .filter(c -> "COMPENSATE_STEP".equals(c.type()))
        .findFirst()
        .orElseThrow();
  }

  private ProcessInstance startProcess(boolean hasPipelines) {
    return startProcessWithGeo(hasPipelines, false, false);
  }

  private ProcessInstance startProcessWithGeo(
      boolean hasPipelines, boolean hasGeoSink, boolean hasLayers) {
    return startProcessWithGeo(hasPipelines, hasGeoSink, hasLayers, true);
  }

  private ProcessInstance startProcessWithGeo(
      boolean hasPipelines, boolean hasGeoSink, boolean hasLayers, boolean hasFrostSink) {
    return startProcessWithGeo(hasPipelines, hasGeoSink, hasLayers, hasFrostSink, false);
  }

  private ProcessInstance startProcessWithGeo(
      boolean hasPipelines,
      boolean hasGeoSink,
      boolean hasLayers,
      boolean hasFrostSink,
      boolean hasDashboards) {
    return runtimeService.startProcessInstanceByKey(
        "dataset-create",
        variables(hasPipelines, hasGeoSink, hasLayers, hasFrostSink, hasDashboards));
  }

  private ProcessInstance startProcessWithPendingSinks(
      boolean hasPipelines,
      boolean hasGeoSink,
      boolean hasFrostSink,
      boolean hasPendingGeoSink,
      boolean hasPendingFrostSink) {
    Map<String, Object> variables = variables(hasPipelines, hasGeoSink, false, hasFrostSink, false);
    variables.put("hasPendingGeoSink", hasPendingGeoSink);
    variables.put("hasPendingFrostSink", hasPendingFrostSink);
    variables.put("projectId", RECORDED_PROJECT_ID);
    List<Map<String, Object>> pendingSinks = new ArrayList<>();
    if (hasPendingGeoSink) {
      pendingSinks.add(Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "gone")));
    }
    if (hasPendingFrostSink) {
      pendingSinks.add(Map.of("type", "FROST", "configuration", Map.of()));
    }
    variables.put("pendingUnprovisionDatasinks", pendingSinks);
    return runtimeService.startProcessInstanceByKey("dataset-create", variables);
  }

  private static Map<String, Object> variables(
      boolean hasPipelines,
      boolean hasGeoSink,
      boolean hasLayers,
      boolean hasFrostSink,
      boolean hasDashboards) {
    Map<String, Object> variables = new HashMap<>();
    variables.put("sagaId", "saga-test-123");
    variables.put("datasetId", "ds-456");
    variables.put("datasetName", "Test Dataset");
    variables.put("description", "A test dataset");
    variables.put("hasPipelines", hasPipelines);
    variables.put("hasGeoSink", hasGeoSink);
    variables.put("hasFrostSink", hasFrostSink);
    variables.put("hasLayers", hasLayers);
    variables.put("hasDashboards", hasDashboards);
    if (hasPipelines) {
      variables.put("dataPipelines", List.of(Map.of("id", "p-1", "data", "{}")));
      variables.put("artifacts", Map.of());
    }
    // Keep the sink list consistent with the flags the consumer would have derived from it.
    List<Map<String, Object>> datasinks = new ArrayList<>();
    if (hasGeoSink) {
      datasinks.add(Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "t1")));
    }
    if (hasFrostSink) {
      datasinks.add(Map.of("type", "FROST", "configuration", Map.of()));
    }
    if (!datasinks.isEmpty()) {
      variables.put("datasinks", datasinks);
    }
    if (hasLayers) {
      variables.put("layers", List.of(Map.of("layerName", "t1", "crs", "EPSG:4326")));
    }
    return variables;
  }

  private void executeAllJobs() {
    FlowableTestSupport.executeAllJobs(processEngine);
  }

  private void assertProcessCompleted(String processInstanceId) {
    FlowableTestSupport.assertProcessCompleted(historyService, processInstanceId);
  }

  private void assertProcessFinished(String processInstanceId) {
    FlowableTestSupport.assertProcessFinished(historyService, processInstanceId);
  }

  private void stubFrostSuccess() {
    when(frostHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "create-project",
                Map.of("projectId", "proj-789", "baseUrl", "http://frost/v1.1/Projects(1)"),
                Map.of("projectId", "proj-789")));
  }

  private void stubApisixSuccess() {
    when(apisixHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "create-route",
                Map.of("routeId", "r-1", "serviceId", "s-1"),
                Map.of("routeId", "r-1", "serviceId", "s-1")));
  }

  private void stubPipelineSuccess() {
    when(pipelineHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "deploy-pipelines",
                Map.of("pipelineIds", List.of("p-1")),
                Map.of("pipelineIds", List.of("p-1"))));
  }

  private void stubApisixFailure(String error) {
    when(apisixHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.failure("saga-test-123", "create-route", error));
  }

  private void stubPipelineFailure(String error) {
    when(pipelineHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.failure("saga-test-123", "deploy-pipelines", error));
  }

  private void stubPruneFailure() {
    when(geoserverHandler.handle(
            argThat(cmd -> cmd != null && "PRUNE_FEATURE_TYPES".equals(cmd.operation()))))
        .thenReturn(
            SagaCommandResult.failure("saga-test-123", "prune-featuretypes", "GeoServer 503"));
  }

  private void stubFrostCompensationSuccess() {
    when(frostHandler.handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "create-project"));
  }

  private void stubApisixCompensationSuccess() {
    when(apisixHandler.handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "create-route"));
  }

  private void stubPipelineCompensationSuccess() {
    when(pipelineHandler.handle(
            argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "deploy-pipelines"));
  }

  private void stubPostgisSuccess() {
    when(postgisHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "provision-sink",
                Map.of("provisionedSinks", List.of(Map.of("schema", "ds_456", "table", "t1"))),
                Map.of("createdTables", List.of("t1"), "createdSchema", true)));
    when(postgisHandler.handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "provision-sink"));
  }

  private void stubGeoserverSuccess() {
    when(geoserverHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "create-workspace",
                Map.of("workspaceName", "ds_456"),
                Map.of("workspaceName", "ds_456")));
    when(geoserverHandler.handle(
            argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "create-workspace"));
  }

  private void stubGeoserverDatastoreFailure() {
    when(geoserverHandler.handle(
            argThat(cmd ->
                cmd != null
                    && "EXECUTE_STEP".equals(cmd.type())
                    && "CREATE_DATASTORE".equals(cmd.operation()))))
        .thenReturn(
            SagaCommandResult.failure("saga-test-123", "create-datastore", "datastore failed"));
  }
}
