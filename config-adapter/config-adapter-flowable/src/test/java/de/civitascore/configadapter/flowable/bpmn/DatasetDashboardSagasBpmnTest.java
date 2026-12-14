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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.SagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.flowable.FlowableTestSupport;
import de.civitascore.configadapter.flowable.common.SagaFailure;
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
import org.mockito.Mockito;

/**
 * The dashboard sync saga brings dashboards and rights to Superset without any other adapter. The
 * dashboard cleanup saga removes the Superset objects of a deleted dataset. Both have no
 * compensation: a failed step fails the saga.
 */
class DatasetDashboardSagasBpmnTest {

  private static final String SAGA_ID = "saga-test-123";

  private ProcessEngine processEngine;
  private RuntimeService runtimeService;
  private HistoryService historyService;
  private FlowableResultPublisher resultPublisher;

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
    resultPublisher = Mockito.mock(FlowableResultPublisher.class);

    processEngine =
        FlowableTestSupport.createTestEngine(
            Map.of(
                "sagaHandlerRegistry",
                FlowableTestSupport.registry(
                    frostHandler,
                    apisixHandler,
                    pipelineHandler,
                    geoserverHandler,
                    postgisHandler,
                    supersetHandler),
                "resultPublisher",
                resultPublisher));
    runtimeService = processEngine.getRuntimeService();
    historyService = processEngine.getHistoryService();
    processEngine
        .getRepositoryService()
        .createDeployment()
        .addClasspathResource("processes/dataset-dashboard-sync.bpmn")
        .addClasspathResource("processes/dataset-dashboard-cleanup.bpmn")
        .deploy();
  }

  @AfterEach
  void tearDown() {
    if (processEngine != null) {
      processEngine.close();
    }
  }

  @Test
  void syncEnsuresTheViewsAndSyncsSupersetWithoutOtherAdapters() {
    when(postgisHandler.handle(any())).thenReturn(success("ensure-readable-views"));
    when(supersetHandler.handle(any())).thenReturn(success("sync-superset"));

    ProcessInstance instance = startSync(true);
    FlowableTestSupport.executeAllJobs(processEngine);

    FlowableTestSupport.assertProcessCompleted(historyService, instance.getId());
    var order = inOrder(postgisHandler, supersetHandler);
    order.verify(postgisHandler).handle(any());
    ArgumentCaptor<SagaCommandMessage> command = ArgumentCaptor.forClass(SagaCommandMessage.class);
    order.verify(supersetHandler).handle(command.capture());
    assertEquals("REGISTER_DATASET", command.getValue().operation());
    verify(frostHandler, never()).handle(any());
    verify(apisixHandler, never()).handle(any());
    verify(pipelineHandler, never()).handle(any());
    verify(geoserverHandler, never()).handle(any());
    verify(resultPublisher).publishCompleted(any(), any());
  }

  @Test
  void syncSkipsTheViewsWithoutPostgisSink() {
    when(supersetHandler.handle(any())).thenReturn(success("sync-superset"));

    ProcessInstance instance = startSync(false);
    FlowableTestSupport.executeAllJobs(processEngine);

    FlowableTestSupport.assertProcessCompleted(historyService, instance.getId());
    verify(postgisHandler, never()).handle(any());
    verify(supersetHandler).handle(any());
  }

  @Test
  void aFailedSupersetStepFailsTheSyncAndReportsTheDashboards() {
    when(supersetHandler.handle(any()))
        .thenReturn(SagaCommandResult.failure(SAGA_ID, "sync-superset", "Superset down"));

    ProcessInstance instance = startSync(false);
    FlowableTestSupport.executeAllJobs(processEngine);

    FlowableTestSupport.assertProcessFinished(historyService, instance.getId());
    SagaFailure failure = publishedFailure();
    assertEquals("sync-superset", failure.failedStep());
    assertFalse(failure.compensated());
    assertTrue(failure.dashboardSyncFailed());
    verify(resultPublisher, never()).publishCompleted(any(), any());
  }

  @Test
  void aFailedViewStepFailsTheSyncBeforeSuperset() {
    when(postgisHandler.handle(any()))
        .thenReturn(SagaCommandResult.failure(SAGA_ID, "ensure-readable-views", "PostGIS down"));

    ProcessInstance instance = startSync(true);
    FlowableTestSupport.executeAllJobs(processEngine);

    FlowableTestSupport.assertProcessFinished(historyService, instance.getId());
    verify(supersetHandler, never()).handle(any());
    SagaFailure failure = publishedFailure();
    assertEquals("ensure-readable-views", failure.failedStep());
    assertTrue(failure.dashboardSyncFailed());
  }

  @Test
  void cleanupDeregistersTheDatasetInSuperset() {
    when(supersetHandler.handle(any())).thenReturn(success("deregister-superset"));

    ProcessInstance instance = startCleanup();
    FlowableTestSupport.executeAllJobs(processEngine);

    FlowableTestSupport.assertProcessCompleted(historyService, instance.getId());
    ArgumentCaptor<SagaCommandMessage> command = ArgumentCaptor.forClass(SagaCommandMessage.class);
    verify(supersetHandler).handle(command.capture());
    assertEquals("DEREGISTER_DATASET", command.getValue().operation());
    assertEquals("ds-456", command.getValue().payload().get("datasetId"));
    assertEquals(List.of("13"), command.getValue().payload().get("dashboardIds"));
    verify(resultPublisher).publishCompleted(any(), any());
  }

  @Test
  void aFailedCleanupFailsTheSaga() {
    when(supersetHandler.handle(any()))
        .thenReturn(SagaCommandResult.failure(SAGA_ID, "deregister-superset", "Superset down"));

    ProcessInstance instance = startCleanup();
    FlowableTestSupport.executeAllJobs(processEngine);

    FlowableTestSupport.assertProcessFinished(historyService, instance.getId());
    assertEquals("deregister-superset", publishedFailure().failedStep());
    verify(resultPublisher, never()).publishCompleted(any(), any());
  }

  private static SagaCommandResult success(String stepId) {
    return SagaCommandResult.success(SAGA_ID, stepId, Map.of(), Map.of());
  }

  private SagaFailure publishedFailure() {
    ArgumentCaptor<SagaFailure> failure = ArgumentCaptor.forClass(SagaFailure.class);
    verify(resultPublisher).publishFailed(failure.capture());
    return failure.getValue();
  }

  private ProcessInstance startSync(boolean hasGeoSink) {
    Map<String, Object> variables = baseVariables();
    variables.put("hasGeoSink", hasGeoSink);
    variables.put("hasDashboards", true);
    variables.put("dashboards", List.of(Map.of("id", "d-1")));
    return runtimeService.startProcessInstanceByKey("dataset-dashboard-sync", variables);
  }

  private ProcessInstance startCleanup() {
    Map<String, Object> variables = baseVariables();
    variables.put("dashboardIds", List.of("13"));
    return runtimeService.startProcessInstanceByKey("dataset-dashboard-cleanup", variables);
  }

  private static Map<String, Object> baseVariables() {
    Map<String, Object> variables = new HashMap<>();
    variables.put("sagaId", SAGA_ID);
    variables.put("datasetId", "ds-456");
    return variables;
  }
}
