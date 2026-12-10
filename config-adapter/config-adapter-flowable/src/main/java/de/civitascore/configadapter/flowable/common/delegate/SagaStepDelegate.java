/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.flowable.common.delegate;

import de.civitascore.configadapter.adapter.SagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.flowable.common.SagaHandlerRegistry;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.flowable.common.engine.api.delegate.Expression;
import org.flowable.engine.delegate.BpmnError;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Generic Flowable {@link JavaDelegate} that bridges BPMN service tasks to existing {@link
 * SagaCommandHandler} implementations. Configured via Flowable field injection for adapter name,
 * operation, and step ID.
 *
 * <p>Reads process variables to build a {@link SagaCommandMessage}, calls the handler, and writes
 * result/compensation data back as process variables. On handler failure, throws a {@link
 * BpmnError} to trigger the saga rollback path (compensation steps routed via error boundary
 * events, not BPMN 2.0 compensation).
 *
 * <p>A step with the field {@code skipWithoutHandler = true} is skipped with a warning when its
 * adapter is not registered (NGSI-LD teardown steps after the Operator switched NGSI-LD off,
 * AC-45).
 */
public class SagaStepDelegate extends AbstractAdapterCallDelegate {

  private static final Logger LOG = LoggerFactory.getLogger(SagaStepDelegate.class);
  private static final String TYPE_STEP_COMPLETED = "STEP_COMPLETED";
  private static final int MAX_ATTEMPTS = 4;

  /**
   * Process variable with the ids of the steps that completed. The failure result reads it to tell
   * whether the dashboard step ran, see {@link ResultPublishDelegate}.
   */
  static final String COMPLETED_STEPS = "_completedSteps";

  private static final Set<String> INTERNAL_VARIABLE_PREFIXES =
      Set.of("compensationData_", "compensationError_");

  private static final Set<String> INTERNAL_VARIABLE_NAMES =
      Set.of("compensationErrors", "failedStep", "sagaError", "_resultKeys", COMPLETED_STEPS);

  /**
   * {@code "true"} for an optional step: its failure is recorded as {@code <stepId>_error} and
   * routed through the step's error boundary, but it does not become the saga error, so the saga
   * still ends successfully. Optional steps are, for example, the Superset steps: the dataset works
   * without dashboards.
   */
  private Expression optional;

  private Expression skipWithoutHandler;

  public void setOptional(Expression optional) {
    this.optional = optional;
  }

  public void setSkipWithoutHandler(Expression skipWithoutHandler) {
    this.skipWithoutHandler = skipWithoutHandler;
  }

  @Override
  @SuppressWarnings("PMD.CloseResource") // Handler lifecycle managed by ServiceLoader, not callers
  public void execute(DelegateExecution execution) {
    String adapter = resolveString(adapterName, execution);
    String op = resolveString(operation, execution);
    String step = resolveString(stepId, execution);

    SagaHandlerRegistry registry = resolveRegistry(execution);
    SagaCommandHandler handler = registry.findHandler(adapter);
    boolean skipWithout = "true".equals(resolveString(skipWithoutHandler, execution));
    if (handler == null && skipWithout && registry.isDisabled(adapter)) {
      LOG.warn(
          "Saga step skipped, adapter switched off: datasetId={}, step={}, adapter={}",
          Encode.forJava(String.valueOf(execution.getVariable("datasetId"))),
          Encode.forJava(step),
          Encode.forJava(adapter));
      return;
    }
    if (handler == null) {
      // Conditional adapter (e.g. pipeline step) not deployed in this environment, or a handler
      // that failed to start (H-8: only a handler switched off on purpose lets a step skip). Fail
      // the step through the normal saga-failure path (compensation + failure result) instead of
      // letting an opaque exception escape the delegate.
      recordFailureAndThrow(
          execution,
          step,
          skipWithout
              ? "SagaCommandHandler for adapter "
                  + adapter
                  + " is not registered: it failed to start"
              : "No SagaCommandHandler registered for adapter: " + adapter);
    }

    Map<String, Object> allVariables = execution.getVariables();
    Map<String, Object> payload = buildPayload(allVariables, handler);
    String saga = sagaIdFrom(allVariables, execution);
    SagaCommandMessage command =
        new SagaCommandMessage(
            "EXECUTE_STEP", UUID.randomUUID().toString(), saga, step, adapter, op, payload);

    LOG.info(
        "Executing saga step: sagaId={}, step={}, adapter={}, operation={}",
        Encode.forJava(command.sagaId()),
        Encode.forJava(step),
        Encode.forJava(adapter),
        Encode.forJava(op));

    SagaCommandResult result = executeWithRetry(handler, command);
    if (result == null) {
      recordFailureAndThrow(execution, step, "Saga handler returned no result");
    }
    handleResult(execution, result, step);
  }

  /**
   * Runs the step and repeats it while the handler reports a transient failure ({@link
   * SagaCommandResult#retryable()}), with a short exponential back-off (250 ms, 500 ms, 1 s). Any
   * other failure is returned immediately, so validation errors fail the saga without delay.
   */
  private SagaCommandResult executeWithRetry(
      SagaCommandHandler handler, SagaCommandMessage command) {
    SagaCommandResult result = null;
    for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
      result = handler.handle(command);
      if (result == null || !result.retryable() || attempt == MAX_ATTEMPTS) {
        return result;
      }
      LOG.warn(
          "Retrying saga step after a transient failure: sagaId={}, step={}, attempt={}/{}",
          Encode.forJava(command.sagaId()),
          Encode.forJava(command.stepId()),
          attempt + 1,
          MAX_ATTEMPTS);
      try {
        TimeUnit.MILLISECONDS.sleep(250L << (attempt - 1));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return SagaCommandResult.failure(
            command.sagaId(), command.stepId(), "Saga step retry interrupted");
      }
    }
    return result;
  }

  @SuppressWarnings("unchecked")
  private void handleResult(DelegateExecution execution, SagaCommandResult result, String step) {
    if (TYPE_STEP_COMPLETED.equals(result.type())) {
      if (result.resultData() != null) {
        result.resultData().forEach(execution::setVariable);
        Set<String> resultKeys = (Set<String>) execution.getVariable("_resultKeys");
        if (resultKeys == null) {
          resultKeys = new HashSet<>();
        }
        resultKeys.addAll(result.resultData().keySet());
        execution.setVariable("_resultKeys", (Object) resultKeys);
      }
      if (result.compensationData() != null && !result.compensationData().isEmpty()) {
        execution.setVariable("compensationData_" + step, result.compensationData());
      }
      Set<String> completedSteps = (Set<String>) execution.getVariable(COMPLETED_STEPS);
      completedSteps = completedSteps == null ? new HashSet<>() : new HashSet<>(completedSteps);
      completedSteps.add(step);
      execution.setVariable(COMPLETED_STEPS, (Object) completedSteps);
      LOG.info(
          "Saga step completed: sagaId={}, step={}",
          Encode.forJava(result.sagaId()),
          Encode.forJava(step));
    } else {
      if (result.resultData() != null) {
        result.resultData().entrySet().stream()
            .filter(entry -> !SagaCommandResult.RETRYABLE_KEY.equals(entry.getKey()))
            .forEach(entry -> execution.setVariable(entry.getKey(), entry.getValue()));
      }
      recordFailureAndThrow(execution, step, result.error());
    }
  }

  /**
   * Records a step failure into the process variables (so the failure result can be published) and
   * throws a {@link BpmnError} to route the saga into its rollback/failure path. Used both for
   * handler-reported failures and for a missing (conditional) handler.
   */
  private void recordFailureAndThrow(DelegateExecution execution, String step, String error) {
    execution.setVariable(step + "_error", error);
    if (optional != null && "true".equals(resolveString(optional, execution))) {
      LOG.warn(
          "Optional saga step failed, the saga continues: datasetId={}, step={}, error={}",
          Encode.forJava(String.valueOf(execution.getVariable("datasetId"))),
          Encode.forJava(step),
          Encode.forJava(error));
      throw new BpmnError("STEP_FAILED", error);
    }
    LOG.error(
        "Saga step failed: datasetId={}, step={}, error={}",
        Encode.forJava(String.valueOf(execution.getVariable("datasetId"))),
        Encode.forJava(step),
        Encode.forJava(error));
    // Only record the FIRST failure — subsequent failures in best-effort delete don't overwrite
    if (execution.getVariable("sagaError") == null) {
      execution.setVariable("failedStep", step);
      execution.setVariable("sagaError", error);
    }
    throw new BpmnError("STEP_FAILED", error);
  }

  private Map<String, Object> buildPayload(
      Map<String, Object> allVariables, SagaCommandHandler handler) {
    Map<String, Object> payload = new HashMap<>();
    for (var entry : allVariables.entrySet()) {
      if (isPayloadVariable(entry.getKey())) {
        payload.put(entry.getKey(), entry.getValue());
      }
    }
    // Adapters declare their own field aliases (e.g. APISIX renames baseUrl → upstreamUrl).
    // Existing target keys win over aliased ones, so callers can override the adapter's default.
    handler
        .fieldAliases()
        .forEach((source, target) -> {
          Object value = payload.get(source);
          if (value != null && !payload.containsKey(target)) {
            payload.put(target, value);
          }
        });
    return payload;
  }

  private boolean isPayloadVariable(String key) {
    if (INTERNAL_VARIABLE_NAMES.contains(key)) {
      return false;
    }
    for (String prefix : INTERNAL_VARIABLE_PREFIXES) {
      if (key.startsWith(prefix)) {
        return false;
      }
    }
    return true;
  }
}
