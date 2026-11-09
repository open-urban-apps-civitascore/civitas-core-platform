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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.SagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.flowable.FlowableTestSupport;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.job.api.Job;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The NGSI-LD steps of the dataset sagas, gated by {@code hasNgsiLdSink}: PROVISION and PRUNE
 * before the route in create (D13: the {@code @context} documents exist before the route and the
 * pipelines), UNPROVISION (delete the folder of the dataset) as the compensation of PROVISION after
 * the route is deleted, REMOVE_CONTEXTS after the route deletion in unrelease (skipped when an
 * earlier unrelease step failed, so the folder stays), UNPROVISION best effort in delete. The
 * update saga has no NGSI-LD step, so it never depends on the broker.
 */
class NgsiLdBpmnTest {

  private static final List<String> ADAPTERS =
      List.of("frost", "apisix", "nifi", "geoserver", "postgis", "ngsild");

  private ProcessEngine processEngine;
  private HistoryService historyService;
  private final Map<String, SagaCommandHandler> handlers = new HashMap<>();

  /** Every handler call in order, as "adapter:type:operation". */
  private final List<String> calls = new ArrayList<>();

  /** Every command the ngsild handler received. */
  private final List<SagaCommandMessage> ngsildCommands = new ArrayList<>();

  /** "adapter:operation" pairs whose forward step fails. */
  private final Set<String> failing = new HashSet<>();

  @BeforeEach
  void setUp() {
    for (String adapter : ADAPTERS) {
      SagaCommandHandler handler = FlowableTestSupport.mockHandler(adapter);
      when(handler.handle(any()))
          .thenAnswer(invocation -> answer(adapter, invocation.getArgument(0)));
      handlers.put(adapter, handler);
    }
    buildEngine(handlers.values());
  }

  private void buildEngine(java.util.Collection<SagaCommandHandler> registered) {
    buildEngine(registered, false);
  }

  /**
   * @param ngsildDisabled whether the ngsild handler was switched off on purpose
   *     (AdapterDisabledException) instead of failing to start
   */
  private void buildEngine(
      java.util.Collection<SagaCommandHandler> registered, boolean ngsildDisabled) {
    var registry = FlowableTestSupport.registry(registered.toArray(SagaCommandHandler[]::new));
    if (ngsildDisabled) {
      registry.markDisabled("ngsild");
    }
    processEngine = FlowableTestSupport.createTestEngine(Map.of("sagaHandlerRegistry", registry));
    historyService = processEngine.getHistoryService();
    var deployment = processEngine.getRepositoryService().createDeployment();
    for (String process :
        List.of("dataset-create", "dataset-update", "dataset-unrelease", "dataset-delete")) {
      deployment.addClasspathResource("processes/" + process + ".bpmn");
    }
    deployment.deploy();
  }

  @AfterEach
  void tearDown() {
    if (processEngine != null) {
      processEngine.close();
    }
  }

  private SagaCommandResult answer(String adapter, SagaCommandMessage command) {
    if ("ngsild".equals(adapter)) {
      ngsildCommands.add(command);
    }
    calls.add(adapter + ":" + command.type() + ":" + command.operation());
    if ("COMPENSATE_STEP".equals(command.type())) {
      return SagaCommandResult.compensationSuccess(command.sagaId(), command.stepId());
    }
    if (failing.contains(adapter + ":" + command.operation())) {
      return SagaCommandResult.failure(command.sagaId(), command.stepId(), "boom");
    }
    Map<String, Object> compensation =
        "ngsild".equals(adapter) ? Map.of("ngsiLdCreatedTenant", true) : Map.of("k", "v");
    return SagaCommandResult.success(
        command.sagaId(), command.stepId(), Map.of("ngsiLdTenant", "ds-456"), compensation);
  }

  private ProcessInstance start(String process, boolean hasNgsiLdSink, boolean hasPipelines) {
    ProcessInstance instance =
        processEngine
            .getRuntimeService()
            .startProcessInstanceByKey(process, variables(hasNgsiLdSink, hasPipelines));
    FlowableTestSupport.executeAllJobs(processEngine);
    FlowableTestSupport.assertProcessFinished(historyService, instance.getId());
    return instance;
  }

  private static Map<String, Object> variables(boolean hasNgsiLdSink, boolean hasPipelines) {
    Map<String, Object> variables = new HashMap<>();
    variables.put("sagaId", "saga-ngsild");
    variables.put("datasetId", "ds-456");
    variables.put("routeId", "r-1");
    variables.put("serviceId", "s-1");
    variables.put("projectId", "proj-1");
    variables.put("hasPipelines", hasPipelines);
    variables.put("hasGeoSink", false);
    variables.put("hasFrostSink", false);
    variables.put("hasLayers", false);
    variables.put("hasNgsiLdSink", hasNgsiLdSink);
    if (hasPipelines) {
      variables.put("dataPipelines", List.of(Map.of("id", "p-1", "data", "{}")));
      variables.put("pipelineIds", List.of("p-1"));
    }
    if (hasNgsiLdSink) {
      variables.put(
          "datasinks",
          List.of(Map.of("type", "NGSI_LD", "configuration", Map.of("entityType", "T"))));
    }
    return variables;
  }

  private List<String> published(ProcessInstance instance) {
    return FlowableTestSupport.getPublishedResultTaskIds(historyService, instance.getId());
  }

  @Test
  void createProvisionsAndPrunesBeforeRouteAndPipelines() {
    ProcessInstance instance = start("dataset-create", true, true);

    assertEquals(
        List.of(
            "ngsild:EXECUTE_STEP:PROVISION",
            "ngsild:EXECUTE_STEP:PRUNE",
            "apisix:EXECUTE_STEP:CREATE_ROUTE",
            "nifi:EXECUTE_STEP:DEPLOY_PIPELINES"),
        calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  @Test
  void createPruneReceivesTheDatasetAndItsDataSinks() {
    start("dataset-create", true, false);

    SagaCommandMessage prune = ngsildCommands.get(1);
    assertEquals("PRUNE", prune.operation());
    assertEquals("prune-ngsild", prune.stepId());
    assertEquals("ds-456", prune.payload().get("datasetId"));
    assertEquals(
        List.of(Map.of("type", "NGSI_LD", "configuration", Map.of("entityType", "T"))),
        prune.payload().get("datasinks"));
  }

  @Test
  void createFailedPruneDeletesTheFolderAndCreatesNoRoute() {
    failing.add("ngsild:PRUNE");

    ProcessInstance instance = start("dataset-create", true, true);

    assertEquals(
        List.of(
            "ngsild:EXECUTE_STEP:PROVISION",
            "ngsild:EXECUTE_STEP:PRUNE",
            "ngsild:COMPENSATE_STEP:UNPROVISION"),
        calls);
    assertEquals(List.of("publish-failure"), published(instance));
  }

  @Test
  void createSkipsNgsiLdWithoutNgsiLdSink() {
    start("dataset-create", false, true);

    verify(handlers.get("ngsild"), never()).handle(any());
  }

  @Test
  void createCompensatesNgsiLdAfterPipelinesAndRoute() {
    failing.add("nifi:DEPLOY_PIPELINES");

    ProcessInstance instance = start("dataset-create", true, true);

    assertEquals(
        List.of(
            "ngsild:EXECUTE_STEP:PROVISION",
            "ngsild:EXECUTE_STEP:PRUNE",
            "apisix:EXECUTE_STEP:CREATE_ROUTE",
            "nifi:EXECUTE_STEP:DEPLOY_PIPELINES",
            "nifi:COMPENSATE_STEP:DELETE_PIPELINES",
            "apisix:COMPENSATE_STEP:DELETE_ROUTE",
            "ngsild:COMPENSATE_STEP:UNPROVISION"),
        calls);
    assertEquals(List.of("publish-failure"), published(instance));
  }

  @Test
  void createCompensationReceivesTheProvisionRecord() {
    failing.add("nifi:DEPLOY_PIPELINES");
    start("dataset-create", true, true);

    SagaCommandMessage compensation = ngsildCommands.get(2);
    assertEquals("provision-ngsild", compensation.stepId());
    assertEquals(true, compensation.payload().get("ngsiLdCreatedTenant"));
    assertEquals("ds-456", compensation.payload().get("datasetId"));
  }

  @Test
  void createFailedProvisionDeletesTheFolderAndCreatesNoRoute() {
    failing.add("ngsild:PROVISION");

    ProcessInstance instance = start("dataset-create", true, true);

    assertEquals(
        List.of("ngsild:EXECUTE_STEP:PROVISION", "ngsild:COMPENSATE_STEP:UNPROVISION"), calls);
    assertEquals(List.of("publish-failure"), published(instance));
  }

  /** D13: a failed route deletes the folder; there is no route to compensate. */
  @Test
  void createFailedRouteDeletesTheFolder() {
    failing.add("apisix:CREATE_ROUTE");

    ProcessInstance instance = start("dataset-create", true, true);

    assertEquals(
        List.of(
            "ngsild:EXECUTE_STEP:PROVISION",
            "ngsild:EXECUTE_STEP:PRUNE",
            "apisix:EXECUTE_STEP:CREATE_ROUTE",
            "ngsild:COMPENSATE_STEP:UNPROVISION"),
        calls);
    assertEquals(List.of("publish-failure"), published(instance));
  }

  @Test
  void createFailedRouteWithoutNgsiLdSinkCompensatesNothing() {
    failing.add("apisix:CREATE_ROUTE");

    ProcessInstance instance = start("dataset-create", false, true);

    assertEquals(List.of("apisix:EXECUTE_STEP:CREATE_ROUTE"), calls);
    assertEquals(List.of("publish-failure"), published(instance));
  }

  @Test
  void createFailedPipelinesWithoutNgsiLdSinkDeletesTheRouteOnly() {
    failing.add("nifi:DEPLOY_PIPELINES");

    ProcessInstance instance = start("dataset-create", false, true);

    assertEquals(
        List.of(
            "apisix:EXECUTE_STEP:CREATE_ROUTE",
            "nifi:EXECUTE_STEP:DEPLOY_PIPELINES",
            "nifi:COMPENSATE_STEP:DELETE_PIPELINES",
            "apisix:COMPENSATE_STEP:DELETE_ROUTE"),
        calls);
    assertEquals(List.of("publish-failure"), published(instance));
  }

  @Test
  void updateHasNoNgsiLdStep() {
    ProcessInstance instance = start("dataset-update", true, true);

    assertEquals(
        List.of("apisix:EXECUTE_STEP:UPDATE_ROUTE", "nifi:EXECUTE_STEP:UPDATE_PIPELINES"), calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  @Test
  void updateDoesNotDependOnTheBroker() {
    for (String operation : List.of("PROVISION", "PRUNE", "UNPROVISION", "REMOVE_CONTEXTS")) {
      failing.add("ngsild:" + operation);
    }

    ProcessInstance instance = start("dataset-update", false, false);

    verify(handlers.get("ngsild"), never()).handle(any());
    assertEquals(List.of("publish-success"), published(instance));
  }

  @Test
  void updateSucceedsWithoutNgsildAdapter() {
    withoutNgsildHandler(true);

    ProcessInstance instance = start("dataset-update", true, false);

    assertEquals(List.of("apisix:EXECUTE_STEP:UPDATE_ROUTE"), calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  @Test
  void unreleaseRemovesTheContextsAfterRouteDeletion() {
    ProcessInstance instance = start("dataset-unrelease", true, true);

    assertEquals(
        List.of(
            "nifi:EXECUTE_STEP:DELETE_PIPELINES",
            "apisix:EXECUTE_STEP:DELETE_ROUTE",
            "ngsild:EXECUTE_STEP:REMOVE_CONTEXTS"),
        calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  /**
   * AC-57: a write that the route took before its deletion can still change data, so the unrelease
   * waits for the request timeout of the route (APISIX default 60 s) before it goes on.
   */
  @Test
  void unreleaseWaitsForRunningWritesAfterRouteDeletion() {
    Instant before = Instant.now();
    ProcessInstance instance =
        processEngine
            .getRuntimeService()
            .startProcessInstanceByKey("dataset-unrelease", variables(true, true));

    Job timer = processEngine.getManagementService().createTimerJobQuery().singleResult();
    assertEquals(
        List.of("nifi:EXECUTE_STEP:DELETE_PIPELINES", "apisix:EXECUTE_STEP:DELETE_ROUTE"), calls);
    assertTrue(
        !timer.getDuedate().toInstant().isBefore(before.plusSeconds(65)), "" + timer.getDuedate());

    FlowableTestSupport.executeAllJobs(processEngine);
    assertTrue(calls.contains("ngsild:EXECUTE_STEP:REMOVE_CONTEXTS"));
    assertEquals(List.of("publish-success"), published(instance));
  }

  /**
   * D11 point 4: after a failed route deletion the Dataset stays released, so the {@code @context}
   * folder stays and the NGSI-LD step is skipped; the failure is reported.
   */
  @Test
  void unreleaseKeepsTheContextFolderWhenRouteDeletionFailsAndReportsFailure() {
    failing.add("apisix:DELETE_ROUTE");

    ProcessInstance instance = start("dataset-unrelease", true, false);

    assertEquals(List.of("apisix:EXECUTE_STEP:DELETE_ROUTE"), calls);
    assertEquals(List.of("publish-failure"), published(instance));
    assertEquals("delete-route", failedStep(instance));
  }

  /** The same after a failed pipeline deletion, also when the route deletion succeeds. */
  @Test
  void unreleaseKeepsTheContextFolderWhenPipelineDeletionFailsAndReportsFailure() {
    failing.add("nifi:DELETE_PIPELINES");

    ProcessInstance instance = start("dataset-unrelease", true, true);

    assertEquals(
        List.of("nifi:EXECUTE_STEP:DELETE_PIPELINES", "apisix:EXECUTE_STEP:DELETE_ROUTE"), calls);
    assertEquals(List.of("publish-failure"), published(instance));
    assertEquals("delete-pipelines", failedStep(instance));
    assertTrue(ngsildCommands.isEmpty());
  }

  @Test
  void unreleaseSkipsRemoveContextsWithoutNgsiLdSink() {
    start("dataset-unrelease", false, false);

    verify(handlers.get("ngsild"), never()).handle(any());
  }

  @Test
  void unreleaseSkipsRemoveContextsWithoutNgsildAdapter() {
    withoutNgsildHandler(true);

    ProcessInstance instance = start("dataset-unrelease", true, true);

    assertEquals(
        List.of("nifi:EXECUTE_STEP:DELETE_PIPELINES", "apisix:EXECUTE_STEP:DELETE_ROUTE"), calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  @Test
  void deleteUnprovisionsAfterTheOtherTeardownSteps() {
    ProcessInstance instance = start("dataset-delete", true, false);

    assertEquals(
        List.of(
            "apisix:EXECUTE_STEP:DELETE_ROUTE",
            "frost:EXECUTE_STEP:DELETE_PROJECT",
            "ngsild:EXECUTE_STEP:UNPROVISION"),
        calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  @Test
  void deleteRunsUnprovisionBestEffortAndReportsItsFailure() {
    failing.add("frost:DELETE_PROJECT");
    failing.add("ngsild:UNPROVISION");

    ProcessInstance instance = start("dataset-delete", true, false);

    assertEquals(
        List.of(
            "apisix:EXECUTE_STEP:DELETE_ROUTE",
            "frost:EXECUTE_STEP:DELETE_PROJECT",
            "ngsild:EXECUTE_STEP:UNPROVISION"),
        calls);
    assertEquals(List.of("publish-failure"), published(instance));
  }

  @Test
  void deleteSkipsUnprovisionWithoutNgsildAdapter() {
    withoutNgsildHandler(true);

    ProcessInstance instance = start("dataset-delete", true, false);

    assertEquals(
        List.of("apisix:EXECUTE_STEP:DELETE_ROUTE", "frost:EXECUTE_STEP:DELETE_PROJECT"), calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  /** H-8: an ngsild handler that failed to start (not switched off) fails the unrelease. */
  @Test
  void unreleaseFailsWhenTheNgsildHandlerFailedToStart() {
    withoutNgsildHandler(false);

    ProcessInstance instance = start("dataset-unrelease", true, false);

    assertEquals(List.of("apisix:EXECUTE_STEP:DELETE_ROUTE"), calls);
    assertEquals(List.of("publish-failure"), published(instance));
    assertEquals("remove-contexts-ngsild", failedStep(instance));
  }

  /** H-8: the delete does not skip UNPROVISION silently when the handler failed to start. */
  @Test
  void deleteFailsWhenTheNgsildHandlerFailedToStart() {
    withoutNgsildHandler(false);

    ProcessInstance instance = start("dataset-delete", true, false);

    assertEquals(
        List.of("apisix:EXECUTE_STEP:DELETE_ROUTE", "frost:EXECUTE_STEP:DELETE_PROJECT"), calls);
    assertEquals(List.of("publish-failure"), published(instance));
    assertEquals("unprovision-ngsild", failedStep(instance));
  }

  /**
   * H-11: create has no skip; without the handler it fails at provision-ngsild, before the route.
   */
  @Test
  void createFailsAtProvisionWithoutNgsildAdapter() {
    withoutNgsildHandler(true);

    ProcessInstance instance = start("dataset-create", true, true);

    assertEquals(List.of(), calls, "no route is created");
    assertEquals(List.of("publish-failure"), published(instance));
    assertEquals("provision-ngsild", failedStep(instance));
  }

  @Test
  void createRemovesTheNgsiLdDataWhenTheLastNgsiLdSinkWasRemoved() {
    ProcessInstance instance = startWithPendingNgsiLdSink(false);

    assertEquals(
        List.of("apisix:EXECUTE_STEP:CREATE_ROUTE", "ngsild:EXECUTE_STEP:UNPROVISION"), calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  @Test
  void createKeepsTheNgsiLdDataWhileAnActiveNgsiLdSinkRemains() {
    ProcessInstance instance = startWithPendingNgsiLdSink(true);

    assertEquals(
        List.of(
            "ngsild:EXECUTE_STEP:PROVISION",
            "ngsild:EXECUTE_STEP:PRUNE",
            "apisix:EXECUTE_STEP:CREATE_ROUTE"),
        calls);
    assertEquals(List.of("publish-success"), published(instance));
  }

  /** The portal refuses this release while NGSI-LD is off; the saga keeps the data waiting too. */
  @Test
  void createFailsTheNgsiLdRemovalWithoutNgsildAdapter() {
    withoutNgsildHandler(true);

    ProcessInstance instance = startWithPendingNgsiLdSink(false);

    assertEquals(
        List.of("apisix:EXECUTE_STEP:CREATE_ROUTE", "apisix:COMPENSATE_STEP:DELETE_ROUTE"), calls);
    assertEquals(List.of("publish-failure"), published(instance));
    assertEquals("delete-pending-ngsild", failedStep(instance));
  }

  @Test
  void createFailedNgsiLdRemovalCompensatesTheRoute() {
    failing.add("ngsild:UNPROVISION");

    ProcessInstance instance = startWithPendingNgsiLdSink(false);

    assertEquals(
        List.of(
            "apisix:EXECUTE_STEP:CREATE_ROUTE",
            "ngsild:EXECUTE_STEP:UNPROVISION",
            "apisix:COMPENSATE_STEP:DELETE_ROUTE"),
        calls);
    assertEquals(List.of("publish-failure"), published(instance));
  }

  /**
   * A create with a removed NGSI_LD sink that waits for its data removal, next to an active one or
   * not.
   */
  private ProcessInstance startWithPendingNgsiLdSink(boolean hasNgsiLdSink) {
    Map<String, Object> variables = variables(hasNgsiLdSink, false);
    variables.put("hasPendingNgsiLdSink", true);
    variables.put("pendingUnprovisionDatasinks", List.of(Map.of("type", "NGSI_LD")));
    ProcessInstance instance =
        processEngine.getRuntimeService().startProcessInstanceByKey("dataset-create", variables);
    FlowableTestSupport.executeAllJobs(processEngine);
    FlowableTestSupport.assertProcessFinished(historyService, instance.getId());
    return instance;
  }

  /**
   * Rebuilds the engine without the ngsild handler.
   *
   * @param disabled true: switched off on purpose; false: failed to start for another reason
   */
  private void withoutNgsildHandler(boolean disabled) {
    processEngine.close();
    handlers.remove("ngsild");
    buildEngine(handlers.values(), disabled);
  }

  private Object failedStep(ProcessInstance instance) {
    return historyService
        .createHistoricVariableInstanceQuery()
        .processInstanceId(instance.getId())
        .variableName("failedStep")
        .singleResult()
        .getValue();
  }
}
