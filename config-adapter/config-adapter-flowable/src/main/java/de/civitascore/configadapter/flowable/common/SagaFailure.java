/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.flowable.common;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable container for saga failure details, used by {@link SagaResultPublisher}.
 *
 * <p>{@code dashboardSyncFailed} is true when the saga had dashboards to sync and its dashboard
 * step did not complete, so Superset does not have the current dashboards and rights.
 */
public record SagaFailure(
    String sagaId,
    String datasetId,
    String failedStep,
    String error,
    boolean compensated,
    Map<String, Object> pipelineStatus,
    boolean dashboardSyncFailed) {
  public SagaFailure(
      String sagaId, String datasetId, String failedStep, String error, boolean compensated) {
    this(sagaId, datasetId, failedStep, error, compensated, null, false);
  }

  public SagaFailure(
      String sagaId,
      String datasetId,
      String failedStep,
      String error,
      boolean compensated,
      Map<String, Object> pipelineStatus) {
    this(sagaId, datasetId, failedStep, error, compensated, pipelineStatus, false);
  }

  public SagaFailure {
    Objects.requireNonNull(sagaId, "sagaId");
    pipelineStatus = pipelineStatus == null ? null : Map.copyOf(pipelineStatus);
    // datasetId, failedStep and error may be null on some failure paths (e.g. delete best-effort).
  }
}
