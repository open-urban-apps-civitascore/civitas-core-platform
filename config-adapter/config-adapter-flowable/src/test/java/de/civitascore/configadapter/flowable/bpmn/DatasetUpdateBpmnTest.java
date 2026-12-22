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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.SagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.flowable.FlowableTestSupport;
import de.civitascore.configadapter.flowable.common.SagaFailure;
import de.civitascore.configadapter.flowable.common.SagaHandlerRegistry;
import de.civitascore.configadapter.flowable.common.kafka.FlowableResultPublisher;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.runtime.ProcessInstance;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DatasetUpdateBpmnTest {

  private ProcessEngine processEngine;
  private RuntimeService runtimeService;
  private HistoryService historyService;

  private SagaCommandHandler frostHandler;
  private SagaCommandHandler apisixHandler;
  private SagaCommandHandler pipelineHandler;
  private SagaCommandHandler geoserverHandler;
  private SagaCommandHandler supersetHandler;
  private SagaCommandHandler postgisHandler;
  private FlowableResultPublisher resultPublisher;

  @BeforeEach
  void setUp() {
    frostHandler = mock(SagaCommandHandler.class);
    apisixHandler = mock(SagaCommandHandler.class);
    pipelineHandler = mock(SagaCommandHandler.class);
    geoserverHandler = mock(SagaCommandHandler.class);
    supersetHandler = mock(SagaCommandHandler.class);
    postgisHandler = mock(SagaCommandHandler.class);
    when(frostHandler.adapter()).thenReturn("frost");
    when(apisixHandler.adapter()).thenReturn("apisix");
    when(pipelineHandler.adapter()).thenReturn("nifi");
    when(geoserverHandler.adapter()).thenReturn("geoserver");
    when(supersetHandler.adapter()).thenReturn("superset");
    when(postgisHandler.adapter()).thenReturn("postgis");

    SagaHandlerRegistry registry = new SagaHandlerRegistry();
    registry.register(frostHandler);
    registry.register(apisixHandler);
    registry.register(pipelineHandler);
    registry.register(geoserverHandler);
    registry.register(supersetHandler);
    registry.register(postgisHandler);

    resultPublisher = mock(FlowableResultPublisher.class);
    processEngine =
        FlowableTestSupport.createTestEngine(
            Map.of("sagaHandlerRegistry", registry, "resultPublisher", resultPublisher));
    runtimeService = processEngine.getRuntimeService();
    historyService = processEngine.getHistoryService();

    processEngine
        .getRepositoryService()
        .createDeployment()
        .addClasspathResource("processes/dataset-update.bpmn")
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
    stubSupersetSuccess();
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
  void shouldPruneFeatureTypesAfterTheLastFailableStep() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubSupersetSuccess();
    stubPipelineSuccess();
    stubGeoserverSuccess();

    ProcessInstance instance = startProcess(true, true);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(geoserverHandler, times(2)).handle(captor.capture());
    assertEquals(
        List.of("UPDATE_WORKSPACE", "PRUNE_FEATURE_TYPES"),
        captor.getAllValues().stream().map(SagaCommandMessage::operation).toList());

    // The prune must run after the pipeline step, whose failure is what would otherwise compensate
    // the workspace — a delete inside that window cannot be undone.
    var inOrder = inOrder(pipelineHandler, geoserverHandler);
    inOrder.verify(pipelineHandler).handle(any());
    inOrder
        .verify(geoserverHandler)
        .handle(argThat(cmd -> cmd != null && "PRUNE_FEATURE_TYPES".equals(cmd.operation())));
  }

  @Test
  void shouldReportSuccessWhenOnlyTheFeatureTypePruneFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubSupersetSuccess();
    stubPipelineSuccess();
    when(geoserverHandler.handle(
            argThat(cmd -> cmd != null && "UPDATE_WORKSPACE".equals(cmd.operation()))))
        .thenReturn(
            SagaCommandResult.success("saga-test-123", "update-workspace", Map.of(), Map.of()));
    when(geoserverHandler.handle(
            argThat(cmd -> cmd != null && "PRUNE_FEATURE_TYPES".equals(cmd.operation()))))
        .thenReturn(
            SagaCommandResult.failure("saga-test-123", "prune-featuretypes", "GeoServer 503"));

    ProcessInstance instance = startProcess(true, true);
    executeAllJobs();

    // Cleanup is not part of the update's success criteria: the update itself applied, so a failed
    // prune must not compensate it away or report the edit as failed. Asserting the publish task
    // rather than mere completion — both ends finish the process regularly.
    assertProcessCompleted(instance.getId());
    assertEquals(List.of("publish-success"), publishTaskIds(instance.getId()));
    verify(frostHandler, never())
        .handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type())));
  }

  @Test
  void shouldSkipPruneWhenDatasetHasNoGeoSink() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubSupersetSuccess();
    stubPipelineSuccess();

    ProcessInstance instance = startProcess(true, false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    verify(geoserverHandler, never()).handle(any());
  }

  @Test
  void shouldSkipFrostUpdateWhenDatasetHasNoFrostSink() {
    stubApisixSuccess();
    stubSupersetSuccess();

    ProcessInstance instance = startProcess(false, false, false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    verify(frostHandler, never()).handle(any());
    verify(apisixHandler).handle(any());
  }

  @Test
  void shouldPreparePostgisViewsBeforeSupersetRegistration() {
    stubApisixSuccess();
    stubGeoserverSuccess();
    stubSupersetSuccess();
    when(postgisHandler.handle(any()))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123", "ensure-readable-views", Map.of(), Map.of()));
    Map<String, Object> variables = updateVariables(false, true, false);
    variables.put("hasDashboards", true);

    ProcessInstance instance =
        runtimeService.startProcessInstanceByKey("dataset-update", variables);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    var order = inOrder(postgisHandler, supersetHandler);
    order
        .verify(postgisHandler)
        .handle(argThat(cmd -> "ENSURE_READABLE_VIEWS".equals(cmd.operation())));
    order
        .verify(supersetHandler)
        .handle(argThat(cmd -> "REGISTER_DATASET".equals(cmd.operation())));
  }

  @Test
  void shouldCallSupersetWhenTheLastDashboardWasDeleted() {
    stubApisixSuccess();
    stubSupersetSuccess();

    Map<String, Object> variables = updateVariables(false, false, false);
    variables.put("hasDashboards", true);
    variables.put("dashboards", List.of());
    variables.put("deletedDashboardIds", List.of("10"));

    ProcessInstance instance =
        runtimeService.startProcessInstanceByKey("dataset-update", variables);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    verify(supersetHandler)
        .handle(argThat(cmd -> cmd != null && "REGISTER_DATASET".equals(cmd.operation())));
  }

  @Test
  void shouldSkipFrostCompensationWhenDatasetHasNoFrostSink() {
    stubApisixFailure("APISIX connection refused");

    ProcessInstance instance = startProcess(false, false, false);
    executeAllJobs();

    assertProcessFinished(instance.getId());
    // Nothing was updated in FROST, so there is no previous project state to restore — but the saga
    // must still report the failure rather than finishing quietly.
    verify(frostHandler, never()).handle(any());
    assertEquals(List.of("publish-failure"), publishTaskIds(instance.getId()));
  }

  @Test
  void shouldSkipPipelineWhenNoPipelines() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubSupersetSuccess();

    ProcessInstance instance = startProcess(false);
    executeAllJobs();

    assertProcessCompleted(instance.getId());

    var inOrder = inOrder(frostHandler, apisixHandler);
    inOrder.verify(frostHandler).handle(any());
    inOrder.verify(apisixHandler).handle(any());
    verify(pipelineHandler, never()).handle(any());
  }

  @Test
  void shouldCompleteTheUpdateWhenSupersetSyncFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineSuccess();
    when(supersetHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.retryableFailure(
                "saga-test-123", "sync-superset", "Superset unavailable"));

    Map<String, Object> variables = updateVariables(true, false, true);
    variables.put("hasDashboards", true);
    ProcessInstance instance =
        runtimeService.startProcessInstanceByKey("dataset-update", variables);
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
  @SuppressWarnings("unchecked")
  void update_supersetSyncFails_completedResultCarriesTheDashboardError() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubPipelineSuccess();
    when(supersetHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.failure("saga-test-123", "sync-superset", "Superset rejected it"));
    Map<String, Object> variables = updateVariables(true, false, true);
    variables.put("hasDashboards", true);

    ProcessInstance instance =
        runtimeService.startProcessInstanceByKey("dataset-update", variables);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    ArgumentCaptor<Map<String, Object>> results = ArgumentCaptor.forClass(Map.class);
    verify(resultPublisher).publishCompleted(any(), results.capture());
    assertEquals(true, results.getValue().get("dashboardSyncFailed"));
    assertTrue(
        String.valueOf(results.getValue().get("dashboardSyncError"))
            .contains("Superset rejected it"));
  }

  @Test
  void shouldSyncDashboardsAfterTheLastCompensableStep() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubSupersetSuccess();
    stubPipelineSuccess();
    stubGeoserverSuccess();
    when(postgisHandler.handle(any()))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123", "ensure-readable-views", Map.of(), Map.of()));
    Map<String, Object> variables = updateVariables(true, true, true);
    variables.put("hasDashboards", true);

    ProcessInstance instance =
        runtimeService.startProcessInstanceByKey("dataset-update", variables);
    executeAllJobs();

    assertProcessCompleted(instance.getId());
    // The Superset step has no compensation, so no compensable step may follow it.
    var order = inOrder(pipelineHandler, geoserverHandler, postgisHandler, supersetHandler);
    order.verify(pipelineHandler).handle(any());
    order
        .verify(geoserverHandler)
        .handle(argThat(cmd -> cmd != null && "PRUNE_FEATURE_TYPES".equals(cmd.operation())));
    order
        .verify(postgisHandler)
        .handle(argThat(cmd -> cmd != null && "ENSURE_READABLE_VIEWS".equals(cmd.operation())));
    order
        .verify(supersetHandler)
        .handle(argThat(cmd -> cmd != null && "REGISTER_DATASET".equals(cmd.operation())));
  }

  @Test
  void shouldNotSyncDashboardsWhenTheUpdateFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubSupersetSuccess();
    stubPipelineFailure("Pipeline update failed");
    when(pipelineHandler.handle(
            argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "update-pipelines"));
    when(apisixHandler.handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "update-route"));
    when(frostHandler.handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "update-project"));

    Map<String, Object> variables = updateVariables(true, false, true);
    variables.put("hasDashboards", true);
    ProcessInstance instance =
        runtimeService.startProcessInstanceByKey("dataset-update", variables);
    executeAllJobs();

    assertProcessFinished(instance.getId());
    verify(supersetHandler, never()).handle(any());
    assertEquals("update-pipelines", historicVariable(instance.getId(), "failedStep"));
    assertEquals("Pipeline update failed", historicVariable(instance.getId(), "sagaError"));
    // The failure result tells the portal that Superset did not get the dashboards.
    assertTrue(publishedFailure().dashboardSyncFailed());
  }

  private SagaFailure publishedFailure() {
    ArgumentCaptor<SagaFailure> failure = ArgumentCaptor.forClass(SagaFailure.class);
    verify(resultPublisher).publishFailed(failure.capture());
    return failure.getValue();
  }

  private Object historicVariable(String processInstanceId, String name) {
    var variable =
        historyService
            .createHistoricVariableInstanceQuery()
            .processInstanceId(processInstanceId)
            .variableName(name)
            .singleResult();
    return variable == null ? null : variable.getValue();
  }

  @Test
  void shouldUseRestoreOperationsForCompensation() {
    stubFrostSuccess();
    stubApisixFailure("APISIX timeout");
    when(frostHandler.handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "update-project"));

    ProcessInstance instance = startProcess(false);
    executeAllJobs();

    assertProcessFinished(instance.getId());

    ArgumentCaptor<SagaCommandMessage> captor = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(frostHandler, times(2)).handle(captor.capture());

    SagaCommandMessage compensationCall =
        captor.getAllValues().stream()
            .filter(c -> "COMPENSATE_STEP".equals(c.type()))
            .findFirst()
            .orElseThrow();
    assertEquals(
        "RESTORE_PROJECT",
        compensationCall.operation(),
        "Update saga should use RESTORE operations for compensation");
  }

  @Test
  void shouldCompensateInReverseOrderWhenPipelineFails() {
    stubFrostSuccess();
    stubApisixSuccess();
    stubSupersetSuccess();
    stubPipelineFailure("Pipeline update failed");
    when(pipelineHandler.handle(
            argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "update-pipelines"));
    when(apisixHandler.handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "update-route"));
    when(frostHandler.handle(argThat(cmd -> cmd != null && "COMPENSATE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.compensationSuccess("saga-test-123", "update-project"));

    ProcessInstance instance = startProcess(true);
    executeAllJobs();

    assertProcessFinished(instance.getId());

    ArgumentCaptor<SagaCommandMessage> apisixCaptor =
        ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(apisixHandler, times(2)).handle(apisixCaptor.capture());
    SagaCommandMessage apisixComp =
        apisixCaptor.getAllValues().stream()
            .filter(c -> "COMPENSATE_STEP".equals(c.type()))
            .findFirst()
            .orElseThrow();
    assertEquals("RESTORE_ROUTE", apisixComp.operation());

    ArgumentCaptor<SagaCommandMessage> frostCaptor =
        ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(frostHandler, times(2)).handle(frostCaptor.capture());
    SagaCommandMessage frostComp =
        frostCaptor.getAllValues().stream()
            .filter(c -> "COMPENSATE_STEP".equals(c.type()))
            .findFirst()
            .orElseThrow();
    assertEquals("RESTORE_PROJECT", frostComp.operation());
  }

  private ProcessInstance startProcess(boolean hasPipelines) {
    return startProcess(hasPipelines, false);
  }

  private ProcessInstance startProcess(boolean hasPipelines, boolean hasGeoSink) {
    return startProcess(hasPipelines, hasGeoSink, true);
  }

  private ProcessInstance startProcess(
      boolean hasPipelines, boolean hasGeoSink, boolean hasFrostSink) {
    return runtimeService.startProcessInstanceByKey(
        "dataset-update", updateVariables(hasPipelines, hasGeoSink, hasFrostSink));
  }

  private Map<String, Object> updateVariables(
      boolean hasPipelines, boolean hasGeoSink, boolean hasFrostSink) {
    Map<String, Object> variables = new HashMap<>();
    variables.put("sagaId", "saga-test-123");
    variables.put("datasetId", "ds-456");
    variables.put("datasetName", "Updated Dataset");
    variables.put("description", "Updated description");
    variables.put("projectId", "proj-789");
    variables.put("routeId", "r-1");
    variables.put("serviceId", "s-1");
    variables.put("hasPipelines", hasPipelines);
    variables.put("hasGeoSink", hasGeoSink);
    variables.put("hasFrostSink", hasFrostSink);
    if (hasPipelines) {
      variables.put("dataPipelines", List.of(Map.of("id", "p-1", "action", "UPDATE")));
      variables.put("artifacts", Map.of());
      variables.put("pipelineIds", List.of("p-1"));
    }
    return variables;
  }

  private void executeAllJobs() {
    FlowableTestSupport.executeAllJobs(processEngine);
  }

  private void assertProcessCompleted(String processInstanceId) {
    FlowableTestSupport.assertProcessCompleted(historyService, processInstanceId);
  }

  private List<String> publishTaskIds(String processInstanceId) {
    return FlowableTestSupport.getPublishedResultTaskIds(historyService, processInstanceId);
  }

  private void assertProcessFinished(String processInstanceId) {
    FlowableTestSupport.assertProcessFinished(historyService, processInstanceId);
  }

  private void stubFrostSuccess() {
    when(frostHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "update-project",
                Map.of("projectId", "proj-789", "baseUrl", "http://frost/v1.1/Projects(1)"),
                Map.of("projectId", "proj-789", "previousName", "Old Name")));
  }

  private void stubApisixSuccess() {
    when(apisixHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "update-route",
                Map.of("routeId", "r-1", "serviceId", "s-1"),
                Map.of("routeId", "r-1", "serviceId", "s-1")));
  }

  private void stubSupersetSuccess() {
    when(supersetHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "sync-superset",
                Map.of(),
                Map.of("datasetIds", List.of(), "dashboardIds", List.of())));
  }

  private void stubPipelineSuccess() {
    when(pipelineHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(
            SagaCommandResult.success(
                "saga-test-123",
                "update-pipelines",
                Map.of("pipelineIds", List.of("p-1")),
                Map.of("pipelineIds", List.of("p-1"))));
  }

  private void stubGeoserverSuccess() {
    when(geoserverHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenAnswer(invocation -> {
          SagaCommandMessage cmd = invocation.getArgument(0);
          return SagaCommandResult.success(
              "saga-test-123",
              cmd.stepId(),
              Map.of("workspaceName", "ds_456"),
              Map.of("workspaceName", "ds_456"));
        });
  }

  private void stubApisixFailure(String error) {
    when(apisixHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.failure("saga-test-123", "update-route", error));
  }

  private void stubPipelineFailure(String error) {
    when(pipelineHandler.handle(argThat(cmd -> cmd != null && "EXECUTE_STEP".equals(cmd.type()))))
        .thenReturn(SagaCommandResult.failure("saga-test-123", "update-pipelines", error));
  }
}
