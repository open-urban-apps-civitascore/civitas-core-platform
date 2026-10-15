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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.SagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.flowable.FlowableTestSupport;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.flowable.engine.ManagementService;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.job.api.Job;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The timer process that sends RECONCILE to the ngsild adapter, without a dataset. */
class NgsiLdReconcileBpmnTest {

  private static final String PROCESS = "ngsild-reconcile";

  private ProcessEngine processEngine;
  private final List<SagaCommandMessage> commands = new ArrayList<>();

  @AfterEach
  void tearDown() {
    if (processEngine != null) {
      processEngine.close();
    }
  }

  private void startEngine(boolean withNgsild, boolean failing) {
    List<SagaCommandHandler> handlers = new ArrayList<>();
    handlers.add(FlowableTestSupport.mockHandler("apisix"));
    if (withNgsild) {
      SagaCommandHandler ngsild = FlowableTestSupport.mockHandler("ngsild");
      when(ngsild.handle(any()))
          .thenAnswer(
              invocation -> {
                SagaCommandMessage command = invocation.getArgument(0);
                commands.add(command);
                return failing
                    ? SagaCommandResult.failure(command.sagaId(), command.stepId(), "boom")
                    : SagaCommandResult.success(
                        command.sagaId(), command.stepId(), Map.of(), Map.of());
              });
      handlers.add(ngsild);
    }
    processEngine =
        FlowableTestSupport.createTestEngine(
            Map.of(
                "sagaHandlerRegistry",
                FlowableTestSupport.registry(handlers.toArray(SagaCommandHandler[]::new))));
    BpmnProcessDeployer.deploy(processEngine.getRepositoryService(), Duration.ofMinutes(5));
  }

  /** Fires the reconcile timer once and returns the process instance id it started. */
  private String fireTimerOnce() {
    ManagementService management = processEngine.getManagementService();
    Job timer = management.createTimerJobQuery().singleResult();
    Job executable = management.moveTimerToExecutableJob(timer.getId());
    management.executeJob(executable.getId());
    return processEngine
        .getHistoryService()
        .createHistoricProcessInstanceQuery()
        .processDefinitionKey(PROCESS)
        .singleResult()
        .getId();
  }

  private List<String> activities(String instanceId) {
    return processEngine
        .getHistoryService()
        .createHistoricActivityInstanceQuery()
        .processInstanceId(instanceId)
        .orderByHistoricActivityInstanceStartTime()
        .asc()
        .list()
        .stream()
        .map(HistoricActivityInstance::getActivityId)
        .toList();
  }

  @Test
  void deploysATimerThatRepeats() {
    startEngine(true, false);

    Job timer = processEngine.getManagementService().createTimerJobQuery().singleResult();
    assertTrue(timer.getJobHandlerConfiguration().contains("start"), "timer start event");

    fireTimerOnce();

    // The cycle has no end: the next run is scheduled at once.
    assertEquals(1, processEngine.getManagementService().createTimerJobQuery().count());
  }

  @Test
  void sendsReconcileWithoutDataset() {
    startEngine(true, false);

    String instance = fireTimerOnce();

    assertEquals(1, commands.size());
    SagaCommandMessage command = commands.get(0);
    assertEquals("EXECUTE_STEP", command.type());
    assertEquals("ngsild", command.adapter());
    assertEquals("RECONCILE", command.operation());
    assertEquals("reconcile-ngsild", command.stepId());
    assertFalse(command.payload().containsKey("datasetId"));
    assertTrue(activities(instance).contains("end"));
  }

  @Test
  void skipsTheStepWithoutNgsildAdapter() {
    startEngine(false, false);

    String instance = fireTimerOnce();

    assertTrue(commands.isEmpty());
    List<String> activities = activities(instance);
    assertFalse(activities.contains("reconcile-ngsild"));
    assertTrue(activities.contains("end"));
  }

  @Test
  void aFailedRunEndsTheInstanceWithoutRetry() {
    startEngine(true, true);

    String instance = fireTimerOnce();

    assertEquals(1, commands.size());
    assertTrue(activities(instance).contains("error-end"));
    assertEquals(0, processEngine.getManagementService().createDeadLetterJobQuery().count());
  }

  @Test
  void aChangedIntervalDeploysANewVersion() {
    startEngine(true, false);
    String first =
        processEngine
            .getRepositoryService()
            .createProcessDefinitionQuery()
            .processDefinitionKey(PROCESS)
            .latestVersion()
            .singleResult()
            .getId();

    BpmnProcessDeployer.deploy(processEngine.getRepositoryService(), Duration.ofMinutes(5));
    String unchanged =
        processEngine
            .getRepositoryService()
            .createProcessDefinitionQuery()
            .processDefinitionKey(PROCESS)
            .latestVersion()
            .singleResult()
            .getId();
    BpmnProcessDeployer.deploy(processEngine.getRepositoryService(), Duration.ofMinutes(1));
    String changed =
        processEngine
            .getRepositoryService()
            .createProcessDefinitionQuery()
            .processDefinitionKey(PROCESS)
            .latestVersion()
            .singleResult()
            .getId();

    assertEquals(first, unchanged);
    assertNotEquals(first, changed);
    // The new version replaces the timer of the old one.
    assertEquals(1, processEngine.getManagementService().createTimerJobQuery().count());
  }

  @Test
  void deploysNoReconcileProcessWithoutInterval() {
    processEngine =
        FlowableTestSupport.createTestEngine(
            Map.of("sagaHandlerRegistry", FlowableTestSupport.registry()));

    BpmnProcessDeployer.deploy(processEngine.getRepositoryService(), null);

    assertEquals(
        0,
        processEngine
            .getRepositoryService()
            .createProcessDefinitionQuery()
            .processDefinitionKey(PROCESS)
            .count());
    assertEquals(0, processEngine.getManagementService().createTimerJobQuery().count());
  }

  @Test
  void writesTheIntervalIntoTheTimerCycle() {
    assertTrue(
        BpmnProcessDeployer.reconcileProcess(Duration.ofMinutes(2))
            .contains("<timeCycle>R/PT2M</timeCycle>"));
  }

  @Test
  void rejectsANonPositiveInterval() {
    startEngine(true, false);

    assertThrows(
        IllegalArgumentException.class,
        () -> BpmnProcessDeployer.deploy(processEngine.getRepositoryService(), Duration.ZERO));
  }
}
